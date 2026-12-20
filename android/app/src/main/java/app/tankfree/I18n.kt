package app.tankfree

import java.util.Locale

/**
 * Três idiomas da interface: português, inglês e espanhol.
 *
 * O português é a língua de origem dos textos no código e do
 * estado interno, como o estado Bluetooth e as linhas de
 * diagnóstico guardadas. A tradução acontece só na exibição,
 * então trocar de idioma redesenha a tela sem perder estado,
 * sem cair a conexão e sem reescrever nada guardado. Linhas de
 * diagnóstico antigas, guardadas em português, também aparecem
 * traduzidas.
 *
 * Modelos com marcadores {0}, {1} casam com o texto já montado
 * e os trechos capturados passam pela tradução de novo, para
 * mensagem dentro de mensagem sair inteira no idioma escolhido.
 * Nome próprio, nome de amp e cab, Tank-G e Ko-fi não estão no
 * dicionário e passam intactos.
 */
object I18n {

    enum class Lang { PT, EN, ES }

    var lang: Lang = Lang.PT
        private set

    /** Escolha guardada: sistema, pt, en ou es. */
    fun resolve(choice: String, systemLanguage: String) {
        lang = when (choice) {
            "pt" -> Lang.PT
            "en" -> Lang.EN
            "es" -> Lang.ES
            else -> when (systemLanguage.lowercase(Locale.ROOT)) {
                "pt" -> Lang.PT
                "es" -> Lang.ES
                else -> Lang.EN
            }
        }
        cache.clear()
    }

    fun locale(): Locale = when (lang) {
        Lang.PT -> Locale("pt", "BR")
        Lang.EN -> Locale.US
        Lang.ES -> Locale("es", "ES")
    }

    fun dateTimePattern(withSeconds: Boolean = false): String {
        val seconds = if (withSeconds) ":ss" else ""
        return when (lang) {
            Lang.PT -> "dd/MM/yyyy 'às' HH:mm$seconds"
            Lang.EN -> "MM/dd/yyyy 'at' HH:mm$seconds"
            Lang.ES -> "dd/MM/yyyy 'a las' HH:mm$seconds"
        }
    }

    private val cache = HashMap<String, String>()

    private class Pattern(
        val regex: Regex,
        val target: String,
        val indices: List<Int>,
    )

    private val patternsEn: List<Pattern> by lazy { buildPatterns(I18nData.EN) }
    private val patternsEs: List<Pattern> by lazy { buildPatterns(I18nData.ES) }

    private fun buildPatterns(map: Map<String, String>): List<Pattern> =
        map.entries
            .filter { it.key.contains("{0}") }
            .sortedByDescending { entry ->
                entry.key.replace(Regex("\\{\\d+}"), "").length
            }
            .map { entry ->
                val marks = Regex("\\{(\\d+)}").findAll(entry.key)
                    .map { it.groupValues[1].toInt() }.toList()
                val parts = entry.key.split(Regex("\\{\\d+}"))
                val body = parts.joinToString("(.*?)") { Regex.escape(it) }
                Pattern(
                    Regex("^" + body + "$", RegexOption.DOT_MATCHES_ALL),
                    entry.value,
                    marks,
                )
            }

    fun tr(source: String): String = trDepth(source, 0)

    private fun trDepth(source: String, depth: Int): String {
        if (lang == Lang.PT || source.isEmpty()) return source
        cache[source]?.let { return it }
        val map = if (lang == Lang.EN) I18nData.EN else I18nData.ES
        var result = map[source]
        if (result == null) {
            val patterns = if (lang == Lang.EN) patternsEn else patternsEs
            for (pattern in patterns) {
                val match = pattern.regex.matchEntire(source) ?: continue
                var out = pattern.target
                match.groupValues.drop(1).forEachIndexed { pos, captured ->
                    out = out.replace("{${pattern.indices[pos]}}", if (depth < 4) trDepth(captured, depth + 1) else captured)
                }
                result = out
                break
            }
        }
        val final = result ?: source
        if (depth == 0 && cache.size < 4000) cache[source] = final
        return final
    }
}
