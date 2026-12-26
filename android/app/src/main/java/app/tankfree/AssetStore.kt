package app.tankfree

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Arquivos IR e amp guardados neste aparelho.
 *
 * O binário fica em arquivo interno do app e o índice pequeno
 * com nome, tipo e metadados da validação fica nas
 * preferências. Nada sai do aparelho por aqui: enviar ao pedal
 * é outra etapa, com confirmação e aviso de sobrescrita.
 */
class AssetStore(private val context: Context) {

    private val dir: File
        get() = File(context.filesDir, "arquivos-modelo").apply {
            mkdirs()
        }

    private fun index(): JSONArray {
        val raw = context.getSharedPreferences("tankfree", Context.MODE_PRIVATE)
            .getString("arquivos_modelo", "[]") ?: "[]"
        return try {
            JSONArray(raw)
        } catch (_: Throwable) {
            JSONArray()
        }
    }

    private fun saveIndex(items: JSONArray) {
        context.getSharedPreferences("tankfree", Context.MODE_PRIVATE)
            .edit().putString("arquivos_modelo", items.toString())
            .apply()
    }

    /** Todos os arquivos guardados, mais novo primeiro. */
    fun list(): List<JSONObject> {
        val items = index()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            // Índice sem arquivo é resíduo: não mostra fantasma.
            if (fileOf(item).isFile) out.add(item)
        }
        return out
    }

    fun fileOf(item: JSONObject): File =
        File(dir, item.optString("arquivo", ""))

    fun bytesOf(item: JSONObject): ByteArray? = try {
        val file = fileOf(item)
        if (file.isFile) file.readBytes() else null
    } catch (_: Throwable) {
        null
    }

    /**
     * Guarda o arquivo já validado pelo núcleo. Devolve o item
     * do índice, ou nulo se não deu para gravar neste aparelho.
     */
    fun save(
        kind: String,
        name: String,
        bytes: ByteArray,
        meta: JSONObject,
    ): JSONObject? {
        val safeName = name.take(120).ifBlank { "arquivo" }
        val stored = "${System.currentTimeMillis()}-" +
            safeName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        val file = File(dir, stored)
        try {
            file.writeBytes(bytes)
        } catch (_: Throwable) {
            return null
        }
        val item = JSONObject()
            .put("tipo", kind)
            .put("nome", safeName)
            .put("arquivo", stored)
            .put("tamanho", bytes.size)
            .put("guardado_em", System.currentTimeMillis())
            .put("meta", meta)
        val items = index()
        val next = JSONArray().put(item)
        for (i in 0 until items.length()) {
            next.put(items.getJSONObject(i))
        }
        saveIndex(next)
        return item
    }

    /** Apaga um arquivo guardado e a linha dele no índice. */
    fun remove(item: JSONObject) {
        try {
            fileOf(item).delete()
        } catch (_: Throwable) {
        }
        val target = item.optString("arquivo", "")
        val items = index()
        val next = JSONArray()
        for (i in 0 until items.length()) {
            val other = items.getJSONObject(i)
            if (other.optString("arquivo", "") != target) {
                next.put(other)
            }
        }
        saveIndex(next)
    }
}
