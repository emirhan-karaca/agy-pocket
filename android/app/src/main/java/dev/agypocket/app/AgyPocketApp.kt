package dev.agypocket.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import dev.agypocket.app.data.repository.AgentRepository
import dev.agypocket.app.data.storage.SecureStore

class AgyPocketApp : Application() {

    lateinit var secureStore: SecureStore
        private set

    lateinit var repository: AgentRepository
        private set

    override fun onCreate() {
        super.onCreate()
        secureStore = SecureStore(this)
        repository = AgentRepository(this, secureStore)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)

            val serviceChannel = NotificationChannel(
                CHANNEL_SERVICE,
                getString(R.string.channel_service_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_service_desc)
                setShowBadge(false)
            }

            val permChannel = NotificationChannel(
                CHANNEL_PERMISSION,
                getString(R.string.channel_permission_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_permission_desc)
                enableVibration(true)
            }

            nm.createNotificationChannel(serviceChannel)
            nm.createNotificationChannel(permChannel)
        }
    }

    companion object {
        const val CHANNEL_SERVICE = "agypocket_bridge_service"
        const val CHANNEL_PERMISSION = "agypocket_permission_alerts"
    }
}
