package app.tankfree

/**
 * Invariantes do preset, sem Android para testar fora do
 * aparelho. A conta do botão giratório mora em KnobGesture.
 *
 * O preset na tela é sempre um registro de 21 bytes com valores
 * de 0 a 255, venha ele do pedal, da biblioteca, de arquivo ou
 * do estado guardado. Antes, um preset curto ou com valor fora
 * da faixa derrubava a tela ao desenhar os blocos, porque cada
 * bloco lia o seu byte direto do vetor. Normalizar na entrada
 * e a cada desenho fecha essa porta para os seis blocos.
 */
object PresetGuard {
    const val PRESET_LEN = 21

    fun normalize(bytes: IntArray?): IntArray =
        IntArray(PRESET_LEN) { i ->
            (bytes?.getOrNull(i) ?: 0).coerceIn(0, 255)
        }

    fun normalize(bytes: ByteArray?): IntArray =
        IntArray(PRESET_LEN) { i ->
            (bytes?.getOrNull(i)?.toInt()?.and(0xFF)) ?: 0
        }

    /** Zona de tipo de Mod, Delay e Reverb, sempre 0, 1 ou 2. */
    fun typedZone(raw: Int): Int = (raw.coerceIn(0, 127) / 44).coerceIn(0, 2)

    fun typedPosition(raw: Int): Int = raw.coerceIn(0, 127) % 44
}
