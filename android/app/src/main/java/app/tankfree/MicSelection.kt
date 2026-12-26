package app.tankfree

/**
 * Seleção do microfone do afinador, sem dependência de Android
 * para testar fora do aparelho.
 *
 * Regra dura: só o microfone interno do celular. Bluetooth,
 * headset, USB e qualquer outra entrada nunca são escolhidos,
 * nem como reserva. Sem microfone interno na lista, o resultado
 * é nenhum dispositivo e o afinador mostra erro sem capturar.
 */
object MicSelection {

    /** AudioDeviceInfo.TYPE_BUILTIN_MIC. */
    const val TYPE_BUILTIN_MIC = 15

    /**
     * Índice do microfone interno em [types], ou -1 quando ele
     * não está presente. A ordem da lista não importa e nenhum
     * outro tipo é aceito.
     */
    fun pick(types: IntArray): Int {
        for (i in types.indices) {
            if (types[i] == TYPE_BUILTIN_MIC) return i
        }
        return -1
    }
}
