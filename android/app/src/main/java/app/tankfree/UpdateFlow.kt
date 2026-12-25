package app.tankfree

/**
 * Decisões puras do fluxo de atualização, testáveis fora do
 * aparelho. O APK baixado fica guardado com versão e tamanho:
 * se o processo morrer na tela de permissão do Android ou o
 * instalador não abrir, o botão Instalar continua visível nos
 * Ajustes e nada baixa de novo enquanto o arquivo estiver íntegro.
 */
object UpdateFlow {

    const val PROVIDER_AUTHORITY = "app.tankfree.fileprovider"

    enum class Pending { NONE, READY, STALE, BROKEN }

    fun assetNames(version: String): List<String> = listOf(
        "tonka-$version.apk",
        "tankfree-$version.apk",
    )

    fun isAssetName(name: String?, version: String): Boolean =
        name != null && name in assetNames(version)

    fun isNewer(current: String, latest: String): Boolean {
        val cur = current.trim().trimStart('v', 'V')
        val lat = latest.trim().trimStart('v', 'V')
        if (cur == lat) return false
        val curParts = cur.split("-", limit = 2)
        val latParts = lat.split("-", limit = 2)
        val cmp = compareNumeric(curParts[0], latParts[0])
        if (cmp != 0) return cmp < 0
        return curParts.size > 1 && latParts.size == 1
    }

    private fun compareNumeric(a: String, b: String): Int {
        val ap = a.split(".").map { it.toIntOrNull() ?: 0 }
        val bp = b.split(".").map { it.toIntOrNull() ?: 0 }
        val n = maxOf(ap.size, bp.size)
        for (i in 0 until n) {
            val d = (ap.getOrElse(i) { 0 }) - (bp.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun pendingState(
        pendingVersion: String?,
        currentVersion: String,
        fileExists: Boolean,
        fileSize: Long,
        expectedSize: Long,
    ): Pending {
        if (pendingVersion.isNullOrBlank()) return Pending.NONE
        if (!isNewer(currentVersion, pendingVersion)) {
            return Pending.STALE
        }
        if (!fileExists || fileSize <= 0L) return Pending.BROKEN
        if (expectedSize > 0L && fileSize != expectedSize) {
            return Pending.BROKEN
        }
        return Pending.READY
    }
}
