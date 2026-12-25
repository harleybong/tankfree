package app.tankfree

import android.app.Application

/** Instala a captura de queda antes de qualquer tela abrir. */
class TonkaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            CrashCapture.install(this)
            CrashCapture.breadcrumb("abertura do processo")
        } catch (_: Throwable) {
            // Diagnóstico nunca impede o app de abrir.
        }
    }
}
