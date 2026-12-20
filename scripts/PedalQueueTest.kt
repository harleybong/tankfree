package app.tankfree

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

fun check(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("ok: $msg")
}

fun main() {
    val errors = mutableListOf<String>()
    val queue = PedalQueue(
        deliver = { it() },
        onCallbackError = { label, e -> synchronized(errors) { errors += "$label:${e.message}" } },
    )

    // 1. Concorrência: 50 pedidos de threads diferentes, um por vez.
    val running = AtomicInteger(0)
    val maxRunning = AtomicInteger(0)
    val done1 = CountDownLatch(50)
    val order = mutableListOf<Int>()
    val threads = (0 until 50).map { i ->
        Thread {
            queue.enqueue(null, "op$i", work = {
                val now = running.incrementAndGet()
                maxRunning.updateAndGet { maxOf(it, now) }
                Thread.sleep(2)
                synchronized(order) { order += i }
                running.decrementAndGet()
                i
            }) { r ->
                check(r.isSuccess, "op$i sucesso")
                done1.countDown()
            }
        }
    }
    threads.forEach { it.start() }
    check(done1.await(10, TimeUnit.SECONDS), "50 pedidos concorrentes fecharam")
    check(maxRunning.get() == 1, "nunca dois ao mesmo tempo, max=${maxRunning.get()}")

    // 2. Equivalente pendente substituído, chamadores todos avisados.
    val gate = CountDownLatch(1)
    val executed = mutableListOf<String>()
    val done2 = CountDownLatch(4)
    queue.enqueue(null, "trava", work = { gate.await(5, TimeUnit.SECONDS); "trava" }) { done2.countDown() }
    Thread.sleep(50)
    queue.enqueue("live", "ajuste", work = { synchronized(executed) { executed += "velho" }; "velho" }) { r ->
        check(r.getOrNull() == "novo", "chamador antigo recebe resultado novo")
        done2.countDown()
    }
    queue.enqueue("live", "ajuste", work = { synchronized(executed) { executed += "novo" }; "novo" }) { r ->
        check(r.getOrNull() == "novo", "chamador novo recebe resultado novo")
        done2.countDown()
    }
    queue.enqueue("salvar-3", "salvar", work = { synchronized(executed) { executed += "salvar" }; "salvar" }) { done2.countDown() }
    gate.countDown()
    check(done2.await(10, TimeUnit.SECONDS), "substituição fechou")
    check(executed == listOf("novo", "salvar"), "só o equivalente novo executou: $executed")

    // 3. Falha e erro inesperado não travam a fila.
    val done3 = CountDownLatch(3)
    queue.enqueue(null, "falha", work = { throw IllegalStateException("tempo limite") }) { r ->
        check(r.exceptionOrNull()?.message == "tempo limite", "motivo da falha entregue")
        done3.countDown()
    }
    queue.enqueue(null, "erro", work = { throw OutOfMemoryError("simulado") }) { r ->
        check(r.isFailure, "erro inesperado vira falha, sem crash")
        done3.countDown()
    }
    queue.enqueue(null, "depois", work = { 42 }) { r ->
        check(r.getOrNull() == 42, "fila anda depois de falha")
        done3.countDown()
    }
    check(done3.await(10, TimeUnit.SECONDS), "falhas fecharam")

    // 4. Callback que lança não derruba nem trava.
    val done4 = CountDownLatch(1)
    queue.enqueue(null, "callback", work = { 1 }) { throw RuntimeException("tela morta") }
    queue.enqueue(null, "depois-callback", work = { 2 }) { done4.countDown() }
    check(done4.await(10, TimeUnit.SECONDS), "fila anda depois de callback que lança")
    Thread.sleep(50)
    check(synchronized(errors) { errors.any { it.contains("tela morta") } }, "erro de callback registrado: $errors")

    // 5. Cancelamento: pendentes avisados, em andamento interrompido.
    val started = CountDownLatch(1)
    val done5 = CountDownLatch(3)
    queue.enqueue(null, "longa", work = {
        started.countDown()
        Thread.sleep(30_000)
        "nunca"
    }) { r ->
        check(r.isFailure, "operação em andamento interrompida na queda")
        done5.countDown()
    }
    check(started.await(5, TimeUnit.SECONDS), "operação longa começou")
    queue.enqueue(null, "pendente1", work = { "p1" }) { r ->
        check(r.exceptionOrNull()?.message == "caiu", "pendente 1 cancelado com motivo")
        done5.countDown()
    }
    queue.enqueue("live", "pendente2", work = { "p2" }) { r ->
        check(r.exceptionOrNull()?.message == "caiu", "pendente 2 cancelado com motivo")
        done5.countDown()
    }
    queue.cancelPending(IllegalStateException("caiu"))
    check(done5.await(10, TimeUnit.SECONDS), "cancelamento fechou todos")

    // 6. Fila reutilizável depois do cancelamento, reconexão.
    val done6 = CountDownLatch(1)
    queue.enqueue(null, "reconectou", work = { "ok" }) { r ->
        check(r.getOrNull() == "ok", "fila funciona depois de cancelar")
        done6.countDown()
    }
    check(done6.await(10, TimeUnit.SECONDS), "reuso fechou")
    println("TODOS OS TESTES DA FILA PASSARAM")
}
