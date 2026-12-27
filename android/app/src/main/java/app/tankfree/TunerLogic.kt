package app.tankfree

/**
 * Afinações e regras puras do afinador, sem dependência de
 * Android para testar fora do aparelho.
 *
 * A ordem é a da prévia aprovada do afinador em aba própria,
 * com violão padrão e guitarra padrão juntos num Padrão só,
 * porque as cordas eram as mesmas: cromático primeiro, depois
 * Padrão, meio tom abaixo, um tom abaixo, Drop D, DADGAD e
 * Open G. As cordas vão da grave para a aguda, em
 * notas MIDI e com o nome escrito do jeito da afinação, bemol
 * na afinação meio tom abaixo. Os mesmos valores vivem no
 * núcleo Rust, que faz a detecção; aqui eles servem para a
 * tela mostrar as cordas antes de qualquer som.
 */
object TunerLogic {

    data class Tuning(
        val id: String,
        val namePt: String,
        val stringsMidi: List<Int>,
        val stringsLabel: List<String>,
    )

    const val CHROMATIC_ID = "cromatico"
    const val DEFAULT_ID = "padrao"
    const val A4_DEFAULT = 440
    const val A4_MIN = 400
    const val A4_MAX = 480

    private val standardMidi = listOf(40, 45, 50, 55, 59, 64)
    private val standardLabel = listOf("E2", "A2", "D3", "G3", "B3", "E4")

    val tunings: List<Tuning> = listOf(
        Tuning(CHROMATIC_ID, "Cromático", standardMidi, standardLabel),
        Tuning(DEFAULT_ID, "Padrão", standardMidi, standardLabel),
        Tuning(
            "meio-tom-abaixo", "Meio tom abaixo",
            listOf(39, 44, 49, 54, 58, 63),
            listOf("E♭2", "A♭2", "D♭3", "G♭3", "B♭3", "E♭4"),
        ),
        Tuning(
            "um-tom-abaixo", "Um tom abaixo",
            listOf(38, 43, 48, 53, 57, 62),
            listOf("D2", "G2", "C3", "F3", "A3", "D4"),
        ),
        Tuning(
            "drop-d", "Drop D",
            listOf(38, 45, 50, 55, 59, 64),
            listOf("D2", "A2", "D3", "G3", "B3", "E4"),
        ),
        Tuning(
            "dadgad", "DADGAD",
            listOf(38, 45, 50, 55, 57, 62),
            listOf("D2", "A2", "D3", "G3", "A3", "D4"),
        ),
        Tuning(
            "open-g", "Open G",
            listOf(38, 43, 50, 55, 59, 62),
            listOf("D2", "G2", "D3", "G3", "B3", "D4"),
        ),
    )

    /**
     * Afinação pelo identificador guardado, com padrão seguro.
     * Seleção antiga de violão padrão ou guitarra padrão migra
     * para o Padrão único, que tem as mesmas cordas.
     */
    fun tuning(id: String?): Tuning = when (id) {
        "violao-padrao", "guitarra-padrao" ->
            tunings.first { it.id == DEFAULT_ID }
        else -> tunings.firstOrNull { it.id == id }
            ?: tunings.first { it.id == DEFAULT_ID }
    }

    /** Identificador guardado saneado e migrado. */
    fun sanitizeId(id: String?): String = tuning(id).id

    /**
     * A4 guardado saneado: dentro de 400 a 480 Hz vale o valor,
     * fora disso volta para 440, igual ao núcleo Rust.
     */
    fun sanitizeA4(value: Int): Int =
        if (value in A4_MIN..A4_MAX) value else A4_DEFAULT

    /** Passo do A4 na tela, preso na faixa de 400 a 480 Hz. */
    fun stepA4(value: Int, delta: Int): Int =
        (sanitizeA4(value) + delta).coerceIn(A4_MIN, A4_MAX)

    /**
     * Toque numa corda fixa o alvo, toque na mesma corda volta
     * para a detecção automática. Corda fora de 0 a 5 não fixa
     * nada.
     */
    fun toggleString(current: Int, tapped: Int): Int = when {
        tapped !in 0..5 -> -1
        current == tapped -> -1
        else -> tapped
    }

    /** Corda fixa saneada: só 0 a 5, o resto é automático. */
    fun sanitizeString(value: Int): Int =
        if (value in 0..5) value else -1

    /**
     * Modo enviado ao núcleo Rust. No cromático sem corda fixa
     * a nota é a mais próxima, sem alvo. Com corda fixa, o alvo
     * é a corda padrão tocada, então o pedido vai como Padrão
     * com a corda escolhida e o desvio sai contra ela.
     */
    fun coreMode(id: String, selectedString: Int): String =
        if (id == CHROMATIC_ID && sanitizeString(selectedString) >= 0) {
            DEFAULT_ID
        } else {
            sanitizeId(id)
        }
}
