package app.tankfree

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * Captura do afinador, só pelo microfone interno do celular.
 *
 * O dispositivo preferido é fixado no microfone interno antes de
 * gravar e a rota real é conferida depois de começar. Se o
 * interno não existir ou a rota sair para outro aparelho, a
 * captura para na hora e o erro aparece na tela. Nunca há
 * reserva para Bluetooth, headset ou USB, e o modo de áudio do
 * sistema não é tocado, para nada puxar Bluetooth.
 *
 * Nada é gravado em arquivo nem enviado: as amostras vivem numa
 * janela em memória e são descartadas depois da leitura.
 */
class TunerMic(
    private val context: Context,
    private val onSamples: (FloatArray) -> Unit,
    private val onError: (String) -> Unit,
) {
    companion object {
        const val SAMPLE_RATE = 44100
        const val WINDOW = 8192
        private const val HOP = 2048
    }

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null

    val isRunning: Boolean get() = running

    /**
     * Começa a capturar. Devolve falso e avisa pelo [onError]
     * quando o microfone interno está indisponível ou a rota
     * não é ele. Quem chama já conferiu a permissão.
     */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val audio = context.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager
        val inputs = try {
            audio?.getDevices(AudioManager.GET_DEVICES_INPUTS)
                ?: emptyArray()
        } catch (_: Throwable) {
            emptyArray()
        }
        val types = IntArray(inputs.size) { inputs[it].type }
        val picked = MicSelection.pick(types)
        if (picked < 0) {
            onError("interno-indisponivel")
            return false
        }
        val builtin: AudioDeviceInfo = inputs[picked]
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            onError("interno-indisponivel")
            return false
        }
        val rec = try {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBuffer, WINDOW * 2))
                .build()
        } catch (_: Throwable) {
            onError("interno-indisponivel")
            return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            try {
                rec.release()
            } catch (_: Throwable) {
            }
            onError("interno-indisponivel")
            return false
        }
        // Dispositivo preferido fixado no interno antes de
        // gravar. Se o sistema recusar a fixação, não captura:
        // sem garantia de rota, o afinador não escuta.
        val pinned = try {
            rec.setPreferredDevice(builtin)
        } catch (_: Throwable) {
            false
        }
        if (!pinned) {
            try {
                rec.release()
            } catch (_: Throwable) {
            }
            onError("interno-indisponivel")
            return false
        }
        try {
            rec.startRecording()
        } catch (_: Throwable) {
            try {
                rec.release()
            } catch (_: Throwable) {
            }
            onError("interno-indisponivel")
            return false
        }
        // Conferência da rota real: se o Android roteou para
        // outro aparelho mesmo com a fixação, para sem capturar
        // nada útil e avisa. Rota desconhecida também não passa.
        val routedType = try {
            rec.routedDevice?.type
        } catch (_: Throwable) {
            null
        }
        if (routedType != AudioDeviceInfo.TYPE_BUILTIN_MIC) {
            try {
                rec.stop()
            } catch (_: Throwable) {
            }
            try {
                rec.release()
            } catch (_: Throwable) {
            }
            onError("interno-indisponivel")
            return false
        }
        record = rec
        running = true
        thread = Thread({ loop(rec) }, "tonka-afinador-mic").apply {
            isDaemon = true
            start()
        }
        return true
    }

    private fun loop(rec: AudioRecord) {
        val window = FloatArray(WINDOW)
        val chunk = ShortArray(HOP)
        var filled = 0
        while (running) {
            val read = try {
                rec.read(chunk, 0, chunk.size)
            } catch (_: Throwable) {
                -1
            }
            if (read <= 0) {
                if (running) {
                    running = false
                    onError("leitura-falhou")
                }
                break
            }
            // Janela deslizante: entra o trecho novo no fim e o
            // começo velho sai, como no afinador do Toma.
            if (filled + read > WINDOW) {
                val keep = WINDOW - read
                System.arraycopy(window, filled - keep, window, 0, keep)
                filled = keep
            }
            for (i in 0 until read) {
                window[filled + i] = chunk[i] / 32768f
            }
            filled += read
            if (filled >= WINDOW) {
                onSamples(window.copyOf())
            }
        }
    }

    /** Para a captura e libera o microfone na hora. */
    fun stop() {
        running = false
        val rec = record
        record = null
        try {
            rec?.stop()
        } catch (_: Throwable) {
        }
        try {
            rec?.release()
        } catch (_: Throwable) {
        }
        val t = thread
        thread = null
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(400)
            } catch (_: Throwable) {
            }
        }
    }
}
