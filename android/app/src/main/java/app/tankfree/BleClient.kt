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
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Bluetooth do Tank-G v2, somente leitura nesta etapa.
 *
 * O canal do fabricante é o serviço ae40, com escrita na
 * característica ae41 e notificações na ae42. Os quadros enviados
 * são só os de consulta e leitura montados pelo núcleo Rust, que
 * recusa qualquer endereço fora da lista permitida. Nenhum comando
 * de escrita de preset existe neste arquivo.
 *
 * Fontes e evidências em PROTOCOLO.md.
 */
class BleClient(
    private val ctx: Context,
    private val onLog: (String) -> Unit,
    private val onState: (String) -> Unit,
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
    }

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
    ) {
        val storedRead: Int get() = storedPresets.count { it != null }
    }

    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var scanning = false
    private var found: BluetoothDevice? = null

    @Volatile
    var connectedName: String? = null
        private set

    private val rxBuffer = mutableListOf<Byte>()
    @Volatile
    private var rxNotifications = 0
    @Volatile
    private var rxBytes = 0
    @Volatile
    private var pendingReply: ByteArray? = null
    @Volatile
    private var pendingLatch: CountDownLatch? = null

    private fun log(msg: String) = main.post { onLog(msg) }
    private fun state(msg: String) = main.post { onState(msg) }

    @SuppressLint("MissingPermission")
    fun scanAndConnect() {
        val manager = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            state("Bluetooth desligado")
            log("Bluetooth desligado ou indisponível. Ligue o Bluetooth e tente de novo.")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            state("Bluetooth indisponível")
            log("Este aparelho não expôs o scanner Bluetooth LE.")
            return
        }
        found = null
        scanning = true
        state("Procurando o pedal")
        log("Procurando Tank-G v2 por Bluetooth. Feche o app oficial antes, o pedal aceita uma conexão por vez.")
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.device.name ?: result.scanRecord?.deviceName ?: ""
                val services = result.scanRecord?.serviceUuids?.map { it.uuid } ?: emptyList()
                val looksLikePedal = name.contains("TANK-G", ignoreCase = true) ||
                    name.contains("Gv2", ignoreCase = true) ||
                    services.contains(SERVICE)
                if (looksLikePedal && found == null) {
                    found = result.device
                    log("Aparelho encontrado: ${name.ifBlank { "sem nome" }} (sinal ${result.rssi} dBm). Conectando.")
                    stopScan(scanner, this)
                    connect(result.device)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                state("Busca falhou")
                log("A busca Bluetooth falhou com código $errorCode.")
            }
        }
        try {
            scanner.startScan(callback)
        } catch (e: SecurityException) {
            scanning = false
            state("Sem permissão")
            log("Permissão de Bluetooth negada: ${e.message}")
            return
        }
        main.postDelayed({
            if (scanning && found == null) {
                stopScan(scanner, callback)
                state("Pedal não encontrado")
                log("Nenhum Tank-G apareceu em ${SCAN_MS / 1000} segundos. Confira se o pedal está ligado e se o app oficial está fechado.")
            }
        }, SCAN_MS)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan(
        scanner: android.bluetooth.le.BluetoothLeScanner,
        callback: ScanCallback,
    ) {
        if (!scanning) return
        scanning = false
        try {
            scanner.stopScan(callback)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun connect(device: BluetoothDevice) {
        state("Conectando")
        gatt?.close()
        gatt = device.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
        writeChar = null
        connectedName = null
        state("Desconectado")
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedName = g.device.name ?: "Tank-G v2"
                log("Conectado. Pedindo MTU maior, prioridade alta e listando serviços.")
                state("Conectado, listando serviços")
                // Mesma sequência do app oficial documentada na
                // fonte aberta: MTU 517 e prioridade alta, para as
                // notificações da resposta grande não se perderem.
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                g.requestMtu(517)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectedName = null
                writeChar = null
                state("Desconectado")
                log("Conexão Bluetooth encerrada (status $status).")
                pendingLatch?.countDown()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            log("MTU negociado: $mtu.")
            g.discoverServices()
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("Falha ao listar serviços, status $status.")
                state("Falha na descoberta")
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
                state("Pedal conectado")
                log("Canal de leitura pronto. Use Testar leitura do pedal quando quiser.")
            }, 200)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            onNotify(value)
        }

        @Deprecated("API antiga")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            @Suppress("DEPRECATION")
            characteristic.value?.let { onNotify(it) }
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
            rxBuffer.addAll(value.toList())
            while (rxBuffer.size >= 6) {
                val n = (rxBuffer[3].toInt() and 0xFF) or
                    ((rxBuffer[4].toInt() and 0xFF) shl 8) or
                    ((rxBuffer[5].toInt() and 0xFF) shl 16)
                val total = 6 + n + 1
                if (rxBuffer.size < total) break
                val frame = ByteArray(total) { rxBuffer[it] }
                repeat(total) { rxBuffer.removeAt(0) }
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
    ): ByteArray {
        val g = gatt ?: throw IllegalStateException("sem conexão Bluetooth")
        val ch = writeChar ?: throw IllegalStateException("canal ae41 não encontrado")
        synchronized(rxBuffer) { rxBuffer.clear() }
        rxNotifications = 0
        rxBytes = 0
        pendingReply = null
        val latch = CountDownLatch(1)
        pendingLatch = latch
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(
                ch,
                frame,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
            ) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            ch.value = frame
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
        if (!ok) throw IllegalStateException("não consegui enviar o pedido de $what")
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
        log(
            "Resposta de $what: $rxBytes bytes em " +
                "$rxNotifications notificações.",
        )
        return pendingReply
            ?: throw IllegalStateException("resposta vazia no pedido de $what")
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
    ): ByteArray {
        val frame = frameFromRust(
            JSONObject()
                .put("cmd", "frame_read")
                .put("tipo", tipo)
                .put("addr", addr)
                .put("len", len),
        )
        log("Pedindo $what.")
        val reply = sendAndWait(frame, what, timeoutS)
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

    /**
     * Prova de leitura, só com comandos de consulta e leitura:
     * nome e versão, blocos de informação e global, preset
     * atual, cabeçalho e os 36 presets guardados um a um, com a
     * imagem inteira só como conferência. Leitura parcial dos
     * guardados não descarta o preset atual já lido. Roda em
     * fio de fundo.
     */
    fun testRead(onDone: (Result<ReadResult>) -> Unit) {
        Thread {
            try {
                if (connectedName == null) {
                    throw IllegalStateException("conecte no pedal antes de testar a leitura")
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
                // Sequência de conexão documentada na fonte
                // aberta, sem travar a leitura se um bloco de
                // informação não responder.
                try {
                    readBody(5, 0xD000_0000L, 32, "bloco de informações")
                } catch (e: Exception) {
                    log("Bloco de informações não respondeu, seguindo: ${e.message}")
                }
                val global = readBody(4, 0x2000_0000L, 4, "bloco global")
                val current = readBody(4, 0x1000_0000L, 21, "preset atual")
                try {
                    readBody(4, 0xD000_0000L, 1, "byte de estado")
                } catch (e: Exception) {
                    log("Byte de estado não respondeu, seguindo: ${e.message}")
                }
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
                    Thread.sleep(20)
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
                        // Conferência com a imagem inteira, como no
                        // backup da fonte. Se ela não responder, os
                        // pedaços lidos continuam valendo.
                        try {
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
                main.post {
                    onDone(
                        Result.success(
                            ReadResult(
                                identity, global, current,
                                bankHex, stored, warning,
                            ),
                        ),
                    )
                }
            } catch (e: Exception) {
                log("Teste de leitura falhou: ${e.message}")
                main.post { onDone(Result.failure(e)) }
            }
        }.start()
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) {
            hex.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }
}
