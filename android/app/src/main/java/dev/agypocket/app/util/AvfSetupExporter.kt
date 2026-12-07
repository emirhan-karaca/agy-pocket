package dev.agypocket.app.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings

enum class TerminalEnvironment {
    AVF,
    TERMUX,
    NONE
}

data class AvfExportResult(
    val exportedFiles: List<String>,
    val terminalCommand: String,
    val environment: TerminalEnvironment
)

/**
 * Exports bundled setup files (`agy-setup.sh` + `agy-bridge-src.tgz`, plus optional
 * `agy-bridge-arm64`) into Android's public Downloads folder via MediaStore (zero runtime
 * storage permissions required on API 29+), and selects the exact command & launcher for either:
 *  - Android 15/16 AVF Linux Terminal (`/mnt/shared/agy-setup.sh`)
 *  - Termux on Xiaomi/Samsung/any ARM64 Android (`bash /sdcard/Download/agy-setup.sh`)
 */
object AvfSetupExporter {
    const val AVF_TERMINAL_PACKAGE = "com.android.virtualization.terminal"
    const val TERMUX_PACKAGE = "com.termux"

    const val AVF_SETUP_COMMAND = "bash /mnt/shared/agy-setup.sh"
    const val TERMUX_SETUP_COMMAND = "bash /sdcard/Download/agy-setup.sh"
    const val AVF_ANDROID_SDK_COMMAND = "bash /mnt/shared/agy-android-sdk.sh"
    const val TERMUX_ANDROID_SDK_COMMAND = "bash /sdcard/Download/agy-android-sdk.sh"

    // Use application/octet-stream so Android MediaStore does not append extra `.gz` extensions.
    private val BUNDLED_ASSETS = listOf(
        "agy-setup.sh",
        "agy-android-sdk.sh",
        "agy-bridge-src.tgz",
        "agy-bridge-arm64"
    )

    fun detectTerminalEnvironment(context: Context): TerminalEnvironment {
        val pm = context.packageManager
        return when {
            pm.getLaunchIntentForPackage(AVF_TERMINAL_PACKAGE) != null -> TerminalEnvironment.AVF
            pm.getLaunchIntentForPackage(TERMUX_PACKAGE) != null -> TerminalEnvironment.TERMUX
            else -> TerminalEnvironment.NONE
        }
    }

    fun recommendedCommand(env: TerminalEnvironment): String = when (env) {
        TerminalEnvironment.AVF -> AVF_SETUP_COMMAND
        TerminalEnvironment.TERMUX, TerminalEnvironment.NONE -> TERMUX_SETUP_COMMAND
    }

    fun recommendedAndroidSdkCommand(env: TerminalEnvironment): String = when (env) {
        TerminalEnvironment.AVF -> AVF_ANDROID_SDK_COMMAND
        TerminalEnvironment.TERMUX, TerminalEnvironment.NONE -> TERMUX_ANDROID_SDK_COMMAND
    }

    fun exportAndroidSdkScriptAndCopyCommand(context: Context): Result<String> {
        return try {
            val available = context.assets.list("")?.toSet().orEmpty()
            if ("agy-android-sdk.sh" in available) {
                writeAssetToDownloads(context, "agy-android-sdk.sh")
            }
            val cmd = recommendedAndroidSdkCommand(detectTerminalEnvironment(context))
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("AgyPocket Android SDK Setup", cmd))
            Result.success(cmd)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun exportToSharedDownloadsAndCopyCommand(context: Context): Result<AvfExportResult> {
        return try {
            val available = context.assets.list("")?.toSet().orEmpty()
            val exported = mutableListOf<String>()

            for (assetName in BUNDLED_ASSETS) {
                if (assetName !in available) continue
                writeAssetToDownloads(context, assetName)
                exported.add(assetName)
            }

            if (exported.isEmpty()) {
                return Result.failure(IllegalStateException("APK içinde kurulum varlıkları bulunamadı."))
            }

            val env = detectTerminalEnvironment(context)
            val cmd = recommendedCommand(env)
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("AgyPocket Setup", cmd))

            Result.success(
                AvfExportResult(
                    exportedFiles = exported,
                    terminalCommand = cmd,
                    environment = env
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun launchDetectedTerminal(context: Context): TerminalEnvironment {
        val env = detectTerminalEnvironment(context)
        val pkg = when (env) {
            TerminalEnvironment.AVF -> AVF_TERMINAL_PACKAGE
            TerminalEnvironment.TERMUX -> TERMUX_PACKAGE
            TerminalEnvironment.NONE -> return TerminalEnvironment.NONE
        }
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return TerminalEnvironment.NONE
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return env
    }

    fun openDeveloperOptions(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }

    private fun writeAssetToDownloads(context: Context, fileName: String) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        resolver.delete(
            collection,
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf(fileName)
        )

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Downloads klasörüne $fileName yazılamadı")

        resolver.openOutputStream(uri)?.use { out ->
            context.assets.open(fileName).use { input ->
                input.copyTo(out)
            }
        } ?: throw IllegalStateException("Çıkış akışı açılamadı: $fileName")

        val done = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        resolver.update(uri, done, null, null)
    }
}
