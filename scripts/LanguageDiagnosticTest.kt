package app.tankfree

/**
 * Prova fora do aparelho da correção da troca de idioma e do
 * diagnóstico vazio.
 *
 * Trocar entre sistema, português, inglês e espanhol várias
 * vezes traduzindo a tela inteira, inclusive o resumo multilinha
 * do diagnóstico, nunca lança e nunca perde o texto. Falha de
 * desenho formatada entra no diagnóstico copiado mesmo com zero
 * linhas, desconectado e sem pedal guardado.
 */
fun langCheck(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("ok: $msg")
}

fun main() {
    val screenTexts = listOf(
        "Tonka",
        "Editor do Tank-G v2",
        "Conectar",
        "Ajustes",
        "Palco limpo",
        "Focada",
        "Parâmetros completos",
        "Cadeia de efeitos",
        "Salvar no pedal",
        "Desfazer",
        "Fechar",
        "Estado: Desconectado",
        "Pedal: nenhum guardado",
        "Firmware: não lido ainda",
        "Linhas guardadas: 0 de 200",
        "Falha de desenho guardada",
    )
    val summary = listOf(
        "Estado: Desconectado",
        "Pedal: nenhum guardado",
        "Firmware: não lido ainda",
        "Última leitura: ainda não",
        "Última gravação: ainda não",
        "Linhas guardadas: 0 de 200",
        "Falha de desenho guardada",
    ).joinToString("\n") { I18n.tr(it) }

    for (round in 1..3) {
        for (choice in listOf("sistema", "pt", "en", "es", "en", "pt")) {
            I18n.resolve(choice, "pt")
            for (text in screenTexts) {
                val out = I18n.tr(text)
                langCheck(out.isNotBlank(), "rodada $round $choice: $text")
            }
            // Resumo multilinha já traduzido linha a linha passa
            // inteiro pela tradução de novo sem lançar nem sumir.
            val again = I18n.tr(summary)
            langCheck(again.isNotBlank(), "resumo multilinha $choice")
            // Texto gigante e com muitas linhas também não lança.
            val huge = (summary + "\n").repeat(80)
            langCheck(
                I18n.tr(huge).isNotBlank(),
                "texto gigante $choice",
            )
        }
    }

    I18n.resolve("en", "pt")
    langCheck(I18n.tr("Conectar") == "Connect", "inglês traduz Conectar")
    langCheck(I18n.tr("Fechar") == "Close", "inglês traduz Fechar")
    I18n.resolve("es", "pt")
    langCheck(
        I18n.tr("Parâmetros completos") == "Parámetros completos",
        "espanhol traduz parâmetros",
    )
    I18n.resolve("pt", "en")
    langCheck(I18n.tr("Conectar") == "Conectar", "português mantém")

    // Falha de desenho com etapa, aba, idioma, interface e pilha.
    val failure = DiagnosticGuard.formatRenderFailure(
        versionName = "2.0.0",
        versionCode = 14,
        atMillis = 1_767_000_000_000L,
        stage = "troca de idioma",
        tab = "Ajustes",
        language = "en",
        interfaceMode = "palco",
        error = IllegalStateException("desenho de teste quebrou"),
    )
    langCheck(failure.contains("Tonka, falha de desenho"), "cabeçalho Tonka")
    langCheck(failure.contains("Versão: 2.0.0 (código 14)"), "versão")
    langCheck(failure.contains("Última etapa: troca de idioma"), "etapa")
    langCheck(failure.contains("Aba: Ajustes"), "aba")
    langCheck(failure.contains("Idioma: en"), "idioma")
    langCheck(failure.contains("Interface: palco"), "interface")
    langCheck(
        failure.contains("desenho de teste quebrou"),
        "motivo e pilha",
    )
    langCheck(!failure.contains("—"), "sem travessão")

    // Cópia com zero linhas, desconectado e sem pedal: a falha
    // guardada aparece, nunca cópia vazia.
    val copy = DiagnosticGuard.assembleCopy(
        header = "Tonka 2.0.0, diagnóstico",
        summary = summary,
        groupedLines = "",
        renderFailureTitle = "Falha de desenho guardada",
        renderFailure = failure,
        crashTitle = "Queda guardada",
        savedCrash = null,
        emptyNote = "Nenhuma linha guardada.",
    )
    langCheck(copy.contains("0 de 200"), "cópia mostra zero linhas")
    langCheck(
        copy.contains("desenho de teste quebrou"),
        "cópia mostra o motivo mesmo sem linhas",
    )
    langCheck(
        !copy.contains("Nenhuma linha guardada."),
        "cópia com falha não diz vazia",
    )

    // Sem nada guardado, a cópia diz isso honestamente.
    val empty = DiagnosticGuard.assembleCopy(
        header = "Tonka 2.0.0, diagnóstico",
        summary = summary,
        groupedLines = "",
        renderFailureTitle = "Falha de desenho guardada",
        renderFailure = null,
        crashTitle = "Queda guardada",
        savedCrash = null,
        emptyNote = "Nenhuma linha guardada.",
    )
    langCheck(
        empty.contains("Nenhuma linha guardada."),
        "cópia vazia honesta",
    )
    println("LanguageDiagnosticTest: tudo verde")
}
