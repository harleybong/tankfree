package app.tankfree

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import java.io.File

/**
 * Abre o instalador do sistema para o APK baixado da release.
 * Sem root não há instalação silenciosa: o Android pede sempre a
 * confirmação de quem usa.
 *
 * Padrão provado do PairFree: o URI vai também no ClipData do
 * intent, porque só a bandeira de concessão não atravessa para o
 * processo do instalador em vários aparelhos, e aí o instalador
 * abre sem conseguir ler o arquivo. Concessão explícita para cada
 * instalador candidato entra junto.
 *
 * Nenhuma falha é engolida: permissão e instalador devolvem o
 * motivo para a tela mostrar com tentar de novo, e o APK baixado
 * continua guardado com botão Instalar visível nos Ajustes.
 */
object ApkInstaller {

    fun canInstall(activity: Activity): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            activity.packageManager.canRequestPackageInstalls()

    /** Tela do Android para permitir instalar a partir do Tonka. */
    fun requestPermission(activity: Activity): String? {
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${activity.packageName}")
            },
            Intent(Settings.ACTION_SECURITY_SETTINGS),
        )
        var lastError: String? = null
        for (intent in intents) {
            try {
                activity.startActivity(intent)
                return null
            } catch (e: Exception) {
                lastError = e.message
            }
        }
        return lastError ?: "sem tela de permissão"
    }

    /** Null se o instalador abriu, motivo em português se não. */
    fun installApk(activity: Activity, file: File): String? {
        if (!file.isFile || file.length() <= 0L) {
            return "O arquivo baixado sumiu ou ficou vazio."
        }
        val archive = try {
            @Suppress("DEPRECATION")
            activity.packageManager.getPackageArchiveInfo(file.path, 0)
        } catch (e: Exception) {
            null
        } ?: return "O arquivo baixado não é um APK válido."
        if (archive.packageName != activity.packageName) {
            return "O APK baixado é de outro aplicativo."
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode.toLong()
        }
        if (archiveCode <= BuildConfig.VERSION_CODE.toLong()) {
            return "O APK baixado não é mais novo que a versão instalada."
        }
        val signatureError = signatureError(activity, file)
        if (signatureError != null) return signatureError
        if (!canInstall(activity)) {
            return "Falta permitir instalar apps desta fonte."
        }
        return try {
            val uri = Uri.parse(
                "content://${UpdateFlow.PROVIDER_AUTHORITY}/update/${file.name}"
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newUri(
                    activity.contentResolver, file.name, uri
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val provider = activity.packageManager.resolveContentProvider(
                UpdateFlow.PROVIDER_AUTHORITY, 0
            )
            if (provider == null || provider.packageName != activity.packageName) {
                return "O provedor do APK baixado não foi encontrado."
            }
            // Visibilidade de pacotes pode esconder o instalador
            // da consulta mesmo ele existindo. Como Sonin e Riva,
            // a consulta serve só para concessão explícita e
            // nunca bloqueia abrir o instalador.
            val targets = activity.packageManager
                .queryIntentActivities(intent, 0)
            for (target in targets) {
                try {
                    activity.grantUriPermission(
                        target.activityInfo.packageName,
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: Exception) {
                }
            }
            activity.startActivity(intent)
            null
        } catch (e: Exception) {
            e.message ?: "O instalador do Android não abriu."
        }
    }

    private fun signatureError(activity: Activity, file: File): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val archive = activity.packageManager
                .getPackageArchiveInfo(file.path, flags)
                ?: return "O arquivo baixado não é um APK válido."
            val installed = activity.packageManager
                .getPackageInfo(activity.packageName, flags)
            fun digests(info: android.content.pm.PackageInfo): Set<String> {
                val signing = info.signingInfo ?: return emptySet()
                val certs = if (signing.hasMultipleSigners()) {
                    signing.apkContentsSigners
                } else {
                    signing.signingCertificateHistory
                }
                return certs.orEmpty().map { cert ->
                    MessageDigest.getInstance("SHA-256")
                        .digest(cert.toByteArray())
                        .joinToString("") { "%02x".format(it) }
                }.toSet()
            }
            val archiveDigests = digests(archive)
            val installedDigests = digests(installed)
            if (archiveDigests.isEmpty() || installedDigests.isEmpty() ||
                archiveDigests.intersect(installedDigests).isEmpty()
            ) {
                "A assinatura do APK baixado não confere com a do Tonka instalado."
            } else {
                null
            }
        } catch (e: Exception) {
            "Não consegui conferir a assinatura do APK baixado: ${e.message}"
        }
    }
}
