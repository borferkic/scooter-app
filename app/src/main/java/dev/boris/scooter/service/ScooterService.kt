package dev.boris.scooter.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import dev.boris.scooter.R
import dev.boris.scooter.ScooterApp
import dev.boris.scooter.ble.ConnectionState
import dev.boris.scooter.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Mantiene viva la conexión con la pantalla apagada o la app en segundo plano.
 * Muestra una notificación fija mientras está conectado y se cierra solo al desconectar.
 */
class ScooterService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var started = false
    private var seenActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repo = (application as ScooterApp).repository
        if (intent?.action == ACTION_DISCONNECT) {
            repo.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        startForeground(NOTIFICATION_ID, notification(connected = false), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (!started) {
            started = true
            scope.launch {
                combine(repo.active, repo.connection.state) { active, st -> active to st }.collect { (active, st) ->
                    if (active) seenActive = true
                    // Se ignora un "inactivo" previo al primer "activo": el estado puede llegar con retraso.
                    if (!active && seenActive) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else if (active) {
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIFICATION_ID, notification(connected = st == ConnectionState.Ready))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(connected: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnect = PendingIntent.getService(
            this, 1, Intent(this, ScooterService::class.java).setAction(ACTION_DISCONNECT), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(if (connected) R.string.notif_connected else R.string.notif_connecting))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notification), getString(R.string.notif_disconnect), disconnect).build())
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "connection"
        const val NOTIFICATION_ID = 1
        const val ACTION_DISCONNECT = "dev.boris.scooter.DISCONNECT"
    }
}
