package com.velarlabs.velarcall.data

import java.util.Calendar

sealed class Decision {
    data class Allow(val reason: String) : Decision()
    data class Block(val reason: String) : Decision()
}

/**
 * Tudo que a decisão de bloqueio precisa saber, sem depender de Android:
 * nenhuma leitura de agenda, banco ou relógio acontece aqui.
 */
data class CallInput(
    /** Chave normalizada do número ([PhoneNumbers.key]); vazia = número oculto. */
    val key: String,
    val protectionOn: Boolean = true,
    val ignoreMasterSwitch: Boolean = false,
    val blockHidden: Boolean = false,
    val entries: List<NumberEntry> = emptyList(),
    val isContact: Boolean = false,
    val contactName: String? = null,
    /** A operadora marcou a origem como falsificada (STIR/SHAKEN). */
    val spoofed: Boolean = false,
    val blockSpoofed: Boolean = false,
    val useOnlineList: Boolean = true,
    val onlinePrefixes: Set<String> = emptySet(),
    val blockTelemarketingPrefix: Boolean = true,
    val blockedPrefixes: Set<String> = emptySet(),
    val quietHoursEnabled: Boolean = false,
    val quietStart: Int = 22 * 60,
    val quietEnd: Int = 7 * 60,
    /** Dias do horário silencioso (Calendar.DAY_OF_WEEK). Vazio = todos os dias. */
    val quietDays: Set<Int> = emptySet(),
    /** Minutos desde a meia-noite, para o horário silencioso (testável). */
    val nowMinutes: Int = 12 * 60,
    /** Dia da semana atual (Calendar.DAY_OF_WEEK), para o horário silencioso. */
    val today: Int = Calendar.MONDAY,
    /** O serviço de triagem pediu a checagem de repetição. */
    val checkRepeat: Boolean = false,
    val allowRepeatCaller: Boolean = true,
    /** O número já foi bloqueado dentro da janela de repetição (3 min). */
    val repeatedRecently: Boolean = false,
    val blockUnknown: Boolean = true,
    val hasContactsPermission: Boolean = true,
)

/**
 * Regras de bloqueio, em ordem de prioridade. Puro Kotlin, sem Android:
 * dá para testar com JUnit comum, sem Robolectric nem emulador.
 *
 *  1. Proteção desligada             -> permite
 *  2. Número oculto                  -> bloqueia só se "bloquear ocultos" estiver ligado (padrão: desligado)
 *  3. Lista permitida do app         -> permite
 *  4. Bloqueado manualmente          -> bloqueia (vale até para contatos)
 *  5. Contato da agenda              -> permite   <-- antes de qualquer bloqueio automático
 *  6. Origem falsificada (operadora) -> bloqueia (se ativado)
 *  7. Lista online / prefixo suspeito -> bloqueia (se ativado)
 *  8. Prefixo de telemarketing 0303  -> bloqueia (se ativado)
 *  9. Prefixo bloqueado por você     -> bloqueia
 * 10. Horário silencioso             -> bloqueia (se ativado e dentro do intervalo)
 * 11. Mesmo desconhecido de novo em poucos minutos -> permite (se ativado)
 * 12. Desconhecido (fora da agenda)  -> bloqueia (se ativado e com acesso à agenda)
 *
 * Sem acesso à agenda não dá para saber quem é contato: a regra 12 fica
 * desativada de propósito para nunca barrar um conhecido.
 */
object DecisionRules {

    fun decide(input: CallInput): Decision {
        if (!input.protectionOn && !input.ignoreMasterSwitch) {
            return Decision.Allow("Proteção desligada")
        }

        if (input.key.isEmpty()) {
            // Sem número não dá para saber se é um contato, então ocultos só são
            // bloqueados quando você pede. Padrão desligado para nunca barrar um conhecido.
            return if (input.blockHidden) Decision.Block("Número oculto")
            else Decision.Allow("Número oculto (permitido)")
        }

        // 1. Você liberou este número -> toca.
        input.entries.firstOrNull { it.type == ListType.ALLOW }?.let {
            return Decision.Allow(if (it.label.isNotBlank()) "Permitido: ${it.label}" else "Lista permitida")
        }
        // 2. Você bloqueou este número -> bloqueia (vale até para contatos).
        input.entries.firstOrNull { it.type == ListType.BLOCK }?.let {
            return Decision.Block(if (it.label.isNotBlank()) "Bloqueado: ${it.label}" else "Bloqueado por você")
        }
        // 3. É um contato da agenda -> SEMPRE toca (antes de qualquer bloqueio automático).
        if (input.isContact) {
            return Decision.Allow(
                if (!input.contactName.isNullOrBlank()) "Contato: ${input.contactName}"
                else "Contato da agenda"
            )
        }

        // --- a partir daqui, só números que não são contatos ---
        if (input.spoofed && input.blockSpoofed) return Decision.Block("Origem falsificada")
        if (input.useOnlineList) {
            input.entries.firstOrNull { it.type == ListType.ONLINE }?.let {
                return Decision.Block(if (it.label.isNotBlank()) "Lista online: ${it.label}" else "Lista online")
            }
            input.onlinePrefixes.firstOrNull { p -> p.isNotBlank() && input.key.startsWith(p) }?.let {
                return Decision.Block("Prefixo suspeito $it")
            }
        }
        if (input.blockTelemarketingPrefix && input.key.startsWith("0303")) {
            return Decision.Block("Telemarketing (0303)")
        }
        input.blockedPrefixes.firstOrNull { it.isNotBlank() && input.key.startsWith(it) }?.let {
            return Decision.Block("Prefixo bloqueado $it")
        }
        if (input.quietHoursEnabled &&
            QuietHours.isActiveOn(
                input.nowMinutes, input.quietStart, input.quietEnd,
                input.today, input.quietDays
            )
        ) {
            return Decision.Block("Horário silencioso")
        }
        if (input.checkRepeat && input.allowRepeatCaller && input.repeatedRecently) {
            return Decision.Allow("Ligou de novo em poucos minutos")
        }
        if (input.blockUnknown) {
            // Sem acesso à agenda não dá para saber quem é contato: não bloqueia, para não barrar conhecidos.
            return if (input.hasContactsPermission) Decision.Block("Fora da agenda")
            else Decision.Allow("Desconhecido (sem acesso à agenda)")
        }
        return Decision.Allow("Desconhecido")
    }
}
