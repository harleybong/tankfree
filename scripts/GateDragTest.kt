package app.tankfree

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

fun gateCheck(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("ok: $msg")
}

fun main() {
    // Preset curto, longo, negativo e acima de 255 nunca quebra
    // o desenho dos seis blocos: sempre 21 bytes de 0 a 255.
    gateCheck(PresetGuard.normalize(intArrayOf(1, 2)).size == 21, "preset curto vira 21")
    gateCheck(
        PresetGuard.normalize(IntArray(40) { 999 }).all { it == 255 },
        "preset longo e alto limitado",
    )
    gateCheck(
        PresetGuard.normalize(intArrayOf(-5, 300)).let {
            it[0] == 0 && it[1] == 255
        },
        "negativo e alto limitados",
    )
    gateCheck(
        PresetGuard.normalize(byteArrayOf(-1, 0, 127))[0] == 255,
        "byte cru vira sem sinal",
    )
    gateCheck(PresetGuard.typedZone(-10) == 0, "zona negativa segura")
    gateCheck(PresetGuard.typedZone(999) == 2, "zona alta segura")

    // Arrasto rápido do Gate com a conta incremental nova:
    // mil eventos, sobe, desce, ajuste fino, coordenada
    // inválida e limites 0 e 127. Detalhe em KnobGestureTest.
    val gateGesture = KnobGesture(15, 127, 2.5f, 9f, 64f, 1f, 100f, 500f)
    repeat(1000) { i ->
        val y = 500f - (i % 200)
        val value = gateGesture.onMove(100f, y)
        gateCheck(value in 0..127, "arrasto dentro da faixa")
    }
    gateCheck(
        KnobGesture(0, 127, 2.5f, 9f, 64f, 1f, 0f, 500f)
            .onMove(0f, -5000f) == 127,
        "Gate para no teto 127",
    )
    gateCheck(
        KnobGesture(127, 127, 2.5f, 9f, 64f, 1f, 0f, 0f)
            .onMove(0f, 5000f) == 0,
        "Gate para no piso 0",
    )
    gateCheck(
        KnobGesture(15, 127, 2.5f, 9f, 64f, 1f, 0f, 500f)
            .onMove(Float.NaN, 0f) == 15,
        "coordenada inválida não muda nem quebra",
    )

    // Soltar repetido com o pedal ocupado: um ajuste pendente
    // só, um aviso só, sem tempestade de callbacks na tela.
    val errors = mutableListOf<String>()
    val queue = PedalQueue(
        deliver = { it() },
        onCallbackError = { label, e ->
            synchronized(errors) { errors += "$label:${e.message}" }
        },
    )
    val gate = CountDownLatch(1)
    val executed = AtomicInteger(0)
    val notices = AtomicInteger(0)
    val done = CountDownLatch(1)
    queue.enqueue(null, "leitura", work = {
        gate.await(5, TimeUnit.SECONDS)
        "leitura"
    }) { }
    Thread.sleep(50)
    repeat(200) { i ->
        queue.enqueue(
            "live-botoes", "ajuste ao vivo",
            work = {
                executed.incrementAndGet()
                throw IllegalStateException("pedal sem responder $i")
            },
            coalesceCallbacks = true,
        ) {
            notices.incrementAndGet()
            done.countDown()
        }
    }
    gate.countDown()
    gateCheck(done.await(10, TimeUnit.SECONDS), "ajuste repetido fechou")
    Thread.sleep(100)
    gateCheck(executed.get() == 1, "só um ajuste pendente executou")
    gateCheck(notices.get() == 1, "só um aviso chegou na tela")
    println("TODOS OS TESTES DO GATE PASSARAM")
}
