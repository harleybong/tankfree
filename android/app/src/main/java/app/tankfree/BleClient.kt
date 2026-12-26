package app.tankfree

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Bluetooth do Tank-G v2: leitura e escrita provadas nas fontes.
 *
 * O canal do fabricante é o serviço ae40, com escrita na
 * característica ae41 e notificações na ae42. Todos os quadros
 * são montados pelo núcleo Rust, que só aceita a lista fechada de
 * leitura e de escrita: bloco de botões, chaves e LED do preset
 * atual, um preset guardado por vez, commit e seleção. Apagar,
 * firmware e restauração de fábrica não existem aqui.
 *
 * Gravar segue a sequência do app original documentada na fonte
 * aberta: gravar o slot, ler de volta e comparar byte a byte,
 * esperar 300 ms, commit, esperar 100 ms, selecionar o preset e
 * conferir o preset atual. Toda escrita espera o ACK exato do
 * pedal. Quem chama guarda backup dos 36 antes da primeira
 * escrita. Fontes e evidências em PROTOCOLO.md.
 */
class BleClient(
    private val ctx: Context,
    private val onLog: (String) -> Unit,
    private val onState: (String) -> Unit,
    private val onReady: (String, String) -> Unit = { _, _ -> },
    private val onDisconnected: () -> Unit = {},
) {
    companion object {
        val SERVICE: UUID = UUID.fromString("0000ae40-0000-1000-8000-00805f9b34fb")
        val WRITE_CHAR: UUID = UUID.fromString("0000ae41-0000-1000-8000-00805f9b34fb")
        val NOTIFY_CHAR: UUID = UUID.fromString("0000ae42-0000-1000-8000-00805f9b34fb")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val SCAN_MS = 12_000L
        private const val REPLY_TIMEOUT_S = 8L
        private const val PIECE_TIMEOUT_S = 3L
        private const val IMAGE_TIMEOUT_S = 4L
        private const val WRITE_TIMEOUT_S = 4L
        // Ritmo entre pedidos já respondidos. A fila continua um
        // por vez, como no original: só sai o próximo depois da
        // resposta do anterior. 5 ms é só respiro, não espera de
        // protocolo, e a segunda tentativa continua existindo.
        private const val PACE_MS = 5L
    }

    /** Resultado de gravar ou restaurar, já conferido no pedal. */
    data class WriteResult(
        val global: ByteArray,
        val currentPreset: ByteArray,
        /** Os 36 relidos depois, só na restauração completa. */
        val storedPresets: List<ByteArray>? = null,
    )

    data class CurrentResult(
        val identity: String,
        val global: ByteArray,
        val currentPreset: ByteArray,
        /** Byte de estado, o loopback, nulo se não respondeu. */
        val loopback: Boolean? = null,
    )

    data class ReadResult(
        val identity: String,
        val global: ByteArray,
        val currentPreset: ByteArray,
        /** Imagem remontada dos pedaços, só com os 36 lidos. */
        val bankHex: String?,
        /** Presets guardados lidos, na ordem, nulo onde falhou. */
        val storedPresets: List<ByteArray?>,
        /** Aviso honesto quando a leitura fechou parcial. */
        val warning: String?,
        val loopback: Boolean? = null,
        /** Tempo da leitura completa, para o diagnóstico. */
        val elapsedMs: Long = 0L,
    ) {
        val storedRead: Int get() = storedPresets.count { it != null }
    }

    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var scanning = false
    private var found: BluetoothDevice? = null
    private var activeScanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var activeScanCallback: ScanCallback? = null
    private val pendingOutcomes = mutableListOf<(Boolean) -> Unit>()
    private var connecting = false
    private var pendingDisplayName: String? = null
    private var connectDeadline: Runnable? = null

    @Volatile
    var connectedName: String? = null
        private set

    @Volatile
    var connectedAddress: String? = null
        private set

    @Volatile
    var ready: Boolean = false
        private set

    @Volatile
    private var manualDisconnect = false

    /**
     * Fila única do pedal: leitura, edição ao vivo, salvar,
     * trocar, bypass, loopback, restaurar e reler esperam a vez
     * aqui, um comando por vez. Pedido equivalente pendente é
     * substituído pelo mais novo. Nenhuma rota recusa por
     * concorrência nem lança exceção para quem chamou.
     */
    private val queue = PedalQueue(
        deliver = { block -> main.post(block) },
        onCallbackError = { label, e ->
            Log.e("Tonka", "callback de $label falhou", e)
            log("Erro ao mostrar o resultado de $label: ${e.message}")
        },
        onQueued = { label, pos ->
            log("Pedido de $label entrou na fila do pedal, posição $pos.")
        },
    )

    private val rxBuffer = mutableListOf<Byte>()
    @Volatile
    private var rxNotifications = 0
    @Volatile
    private var rxBytes = 0
    @Volatile
    private var pendingReply: ByteArray? = null
    @Volatile
    private var pendingLatch: CountDownLatch? = null

    @Volatile
    private var mtu = 23

    /** Entrega na tela principal sem deixar callback virar crash. */
    private fun safeMain(label: String, block: () -> Unit) {
        main.post {
            try {
                block()
            } catch (e: Throwable) {
                Log.e("Tonka", "callback de $label falhou", e)
                try {
                    onLog("Erro ao mostrar $label: ${e.message}")
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun log(msg: String) = safeMain("diagnóstico") { onLog(msg) }
    private fun state(msg: String) = safeMain("estado") { onState(msg) }

    private fun <T> enqueue(
        key: String?,
        label: String,
        work: () -> T,
        coalesceCallbacks: Boolean = false,
        onDone: (Result<T>) -> Unit,
    ) = queue.enqueue(key, label, work, coalesceCallbacks, onDone)

    /**
     * Prioridade alta só durante leitura e gravação, como na
     * sequência do original ao conectar. Terminou, volta para
     * equilibrada e poupa bateria dos dois lados.
     */
    @SuppressLint("MissingPermission")
    private fun setPriority(high: Boolean) {
        try {
            gatt?.requestConnectionPriority(
                if (high) {
                    BluetoothGatt.CONNECTION_PRIORITY_HIGH
                } else {
                    BluetoothGatt.CONNECTION_PRIORITY_BALANCED
                },
            )
        } catch (_: Exception) {
        }
    }

    private fun finishOutcome(success: Boolean) {
        val outcomes = synchronized(pendingOutcomes) {
            val copy = pendingOutcomes.toList()
            pendingOutcomes.clear()
            copy
        }
        for (outcome in outcomes) {
            safeMain("conexão") { outcome(success) }
        }
    }

    private fun addOutcome(onOutcome: ((Boolean) -> Unit)?) {
        if (onOutcome != null) {
            synchronized(pendingOutcomes) { pendingOutcomes.add(onOutcome) }
        }
    }

    /**
     * Procura e conecta. Com endereço, procura só o último pedal
     * conhecido, por tempo limitado, para a reconexão automática
     * não virar varredura infinita gastando bateria.
     */
    @SuppressLint("MissingPermission")
    fun scanAndConnect(
        targetAddress: String? = null,
        targetName: String? = null,
        timeoutMs: Long = SCAN_MS,
        onOutcome: ((Boolean) -> Unit)? = null,
    ) {
        if (ready) {
            if (onOutcome != null) safeMain("conexão") { onOutcome(true) }
            return
        }
        if (scanning || connecting) {
            // Reconexão automática e toque manual ao mesmo tempo
            // dividem a mesma tentativa: ninguém perde o aviso
            // de fim nem reinicia a busca por cima.
            addOutcome(onOutcome)
            log("Já há uma procura ou conexão com o pedal em andamento, aguardando ela.")
            return
        }
        val manager = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            state("Bluetooth desligado")
            log("Bluetooth desligado ou indisponível. Ligue o Bluetooth e tente de novo.")
            if (onOutcome != null) safeMain("conexão") { onOutcome(false) }
            return
        }
        if (targetAddress != null &&
            !BluetoothAdapter.checkBluetoothAddress(targetAddress)
        ) {
            state("Último pedal inválido")
            log("O endereço guardado do último pedal não é válido. Procure o pedal de novo.")
            if (onOutcome != null) safeMain("conexão") { onOutcome(false) }
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            state("Bluetooth indisponível")
            log("Este aparelho não expôs o scanner Bluetooth LE.")
            if (onOutcome != null) safeMain("conexão") { onOutcome(false) }
            return
        }
        activeScanner?.let { old ->
            activeScanCallback?.let { stopScan(old, it) }
        }
        addOutcome(onOutcome)
        pendingDisplayName = targetName
        manualDisconnect = false
        found = null
        scanning = true
        activeScanner = scanner
        if (targetAddress != null) {
            state("Reconectando no ${targetName ?: "Tank-G v2"}")
            log(
                "Procurando o último pedal, ${targetName ?: "Tank-G v2"}, " +
                    "por até ${timeoutMs / 1000} segundos.",
            )
        } else {
            state("Procurando o pedal")
            log("Procurando Tank-G v2 por Bluetooth. Feche o app oficial antes, o pedal aceita uma conexão por vez.")
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
              try {
                val name = result.device.name ?: result.scanRecord?.deviceName ?: ""
                val services = result.scanRecord?.serviceUuids?.map { it.uuid } ?: emptyList()
                val looksLikePedal = if (targetAddress != null) {
                    result.device.address.equals(targetAddress, ignoreCase = true)
                } else {
                    name.contains("TANK-G", ignoreCase = true) ||
                        name.contains("Gv2", ignoreCase = true) ||
                        services.contains(SERVICE)
                }
                if (looksLikePedal && found == null) {
                    found = result.device
                    log(
                        "Aparelho encontrado: " +
                            "${name.ifBlank { targetName ?: "sem nome" }} " +
                            "(sinal ${result.rssi} dBm). Conectando.",
                    )
                    stopScan(scanner, this)
                    connect(result.device)
                }
              } catch (e: Throwable) {
                Log.e("Tonka", "resultado de busca falhou", e)
                log("Erro ao tratar aparelho encontrado: ${e.message}")
              }
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                connecting = false
                state("Busca falhou")
                log("A busca Bluetooth falhou com código $errorCode.")
                finishOutcome(false)
            }
        }
        activeScanCallback = callback
        try {
            if (targetAddress != null) {
                val filter = ScanFilter.Builder()
                    .setDeviceAddress(targetAddress)
                    .build()
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
                scanner.startScan(listOf(filter), settings, callback)
            } else {
                scanner.startScan(callback)
            }
        } catch (e: Throwable) {
            scanning = false
            connecting = false
            state("Sem permissão")
            log("Busca Bluetooth não começou: ${e.message}")
            finishOutcome(false)
            return
        }
        main.postDelayed({
            if (scanning && found == null && activeScanCallback === callback) {
                stopScan(scanner, callback)
                if (targetAddress != null) {
                    state("Último pedal não encontrado")
                    log(
                        "O último pedal não apareceu em " +
                            "${timeoutMs / 1000} segundos. Confira se ele " +
                            "está ligado e se o app oficial está fechado. " +
                            "A procura parou para não gastar bateria.",
                    )
                } else {
                    state("Pedal não encontrado")
                    log("Nenhum Tank-G apareceu em ${timeoutMs / 1000} segundos. Confira se o pedal está ligado e se o app oficial está fechado.")
                }
                finishOutcome(false)
            }
        }, timeoutMs)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan(
        scanner: android.bluetooth.le.BluetoothLeScanner,
        callback: ScanCallback,
    ) {
        if (!scanning) return
        scanning = false
        if (activeScanCallback == callback) {
            activeScanCallback = null
            activeScanner = null
        }
        try {
            scanner.stopScan(callback)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun connect(device: BluetoothDevice) {
        state(
            if (pendingDisplayName != null) {
                "Reconectando no $pendingDisplayName"
            } else {
                "Conectando"
            },
        )
        manualDisconnect = false
        ready = false
        connecting = true
        connectedAddress = device.address
        connectDeadline?.let { main.removeCallbacks(it) }
        try {
            gatt?.close()
        } catch (_: Throwable) {
        }
        gatt = try {
            device.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Throwable) {
            connecting = false
            log("Não consegui abrir a conexão com o pedal: ${e.message}")
            state("Falha na conexão")
            finishOutcome(false)
            return
        }
        val deadline = Runnable {
            if (!ready) {
                manualDisconnect = true
                connecting = false
                state("Tempo esgotado na conexão")
                log("O pedal apareceu, mas a conexão não fechou em 15 segundos. A tentativa parou.")
                try {
                    gatt?.disconnect()
                    gatt?.close()
                } catch (_: Exception) {
                }
                gatt = null
                writeChar = null
                connectedName = null
                connectedAddress = null
                finishOutcome(false)
            }
        }
        connectDeadline = deadline
        main.postDelayed(deadline, 15_000)
    }

    fun disconnect() {
        manualDisconnect = true
        connecting = false
        queue.cancelPending(
            IllegalStateException(
                "conexão com o pedal encerrada, pedido cancelado",
            ),
        )
        pendingLatch?.countDown()
        activeScanner?.let { scanner ->
            activeScanCallback?.let { stopScan(scanner, it) }
        }
        connectDeadline?.let { main.removeCallbacks(it) }
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
        writeChar = null
        connectedName = null
        connectedAddress = null
        ready = false
        finishOutcome(false)
        state("Desconectado")
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
          try {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedName = g.device.name ?: pendingDisplayName ?: "Tank-G v2"
                connectedAddress = g.device.address
                log("Conectado. Pedindo MTU maior, prioridade alta e listando serviços.")
                state("Conectado, listando serviços")
                // Mesma sequência do app oficial documentada na
                // fonte aberta: MTU 517 e prioridade alta, para as
                // notificações da resposta grande não se perderem.
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                g.requestMtu(517)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wasReady = ready
                val manual = manualDisconnect
                ready = false
                connecting = false
                connectedName = null
                connectedAddress = null
                writeChar = null
                connectDeadline?.let { main.removeCallbacks(it) }
                state("Desconectado")
                log("Conexão Bluetooth encerrada (status $status).")
                pendingLatch?.countDown()
                queue.cancelPending(
                    IllegalStateException(
                        "conexão com o pedal caiu, pedido cancelado",
                    ),
                )
                if (!manual && wasReady) {
                    safeMain("queda de conexão") { onDisconnected() }
                } else if (!manual) {
                    finishOutcome(false)
                }
            }
          } catch (e: Throwable) {
            Log.e("Tonka", "mudança de conexão falhou", e)
            log("Erro ao tratar mudança de conexão: ${e.message}")
          }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            try {
                this@BleClient.mtu = mtu
                log("MTU negociado: $mtu.")
                g.discoverServices()
            } catch (e: Throwable) {
                Log.e("Tonka", "MTU falhou", e)
                log("Erro ao listar serviços do pedal: ${e.message}")
                connecting = false
                finishOutcome(false)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
          try {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("Falha ao listar serviços, status $status.")
                state("Falha na descoberta")
                connecting = false
                finishOutcome(false)
                return
            }
            for (service in g.services) {
                val chars = service.characteristics.joinToString(", ") {
                    "${it.uuid.toString().substring(4, 8)}(${props(it.properties)})"
                }
                log("Serviço ${service.uuid}: $chars")
            }
            val service = g.getService(SERVICE)
            val notify = service?.getCharacteristic(NOTIFY_CHAR)
            writeChar = service?.getCharacteristic(WRITE_CHAR)
            if (service == null || notify == null || writeChar == null) {
                log("O serviço ae40 com ae41 e ae42 não apareceu. Leitura não tentada.")
                state("Canal do pedal não encontrado")
                connecting = false
                finishOutcome(false)
                return
            }
            g.setCharacteristicNotification(notify, true)
            val cccd = notify.getDescriptor(CCCD)
            if (cccd != null) {
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(
                        cccd,
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(cccd)
                }
            }
            // Espera curta depois de ligar as notificações,
            // como na sequência documentada da fonte aberta.
            main.postDelayed({
              try {
                if (gatt == g && connectedName != null) {
                    ready = true
                    connectDeadline?.let { main.removeCallbacks(it) }
                    state("Pedal conectado")
                    log("Canal do pedal pronto.")
                    val name = connectedName ?: "Tank-G v2"
                    val address = connectedAddress ?: g.device.address
                    connecting = false
                    finishOutcome(true)
                    safeMain("pedal pronto") { onReady(name, address) }
                }
              } catch (e: Throwable) {
                Log.e("Tonka", "canal pronto falhou", e)
                log("Erro ao abrir o canal do pedal: ${e.message}")
                connecting = false
                finishOutcome(false)
              }
            }, 200)
          } catch (e: Throwable) {
            Log.e("Tonka", "descoberta de serviços falhou", e)
            log("Erro ao abrir o canal do pedal: ${e.message}")
            connecting = false
            finishOutcome(false)
          }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            try {
                onNotify(value)
            } catch (e: Throwable) {
                Log.e("Tonka", "notificação falhou", e)
                log("Erro ao tratar resposta do pedal: ${e.message}")
            }
        }

        @Deprecated("API antiga")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            try {
                @Suppress("DEPRECATION")
                characteristic.value?.let { onNotify(it) }
            } catch (e: Throwable) {
                Log.e("Tonka", "notificação falhou", e)
                log("Erro ao tratar resposta do pedal: ${e.message}")
            }
        }
    }

    private fun props(p: Int): String {
        val parts = mutableListOf<String>()
        if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) parts += "ler"
        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) parts += "escrever"
        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
            parts += "escrever sem resposta"
        }
        if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) parts += "notificar"
        return parts.joinToString("/")
    }

    private fun onNotify(value: ByteArray) {
        rxNotifications += 1
        rxBytes += value.size
        synchronized(rxBuffer) {
            if (pendingLatch == null) {
                // Resposta atrasada de pedido que já deu tempo
                // limite ou caiu: descarta, para não completar
                // o próximo pedido com quadro velho.
                rxBuffer.clear()
                return
            }
            // Resposta válida maior conhecida é a imagem de
            // 773 bytes. Quadro declarado maior que isso é
            // ruído ou dessincronia: descarta o buffer em vez
            // de crescer sem limite ou alocar tamanho absurdo
            // no fio do Bluetooth, que derrubava o app.
            if (rxBuffer.size + value.size > 8192) {
                rxBuffer.clear()
                log("Resposta do pedal grande demais, trecho descartado.")
                return
            }
            rxBuffer.addAll(value.toList())
            while (rxBuffer.size >= 6) {
                val n = (rxBuffer[3].toInt() and 0xFF) or
                    ((rxBuffer[4].toInt() and 0xFF) shl 8) or
                    ((rxBuffer[5].toInt() and 0xFF) shl 16)
                if (n > 4096) {
                    rxBuffer.clear()
                    log("Quadro do pedal com tamanho inválido, trecho descartado.")
                    break
                }
                val total = 6 + n + 1
                if (rxBuffer.size < total) break
                val frame = ByteArray(total) { rxBuffer[it] }
                rxBuffer.subList(0, total).clear()
                pendingReply = frame
                pendingLatch?.countDown()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendAndWait(
        frame: ByteArray,
        what: String,
        timeoutS: Long = REPLY_TIMEOUT_S,
        quiet: Boolean = false,
    ): ByteArray {
        val g = gatt ?: throw IllegalStateException("sem conexão Bluetooth")
        val ch = writeChar ?: throw IllegalStateException("canal ae41 não encontrado")
        rxNotifications = 0
        rxBytes = 0
        pendingReply = null
        val latch = CountDownLatch(1)
        // Armar a trava e limpar o buffer no mesmo lock da
        // notificação: resposta atrasada não completa este
        // pedido com quadro velho.
        synchronized(rxBuffer) {
            rxBuffer.clear()
            pendingLatch = latch
        }
        try {
        // Quadro maior que o MTU vai em pedaços seguidos, como na
        // fonte aberta. Os quadros desta versão cabem num envio
        // no MTU negociado, o pedaço é só proteção.
        val pieceSize = maxOf(20, mtu - 3)
        var sent = 0
        while (sent < frame.size) {
            val piece = frame.copyOfRange(sent, minOf(frame.size, sent + pieceSize))
            val ok = if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(
                    ch,
                    piece,
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
                ) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                ch.value = piece
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
            if (!ok) throw IllegalStateException("não consegui enviar o pedido de $what")
            sent += piece.size
            if (sent < frame.size) Thread.sleep(30)
        }
        if (!latch.await(timeoutS, TimeUnit.SECONDS)) {
            val esperado = synchronized(rxBuffer) {
                if (rxBuffer.size >= 6) {
                    6 + ((rxBuffer[3].toInt() and 0xFF) or
                        ((rxBuffer[4].toInt() and 0xFF) shl 8) or
                        ((rxBuffer[5].toInt() and 0xFF) shl 16)) + 1
                } else {
                    -1
                }
            }
            val detalhe = if (esperado > 0) {
                "chegaram $rxBytes de $esperado bytes em " +
                    "$rxNotifications notificações"
            } else {
                "chegaram $rxBytes bytes em $rxNotifications notificações"
            }
            log("Sem resposta completa de $what: $detalhe.")
            throw IllegalStateException(
                "o pedal não respondeu ao pedido de $what ($detalhe)",
            )
        }
        if (!quiet) {
            log(
                "Resposta de $what: $rxBytes bytes em " +
                    "$rxNotifications notificações.",
            )
        }
        if (!ready) {
            throw IllegalStateException(
                "conexão com o pedal caiu durante o pedido de $what",
            )
        }
        return pendingReply
            ?: throw IllegalStateException("resposta vazia no pedido de $what")
        } finally {
            // Tempo limite, queda ou sucesso: a trava deste
            // pedido sai e a fila anda para o próximo.
            if (pendingLatch === latch) pendingLatch = null
        }
    }

    private fun frameFromRust(json: JSONObject): ByteArray {
        val out = RustCore.command(json)
        if (!out.optBoolean("ok")) {
            throw IllegalStateException(out.optString("error", "núcleo recusou o quadro"))
        }
        return hexToBytes(out.getString("hex"))
    }

    private fun readBody(
        tipo: Int,
        addr: Long,
        len: Int,
        what: String,
        timeoutS: Long = REPLY_TIMEOUT_S,
        quiet: Boolean = false,
    ): ByteArray {
        val frame = frameFromRust(
            JSONObject()
                .put("cmd", "frame_read")
                .put("tipo", tipo)
                .put("addr", addr)
                .put("len", len),
        )
        if (!quiet) log("Pedindo $what.")
        val reply = sendAndWait(frame, what, timeoutS, quiet)
        val parsed = RustCore.command(
            JSONObject().put("cmd", "parse_reply").put("hex", bytesToHex(reply)),
        )
        if (!parsed.optBoolean("ok")) {
            throw IllegalStateException(
                "resposta de $what inválida: ${parsed.optString("error")}",
            )
        }
        val body = hexToBytes(parsed.getString("body_hex"))
        if (body.size < 8 + len) {
            throw IllegalStateException("resposta de $what curta demais: ${body.size} bytes")
        }
        return body.copyOfRange(8, 8 + len)
    }

    /** Nome, bloco global e preset atual, só leitura. */
    private fun readIdentityAndCurrent(): CurrentResult {
        state("Lendo preset atual")
        if (!ready || connectedName == null) {
            throw IllegalStateException("conecte no pedal antes de ler")
        }
        val query = frameFromRust(JSONObject().put("cmd", "frame_query"))
        log("Pedindo nome e versão do pedal.")
        val reply = sendAndWait(query, "nome e versão")
        val parsed = RustCore.command(
            JSONObject().put("cmd", "parse_reply")
                .put("hex", bytesToHex(reply)),
        )
        if (!parsed.optBoolean("ok")) {
            throw IllegalStateException(
                "resposta de nome e versão inválida: ${parsed.optString("error")}",
            )
        }
        val identity = String(
            hexToBytes(parsed.getString("body_hex")),
            Charsets.US_ASCII,
        ).trim { it.code == 0 || it.isWhitespace() }
        log("Pedal respondeu: $identity")
        try {
            readBody(5, 0xD000_0000L, 32, "bloco de informações", PIECE_TIMEOUT_S)
        } catch (e: Exception) {
            log("Bloco de informações não respondeu, seguindo: ${e.message}")
        }
        val global = readBody(4, 0x2000_0000L, 4, "bloco global")
        val current = readBody(4, 0x1000_0000L, 21, "preset atual")
        var loopback: Boolean? = null
        try {
            val status = readBody(4, 0xD000_0000L, 1, "byte de estado", PIECE_TIMEOUT_S)
            if (status.isNotEmpty()) {
                loopback = status[0].toInt() != 0
            }
        } catch (e: Exception) {
            log("Byte de estado não respondeu, seguindo: ${e.message}")
        }
        return CurrentResult(identity, global, current, loopback)
    }

    /**
     * Relê só o preset atual depois de conectar ou reconectar,
     * para a tela mostrar o estado real sem esperar o teste
     * completo dos 36. Somente leitura, em fio de fundo.
     */
    fun readCurrent(onDone: (Result<CurrentResult>) -> Unit) {
        enqueue("leitura-atual", "leitura do preset atual", work = {
            try {
                setPriority(true)
                val result = readIdentityAndCurrent()
                return@enqueue result
            } catch (e: Throwable) {
                log("Leitura do preset atual falhou: ${e.message}")
                throw e
            } finally {
                setPriority(false)
            }
        }, onDone = onDone)
    }

    /**
     * Prova de leitura, só com comandos de consulta e leitura:
     * nome e versão, blocos de informação e global, preset
     * atual, cabeçalho e os 36 presets guardados um a um, com a
     * imagem inteira só como conferência. Leitura parcial dos
     * guardados não descarta o preset atual já lido. Roda em
     * fio de fundo.
     */
    fun testRead(
        checkImage: Boolean = false,
        onCurrent: ((CurrentResult) -> Unit)? = null,
        onDone: (Result<ReadResult>) -> Unit,
    ) {
        enqueue("leitura-36", "leitura dos 36 presets", work = {
            val startedAt = System.currentTimeMillis()
            try {
                setPriority(true)
                val base = readIdentityAndCurrent()
                // Preset atual já vai para a tela, sem esperar os
                // 36. A grade só fecha quando os guardados lerem,
                // nada de fingir grade completa antes.
                if (onCurrent != null) safeMain("preset atual") { onCurrent(base) }
                val identity = base.identity
                val global = base.global
                val current = base.currentPreset
                state("Lendo os 36 presets")
                // Os 36 guardados um a um, como o backup da fonte
                // aberta. A v0.1.1 dependia só da imagem inteira,
                // uma resposta de 773 bytes em várias
                // notificações, e foi nela que o pedal real parou.
                val stored = MutableList<ByteArray?>(36) { null }
                var header: ByteArray? = null
                var stoppedAt = -1
                var consecutiveFailures = 0
                try {
                    header = readBody(4, 0L, 2, "cabeçalho da imagem guardada", PIECE_TIMEOUT_S)
                } catch (e: Exception) {
                    log("Cabeçalho não respondeu, seguindo aos presets: ${e.message}")
                }
                for (i in 0 until 36) {
                    var lastError: Exception? = null
                    for (attempt in 1..2) {
                        try {
                            stored[i] = readBody(
                                4,
                                2L + 21L * i,
                                21,
                                "preset guardado ${i + 1} de 36",
                                PIECE_TIMEOUT_S,
                                quiet = true,
                            )
                            lastError = null
                            break
                        } catch (e: Exception) {
                            lastError = e
                            if (attempt == 1) Thread.sleep(300)
                        }
                    }
                    if (stored[i] == null) {
                        consecutiveFailures += 1
                        log(
                            "Preset guardado ${i + 1} de 36 não leu: " +
                                "${lastError?.message}",
                        )
                        if (consecutiveFailures >= 3) {
                            stoppedAt = i + 1
                            log(
                                "Parando a leitura dos guardados no " +
                                    "preset ${i + 1} de 36, depois de " +
                                    "três falhas seguidas.",
                            )
                            break
                        }
                    } else {
                        consecutiveFailures = 0
                    }
                    if ((i + 1) % 6 == 0 && i + 1 < 36) {
                        state("Lendo presets: ${i + 1} de 36")
                    }
                    Thread.sleep(PACE_MS)
                }
                val readCount = stored.count { it != null }
                var bankHex: String? = null
                var warning: String? = null
                if (readCount == 36 && header != null) {
                    val pieces = org.json.JSONArray()
                    stored.forEach { pieces.put(bytesToHex(it!!)) }
                    val assembled = RustCore.command(
                        JSONObject().put("cmd", "assemble_bank")
                            .put("header_hex", bytesToHex(header))
                            .put("presets_hex", pieces),
                    )
                    if (assembled.optBoolean("ok")) {
                        bankHex = assembled.getString("bank_hex")
                        log("Imagem remontada dos 36 presets lidos um a um.")
                        // Conferência com a imagem inteira só no
                        // diagnóstico manual. No caminho normal ela
                        // custava a espera inteira do tempo limite
                        // no firmware 96, que não responde a esse
                        // pedido, e os pedaços já valem sozinhos.
                        if (checkImage) try {
                            val image = readBody(
                                4, 0L, 758,
                                "imagem dos 36 presets para conferência",
                                IMAGE_TIMEOUT_S,
                            )
                            if (bytesToHex(image) == bankHex) {
                                log("Imagem inteira confere com os pedaços lidos.")
                            } else {
                                warning = "a imagem inteira divergiu dos " +
                                    "presets lidos um a um, valem os pedaços"
                                log("Aviso: $warning.")
                            }
                        } catch (e: Exception) {
                            warning = "a conferência da imagem inteira " +
                                "não respondeu, valem os 36 presets " +
                                "lidos um a um"
                            log("Aviso: $warning. ${e.message}")
                        }
                    } else {
                        warning = "não consegui remontar a imagem: " +
                            assembled.optString("error")
                        log("Aviso: $warning")
                    }
                } else {
                    warning = "leitura parcial dos guardados: " +
                        "$readCount de 36 presets" +
                        if (stoppedAt > 0) {
                            ", parou no preset $stoppedAt de 36"
                        } else {
                            ""
                        }
                    log("Aviso: $warning. O preset atual lido continua salvo.")
                }
                if (bankHex != null && warning == null) {
                    log("Leitura completa: 36 presets recebidos e conferidos.")
                }
                val elapsedMs = System.currentTimeMillis() - startedAt
                log(
                    "Leitura dos presets levou " +
                        String.format(
                            I18n.locale(),
                            "%.1f",
                            elapsedMs / 1000.0,
                        ) + " s.",
                )
                return@enqueue ReadResult(
                    identity, global, current,
                    bankHex, stored, warning, base.loopback,
                    elapsedMs,
                )
            } catch (e: Throwable) {
                log("Teste de leitura falhou: ${e.message}")
                throw e
            } finally {
                setPriority(false)
            }
        }, onDone = onDone)
    }

    /**
     * Envia um quadro de escrita montado pelo núcleo e só aceita
     * o ACK exato do pedal. Outra resposta é recusa, sem repetir
     * escrita persistente por conta própria.
     */
    private fun writeAndAck(frame: ByteArray, what: String) {
        log("Enviando $what.")
        val reply = sendAndWait(frame, what, WRITE_TIMEOUT_S)
        val checked = RustCore.command(
            JSONObject().put("cmd", "check_ack").put("hex", bytesToHex(reply)),
        )
        if (!checked.optBoolean("ok")) {
            throw IllegalStateException(
                checked.optString("error", "o pedal não confirmou $what"),
            )
        }
        log("Pedal confirmou $what.")
    }

    private fun writeFrame(json: JSONObject, what: String) {
        writeAndAck(frameFromRust(json), what)
    }

    private fun requireReady(action: String) {
        if (!ready || connectedName == null) {
            throw IllegalStateException("conecte no pedal antes de $action")
        }
    }

    /** Edição ao vivo volátil: bloco de botões ou uma chave. */
    fun writeLive(
        preset: ByteArray,
        switchIndex: Int?,
        onDone: (Result<Unit>) -> Unit,
    ) {
        enqueue(if (switchIndex != null) "live-chave-$switchIndex" else "live-botoes", "ajuste ao vivo", coalesceCallbacks = true, work = {
            try {
                requireReady("editar")
                if (switchIndex != null) {
                    writeFrame(
                        JSONObject().put("cmd", "frame_write_switch")
                            .put("index", switchIndex)
                            .put("on", preset[switchIndex].toInt() != 0),
                        "chave do bloco ${switchIndex + 1}",
                    )
                } else {
                    writeFrame(
                        JSONObject().put("cmd", "frame_write_knob")
                            .put("bytes", bytesToHex(preset)),
                        "ajuste dos botões",
                    )
                }
            } catch (e: Throwable) {
                log("Edição ao vivo falhou: ${e.message}")
                throw e
            }
        }, onDone = onDone)
    }

    /** Desfazer ao vivo por completo: chaves, botões e LED. */
    fun restoreLive(preset: ByteArray, onDone: (Result<Unit>) -> Unit) {
        enqueue("live-desfazer", "desfazer ao vivo", coalesceCallbacks = true, work = {
            try {
                requireReady("desfazer")
                for (i in 0..3) {
                    writeFrame(
                        JSONObject().put("cmd", "frame_write_switch")
                            .put("index", i)
                            .put("on", preset[i].toInt() != 0),
                        "chave do bloco ${i + 1}",
                    )
                    Thread.sleep(20)
                }
                writeFrame(
                    JSONObject().put("cmd", "frame_write_knob")
                        .put("bytes", bytesToHex(preset)),
                    "ajuste dos botões",
                )
                Thread.sleep(20)
                writeFrame(
                    JSONObject().put("cmd", "frame_write_led")
                        .put("bytes", bytesToHex(preset)),
                    "cor do LED",
                )
            } catch (e: Throwable) {
                log("Desfazer ao vivo falhou: ${e.message}")
                throw e
            }
        }, onDone = onDone)
    }

    /** Cor do LED ao vivo, escrita volátil já provada. */
    fun writeLed(preset: ByteArray, onDone: (Result<Unit>) -> Unit) {
        enqueue("live-led", "cor do LED", coalesceCallbacks = true, work = {
            try {
                requireReady("mudar a cor do LED")
                writeFrame(
                    JSONObject().put("cmd", "frame_write_led")
                        .put("bytes", bytesToHex(preset)),
                    "cor do LED",
                )
            } catch (e: Throwable) {
                log("Cor do LED falhou: ${e.message}")
                throw e
            }
        }, onDone = onDone)
    }

    /**
     * Bypass geral, provado em pedal real firmware 96 na fonte
     * aberta: ligar escreve 01 em 0xE1000000 mais o slot
     * carregado e confere slot global ff com buffer zerado.
     * Desligar é selecionar o preset de novo e reler.
     */
    fun setBypass(
        slot: Int,
        on: Boolean,
        onDone: (Result<WriteResult>) -> Unit,
    ) {
        enqueue("bypass-$on", "bypass", work = {
            try {
                requireReady("mudar o bypass")
                if (on) {
                    writeFrame(
                        JSONObject().put("cmd", "frame_write_bypass")
                            .put("slot", slot),
                        "bypass do preset ${slot + 1}",
                    )
                    Thread.sleep(100)
                    var global = readBody(4, 0x2000_0000L, 4, "bloco global")
                    var current = readBody(4, 0x1000_0000L, 21, "preset atual")
                    if ((global[2].toInt() and 0xFF) != 0xFF ||
                        current.any { it.toInt() != 0 }
                    ) {
                        Thread.sleep(300)
                        global = readBody(4, 0x2000_0000L, 4, "bloco global")
                        current = readBody(4, 0x1000_0000L, 21, "preset atual")
                    }
                    if ((global[2].toInt() and 0xFF) != 0xFF ||
                        current.any { it.toInt() != 0 }
                    ) {
                        throw IllegalStateException(
                            "o pedal confirmou o bypass, mas a " +
                                "leitura de volta não mostrou bypass",
                        )
                    }
                    log("Bypass ligado e conferido na leitura de volta.")
                    return@enqueue WriteResult(global, current)
                } else {
                    writeFrame(
                        JSONObject().put("cmd", "frame_write_select")
                            .put("slot", slot),
                        "sair do bypass selecionando o preset",
                    )
                    Thread.sleep(100)
                    val global = readBody(4, 0x2000_0000L, 4, "bloco global")
                    val current = readBody(4, 0x1000_0000L, 21, "preset atual")
                    val loaded = (global[1].toInt() and 0xFF) * 4 +
                        (global[2].toInt() and 0xFF)
                    if (loaded != slot) {
                        throw IllegalStateException(
                            "saí do bypass, mas o pedal carregou " +
                                "outro preset",
                        )
                    }
                    log("Bypass desligado, preset recarregado e conferido.")
                    return@enqueue WriteResult(global, current)
                }
            } catch (e: Throwable) {
                log("Bypass falhou: ${e.message}")
                throw e
            }
        }, onDone = onDone)
    }

    /**
     * Loopback da gravação, provado nos dois sentidos em pedal
     * real firmware 96: escreve o byte de estado e relê para
     * conferir. Sem commit, o estado fica no pedal.
     */
    fun setLoopback(on: Boolean, onDone: (Result<Boolean>) -> Unit) {
        enqueue("loopback-$on", "loopback", work = {
            try {
                requireReady("mudar o loopback")
                writeFrame(
                    JSONObject().put("cmd", "frame_write_loopback")
                        .put("on", on),
                    if (on) "loopback ligado" else "loopback desligado",
                )
                val status = readBody(4, 0xD000_0000L, 1, "byte de estado")
                val now = status.isNotEmpty() && status[0].toInt() != 0
                if (now != on) {
                    throw IllegalStateException(
                        "o pedal confirmou o loopback, mas a " +
                            "leitura de volta mostrou outro estado",
                    )
                }
                log(
                    if (on) {
                        "Loopback ligado e conferido."
                    } else {
                        "Loopback desligado e conferido."
                    },
                )
                return@enqueue now
            } catch (e: Throwable) {
                log("Loopback falhou: ${e.message}")
                throw e
            }
        }, onDone = onDone)
    }

    /**
     * Trocar de preset no pedal pela grade: seleção provada nas
     * fontes, espera de 100 ms e leitura do bloco global e do
     * preset atual para confirmar onde o pedal parou.
     */
    fun selectPreset(slot: Int, onDone: (Result<WriteResult>) -> Unit) {
        enqueue("trocar-$slot", "troca de preset", work = {
            try {
                requireReady("trocar de preset")
                state("Trocando de preset")
                writeFrame(
                    JSONObject().put("cmd", "frame_write_select").put("slot", slot),
                    "seleção do preset ${slot + 1}",
                )
                Thread.sleep(100)
                var global = readBody(4, 0x2000_0000L, 4, "bloco global")
                var bank = global[1].toInt() and 0xFF
                var loaded = global[2].toInt() and 0xFF
                var tries = 0
                while (bank * 4 + loaded != slot && tries < 2) {
                    // O pedal pode responder carregando por um
                    // ciclo. Relê antes de declarar divergência.
                    Thread.sleep(300)
                    global = readBody(4, 0x2000_0000L, 4, "bloco global")
                    bank = global[1].toInt() and 0xFF
                    loaded = global[2].toInt() and 0xFF
                    tries += 1
                }
                val current = readBody(4, 0x1000_0000L, 21, "preset atual")
                if (bank * 4 + loaded != slot) {
                    throw IllegalStateException(
                        "o pedal selecionou outro preset, banco " +
                            "${bank + 1} slot ${loaded + 1}",
                    )
                }
                state("Pedal conectado")
                return@enqueue WriteResult(global, current)
            } catch (e: Throwable) {
                log("Troca de preset falhou: ${e.message}")
                throw e
            }
        }, onDone = onDone)
    }

    /**
     * Gravar um preset num slot, na sequência do original com
     * conferência nossa: gravar, ler o slot de volta e comparar
     * byte a byte, esperar 300 ms, commit, esperar 100 ms,
     * selecionar o slot e conferir o preset atual. Se a leitura
     * de volta divergir antes do commit, tenta devolver os bytes
     * originais do slot e não faz commit.
     */
    fun savePreset(
        slot: Int,
        preset: ByteArray,
        originalSlot: ByteArray?,
        onDone: (Result<WriteResult>) -> Unit,
    ) {
        enqueue("salvar-$slot", "gravação no pedal", work = {
            try {
                requireReady("gravar")
                setPriority(true)
                state("Gravando no pedal")
                writeSlotAndVerify(slot, preset, originalSlot)
                Thread.sleep(300)
                writeFrame(
                    JSONObject().put("cmd", "frame_write_commit"),
                    "commit da gravação",
                )
                Thread.sleep(100)
                writeFrame(
                    JSONObject().put("cmd", "frame_write_select").put("slot", slot),
                    "seleção do preset gravado",
                )
                Thread.sleep(100)
                val global = readBody(4, 0x2000_0000L, 4, "bloco global")
                val current = readBody(4, 0x1000_0000L, 21, "preset atual")
                if (!current.contentEquals(preset)) {
                    throw IllegalStateException(
                        "gravou e selecionou, mas o preset atual lido " +
                            "divergiu do enviado. O backup continua " +
                            "guardado na biblioteca",
                    )
                }
                log("Gravação conferida byte a byte no preset ${slot + 1}.")
                state("Pedal conectado")
                return@enqueue WriteResult(global, current)
            } catch (e: Throwable) {
                log("Gravação falhou: ${e.message}")
                throw e
            } finally {
                setPriority(false)
            }
        }, onDone = onDone)
    }

    private fun writeSlotAndVerify(
        slot: Int,
        preset: ByteArray,
        originalSlot: ByteArray?,
    ) {
        writeFrame(
            JSONObject().put("cmd", "frame_write_slot")
                .put("slot", slot)
                .put("bytes", bytesToHex(preset)),
            "gravação do preset ${slot + 1}",
        )
        val back = readBody(
            4, 2L + 21L * slot, 21,
            "leitura de volta do preset ${slot + 1}",
            PIECE_TIMEOUT_S,
        )
        if (!back.contentEquals(preset)) {
            var rollback = ""
            if (originalSlot != null) {
                rollback = try {
                    writeFrame(
                        JSONObject().put("cmd", "frame_write_slot")
                            .put("slot", slot)
                            .put("bytes", bytesToHex(originalSlot)),
                        "devolução dos bytes originais do preset ${slot + 1}",
                    )
                    val restored = readBody(
                        4, 2L + 21L * slot, 21,
                        "conferência da devolução do preset ${slot + 1}",
                        PIECE_TIMEOUT_S,
                    )
                    if (restored.contentEquals(originalSlot)) {
                        " Os bytes originais foram devolvidos e conferidos, sem commit."
                    } else {
                        " A devolução dos bytes originais não conferiu."
                    }
                } catch (e: Exception) {
                    " A devolução dos bytes originais falhou: ${e.message}."
                }
            }
            throw IllegalStateException(
                "a leitura de volta do preset ${slot + 1} divergiu " +
                    "do enviado, commit não feito.$rollback " +
                    "O backup continua guardado na biblioteca",
            )
        }
        log("Leitura de volta do preset ${slot + 1} igual, byte a byte.")
    }

    /**
     * Restaurar ou importar os 36, um preset por vez no mesmo
     * ritmo da leitura: gravar e ler de volta cada slot, commit
     * uma vez no fim, selecionar o slot pedido e reler os 36
     * comparando todos. Falha no meio para sem commit e avisa.
     */
    fun writeBank(
        presets: List<ByteArray>,
        originals: List<ByteArray>?,
        selectSlot: Int,
        onDone: (Result<WriteResult>) -> Unit,
    ) {
        if (presets.size != 36) {
            safeMain("restauração") {
                onDone(
                    Result.failure(
                        IllegalStateException("restaurar precisa dos 36 presets"),
                    ),
                )
            }
            return
        }
        enqueue("restaurar-36", "restauração dos 36 presets", work = {
            try {
                requireReady("restaurar")
                setPriority(true)
                state("Gravando os 36 presets")
                for (i in 0 until 36) {
                    writeSlotAndVerify(i, presets[i], originals?.getOrNull(i))
                    Thread.sleep(PACE_MS)
                }
                Thread.sleep(300)
                writeFrame(
                    JSONObject().put("cmd", "frame_write_commit"),
                    "commit da restauração",
                )
                Thread.sleep(100)
                writeFrame(
                    JSONObject().put("cmd", "frame_write_select").put("slot", selectSlot),
                    "seleção do preset atual",
                )
                Thread.sleep(100)
                val global = readBody(4, 0x2000_0000L, 4, "bloco global")
                val current = readBody(4, 0x1000_0000L, 21, "preset atual")
                val stored = mutableListOf<ByteArray>()
                for (i in 0 until 36) {
                    val back = readBody(
                        4, 2L + 21L * i, 21,
                        "conferência final do preset ${i + 1} de 36",
                        PIECE_TIMEOUT_S,
                    )
                    if (!back.contentEquals(presets[i])) {
                        throw IllegalStateException(
                            "a conferência final divergiu no preset " +
                                "${i + 1} de 36. O backup de antes da " +
                                "restauração continua na biblioteca",
                        )
                    }
                    stored += back
                    Thread.sleep(PACE_MS)
                }
                log("Restauração conferida: 36 presets iguais, byte a byte.")
                state("Pedal conectado")
                return@enqueue WriteResult(global, current, stored)
            } catch (e: Throwable) {
                log("Restauração falhou: ${e.message}")
                throw e
            } finally {
                setPriority(false)
            }
        }, onDone = onDone)
    }

    /**
     * Envia um IR de cab para um slot, um bloco por vez, cada
     * bloco confirmado pelo ACK exato do pedal antes do próximo.
     * Os quadros vêm montados pelo núcleo Rust a partir do
     * buffer CAB provado na fonte aberta: blocos do buffer,
     * carregar na cadeia ao vivo e guardar no slot escolhido.
     * Cancelar para entre blocos, antes de guardar no slot: o
     * slot antigo continua valendo e nada é fingido. Quem chama
     * guarda o backup dos 36 presets antes e pede a confirmação
     * de sobrescrita.
     */
    fun uploadCabIr(
        framesHex: List<String>,
        slot: Int,
        cancelled: () -> Boolean,
        onProgress: (Int, Int) -> Unit,
        onDone: (Result<Unit>) -> Unit,
    ) {
        enqueue(null, "envio de IR ao slot $slot", work = {
            try {
                requireReady("enviar o IR")
                if (framesHex.isEmpty()) {
                    throw IllegalStateException(
                        "nenhum bloco de IR para enviar",
                    )
                }
                setPriority(true)
                state("Enviando IR ao slot $slot")
                for ((index, hex) in framesHex.withIndex()) {
                    if (cancelled()) {
                        throw IllegalStateException(
                            "envio do IR cancelado antes de guardar " +
                                "no slot $slot. O IR antigo do slot " +
                                "continua valendo",
                        )
                    }
                    val last = index == framesHex.lastIndex
                    writeAndAck(
                        hexToBytes(hex),
                        if (last) {
                            "guardar IR no slot $slot"
                        } else {
                            "bloco ${index + 1} de ${framesHex.size} do IR"
                        },
                    )
                    safeMain("progresso do IR") {
                        onProgress(index + 1, framesHex.size)
                    }
                    Thread.sleep(PACE_MS)
                }
                log(
                    "IR guardado no slot $slot com confirmação do " +
                        "pedal em cada bloco.",
                )
                state("Pedal conectado")
            } catch (e: Throwable) {
                log("Envio de IR falhou: ${e.message}")
                throw e
            } finally {
                setPriority(false)
            }
        }, onDone = onDone)
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) {
            hex.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }
}
