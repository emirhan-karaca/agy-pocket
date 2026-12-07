package dev.agypocket.app.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.agypocket.app.AgyPocketApp

/**
 * Handles 1-tap Approve / Deny actions triggered directly from Android's notification shade
 * without forcing the user to reopen the app.
 */
class PermissionActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESPOND_PERMISSION) return

        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val optionId = intent.getStringExtra(EXTRA_OPTION_ID) ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        val app = context.applicationContext as? AgyPocketApp
        app?.repository?.respondToPermission(requestId, optionId)

        if (notificationId >= 0) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.cancel(notificationId)
        }
    }

    companion object {
        const val ACTION_RESPOND_PERMISSION = "dev.agypocket.app.action.RESPOND_PERMISSION"
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_OPTION_ID = "extra_option_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

        fun buildPendingIntent(
            context: Context,
            requestId: String,
            optionId: String,
            notificationId: Int,
            reqCode: Int
        ): PendingIntent {
            val intent = Intent(context, PermissionActionReceiver::class.java).apply {
                action = ACTION_RESPOND_PERMISSION
                putExtra(EXTRA_REQUEST_ID, requestId)
                putExtra(EXTRA_OPTION_ID, optionId)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
