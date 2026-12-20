package app.tankfree

import kotlin.math.abs
import kotlin.math.round

/**
 * Invariantes do preset e da conta do botão giratório, sem
 * Android para testar fora do aparelho.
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

    /**
     * Conta do arrasto do botão giratório. Coordenada inválida,
     * passo inválido ou valor inicial fora da faixa viram ajuste
     * zero ou valor limitado, nunca exceção nem salto absurdo.
     */
    fun knobNext(
        startValue: Int,
        startX: Float,
        startY: Float,
        x: Float,
        y: Float,
        fineDistancePx: Float,
        normalStepPx: Float,
        fineStepPx: Float,
        max: Int,
    ): Int {
        val limit = max.coerceAtLeast(0)
        val start = startValue.coerceIn(0, limit)
        if (!startX.isFinite() || !startY.isFinite() ||
            !x.isFinite() || !y.isFinite()
        ) {
            return start
        }
        val fine = abs(x - startX) > fineDistancePx.coerceAtLeast(1f)
        val step = (if (fine) fineStepPx else normalStepPx)
            .takeIf { it.isFinite() && it > 0f } ?: return start
        val delta = round((startY - y) / step).toInt()
        return (start.toLong() + delta.toLong())
            .coerceIn(0L, limit.toLong()).toInt()
    }
}
