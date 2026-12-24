package app.tankfree

import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Falha de desenho guardada de verdade.
 *
 * Antes, a falha de desenho virava só uma linha curta de
 * diagnóstico, gravada de forma assíncrona um segundo depois, e
 * o diagnóstico copiado nem incluía a queda guardada. Resultado
 * real: aviso dizendo que o motivo foi guardado e cópia vazia,
 * 0 de 200 linhas, desconectado e sem pedal.
 *
 * Agora a falha de desenho é formatada inteira, com etapa, aba,
 * idioma, interface e pilha, gravada de forma síncrona antes da
 * tela de segurança aparecer, e o texto copiado sempre inclui a
 * falha de desenho e a queda guardada, mesmo sem conexão, sem
 * pedal guardado e sem nenhuma linha de diagnóstico.
 */
internal object DiagnosticGuard {

    const val MAX_REPORT_CHARS = 256_000

    fun formatRenderFailure(
        versionName: String,
        versionCode: Int,
        atMillis: Long,
        stage: String,
        tab: String,
        language: String,
        interfaceMode: String,
        error: Throwable,
    ): String {
        val whenText = SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss.SSS Z",
            Locale.US,
        ).format(Date(atMillis))
        val stack = StringWriter().also { writer ->
            PrintWriter(writer).use { error.printStackTrace(it) }
        }.toString().trimEnd()
        val report = buildString {
            appendLine("Tonka, falha de desenho guardada")
            appendLine("Versão: $versionName (código $versionCode)")
            appendLine("Hora: $whenText")
            appendLine("Última etapa: ${stage.ifBlank { "não registrada" }}")
            appendLine("Aba: ${tab.ifBlank { "não registrada" }}")
            appendLine("Idioma: ${language.ifBlank { "não registrado" }}")
            appendLine(
                "Interface: ${interfaceMode.ifBlank { "não registrada" }}",
            )
            appendLine(
                "Motivo: ${error.javaClass.name}: " +
                    (error.message ?: "sem mensagem"),
            )
            appendLine()
            appendLine("Pilha completa:")
            append(stack)
        }
        if (report.length <= MAX_REPORT_CHARS) return report
        return report.take(MAX_REPORT_CHARS) +
            "\n[relatório cortado no limite de segurança de " +
            "$MAX_REPORT_CHARS caracteres]"
    }

    /**
     * Monta o diagnóstico copiado garantindo que falha de desenho
     * e queda guardada entram sempre, mesmo com zero linhas.
     * As seções já vêm traduzidas por quem chama, menos os
     * relatórios crus, que ficam como foram guardados.
     */
    fun assembleCopy(
        header: String,
        summary: String,
        groupedLines: String,
        renderFailureTitle: String,
        renderFailure: String?,
        crashTitle: String,
        savedCrash: String?,
        emptyNote: String,
    ): String {
        val out = StringBuilder()
        out.append(header.trim()).append("\n")
        out.append(summary.trim()).append("\n")
        if (groupedLines.isNotBlank()) {
            out.append("\n").append(groupedLines.trim()).append("\n")
        }
        var includedFailure = false
        if (!renderFailure.isNullOrBlank()) {
            includedFailure = true
            out.append("\n").append(renderFailureTitle).append("\n")
            out.append(renderFailure.trim()).append("\n")
        }
        if (!savedCrash.isNullOrBlank()) {
            includedFailure = true
            out.append("\n").append(crashTitle).append("\n")
            out.append(savedCrash.trim()).append("\n")
        }
        if (!includedFailure && groupedLines.isBlank()) {
            out.append("\n").append(emptyNote).append("\n")
        }
        return out.toString().trim()
    }
}
