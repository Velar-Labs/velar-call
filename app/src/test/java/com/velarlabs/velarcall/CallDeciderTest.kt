package com.velarlabs.velarcall

import com.velarlabs.velarcall.data.CallInput
import com.velarlabs.velarcall.data.Decision
import com.velarlabs.velarcall.data.DecisionRules
import com.velarlabs.velarcall.data.ListType
import com.velarlabs.velarcall.data.NumberEntry
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Testes das regras de bloqueio do VelarCall.
 *
 * Testam [DecisionRules] — a lógica pura que [com.velarlabs.velarcall.data.CallDecider]
 * usa depois de juntar agenda, banco e relógio. Roda com JUnit comum, sem
 * Robolectric nem emulador, e sem depender da hora real: o horário silencioso
 * recebe os minutos e o dia da semana como entrada.
 */
class CallDeciderTest {

    /** Desconhecido comum, proteção ligada, sem nada em lista. */
    private fun base(key: String = "11987654321") = CallInput(key = key)

    private fun decide(input: CallInput) = DecisionRules.decide(input)

    // ---------- interruptor geral e número oculto ----------

    @Test fun protecaoDesligadaPermiteTudo() {
        val input = base().copy(
            protectionOn = false,
            entries = listOf(NumberEntry("11987654321", ListType.BLOCK, "")),
            isContact = true,
        )
        assertEquals(Decision.Allow("Proteção desligada"), decide(input))
    }

    @Test fun protecaoDesligadaPodeSerIgnoradaNaConsulta() {
        val input = base().copy(protectionOn = false, ignoreMasterSwitch = true)
        assertEquals(Decision.Block("Fora da agenda"), decide(input))
    }

    @Test fun numeroOcultoPermitidoPorPadrao() {
        assertEquals(Decision.Allow("Número oculto (permitido)"), decide(base("")))
    }

    @Test fun numeroOcultoBloqueadoQuandoAtivado() {
        val input = base("").copy(blockHidden = true)
        assertEquals(Decision.Block("Número oculto"), decide(input))
    }

    // ---------- listas manuais ----------

    @Test fun numeroLiberadoToca() {
        val input = base().copy(
            entries = listOf(NumberEntry("11987654321", ListType.ALLOW, "Trabalho")),
        )
        assertEquals(Decision.Allow("Permitido: Trabalho"), decide(input))
    }

    @Test fun numeroLiberadoSemRotuloToca() {
        val input = base().copy(
            entries = listOf(NumberEntry("11987654321", ListType.ALLOW, "")),
        )
        assertEquals(Decision.Allow("Lista permitida"), decide(input))
    }

    @Test fun numeroBloqueadoManualNaoToca() {
        val input = base().copy(
            entries = listOf(NumberEntry("11987654321", ListType.BLOCK, "Ex-namorado")),
        )
        assertEquals(Decision.Block("Bloqueado: Ex-namorado"), decide(input))
    }

    // ---------- a regra de ouro: contato sempre toca ----------

    @Test fun contatoSempreToca() {
        val input = base().copy(isContact = true, contactName = "Maria")
        assertEquals(Decision.Allow("Contato: Maria"), decide(input))
    }

    @Test fun contatoSemNomeToca() {
        val input = base().copy(isContact = true, contactName = null)
        assertEquals(Decision.Allow("Contato da agenda"), decide(input))
    }

    @Test fun contatoTocaMesmoSendo0303() {
        val input = base("03031234567").copy(isContact = true, contactName = "Banco")
        assertEquals(Decision.Allow("Contato: Banco"), decide(input))
    }

    @Test fun numeroBloqueadoManualVenceContato() {
        val input = base().copy(
            entries = listOf(NumberEntry("11987654321", ListType.BLOCK, "")),
            isContact = true,
            contactName = "João",
        )
        assertEquals(Decision.Block("Bloqueado por você"), decide(input))
    }

    // ---------- origem falsificada e lista online ----------

    @Test fun origemFalsificadaBloqueiaQuandoAtivado() {
        val input = base().copy(spoofed = true, blockSpoofed = true)
        assertEquals(Decision.Block("Origem falsificada"), decide(input))
    }

    @Test fun origemFalsificadaSemAtivarCaiNasOutrasRegras() {
        val input = base().copy(spoofed = true, blockSpoofed = false)
        assertEquals(Decision.Block("Fora da agenda"), decide(input))
    }

    @Test fun numeroDaListaOnlineBloqueia() {
        val input = base().copy(
            entries = listOf(NumberEntry("11987654321", ListType.ONLINE, "Golpe do falso banco")),
        )
        assertEquals(Decision.Block("Lista online: Golpe do falso banco"), decide(input))
    }

    @Test fun prefixoOnlineSuspeitoBloqueia() {
        val input = base("11991234567").copy(onlinePrefixes = setOf("1199"))
        assertEquals(Decision.Block("Prefixo suspeito 1199"), decide(input))
    }

    @Test fun listaOnlineDesligadaNaoBloqueia() {
        val input = base().copy(
            useOnlineList = false,
            entries = listOf(NumberEntry("11987654321", ListType.ONLINE, "Golpe")),
            blockUnknown = false,
        )
        assertEquals(Decision.Allow("Desconhecido"), decide(input))
    }

    // ---------- prefixos ----------

    @Test fun telemarketing0303Bloqueia() {
        assertEquals(
            Decision.Block("Telemarketing (0303)"),
            decide(base("03031234567")),
        )
    }

    @Test fun telemarketing0303DesligadoNaoBloqueia() {
        val input = base("03031234567").copy(blockTelemarketingPrefix = false, blockUnknown = false)
        assertEquals(Decision.Allow("Desconhecido"), decide(input))
    }

    @Test fun prefixoPersonalizadoBloqueia() {
        val input = base("08001234567").copy(blockedPrefixes = setOf("0800"))
        assertEquals(Decision.Block("Prefixo bloqueado 0800"), decide(input))
    }

    // ---------- horário silencioso ----------

    @Test fun horarioSilenciosoBloqueiaDesconhecido() {
        val input = base().copy(
            quietHoursEnabled = true,
            quietStart = 22 * 60, quietEnd = 7 * 60,
            nowMinutes = 23 * 60, today = Calendar.MONDAY,
        )
        assertEquals(Decision.Block("Horário silencioso"), decide(input))
    }

    @Test fun horarioSilenciosoNaoBloqueiaForaDoIntervalo() {
        val input = base().copy(
            quietHoursEnabled = true,
            quietStart = 22 * 60, quietEnd = 7 * 60,
            nowMinutes = 12 * 60, today = Calendar.MONDAY,
        )
        assertEquals(Decision.Block("Fora da agenda"), decide(input))
    }

    @Test fun horarioSilenciosoRespeitaODiaDaSemana() {
        val input = base().copy(
            quietHoursEnabled = true,
            quietStart = 22 * 60, quietEnd = 7 * 60,
            quietDays = setOf(Calendar.TUESDAY),
            nowMinutes = 23 * 60, today = Calendar.MONDAY,
        )
        assertEquals(Decision.Block("Fora da agenda"), decide(input))
    }

    @Test fun horarioSilenciosoNaoBarraContato() {
        val input = base().copy(
            quietHoursEnabled = true,
            quietStart = 22 * 60, quietEnd = 7 * 60,
            nowMinutes = 23 * 60, today = Calendar.MONDAY,
            isContact = true, contactName = "Mãe",
        )
        assertEquals(Decision.Allow("Contato: Mãe"), decide(input))
    }

    // ---------- repetição e desconhecidos ----------

    @Test fun desconhecidoQueLigaDeNovoEmPoucosMinutosToca() {
        val input = base().copy(checkRepeat = true, allowRepeatCaller = true, repeatedRecently = true)
        assertEquals(Decision.Allow("Ligou de novo em poucos minutos"), decide(input))
    }

    @Test fun repeticaoSoValeQuandoPedidaPelaTriagem() {
        val input = base().copy(checkRepeat = false, allowRepeatCaller = true, repeatedRecently = true)
        assertEquals(Decision.Block("Fora da agenda"), decide(input))
    }

    @Test fun foraDaAgendaBloqueia() {
        assertEquals(Decision.Block("Fora da agenda"), decide(base()))
    }

    @Test fun semAcessoAAgendaNaoBloqueiaDesconhecido() {
        // Segurança: sem permissão não dá para saber quem é contato,
        // então o app não pode barrar ninguém por "fora da agenda".
        val input = base().copy(hasContactsPermission = false)
        assertEquals(Decision.Allow("Desconhecido (sem acesso à agenda)"), decide(input))
    }

    @Test fun desconhecidoPermitidoQuandoRegraDesligada() {
        val input = base().copy(blockUnknown = false)
        assertEquals(Decision.Allow("Desconhecido"), decide(input))
    }

    // ---------- prioridade entre as regras ----------

    @Test fun listaOnlineTemPrioridadeSobre0303() {
        val input = base("03031234567").copy(
            entries = listOf(NumberEntry("03031234567", ListType.ONLINE, "Telemarketing agressivo")),
        )
        assertEquals(Decision.Block("Lista online: Telemarketing agressivo"), decide(input))
    }

    @Test fun prefixoTemPrioridadeSobreHorarioSilencioso() {
        val input = base("08001234567").copy(
            blockedPrefixes = setOf("0800"),
            quietHoursEnabled = true,
            quietStart = 22 * 60, quietEnd = 7 * 60,
            nowMinutes = 23 * 60, today = Calendar.MONDAY,
        )
        assertEquals(Decision.Block("Prefixo bloqueado 0800"), decide(input))
    }
}
