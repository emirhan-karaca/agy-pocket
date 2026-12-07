package dev.agypocket.app.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Installs locally built or bridge-downloaded `.apk` files directly on the device
 * via Android's standard PackageInstaller (`FileProvider` + `ACTION_VIEW`).
 */
object ApkInstaller {

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launched = runCatching { context.startActivity(intent) }.isSuccess
            if (!launched) {
                AppPermissionsHelper.openAppDetailsSettings(context)
            }
        } else {
            AppPermissionsHelper.openAppDetailsSettings(context)
        }
    }

    fun installApk(context: Context, apkFile: File): Result<Unit> {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return Result.failure(IllegalArgumentException("Geçerli bir APK dosyası bulunamadı."))
        }
        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context)
            return Result.failure(
                IllegalStateException(
                    "Önce açılan ekrandan 'Bilinmeyen uygulamaları yükle' iznini verin, sonra tekrar Kur'a dokunun."
                )
            )
        }

        return runCatching {
            val apkCacheDir = File(context.cacheDir, "apks").apply { mkdirs() }
            val canonicalCache = apkCacheDir.canonicalFile
            val canonicalInput = apkFile.canonicalFile
            val target = if (canonicalInput.path.startsWith(canonicalCache.path)) {
                canonicalInput
            } else {
                val safeName = apkFile.name
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
                val staged = File(apkCacheDir, safeName)
                apkFile.copyTo(staged, overwrite = true)
                staged
            }

            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, target)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
