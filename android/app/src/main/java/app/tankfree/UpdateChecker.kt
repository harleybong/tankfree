package app.tankfree

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização automática pelo GitHub desde a primeira versão, no
 * mesmo padrão do Recomp Save Sync: consulta a última release do
 * próprio repositório pela API pública, compara com a versão
 * instalada e, havendo nova, baixa o APK e abre o instalador do
 * sistema. Sem root não há instalação silenciosa.
 *
 * A rede aqui é a única saída do app e só acontece na verificação de atualização.
 */
object UpdateChecker {

    // Repositório do projeto. Confirmar o nome ao criar o repositório.
    private const val REPO = "harleybong/tankfree"
    private const val LATEST_URL =
        "https://api.github.com/repos/$REPO/releases/latest"
    private const val PREF_LAST_CHECK = "last_update_check"

    data class Release(
        val tag: String,
        val version: String,
        val apkUrl: String?,
        val apkName: String?,
        val apkSize: Long,
        val notes: String?,
    )

    fun latest(): Release? {
        return try {
            val c = URL(LATEST_URL).openConnection() as HttpURLConnection
            c.requestMethod = "GET"
            c.instanceFollowRedirects = true
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty(
                "User-Agent", "Tonka/${BuildConfig.VERSION_NAME} (Android)"
            )
            if (c.responseCode != 200) {
                c.disconnect()
                return null
            }
            val body = c.inputStream.use { input ->
                val limit = 512 * 1024
                val buffer = ByteArray(limit + 1)
                var total = 0
                while (total <= limit) {
                    val read = input.read(buffer, total, buffer.size - total)
                    if (read < 0) break
                    total += read
                }
                if (total > limit) return null
                String(buffer, 0, total, Charsets.UTF_8)
            }
            c.disconnect()
            val root = JSONObject(body)
            val tag = root.optString("tag_name").takeIf { it.isNotBlank() }
                ?: return null
            val version = tag.trimStart('v', 'V')
            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize = 0L
            val assets = root.optJSONArray("assets")
            if (assets != null) {
                // Asset exato da versão primeiro: pegar o primeiro
                // .apk qualquer pode baixar arquivo errado se a
                // release um dia tiver mais de um. O padrão antigo
                // tankfree-versão.apk é aceito como segunda opção,
                // para release publicada antes da renomeação para
                // Tonka continuar instalável pelo atualizador.
                val wanted = listOf(
                    "tonka-$version.apk",
                    "tankfree-$version.apk",
                )
                var fallback: JSONObject? = null
                for (candidate in wanted) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        if (a.optString("name") == candidate) {
                            fallback = a
                            break
                        }
                    }
                    if (fallback != null) break
                }
                if (fallback != null) {
                    apkName = fallback.optString("name")
                        .takeIf { it.isNotBlank() }
                    apkUrl = fallback.optString("browser_download_url")
                        .takeIf { it.startsWith("https://") }
                    apkSize = fallback.optLong("size", 0L)
                }
            }
            Release(
                tag = tag,
                version = version,
                apkUrl = apkUrl,
                apkName = apkName,
                apkSize = apkSize,
                notes = root.optString("body").takeIf { it.isNotBlank() },
            )
        } catch (_: Exception) {
            null
        }
    }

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

    /**
     * Baixa o APK da release com progresso. Erro sobe com motivo
     * em português, nada é engolido: quem chama mostra e oferece
     * tentar de novo. Arquivo parcial nunca vira instalável.
     */
    fun downloadApk(
        ctx: Context,
        release: Release,
        onProgress: (Int?) -> Unit,
    ): File {
        val url = release.apkUrl
            ?: throw IOException("A versão nova não trouxe APK para baixar.")
        val wantedName = "tonka-${release.version}.apk"
        val legacyName = "tankfree-${release.version}.apk"
        val name = release.apkName
            ?.takeIf { it == wantedName || it == legacyName }
            ?: wantedName
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val partial = File(dir, "$name.part")
        val out = File(dir, name)
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            // O GitHub responde 302 para o armazenamento do asset:
            // seguir o redirecionamento explicitamente, igual ao
            // PairFree, sem depender do padrão da plataforma.
            c.instanceFollowRedirects = true
            c.connectTimeout = 15_000
            c.readTimeout = 120_000
            c.setRequestProperty(
                "User-Agent", "Tonka/${BuildConfig.VERSION_NAME} (Android)"
            )
            if (c.responseCode !in 200..299) {
                throw IOException(
                    "O GitHub respondeu ${c.responseCode} ao baixar a atualização."
                )
            }
            val total = if (release.apkSize > 0) release.apkSize
                else c.contentLengthLong
            var copied = 0L
            var shown: Int? = null
            onProgress(null)
            c.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (copied + read > 64L * 1024L * 1024L) {
                            throw IOException("O download passou do tamanho esperado.")
                        }
                        output.write(buffer, 0, read)
                        copied += read
                        val percent = if (total > 0) {
                            ((copied * 100) / total).toInt().coerceIn(0, 100)
                        } else {
                            null
                        }
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            if (copied <= 0L) {
                throw IOException("O download veio vazio.")
            }
            if (release.apkSize > 0 && copied != release.apkSize) {
                throw IOException(
                    "O download parou no meio: $copied de ${release.apkSize} bytes."
                )
            }
            if (out.exists() && !out.delete()) {
                throw IOException("Não consegui substituir o download antigo.")
            }
            if (!partial.renameTo(out)) {
                throw IOException("Não consegui concluir o download.")
            }
            return out
        } catch (e: IOException) {
            partial.delete()
            throw e
        } catch (e: Exception) {
            partial.delete()
            throw IOException(e.message ?: "Falha de rede ao baixar.", e)
        } finally {
            c.disconnect()
        }
    }

    fun checkedToday(ctx: Context): Boolean {
        val last = ctx.getSharedPreferences("tankfree", Context.MODE_PRIVATE)
            .safeLong(PREF_LAST_CHECK, 0L)
        return last > 0L && System.currentTimeMillis() - last < 24L * 60 * 60 * 1000
    }

    fun markChecked(ctx: Context) {
        ctx.getSharedPreferences("tankfree", Context.MODE_PRIVATE).edit()
            .putLong(PREF_LAST_CHECK, System.currentTimeMillis()).apply()
    }
}
