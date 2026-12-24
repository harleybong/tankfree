package app.tankfree

import kotlin.math.abs
import kotlin.math.floor

/**
 * Gesto da rodinha, sem Android para testar fora do aparelho.
 *
 * A conta antiga dividia o arrasto total por 2dp por unidade
 * para todo bloco. No amp, com só 9 posições, uma tremida de
 * poucos dp já saltava de modelo, e entrar no ajuste fino
 * recalculava do início com outro passo, fazendo o valor pular
 * de volta. Precisão de verdade pede outra conta:
 *
 * - incremental, a partir de uma âncora que anda junto com o
 *   valor, então trocar de passo no meio nunca salta;
 * - passo grande nos seletores discretos, amp e cab, um passo
 *   por movimento controlado, com zona morta inicial;
 * - histerese na inversão: depois de subir um passo, descer
 *   exige o passo inteiro mais a histerese, tremida na borda
 *   não fica alternando entre dois valores;
 * - ajuste fino afastando o dedo para o lado só muda o tamanho
 *   do passo dali em diante, sem recalcular o que já andou;
 * - contínuos de 0 a 127 com passo curto e suave, sem pulo.
 */
class KnobGesture(
    startValue: Int,
    private val max: Int,
    private val stepPx: Float,
    private val fineStepPx: Float,
    private val fineDistancePx: Float,
    private val hysteresisPx: Float,
    startX: Float,
    startY: Float,
) {
    var value: Int = startValue.coerceIn(0, max.coerceAtLeast(0))
        private set

    /** Passos dados no último movimento, para o detente. */
    var lastSteps: Int = 0
        private set

    private val limit = max.coerceAtLeast(0)
    private val originX = if (startX.isFinite()) startX else 0f
    private var anchorY = if (startY.isFinite()) startY else 0f
    private var lastDirection = 0

    fun onMove(x: Float, y: Float): Int {
        lastSteps = 0
        if (!x.isFinite() || !y.isFinite()) return value
        val fine = abs(x - originX) > fineDistancePx.coerceAtLeast(1f)
        val step = (if (fine) fineStepPx else stepPx)
            .takeIf { it.isFinite() && it > 0f } ?: return value
        val hysteresis = hysteresisPx
            .takeIf { it.isFinite() && it > 0f } ?: 0f
        // Para cima sobe, para baixo desce, medido da âncora do
        // valor atual, nunca do início do arrasto.
        val travel = anchorY - y
        if (travel > 0f) {
            val threshold = step +
                if (lastDirection < 0) hysteresis else 0f
            if (travel >= threshold) {
                val steps = 1 + floor((travel - threshold) / step).toInt()
                val applied = steps.coerceAtMost(limit - value)
                if (applied > 0) {
                    value += applied
                    lastSteps = applied
                    lastDirection = 1
                }
                // A âncora anda o que foi consumido. No teto,
                // ela cola no dedo: empurrar contra o limite
                // não acumula folga para descer depois.
                if (applied < steps) {
                    anchorY = y
                } else {
                    anchorY -= threshold + (steps - 1) * step
                }
            }
        } else if (travel < 0f) {
            val threshold = step +
                if (lastDirection > 0) hysteresis else 0f
            if (-travel >= threshold) {
                val steps = 1 + floor((-travel - threshold) / step).toInt()
                val applied = steps.coerceAtMost(value)
                if (applied > 0) {
                    value -= applied
                    lastSteps = -applied
                    lastDirection = -1
                }
                if (applied < steps) {
                    anchorY = y
                } else {
                    anchorY += threshold + (steps - 1) * step
                }
            }
        }
        return value
    }

    companion object {
        /** Um passo discreto dos botões menos e mais. */
        fun stepped(value: Int, delta: Int, max: Int): Int =
            (value + delta).coerceIn(0, max.coerceAtLeast(0))
    }
}

/**
 * Toque duplo sem Android, para testar fora do aparelho. Toque
 * simples continua sendo foco ou nada, o segundo toque rápido
 * no mesmo bloco é que liga e desliga. Arrastar não conta,
 * quem chama só registra toque sem movimento.
 */
class DoubleTapTracker(private val windowMs: Long = 350L) {
    private var lastKey: Int? = null
    private var lastAtMs: Long = Long.MIN_VALUE / 2

    /** Verdadeiro quando este toque fecha um toque duplo. */
    fun tap(key: Int, nowMs: Long): Boolean {
        val double = lastKey == key &&
            nowMs - lastAtMs in 0..windowMs
        if (double) {
            lastKey = null
            lastAtMs = Long.MIN_VALUE / 2
        } else {
            lastKey = key
            lastAtMs = nowMs
        }
        return double
    }

    fun reset() {
        lastKey = null
        lastAtMs = Long.MIN_VALUE / 2
    }
}
