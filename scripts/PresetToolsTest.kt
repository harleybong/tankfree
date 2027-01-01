package app.tankfree

/**
 * Teste fora do aparelho da Biblioteca nova e da tradução
 * dinâmica corrigida para o ICU do Android.
 *
 * A tradução dinâmica é o P0: o escape antigo gerava forma
 * que o ICU rejeita e o texto ficava em português pagando
 * exceção a cada redesenho. Aqui o texto dinâmico precisa
 * sair em inglês e espanhol, inclusive com metacaracteres.
 */
fun main() {
    fun check(name: String, condition: Boolean) {
        check(condition) { name }
        println("ok $name")
    }

    I18n.resolve("en", "en")
    check(
        "dinâmico inglês",
        I18n.tr("Versão de 01/01/2027") == "Version from 01/01/2027",
    )
    check(
        "dinâmico inglês setlist",
        I18n.tr("Setlist até aqui: 1A, 2B") ==
            "Setlist so far: 1A, 2B",
    )
    I18n.resolve("es", "es")
    check(
        "dinâmico espanhol",
        I18n.tr("Versão de 01/01/2027") == "Versión de 01/01/2027",
    )
    I18n.resolve("pt", "pt")
    check(
        "português intacto",
        I18n.tr("Versão de 01/01/2027") == "Versão de 01/01/2027",
    )

    val bytes = IntArray(21) { it * 3 % 128 }
    val link = PresetTools.encodeLink("Meu preset (teste)", bytes)
    check("link gerado", link != null)
    val decoded = PresetTools.decodeLink(link!!)
    check(
        "link volta igual",
        decoded != null &&
            decoded.first == "Meu preset (teste)" &&
            decoded.second.contentEquals(bytes),
    )
    check(
        "link quebrado recusado",
        PresetTools.decodeLink("tonka://preset?bytes=zz") == null &&
            PresetTools.decodeLink("https://example.com") == null &&
            PresetTools.encodeLink("x", IntArray(3)) == null,
    )

    check(
        "busca sem acento",
        PresetTools.matches(
            "apresentacao", "Palco", "show, noite",
            "usar na apresentação",
        ),
    )
    check(
        "busca por etiqueta",
        PresetTools.matches("noite", "Palco", "show, noite", ""),
    )
    check(
        "busca sem resultado",
        !PresetTools.matches("ensaio", "Palco", "show", ""),
    )
    check(
        "busca vazia mostra tudo",
        PresetTools.matches("", "Palco", "", ""),
    )

    val other = bytes.copyOf()
    other[6] = 90
    other[17] = 3
    check(
        "comparar acha diferenças",
        PresetTools.diff(bytes, other) == listOf(6, 17),
    )
    check(
        "comparar iguais",
        PresetTools.diff(bytes, bytes.copyOf()).isEmpty(),
    )
    check(
        "setlist saneada",
        PresetTools.sanitizeSlots(listOf(0, 35, 36, -1, 4)) ==
            listOf(0, 35, 4),
    )
    println("PresetToolsTest ok")
}
