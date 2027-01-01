package app.tankfree

import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Lógica pura da Biblioteca: busca com etiquetas e notas,
 * comparar A e B, setlists de slots e compartilhar preset por
 * link. Sem Android aqui, para testar fora do aparelho.
 * Nada disto escreve no pedal.
 */
internal object PresetTools {

    const val PRESET_BYTES = 21

    private fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .filter { it.code !in 0x300..0x36F }

    /** Busca por nome, etiquetas e notas, sem acento nem caixa. */
    fun matches(
        query: String,
        name: String,
        tags: String,
        notes: String,
    ): Boolean {
        val q = fold(query.trim())
        if (q.isEmpty()) return true
        val haystack = fold("$name $tags $notes")
        return q.split(" ").filter { it.isNotEmpty() }.all { it in haystack }
    }

    /** Índices dos bytes diferentes entre dois presets. */
    fun diff(a: IntArray, b: IntArray): List<Int> {
        val size = maxOf(a.size, b.size)
        return (0 until size).filter {
            a.getOrElse(it) { -1 } != b.getOrElse(it) { -1 }
        }
    }

    /** Slots de setlist saneados: 0 a 35, no máximo 64 passos. */
    fun sanitizeSlots(raw: List<Int>): List<Int> =
        raw.filter { it in 0..35 }.take(64)

    /**
     * Link do preset: tonka://preset?nome=...&bytes=hex.
     * Os 21 bytes vão em hexadecimal, sem conta e sem nuvem.
     */
    fun encodeLink(name: String, bytes: IntArray): String? {
        if (bytes.size != PRESET_BYTES) return null
        if (bytes.any { it !in 0..255 }) return null
        val hex = bytes.joinToString("") { "%02x".format(it) }
        val encoded = URLEncoder.encode(name.take(80), "UTF-8")
        return "tonka://preset?nome=$encoded&bytes=$hex"
    }

    /** Lê o link de volta. Qualquer desvio devolve nulo. */
    fun decodeLink(link: String): Pair<String, IntArray>? {
        val prefix = "tonka://preset?"
        if (!link.startsWith(prefix)) return null
        val params = link.removePrefix(prefix).split("&")
            .mapNotNull {
                val parts = it.split("=", limit = 2)
                if (parts.size == 2) parts[0] to parts[1] else null
            }.toMap()
        val hex = params["bytes"] ?: return null
        if (hex.length != PRESET_BYTES * 2) return null
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return null
        }
        val bytes = IntArray(PRESET_BYTES) {
            hex.substring(it * 2, it * 2 + 2).toInt(16)
        }
        val name = try {
            URLDecoder.decode(params["nome"] ?: "Preset", "UTF-8")
        } catch (_: Exception) {
            "Preset"
        }.trim().take(80).ifBlank { "Preset" }
        return name to bytes
    }
}
