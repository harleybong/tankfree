package app.tankfree

/**
 * Teste fora do aparelho das afinações do afinador e da
 * navegação com aba própria.
 *
 * Afinações na ordem da prévia aprovada, cordas da grave para
 * a aguda em MIDI e nome, A4 saneado e preso na faixa, corda
 * fixa que desfixa no segundo toque e modo enviado ao núcleo.
 * Barra inteligente nos dois estados e voltar com histórico
 * saneado: Presets desconectado, aba desconhecida e repetição
 * da aba atual nunca são destino.
 */
fun main() {
    fun check(name: String, condition: Boolean) {
        check(condition) { name }
        println("ok $name")
    }

    // Ordem e identidade das sete opções, Padrão único.
    check(
        "ordem das afinações",
        TunerLogic.tunings.map { it.id } == listOf(
            "cromatico", "padrao",
            "meio-tom-abaixo", "um-tom-abaixo", "drop-d",
            "dadgad", "open-g",
        ),
    )
    check(
        "nomes das afinações",
        TunerLogic.tunings.map { it.namePt } == listOf(
            "Cromático", "Padrão",
            "Meio tom abaixo", "Um tom abaixo", "Drop D",
            "DADGAD", "Open G",
        ),
    )

    // Cordas exatas de cada afinação, grave para aguda.
    val expected = mapOf(
        "cromatico" to (listOf(40, 45, 50, 55, 59, 64) to
            listOf("E2", "A2", "D3", "G3", "B3", "E4")),
        "padrao" to (listOf(40, 45, 50, 55, 59, 64) to
            listOf("E2", "A2", "D3", "G3", "B3", "E4")),
        "meio-tom-abaixo" to (listOf(39, 44, 49, 54, 58, 63) to
            listOf("E♭2", "A♭2", "D♭3", "G♭3", "B♭3", "E♭4")),
        "um-tom-abaixo" to (listOf(38, 43, 48, 53, 57, 62) to
            listOf("D2", "G2", "C3", "F3", "A3", "D4")),
        "drop-d" to (listOf(38, 45, 50, 55, 59, 64) to
            listOf("D2", "A2", "D3", "G3", "B3", "E4")),
        "dadgad" to (listOf(38, 45, 50, 55, 57, 62) to
            listOf("D2", "A2", "D3", "G3", "A3", "D4")),
        "open-g" to (listOf(38, 43, 50, 55, 59, 62) to
            listOf("D2", "G2", "D3", "G3", "B3", "D4")),
    )
    for (tuning in TunerLogic.tunings) {
        val want = expected.getValue(tuning.id)
        check(
            "cordas ${tuning.id}",
            tuning.stringsMidi == want.first &&
                tuning.stringsLabel == want.second &&
                tuning.stringsMidi.zipWithNext().all { it.first < it.second },
        )
    }

    // Identificador guardado desconhecido cai no padrão.
    check("padrão", TunerLogic.sanitizeId(null) == "padrao")
    check("desconhecido vira padrão", TunerLogic.sanitizeId("x") == "padrao")
    check(
        "violão antigo migra",
        TunerLogic.sanitizeId("violao-padrao") == "padrao",
    )
    check(
        "guitarra antiga migra",
        TunerLogic.sanitizeId("guitarra-padrao") == "padrao",
    )
    check("drop-d fica", TunerLogic.sanitizeId("drop-d") == "drop-d")
    check("cromático fica", TunerLogic.sanitizeId("cromatico") == "cromatico")

    // A4 guardado saneado e passo preso na faixa.
    check("a4 440", TunerLogic.sanitizeA4(440) == 440)
    check("a4 442", TunerLogic.sanitizeA4(442) == 442)
    check("a4 baixo vira 440", TunerLogic.sanitizeA4(300) == 440)
    check("a4 alto vira 440", TunerLogic.sanitizeA4(900) == 440)
    check("a4 sobe", TunerLogic.stepA4(440, 1) == 441)
    check("a4 desce", TunerLogic.stepA4(440, -1) == 439)
    check("a4 teto", TunerLogic.stepA4(480, 1) == 480)
    check("a4 piso", TunerLogic.stepA4(400, -1) == 400)

    // Corda fixa, desfixa no segundo toque, fora da faixa nada.
    check("fixa corda", TunerLogic.toggleString(-1, 1) == 1)
    check("desfixa corda", TunerLogic.toggleString(1, 1) == -1)
    check("troca corda fixa", TunerLogic.toggleString(1, 4) == 4)
    check("corda inválida", TunerLogic.toggleString(2, 6) == -1)
    check("corda negativa inválida", TunerLogic.toggleString(2, -1) == -1)
    check("saneia corda", TunerLogic.sanitizeString(9) == -1)

    // Modo do núcleo: cromático automático sem alvo, cromático
    // com corda fixa mira a corda padrão tocada.
    check(
        "cromático automático",
        TunerLogic.coreMode("cromatico", -1) == "cromatico",
    )
    check(
        "cromático com corda fixa",
        TunerLogic.coreMode("cromatico", 0) == "padrao",
    )
    check(
        "afinação passa igual",
        TunerLogic.coreMode("open-g", -1) == "open-g",
    )

    // Barra inteligente nos dois estados.
    check(
        "barra conectado",
        NavigationLogic.navItems(true) == listOf(
            "Pedal", "Presets", "Biblioteca", "Afinador", "Ajustes",
        ),
    )
    check(
        "barra desconectado",
        NavigationLogic.navItems(false) == listOf(
            "Conectar", "Afinador", "Ajustes",
        ),
    )

    // Saneamento de aba por estado.
    check(
        "presets desconectado vira pedal",
        NavigationLogic.sanitizeTab("Presets", false) == "Pedal",
    )
    check(
        "biblioteca desconectado vale",
        NavigationLogic.sanitizeTab("Biblioteca", false) == "Biblioteca",
    )
    check(
        "afinador desconectado vale",
        NavigationLogic.sanitizeTab("Afinador", false) == "Afinador",
    )
    check(
        "conectar é a tela pedal",
        NavigationLogic.sanitizeTab("Conectar", false) == "Pedal",
    )
    check(
        "desconhecida vira pedal",
        NavigationLogic.sanitizeTab("Nada", true) == "Pedal",
    )

    // Histórico: guarda uma vez, sem repetição seguida.
    check(
        "push guarda origem",
        NavigationLogic.push(listOf(), "Pedal", "Afinador", false) ==
            listOf("Pedal"),
    )
    check(
        "push mesma aba não guarda",
        NavigationLogic.push(listOf("Pedal"), "Afinador", "Afinador", false) ==
            listOf("Pedal"),
    )
    check(
        "push não repete última",
        NavigationLogic.push(
            listOf("Pedal", "Ajustes"), "Ajustes", "Afinador", false,
        ) == listOf("Pedal", "Ajustes"),
    )

    // Voltar comum, ida e volta entre afinador e ajustes.
    val ida = NavigationLogic.push(listOf(), "Pedal", "Afinador", false)
    val ida2 = NavigationLogic.push(ida, "Afinador", "Ajustes", false)
    val volta = NavigationLogic.back(ida2, "Ajustes", false)
    check("voltar para afinador", volta.first == "Afinador")
    val volta2 = NavigationLogic.back(volta.second, "Afinador", false)
    check("voltar para pedal", volta2.first == "Pedal")
    check(
        "voltar no pedal fecha",
        NavigationLogic.back(volta2.second, "Pedal", false).first == null,
    )

    // Histórico saneado: presets guardado conectado não é
    // destino depois que o pedal cai.
    val caiu = NavigationLogic.back(
        listOf("Ajustes", "Presets"), "Afinador", false,
    )
    check("voltar pula presets desconectado", caiu.first == "Ajustes")
    check("histórico restante limpo", caiu.second.isEmpty())

    // Repetição da aba atual e aba desconhecida são puladas.
    val repetido = NavigationLogic.back(
        listOf("Pedal", "Nada", "Afinador"), "Afinador", false,
    )
    check("voltar pula repetição e desconhecida", repetido.first == "Pedal")

    // Sem histórico fora do pedal, voltar cai no pedal. No
    // pedal, fim da pilha.
    check(
        "sem histórico volta ao pedal",
        NavigationLogic.back(listOf(), "Afinador", false).first == "Pedal",
    )
    check(
        "sem histórico no pedal fecha",
        NavigationLogic.back(listOf(), "Pedal", true).first == null,
    )

    // Biblioteca desconectada entra e volta sem beco.
    val bib = NavigationLogic.push(listOf(), "Pedal", "Biblioteca", false)
    check(
        "voltar da biblioteca desconectada",
        NavigationLogic.back(bib, "Biblioteca", false).first == "Pedal",
    )

    println("TunerNavigationTest passou")
}
