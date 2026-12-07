package dev.agypocket.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.agypocket.app.AgyPocketApp
import dev.agypocket.app.MainActivity
import dev.agypocket.app.R
import dev.agypocket.app.data.model.ConnectionStatus
import dev.agypocket.app.data.model.PendingPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping the WebSocket connection to AVF Debian VM (`agy-bridge`) alive
 * while the user switches apps or locks the screen, and posting 1-tap Approve/Deny notifications
 * for incoming ACP `session/request_permission` requests.
 */
class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifiedPermissionIds = mutableSetOf<String>()
    private var observerJob: kotlinx.coroutines.Job? = null
    private var lastNotificationText: String? = null
    private var turnWakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as AgyPocketApp).repository.disconnect()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val initialNotification = buildServiceNotification("AVF köprüsüne bağlanılıyor...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_SERVICE,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID_SERVICE, initialNotification)
        }

        val repo = (application as AgyPocketApp).repository
        repo.connectIfConfigured()

        observeRepository()
        return START_STICKY
    }

    private fun observeRepository() {
        if (observerJob?.isActive == true) return
        val repo = (application as AgyPocketApp).repository
        val nm = getSystemService(NotificationManager::class.java)

        observerJob = serviceScope.launch {
            combine(
                repo.connectionStatus,
                repo.isTurnActive,
                repo.pendingPermissions
            ) { status, turnActive, perms ->
                Triple(status, turnActive, perms)
            }.collect { (status, turnActive, perms) ->
                val text = when {
                    perms.isNotEmpty() -> "Onay bekleniyor: ${perms.first().title}"
                    status == ConnectionStatus.CONNECTED && turnActive -> "Antigravity görevi çalışıyor"
                    status == ConnectionStatus.CONNECTED -> "Köprü bağlı"
                    status == ConnectionStatus.RECONNECTING -> "Yeniden bağlanıyor"
                    status == ConnectionStatus.AUTH_ERROR -> "Eşleştirme anahtarı geçersiz"
                    else -> "Bağlanıyor"
                }
                if (text != lastNotificationText) {
                    lastNotificationText = text
                    nm.notify(NOTIFICATION_ID_SERVICE, buildServiceNotification(text))
                }
                updateTurnWakeLock(active = status == ConnectionStatus.CONNECTED && turnActive)

                // Post high-priority actionable notifications for any new pending permissions
                val activeIds = perms.map { it.requestId }.toSet()
                val stale = notifiedPermissionIds - activeIds
                stale.forEach { oldId ->
                    nm.cancel(permissionNotificationId(oldId))
                    notifiedPermissionIds.remove(oldId)
                }

                perms.forEach { perm ->
                    if (notifiedPermissionIds.add(perm.requestId)) {
                        nm.notify(
                            permissionNotificationId(perm.requestId),
                            buildPermissionNotification(perm)
                        )
                    }
                }
            }
        }
    }

    private fun buildServiceNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AgentForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, AgyPocketApp.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_agy)
            .setContentTitle("AgyPocket · AVF Ajan Köprüsü")
            .setContentText(contentText)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, "Bağlantıyı Kes", stopPending)
            .build()
    }

    private fun buildPermissionNotification(perm: PendingPermission): Notification {
        val notifId = permissionNotificationId(perm.requestId)
        val allowOption = perm.options.firstOrNull {
            it.kind.contains("allow", ignoreCase = true)
        }?.optionId ?: "allow_once"
        val denyOption = perm.options.firstOrNull {
            it.kind.contains("reject", ignoreCase = true) || it.kind.contains("deny", ignoreCase = true)
        }?.optionId ?: "reject_once"

        val approvePending = PermissionActionReceiver.buildPendingIntent(
            context = this,
            requestId = perm.requestId,
            optionId = allowOption,
            notificationId = notifId,
            reqCode = notifId * 2
        )
        val denyPending = PermissionActionReceiver.buildPendingIntent(
            context = this,
            requestId = perm.requestId,
            optionId = denyOption,
            notificationId = notifId,
            reqCode = notifId * 2 + 1
        )

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = perm.commandPreview?.take(220) ?: perm.title

        return NotificationCompat.Builder(this, AgyPocketApp.CHANNEL_PERMISSION)
            .setSmallIcon(R.drawable.ic_stat_agy)
            .setContentTitle("İzin Onayı: ${perm.title}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .addAction(0, "Onayla", approvePending)
            .addAction(0, "Reddet", denyPending)
            .build()
    }

    private fun updateTurnWakeLock(active: Boolean) {
        if (active) {
            val lock = turnWakeLock ?: run {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AgyPocket::AgentTurnLock").apply {
                    setReferenceCounted(false)
                    turnWakeLock = this
                }
            }
            if (!lock.isHeld) {
                runCatching { lock.acquire(30 * 60 * 1000L) }
            }
        } else {
            turnWakeLock?.let { lock ->
                if (lock.isHeld) {
                    runCatching { lock.release() }
                }
            }
        }
    }

    override fun onDestroy() {
        updateTurnWakeLock(false)
        turnWakeLock = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "dev.agypocket.app.action.START_SERVICE"
        const val ACTION_STOP = "dev.agypocket.app.action.STOP_SERVICE"
        private const val NOTIFICATION_ID_SERVICE = 1001

        fun permissionNotificationId(requestId: String): Int =
            2000 + (requestId.hashCode() and 0x0FFF)

        fun start(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
