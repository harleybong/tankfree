package app.tankfree

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captura global de queda Java e Kotlin.
 *
 * O relatório vai para arquivo interno com sincronização, e só
 * os metadados vão às preferências, antes de delegar ao tratador
 * anterior do Android. A guarda atômica impede loop se algo falhar
 * durante a própria captura. Queda nativa que aborta o processo
 * sem passar pela JVM não chega aqui, e o texto da versão diz isso.
 */
internal object CrashCapture {
    private const val PREFS = "tankfree"
    private const val STAGE_PREFS = "tankfree_etapas"
    private const val KEY_REPORT = "ultima_queda_texto"
    private const val KEY_WHEN = "ultima_queda_quando"
    private const val KEY_VERSION = "ultima_queda_versao"
    private const val KEY_STAGE = "ultima_queda_etapa"
    private const val KEY_LAST_STAGE = "ultima_etapa_conhecida"
    private const val KEY_BREADCRUMBS = "etapas_recentes"
    private const val REPORT_FILE = "ultima-queda.txt"
    private const val KEY_RENDER_WHEN = "falha_desenho_quando"
    private const val KEY_RENDER_STAGE = "falha_desenho_etapa"
    private const val RENDER_FILE = "falha-desenho.txt"

    data class SavedCrash(
        val report: String,
        val atMillis: Long,
        val version: String,
        val stage: String,
    )

    private val installed = AtomicBoolean(false)
    private val handling = AtomicBoolean(false)
    private val breadcrumbs = BreadcrumbRing()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var lastStage: String = ""

    fun install(context: Context) {
        appContext = context.applicationContext
        if (!installed.compareAndSet(false, true)) return
        restoreBreadcrumbs()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (handling.compareAndSet(false, true)) {
                try {
                    save(thread, error)
                } catch (_: Throwable) {
                    // Capturar nunca pode criar uma segunda queda
                    // nem esconder a primeira do Android.
                }
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    /**
     * Etapa leve e persistente. Chamadas são poucas e só em
     * fronteiras de fluxo, nunca a cada movimento do dedo.
     */
    fun breadcrumb(stage: String) {
        try {
            val clean = stage.replace(Regex("\\s+"), " ").trim().take(120)
            if (clean.isBlank() || clean == lastStage) return
            lastStage = clean
            val time = SimpleDateFormat("HH:mm:ss", Locale.US)
                .format(Date())
            breadcrumbs.add("$time $clean")
            val ctx = appContext ?: return
            // Arquivo pequeno e separado, gravado de forma
            // assíncrona: etapa de gesto nunca reescreve as
            // preferências principais nem trava a tela. Na queda
            // Java o relatório usa a cópia em memória.
            ctx.getSharedPreferences(STAGE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_STAGE, clean)
                .putString(
                    KEY_BREADCRUMBS,
                    breadcrumbs.snapshot().joinToString("\n"),
                )
                .apply()
        } catch (_: Throwable) {
            // Diagnóstico não pode derrubar o fluxo principal.
        }
    }

    fun saved(context: Context): SavedCrash? {
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fileReport = try {
            val file = File(ctx.filesDir, REPORT_FILE)
            if (file.isFile && file.length() in 1..2_000_000L) {
                file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
        val report = fileReport ?: prefs.safeString(KEY_REPORT, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return SavedCrash(
            report = report,
            atMillis = prefs.safeLong(KEY_WHEN, 0L).coerceAtLeast(0L),
            version = prefs.safeString(KEY_VERSION, "")?.take(40) ?: "",
            stage = prefs.safeString(KEY_STAGE, "")?.take(160) ?: "",
        )
    }

    fun hasSaved(context: Context): Boolean {
        val ctx = context.applicationContext
        return try {
            val file = File(ctx.filesDir, REPORT_FILE)
            (file.isFile && file.length() > 0L) ||
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .contains(KEY_REPORT)
        } catch (_: Throwable) {
            false
        }
    }

    fun clear(context: Context): Boolean {
        val ctx = context.applicationContext
        var ok = true
        try {
            val file = File(ctx.filesDir, REPORT_FILE)
            if (file.exists() && !file.delete()) ok = false
        } catch (_: Throwable) {
            ok = false
        }
        try {
            val removed = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_REPORT)
                .remove(KEY_WHEN)
                .remove(KEY_VERSION)
                .remove(KEY_STAGE)
                .commit()
            if (!removed) ok = false
        } catch (_: Throwable) {
            ok = false
        }
        return ok
    }


    /**
     * Falha de desenho gravada de forma síncrona, arquivo com
     * sincronização e preferências com commit, antes de qualquer
     * tela de segurança. Nada de agenda assíncrona que some se o
     * app fechar logo depois, que foi o diagnóstico vazio real.
     */
    fun saveRenderFailure(report: String, stage: String): Boolean {
        val ctx = appContext ?: return false
        var ok = true
        try {
            val file = File(ctx.filesDir, RENDER_FILE)
            FileOutputStream(file, false).use { out ->
                out.write(report.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
        } catch (_: Throwable) {
            ok = false
        }
        try {
            val committed = ctx.getSharedPreferences(
                PREFS,
                Context.MODE_PRIVATE,
            ).edit()
                .putLong(KEY_RENDER_WHEN, System.currentTimeMillis())
                .putString(KEY_RENDER_STAGE, stage.take(160))
                .commit()
            if (!committed) ok = false
        } catch (_: Throwable) {
            ok = false
        }
        return ok
    }

    fun renderFailure(context: Context): SavedCrash? {
        val ctx = context.applicationContext
        val report = try {
            val file = File(ctx.filesDir, RENDER_FILE)
            if (file.isFile && file.length() in 1..2_000_000L) {
                file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } ?: return null
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return SavedCrash(
            report = report,
            atMillis = prefs.safeLong(KEY_RENDER_WHEN, 0L).coerceAtLeast(0L),
            version = "",
            stage = prefs.safeString(KEY_RENDER_STAGE, "")?.take(160) ?: "",
        )
    }

    fun hasRenderFailure(context: Context): Boolean =
        renderFailure(context) != null

    fun clearRenderFailure(context: Context): Boolean {
        val ctx = context.applicationContext
        var ok = true
        try {
            val file = File(ctx.filesDir, RENDER_FILE)
            if (file.exists() && !file.delete()) ok = false
        } catch (_: Throwable) {
            ok = false
        }
        try {
            val removed = ctx.getSharedPreferences(
                PREFS,
                Context.MODE_PRIVATE,
            ).edit()
                .remove(KEY_RENDER_WHEN)
                .remove(KEY_RENDER_STAGE)
                .commit()
            if (!removed) ok = false
        } catch (_: Throwable) {
            ok = false
        }
        return ok
    }

    fun lastStage(): String = lastStage

    private fun restoreBreadcrumbs() {
        try {
            val ctx = appContext ?: return
            val prefs = ctx.getSharedPreferences(STAGE_PREFS, Context.MODE_PRIVATE)
            lastStage = prefs.safeString(KEY_LAST_STAGE, "")?.take(120) ?: ""
            val raw = prefs.safeString(KEY_BREADCRUMBS, "") ?: ""
            breadcrumbs.replaceAll(
                raw.lineSequence()
                    .map { it.trim().take(160) }
                    .filter { it.isNotBlank() }
                    .toList(),
            )
        } catch (_: Throwable) {
        }
    }

    private fun save(thread: Thread, error: Throwable) {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        val stage = lastStage.ifBlank { "não registrada" }
        val report = CrashReportFormat.format(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            atMillis = now,
            stage = stage,
            breadcrumbs = breadcrumbs.snapshot(),
            threadName = thread.name,
            error = error,
        )
        try {
            val file = File(ctx.filesDir, REPORT_FILE)
            FileOutputStream(file, false).use { out ->
                out.write(report.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
        } catch (_: Throwable) {
        }
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_REPORT)
                .putLong(KEY_WHEN, now)
                .putString(
                    KEY_VERSION,
                    "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                )
                .putString(KEY_STAGE, stage)
                .commit()
        } catch (_: Throwable) {
        }
    }
}
