package app.tankfree

import org.json.JSONObject

/**
 * Ponte JNI com o núcleo Rust, mesmo padrão dos outros apps.
 * A fronteira é JSON e o núcleo não guarda estado nesta etapa:
 * ele valida o preset, monta os quadros de leitura do Bluetooth
 * e cuida do formato local de importação e exportação.
 */
object RustCore {

    val available: Boolean = try {
        System.loadLibrary("tankfree")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    external fun nativeCommand(json: String): String?

    @JvmStatic
    external fun nativeVersion(): String?

    fun command(json: JSONObject): JSONObject {
        if (!available) {
            return JSONObject().put("ok", false)
                .put("error", "núcleo Rust não carregou neste aparelho")
        }
        val out = try {
            nativeCommand(json.toString())
        } catch (_: Throwable) {
            // Erro de ligação nativa vira resposta de erro, nunca
            // crash na thread da fila ou da tela.
            return JSONObject().put("ok", false)
                .put("error", "núcleo Rust não respondeu")
        } ?: return JSONObject().put("ok", false)
            .put("error", "núcleo Rust não respondeu")
        return try {
            JSONObject(out)
        } catch (_: Exception) {
            JSONObject().put("ok", false).put("error", "resposta inválida do núcleo")
        }
    }

    fun version(): String =
        if (available) {
            try {
                nativeVersion() ?: "?"
            } catch (_: Throwable) {
                "indisponível"
            }
        } else {
            "indisponível"
        }
}
