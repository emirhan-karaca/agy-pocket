package dev.agypocket.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

data class AppPermissionSnapshot(
    val allFilesAccess: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val installPackagesGranted: Boolean,
    val notificationsGranted: Boolean,
    val microphoneGranted: Boolean,
    val cameraGranted: Boolean,
    val mediaGranted: Boolean,
    val missingRuntimePermissions: List<String>
) {
    val allGranted: Boolean
        get() = allFilesAccess &&
            ignoringBatteryOptimizations &&
            installPackagesGranted &&
            notificationsGranted &&
            microphoneGranted &&
            cameraGranted &&
            mediaGranted

    val grantedCount: Int
        get() = listOf(
            allFilesAccess,
            ignoringBatteryOptimizations,
            installPackagesGranted,
            notificationsGranted,
            microphoneGranted,
            cameraGranted,
            mediaGranted
        ).count { it }

    val totalCount: Int = 7
}

object AppPermissionsHelper {

    fun inspect(context: Context): AppPermissionSnapshot {
        val allFiles = hasAllFilesAccess(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(context.packageName)
        val installPackages = ApkInstaller.canInstallPackages(context)

        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val microphone = isGranted(context, Manifest.permission.RECORD_AUDIO)
        val camera = isGranted(context, Manifest.permission.CAMERA)
        val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(context, Manifest.permission.READ_MEDIA_IMAGES) &&
                isGranted(context, Manifest.permission.READ_MEDIA_VIDEO) &&
                isGranted(context, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        val missing = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifications) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (!microphone) add(Manifest.permission.RECORD_AUDIO)
            if (!camera) add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (!isGranted(context, Manifest.permission.READ_MEDIA_IMAGES)) {
                    add(Manifest.permission.READ_MEDIA_IMAGES)
                }
                if (!isGranted(context, Manifest.permission.READ_MEDIA_VIDEO)) {
                    add(Manifest.permission.READ_MEDIA_VIDEO)
                }
                if (!isGranted(context, Manifest.permission.READ_MEDIA_AUDIO)) {
                    add(Manifest.permission.READ_MEDIA_AUDIO)
                }
            } else {
                if (!isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE)) {
                    add(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
                if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q &&
                    !isGranted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                ) {
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        }

        return AppPermissionSnapshot(
            allFilesAccess = allFiles,
            ignoringBatteryOptimizations = ignoringBattery,
            installPackagesGranted = installPackages,
            notificationsGranted = notifications,
            microphoneGranted = microphone,
            cameraGranted = camera,
            mediaGranted = media,
            missingRuntimePermissions = missing
        )
    }

    fun hasAllFilesAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            isGranted(context, Manifest.permission.READ_EXTERNAL_STORAGE) &&
                isGranted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

    fun openAllFilesAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val perApp = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            val launched = runCatching { context.startActivity(perApp) }.isSuccess
            if (!launched) {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }.onFailure {
                    openAppDetailsSettings(context)
                }
            }
        } else {
            openAppDetailsSettings(context)
        }
    }

    @SuppressLint("BatteryLife")
    fun openBatteryExemptionSettings(context: Context) {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    fun openInstallPackagesSettings(context: Context) {
        ApkInstaller.openInstallPermissionSettings(context)
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun findActivity(context: Context): Activity? {
        var cur: Context? = context
        while (cur is ContextWrapper) {
            if (cur is Activity) return cur
            cur = cur.baseContext
        }
        return null
    }

    fun shouldShowRationale(context: Context, permission: String): Boolean {
        val activity = findActivity(context) ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
    }

    /**
     * Call inside a permission denial callback to determine whether Android permanently blocked
     * the system prompt ("Don't ask again") so the UI can guide the user to App Details Settings.
     */
    fun isPermanentlyDeniedAfterResult(context: Context, permission: String): Boolean {
        if (isGranted(context, permission)) return false
        val activity = findActivity(context) ?: return false
        return !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
    }

    fun isPermissionGranted(context: Context, permission: String): Boolean =
        isGranted(context, permission)

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
