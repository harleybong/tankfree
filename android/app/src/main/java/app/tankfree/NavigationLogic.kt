package app.tankfree

/**
 * Barra inteligente e histórico do voltar, sem dependência de
 * Android para testar fora do aparelho.
 *
 * Conectado, a barra mostra Pedal, Presets, Biblioteca,
 * Afinador e Ajustes. Desconectado, só Conectar, Afinador e
 * Ajustes: Presets não existe sem pedal e a Biblioteca abre
 * pelo botão da tela de conexão, sem ocupar a barra. O
 * afinador existe nos dois estados, porque escuta o
 * microfone do celular e não depende do pedal.
 *
 * O histórico do voltar é saneado sempre: aba desconhecida,
 * Presets sem conexão e repetição da aba atual nunca viram
 * destino do voltar, então voltar nunca cai num beco nem fica
 * parado na mesma tela.
 */
object NavigationLogic {

    const val PEDAL = "Pedal"
    const val PRESETS = "Presets"
    const val BIBLIOTECA = "Biblioteca"
    const val AFINADOR = "Afinador"
    const val AJUSTES = "Ajustes"
    const val CONECTAR = "Conectar"

    private const val MAX_HISTORY = 24

    private val knownTabs = setOf(PEDAL, PRESETS, BIBLIOTECA, AFINADOR, AJUSTES)

    /** Itens da barra inteligente em cada estado de conexão. */
    fun navItems(connected: Boolean): List<String> = if (connected) {
        listOf(PEDAL, PRESETS, BIBLIOTECA, AFINADOR, AJUSTES)
    } else {
        listOf(CONECTAR, AFINADOR, AJUSTES)
    }

    /**
     * Aba interna válida para o estado atual. Conectar é o
     * nome da barra para a tela Pedal desconectada. Presets sem
     * conexão cai para Pedal. Biblioteca, Afinador e Ajustes
     * valem sempre. Nome desconhecido cai para Pedal.
     */
    fun sanitizeTab(tab: String, connected: Boolean): String = when {
        tab == CONECTAR -> PEDAL
        tab !in knownTabs -> PEDAL
        tab == PRESETS && !connected -> PEDAL
        else -> tab
    }

    /** A aba pode ser destino do voltar neste estado. */
    fun isReachable(tab: String, connected: Boolean): Boolean =
        tab in knownTabs && (connected || tab != PRESETS)

    /**
     * Histórico depois de sair de [current] para [next]:
     * guarda a aba atual uma vez, sem repetir a última entrada
     * e sem passar do teto. Trocar para a mesma aba não guarda
     * nada.
     */
    fun push(
        history: List<String>,
        current: String,
        next: String,
        connected: Boolean,
    ): List<String> {
        val from = sanitizeTab(current, connected)
        val to = sanitizeTab(next, connected)
        if (from == to) return sanitizeHistory(history, connected)
        val clean = sanitizeHistory(history, connected).toMutableList()
        if (clean.lastOrNull() != from) clean.add(from)
        while (clean.size > MAX_HISTORY) clean.removeAt(0)
        return clean
    }

    /**
     * Destino do voltar a partir de [current]: a entrada mais
     * recente do histórico que ainda existe neste estado e não
     * é a aba atual. Devolve o destino e o histórico restante
     * já saneado. Sem destino no histórico, volta para Pedal
     * quando a aba atual não é Pedal, e devolve nulo na tela
     * Pedal, que é o fim da pilha e fecha o app.
     */
    fun back(
        history: List<String>,
        current: String,
        connected: Boolean,
    ): Pair<String?, List<String>> {
        val here = sanitizeTab(current, connected)
        val rest = history.toMutableList()
        while (rest.isNotEmpty()) {
            val candidate = rest.removeAt(rest.lastIndex)
            if (candidate == here) continue
            if (!isReachable(candidate, connected)) continue
            return candidate to sanitizeHistory(rest, connected)
        }
        return if (here != PEDAL) {
            PEDAL to emptyList()
        } else {
            null to emptyList()
        }
    }

    /**
     * Histórico sem aba desconhecida, sem Presets guardado para
     * um voltar desconectado e sem repetição seguida.
     */
    fun sanitizeHistory(
        history: List<String>,
        connected: Boolean,
    ): List<String> {
        val clean = mutableListOf<String>()
        for (tab in history) {
            if (!isReachable(tab, connected)) continue
            if (clean.lastOrNull() == tab) continue
            clean.add(tab)
        }
        while (clean.size > MAX_HISTORY) clean.removeAt(0)
        return clean
    }
}
