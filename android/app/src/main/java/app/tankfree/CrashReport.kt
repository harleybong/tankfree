package app.tankfree

import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Etapas recentes em anel, leves e sem dado pessoal. */
internal class BreadcrumbRing(private val maxItems: Int = 40) {
    private val items = ArrayDeque<String>()

    @Synchronized
    fun add(item: String) {
        val clean = item.replace(Regex("\\s+"), " ").trim().take(160)
        if (clean.isBlank()) return
        if (items.lastOrNull() == clean) return
        items.addLast(clean)
        while (items.size > maxItems) items.removeFirst()
    }

    @Synchronized
    fun replaceAll(values: List<String>) {
        items.clear()
        values.takeLast(maxItems).forEach { add(it) }
    }

    @Synchronized
    fun snapshot(): List<String> = items.toList()
}

internal object CrashReportFormat {
    private const val MAX_REPORT_CHARS = 512_000

    fun format(
        versionName: String,
        versionCode: Int,
        atMillis: Long,
        stage: String,
        breadcrumbs: List<String>,
        threadName: String,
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
            appendLine("TankFree, diagnóstico da queda")
            appendLine("Versão: $versionName (código $versionCode)")
            appendLine("Hora: $whenText")
            appendLine("Última etapa: ${stage.ifBlank { "não registrada" }}")
            appendLine("Thread: ${threadName.ifBlank { "sem nome" }}")
            appendLine()
            appendLine("Etapas recentes:")
            if (breadcrumbs.isEmpty()) {
                appendLine("- nenhuma etapa registrada")
            } else {
                breadcrumbs.forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("Pilha completa:")
            append(stack)
        }
        if (report.length <= MAX_REPORT_CHARS) return report
        return report.take(MAX_REPORT_CHARS) +
            "\n[relatório cortado no limite de segurança de " +
            "$MAX_REPORT_CHARS caracteres]"
    }
}
