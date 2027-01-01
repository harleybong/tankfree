package app.tankfree

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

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
        synchronized(this) {
            patternLang = null
            patternIndex = emptyMap()
            patternNoPrefix = emptyList()
        }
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

    // Cache seguro entre threads: callback Bluetooth e tela
    // principal podem traduzir ao mesmo tempo.
    private val cache = ConcurrentHashMap<String, String>()

    private class Pattern(
        val regex: Regex,
        val target: String,
        val indices: List<Int>,
        val prefix: String,
    )

    // Só o idioma ativo tem padrões compilados, indexados pelo
    // primeiro caractere do começo literal. Trocar de idioma
    // descarta o índice anterior em vez de guardar os dois.
    private var patternLang: Lang? = null
    private var patternIndex: Map<Char, List<Pattern>> = emptyMap()
    private var patternNoPrefix: List<Pattern> = emptyList()

    // Marcadores {0}, {1} lidos à mão, sem regex na inicialização
    // do objeto. A forma com chave de fechamento sem escape é a
    // mesma que o ICU do Android rejeitou na 2.5.1, e regex em
    // inicializador estático derruba a abertura antes da tela:
    // foi a falha da 2.7.0 no aparelho, tela de segurança.
    private fun markerParts(key: String): Pair<List<Int>, List<String>> {
        val marks = mutableListOf<Int>()
        val parts = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < key.length) {
            if (key[i] == '{') {
                var j = i + 1
                while (j < key.length && key[j].isDigit()) j++
                if (j > i + 1 && j < key.length && key[j] == '}') {
                    marks.add(key.substring(i + 1, j).toInt())
                    parts.add(key.substring(start, i))
                    i = j + 1
                    start = i
                    continue
                }
            }
            i++
        }
        parts.add(key.substring(start))
        return marks to parts
    }

    /**
     * Escape literal seguro no ICU do Android. O Regex.escape
     * do Kotlin gera a forma com barra Q e barra E, que o ICU
     * rejeita com PatternSyntaxException: foi a queda da 2.5.0
     * e o texto dinâmico ficando em português depois dela,
     * pagando a exceção a cada redesenho. Aqui cada metacaractere
     * ganha a própria barra, forma que o ICU aceita.
     */
    private fun escapeLiteral(text: String): String {
        val out = StringBuilder(text.length + 8)
        for (ch in text) {
            if (ch in "\\.^$|?*+()[]{}") out.append('\\')
            out.append(ch)
        }
        return out.toString()
    }

    @Synchronized
    private fun patternsForActive(): Pair<Map<Char, List<Pattern>>, List<Pattern>> {
        if (patternLang == lang) return patternIndex to patternNoPrefix
        val map = if (lang == Lang.EN) I18nData.EN else I18nData.ES
        val built = map.entries
            .filter { it.key.contains("{0}") }
            .sortedByDescending { entry ->
                markerParts(entry.key).second.sumOf { it.length }
            }
            .mapNotNull { entry ->
                // Um padrão que não compila é pulado sozinho, sem
                // derrubar os outros nem a tradução inteira.
                try {
                    val (marks, parts) = markerParts(entry.key)
                    val body = parts.joinToString("(.*?)") {
                        escapeLiteral(it)
                    }
                    Pattern(
                        Regex(
                            "^" + body + "$",
                            RegexOption.DOT_MATCHES_ALL,
                        ),
                        entry.value,
                        marks,
                        parts.firstOrNull() ?: "",
                    )
                } catch (_: Throwable) {
                    null
                }
            }
        patternNoPrefix = built.filter { it.prefix.isEmpty() }
        patternIndex = built.filter { it.prefix.isNotEmpty() }
            .groupBy { it.prefix.first() }
        patternLang = lang
        return patternIndex to patternNoPrefix
    }

    /**
     * Traduzir nunca lança: qualquer falha interna devolve o
     * texto de origem. Trocar de idioma redesenha a tela inteira
     * passando por aqui, e uma exceção aqui derrubava o desenho
     * inteiro para a tela de segurança.
     */
    fun tr(source: String): String = try {
        trDepth(source, 0)
    } catch (_: Throwable) {
        source
    }

    private fun trDepth(source: String, depth: Int): String {
        if (lang == Lang.PT || source.isEmpty()) return source
        cache[source]?.let { return it }
        val map = if (lang == Lang.EN) I18nData.EN else I18nData.ES
        var result = map[source]
        // Texto longo ou com muitas linhas, como o resumo do
        // diagnóstico já traduzido linha a linha, não entra na
        // busca por padrões: eram cerca de 200 regex com ponto
        // casando quebra de linha sobre o texto inteiro a cada
        // redesenho depois da troca de idioma.
        val patternCandidate = source.length <= 1200 &&
            source.count { it == '\n' } <= 4
        if (result == null && patternCandidate) {
            val (index, noPrefix) = patternsForActive()
            val patterns = (index[source.first()] ?: emptyList()) +
                noPrefix
            for (pattern in patterns) {
                // Só tenta padrão cujo começo literal casa: sem
                // isso cada texto varria todos os padrões.
                if (pattern.prefix.isNotEmpty() &&
                    !source.startsWith(pattern.prefix)
                ) {
                    continue
                }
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
