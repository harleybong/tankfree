package app.tankfree

import android.app.Application

/** Instala a captura de queda antes de qualquer tela abrir. */
class TankFreeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashCapture.install(this)
        CrashCapture.breadcrumb("abertura do processo")
    }
}
