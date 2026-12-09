package com.velarlabs.velarcall.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone

/**
 * Regras de bloqueio, em ordem de prioridade. Um contato da agenda SEMPRE toca,
 * a não ser que você o tenha bloqueado manualmente.
 *
 * A lógica pura vive em [DecisionRules] (testável com JUnit comum, sem Android).
 * Esta classe só junta o que depende do aparelho — agenda, banco e relógio —
 * e delega a decisão.
 */
class CallDecider(private val context: Context) {

    private val settings = Settings(context)
    private val db = VelarDb.get(context)

    fun hasContactsPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Nome do contato via PhoneLookup do Android (busca rápida e indexada). */
    private fun lookupName(raw: String?): String? {
        if (raw.isNullOrBlank() || !hasContactsPermission()) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(raw))
            context.contentResolver.query(
                uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) ?: "" else null }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Reserva: percorre a agenda e compara pelo número normalizado pelo PRÓPRIO app.
     * Resolve o caso em que o PhoneLookup não casa por diferença de formato
     * (ex.: contato salvo como "(11) 98888-7777" e chamada chegando como "+5511988887777").
     */
    private fun contactNameByKey(key: String): String? {
        if (key.isEmpty() || !hasContactsPermission()) return null
        return try {
            context.contentResolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    if (PhoneNumbers.key(c.getString(1)) == key) return c.getString(0) ?: ""
                }
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** true + nome quando o número é um contato (por qualquer um dos dois métodos). */
    fun resolveContact(raw: String?, key: String): Pair<Boolean, String?> {
        lookupName(raw)?.let { return true to it }
        contactNameByKey(key)?.let { return true to it }
        return false to null
    }

    /** Exposto para a UI de consulta de número. */
    fun contactName(raw: String): String? = resolveContact(raw, PhoneNumbers.key(raw)).second

    /** Quantos números a agenda tem (para o diagnóstico). -1 se sem permissão. */
    fun contactNumberCount(): Int {
        if (!hasContactsPermission()) return -1
        return try {
            context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone._ID), null, null, null)
                ?.use { it.count } ?: 0
        } catch (e: Exception) {
            -1
        }
    }

    fun decide(
        raw: String?,
        spoofed: Boolean = false,
        ignoreMasterSwitch: Boolean = false,
        checkRepeat: Boolean = false,
    ): Decision {
        val key = PhoneNumbers.key(raw)
        // Sem número não há o que buscar no banco nem na agenda.
        val entries = if (key.isEmpty()) emptyList() else db.find(key)
        val (isContact, name) = if (key.isEmpty()) false to null else resolveContact(raw, key)
        // A checagem de repetição só consulta o histórico quando pedida e ativada.
        val repeatedRecently = if (checkRepeat && settings.allowRepeatCaller) {
            val since = System.currentTimeMillis() - Settings.REPEAT_WINDOW_MS
            db.blockedNumbersSince(since).any { PhoneNumbers.key(it) == key }
        } else false
        return DecisionRules.decide(
            CallInput(
                key = key,
                protectionOn = settings.protectionOn,
                ignoreMasterSwitch = ignoreMasterSwitch,
                blockHidden = settings.blockHidden,
                entries = entries,
                isContact = isContact,
                contactName = name,
                spoofed = spoofed,
                blockSpoofed = settings.blockSpoofed,
                useOnlineList = settings.useOnlineList,
                onlinePrefixes = settings.onlinePrefixes,
                blockTelemarketingPrefix = settings.blockTelemarketingPrefix,
                blockedPrefixes = settings.blockedPrefixes,
                quietHoursEnabled = settings.quietHoursEnabled,
                quietStart = settings.quietStart,
                quietEnd = settings.quietEnd,
                quietDays = settings.quietDays,
                nowMinutes = QuietHours.nowMinutes(),
                today = QuietHours.today(),
                checkRepeat = checkRepeat,
                allowRepeatCaller = settings.allowRepeatCaller,
                repeatedRecently = repeatedRecently,
                blockUnknown = settings.blockUnknown,
                hasContactsPermission = hasContactsPermission(),
            )
        )
    }
}
