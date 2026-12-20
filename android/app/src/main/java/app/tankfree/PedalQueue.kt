package app.tankfree

/**
 * Fila única de operações com o pedal.
 *
 * Antes, uma operação nova com outra em andamento era recusada
 * na hora com "já há uma operação com o pedal em andamento", e
 * rotas sem guarda na tela, como LED, desfazer e ajuste ao vivo
 * repetido, batiam nessa recusa o tempo todo. Agora tudo entra
 * numa fila só, um comando por vez como no app original:
 *
 * - Pedido novo espera a vez, nunca é recusado por concorrência.
 * - Pedido pendente equivalente, mesma chave, é substituído pelo
 *   mais novo e todos os chamadores recebem o mesmo resultado,
 *   então toque repetido não duplica salvar, trocar ou ajustar.
 * - Falha, tempo limite ou erro inesperado de uma operação
 *   entrega o motivo ao chamador e a fila anda para a próxima.
 * - Queda de conexão cancela os pendentes com aviso honesto e
 *   interrompe a operação em andamento, que já não tem pedal.
 * - Callback que lança exceção não derruba o app: o erro vai
 *   para o diagnóstico pelo [onCallbackError] e a fila segue.
 *
 * Sem dependência de Android para dar para testar a concorrência
 * fora do aparelho. Quem entrega o resultado na tela principal é
 * o [deliver] de quem monta a fila.
 */
class PedalQueue(
    private val deliver: (() -> Unit) -> Unit,
    private val onCallbackError: (String, Throwable) -> Unit,
    private val onQueued: (String, Int) -> Unit = { _, _ -> },
) {
    private class Job<T>(
        val key: String?,
        var label: String,
        var work: () -> T,
        val callbacks: MutableList<(Result<T>) -> Unit>,
    )

    private val lock = Object()
    private val pending = ArrayDeque<Job<*>>()
    private var running: Job<*>? = null
    private var worker: Thread? = null

    /** Quantidade de pedidos esperando, sem contar o em andamento. */
    val pendingCount: Int
        get() = synchronized(lock) { pending.size }

    val isBusy: Boolean
        get() = synchronized(lock) { running != null || pending.isNotEmpty() }

    /**
     * Enfileira [work]. Com [key] igual a um pendente, o trabalho
     * pendente é substituído pelo novo e o callback entra na
     * lista de quem recebe o resultado, sem duplicar a operação.
     */
    fun <T> enqueue(
        key: String?,
        label: String,
        work: () -> T,
        coalesceCallbacks: Boolean = false,
        onDone: (Result<T>) -> Unit,
    ) {
        var queuedAt = -1
        synchronized(lock) {
            val existing = if (key != null) {
                pending.firstOrNull { it.key == key }
            } else {
                null
            }
            if (existing != null) {
                @Suppress("UNCHECKED_CAST")
                val job = existing as Job<T>
                job.label = label
                job.work = work
                if (coalesceCallbacks) {
                    // Ajuste ao vivo repetido: só o aviso mais
                    // novo interessa. Guardar todos fazia dezenas
                    // de avisos caírem na tela de uma vez quando
                    // o pedal demorava, até derrubar o app.
                    job.callbacks.clear()
                }
                job.callbacks.add(onDone)
                // Teto de segurança para qualquer chave: aviso
                // antigo demais sai, a operação continua uma só.
                while (job.callbacks.size > 8) job.callbacks.removeAt(0)
            } else {
                pending.addLast(Job(key, label, work, mutableListOf(onDone)))
                if (running != null || pending.size > 1) {
                    queuedAt = pending.size
                }
            }
            ensureWorkerLocked()
            lock.notifyAll()
        }
        if (queuedAt > 0) {
            try {
                onQueued(label, queuedAt)
            } catch (_: Throwable) {
                // Diagnóstico nunca pode derrubar quem pediu.
            }
        }
    }

    /**
     * Cancela os pendentes com [reason] e interrompe o trabalho
     * em andamento. Usado na queda e no desligamento manual: sem
     * pedal, pedido guardado não faz sentido e o chamador precisa
     * saber, em vez de ficar esperando para sempre.
     */
    fun cancelPending(reason: Throwable) {
        val cancelled: List<Job<*>>
        val toInterrupt: Thread?
        synchronized(lock) {
            cancelled = pending.toList()
            pending.clear()
            toInterrupt = if (running != null) worker else null
        }
        toInterrupt?.interrupt()
        for (job in cancelled) {
            complete(job, Result.failure(reason))
        }
    }

    private fun ensureWorkerLocked() {
        val current = worker
        if (current != null && current.isAlive) return
        worker = Thread({ loop() }, "tankfree-pedal-queue").apply {
            isDaemon = true
            start()
        }
    }

    private fun loop() {
        while (true) {
            val job: Job<*>
            synchronized(lock) {
                while (pending.isEmpty()) {
                    try {
                        lock.wait()
                    } catch (_: InterruptedException) {
                        // Interrupção mirava o trabalho anterior,
                        // já encerrado. A fila continua viva.
                    }
                }
                job = pending.removeFirst()
                running = job
            }
            try {
                runJob(job)
            } catch (e: Throwable) {
                // Nem erro ao entregar resultado mata a fila.
                try {
                    onCallbackError(job.label, e)
                } catch (_: Throwable) {
                }
            }
            synchronized(lock) {
                if (running === job) running = null
            }
            // Limpa interrupção herdada para a próxima operação
            // não nascer cancelada.
            Thread.interrupted()
        }
    }

    private fun <T> runJob(job: Job<T>) {
        val result = try {
            Result.success(job.work())
        } catch (e: Throwable) {
            // Tempo limite, recusa do pedal, erro do núcleo ou
            // interrupção por queda: o motivo vai ao chamador e
            // a fila anda. Nada aqui pode virar crash.
            Result.failure(e)
        }
        complete(job, result)
    }

    private fun <T> complete(job: Job<T>, result: Result<T>) {
        val callbacks = synchronized(lock) {
            val copy = job.callbacks.toList()
            job.callbacks.clear()
            copy
        }
        for (callback in callbacks) {
            try {
                deliver {
                    try {
                        callback(result)
                    } catch (e: Throwable) {
                        try {
                            onCallbackError(job.label, e)
                        } catch (_: Throwable) {
                        }
                    }
                }
            } catch (e: Throwable) {
                try {
                    onCallbackError(job.label, e)
                } catch (_: Throwable) {
                }
            }
        }
    }
}
