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
    }

    data class ReadResult(
        val identity: String,
        val global: ByteArray,
        val currentPreset: ByteArray,
        val bankHex: String,
    )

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
                log("Conectado. Pedindo MTU maior e listando serviços.")
                state("Conectado, listando serviços")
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
            state("Pedal conectado")
            log("Canal de leitura pronto. Use Testar leitura do pedal quando quiser.")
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
    private fun sendAndWait(frame: ByteArray, what: String): ByteArray {
        val g = gatt ?: throw IllegalStateException("sem conexão Bluetooth")
        val ch = writeChar ?: throw IllegalStateException("canal ae41 não encontrado")
        synchronized(rxBuffer) { rxBuffer.clear() }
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
        if (!latch.await(REPLY_TIMEOUT_S, TimeUnit.SECONDS)) {
            throw IllegalStateException("o pedal não respondeu ao pedido de $what")
        }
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

    private fun readBody(tipo: Int, addr: Long, len: Int, what: String): ByteArray {
        val frame = frameFromRust(
            JSONObject()
                .put("cmd", "frame_read")
                .put("tipo", tipo)
                .put("addr", addr)
                .put("len", len),
        )
        log("Pedindo $what.")
        val reply = sendAndWait(frame, what)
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
     * nome e versão, bloco global, preset atual e a imagem dos
     * 36 presets guardados. Roda em fio de fundo.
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
                val global = readBody(4, 0x2000_0000L, 4, "bloco global")
                val current = readBody(4, 0x1000_0000L, 21, "preset atual")
                val bank = readBody(4, 0L, 758, "imagem dos 36 presets")
                val decoded = RustCore.command(
                    JSONObject().put("cmd", "decode_bank")
                        .put("hex", bytesToHex(bank)),
                )
                if (!decoded.optBoolean("ok")) {
                    throw IllegalStateException(
                        "imagem dos presets inválida: ${decoded.optString("error")}",
                    )
                }
                log("Leitura completa: 36 presets recebidos e conferidos.")
                main.post {
                    onDone(
                        Result.success(
                            ReadResult(identity, global, current, bytesToHex(bank)),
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
