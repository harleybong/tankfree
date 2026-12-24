package app.tankfree

fun crashCheck(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("ok: $msg")
}

fun main() {
    val ring = BreadcrumbRing(maxItems = 3)
    ring.add("abertura da tela")
    ring.add("abertura da tela")
    ring.add("conexão início")
    ring.add("leitura início")
    ring.add("arrasto do bloco GATE")
    crashCheck(
        ring.snapshot() == listOf(
            "conexão início",
            "leitura início",
            "arrasto do bloco GATE",
        ),
        "anel guarda só as etapas recentes sem repetir",
    )

    val cause = IllegalStateException("causa interna de teste")
    val error = RuntimeException("queda de teste", cause)
    val report = CrashReportFormat.format(
        versionName = "2.0.0",
        versionCode = 14,
        atMillis = 1_767_000_000_000L,
        stage = "arrasto do bloco GATE",
        breadcrumbs = ring.snapshot(),
        threadName = "main",
        error = error,
    )
    crashCheck(report.contains("Versão: 2.0.0 (código 14)"), "versão no relatório")
    crashCheck(report.contains("Hora: 2025-"), "hora no relatório")
    crashCheck(
        report.contains("Última etapa: arrasto do bloco GATE"),
        "última etapa no relatório",
    )
    crashCheck(report.contains("- leitura início"), "etapas recentes no relatório")
    crashCheck(report.contains("RuntimeException: queda de teste"), "pilha no relatório")
    crashCheck(report.contains("Caused by:"), "causa encadeada na pilha")
    crashCheck(!report.contains("—"), "sem travessão no relatório")
    println("CrashReportTest: tudo verde")
}
