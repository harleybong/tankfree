package app.tankfree

/**
 * Teste fora do aparelho da seleção do microfone do afinador.
 *
 * Tipos do AudioDeviceInfo: 15 interno, 7 Bluetooth SCO,
 * 26 BLE, 11 USB, 3 fone com fio, 4 headset com fio.
 * Só o interno pode ser escolhido, em qualquer posição.
 * Sem interno, nenhum dispositivo, nunca reserva.
 */
fun main() {
    fun check(name: String, types: IntArray, expected: Int) {
        val got = MicSelection.pick(types)
        check(got == expected) {
            "$name: esperado $expected, veio $got"
        }
        println("ok $name")
    }

    check("só interno", intArrayOf(15), 0)
    check("interno depois de Bluetooth", intArrayOf(7, 26, 15), 2)
    check("interno antes de USB", intArrayOf(15, 11), 0)
    check("só Bluetooth SCO", intArrayOf(7), -1)
    check("só BLE", intArrayOf(26), -1)
    check("só USB", intArrayOf(11), -1)
    check("só headset", intArrayOf(3, 4), -1)
    check("Bluetooth USB e headset", intArrayOf(7, 26, 11, 4), -1)
    check("lista vazia", intArrayOf(), -1)
    println("MicSelectionTest passou")
}
