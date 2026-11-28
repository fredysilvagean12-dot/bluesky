package com.bluesky.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/**
 * BlueSkyGuardService
 *
 * Servicio en primer plano (foreground service) que mantiene la protección
 * Bluetooth de BlueSky activa mientras la app está en ejecución.
 *
 * Paquete: com.bluesky.android (igual que MainActivity y el namespace del
 * AndroidManifest). Compatible con Android 10 (API 29) y superiores.
 *
 * En Android 10+ no se puede iniciar un foreground service sin un canal de
 * notificación (API 26+); en Android 14 (API 34) además se exige declarar el
 * `foregroundServiceType`. Aquí se usa `connectedDevice`, adecuado para un
 * servicio de vigilancia Bluetooth, y se pasa el tipo explícitamente a
 * `startForeground`.
 */
class BlueSkyGuardService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )
        // Si el sistema mata el proceso, intenta recrear el servicio.
        return START_STICKY
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "BlueSky Guard",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Estado de la protección Bluetooth de BlueSky"
            setShowBadge(false)
        }

        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("BlueSky Guard activo")
            .setContentText("Vigilando el entorno Bluetooth")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "bluesky_guard"
        private const val NOTIFICATION_ID = 1001
    }
}
