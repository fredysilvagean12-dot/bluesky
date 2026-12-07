package com.bluesky.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
 *
 * Robustez / nunca congelarse:
 * - `startForeground`, la creación del canal y el registro de receivers van
 *   dentro de try-catch. Si Android 14 exige un permiso Bluetooth de runtime
 *   (BLUETOOTH_CONNECT) que no está concedido, se captura SecurityException y
 *   el servicio se detiene limpiamente en vez de crashear.
 * - CUALQUIER acceso a BluetoothAdapter va dentro de try-catch Y antes se
 *   verifica que la app tiene permiso:
 *     * Android 12+ (API 31+): BLUETOOTH_CONNECT
 *     * Android 10-11 (API 29-30): BLUETOOTH
 * - La lectura de dispositivos (p.ej. bondedDevices) se hace siempre en
 *   try-catch y con permiso verificado previamente (ver MainActivity).
 *
 * Historial de intrusos:
 * - Mientras el escudo está activo, se escuchan eventos Bluetooth
 *   (ACL_CONNECTED / FOUND). Cualquier dispositivo que no esté en la
 *   whitelist (SharedPreferences) genera una entrada en el historial de
 *   intrusos, que MainActivity muestra. Todo en try-catch.
 */
class BlueSkyGuardService : Service() {

    private var receiverRegistered = false

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Nunca propagar nada: el historial no debe tumbar el servicio.
            try {
                handleBluetoothEvent(context, intent)
            } catch (t: Throwable) {
                // ignorar
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            createNotificationChannel()
        } catch (t: Throwable) {
            // ignorar: si el canal falla, igual intentaremos startForeground
        }
        try {
            createIntrusionNotificationChannel()
        } catch (t: Throwable) {
            // ignorar: las notificaciones de intruso se intentarán al igual
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Verificar Bluetooth sin leer dispositivos, todo en try-catch.
        val btOk = try { isBluetoothEnabledSafe(this) } catch (t: Throwable) { false }

        // startForeground siempre en try-catch (SecurityException en Android 14
        // si falta BLUETOOTH_CONNECT; ForegroundServiceStartNotAllowedException…)
        safeStartForeground(
            if (btOk) "Vigilando el entorno Bluetooth" else "Bluetooth desactivado"
        )

        registerBluetoothReceiver()

        // Si el sistema mata el proceso, intenta recrear el servicio.
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterBluetoothReceiver()
        super.onDestroy()
    }

    // =====================================================================
    // Foreground service seguro
    // =====================================================================
    private fun safeStartForeground(contentText: String) {
        try {
            val notification = buildNotification(contentText)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            // p.ej. SecurityException (Android 14 sin BLUETOOTH_CONNECT),
            // ForegroundServiceStartNotAllowedException, IllegalStateException…
            try { stopSelf() } catch (t2: Throwable) { /* ignorar */ }
        }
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
        manager?.createNotificationChannel(channel)
    }

    private fun buildNotification(contentText: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("BlueSky Guard activo")
            .setContentText(contentText)
            // Ícono de la app en la barra de estado (no un ícono genérico del sistema).
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    // Canal de notificaciones de intrusos: importancia alta -> heads-up en la
    // parte superior de la pantalla, con sonido y vibración del sistema según
    // el perfil de volumen del usuario (sonido, vibración o silencio).
    private fun createIntrusionNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val channel = NotificationChannel(
                INTRUSION_CHANNEL_ID,
                "BlueSky Intrusos",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificaciones de dispositivos Bluetooth detectados"
                enableLights(true)
                enableVibration(true)
                setShowBadge(false)
            }
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.createNotificationChannel(channel)
        } catch (t: Throwable) {
            // ignorar
        }
    }

    // Lanza una notificación heads-up indicando qué dispositivo intenta
    // conectarse / ha sido detectado, usando sonido y vibración predeterminados
    // del sistema según el perfil de volumen actual del usuario.
    private fun showIntrusionNotification(context: Context, name: String, address: String, action: String) {
        try {
            createIntrusionNotificationChannel()
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                INTRUSION_NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = Notification.Builder(context, INTRUSION_CHANNEL_ID)
                .setContentTitle("Dispositivo Bluetooth detectado")
                .setContentText("$name ($address): $action")
                .setSubText("No está en dispositivos de confianza")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH)
                .setCategory(Notification.CATEGORY_ALARM)
                .setDefaults(Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE)
                .setContentIntent(pending)
            val mgr = context.getSystemService(NotificationManager::class.java)
            mgr?.notify(INTRUSION_NOTIFICATION_ID, builder.build())
        } catch (t: Throwable) {
            // ignorar: no debe tumbar el servicio
        }
    }

    // =====================================================================
    // Receiver Bluetooth -> historial de intrusos (todo en try-catch)
    // =====================================================================
    private fun registerBluetoothReceiver() {
        if (receiverRegistered) return
        try {
            val filter = IntentFilter()
            filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            filter.addAction(BluetoothDevice.ACTION_FOUND)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(bluetoothReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(bluetoothReceiver, filter)
            }
            receiverRegistered = true
        } catch (t: Throwable) {
            // ignorar: sin receiver, el escudo sigue en primer plano
        }
    }

    private fun unregisterBluetoothReceiver() {
        if (!receiverRegistered) return
        try {
            unregisterReceiver(bluetoothReceiver)
        } catch (t: Throwable) {
            // ignorar
        } finally {
            receiverRegistered = false
        }
    }

    private fun handleBluetoothEvent(context: Context, intent: Intent) {
        val device: BluetoothDevice? = try {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) as? BluetoothDevice
        } catch (t: Throwable) { null }
        if (device == null) return

        // Verificar permiso ANTES de leer datos del dispositivo; leerlos
        // siempre dentro de try-catch. Requiere BLUETOOTH_CONNECT (Android 12+)
        // o BLUETOOTH (Android 10-11).
        if (!hasBluetoothPermission(context)) return

        val address = try { device.address ?: "" } catch (t: Throwable) { "" }
        val name = try { device.name ?: "Dispositivo desconocido" } catch (t: Throwable) {
            "Dispositivo desconocido"
        }

        val prefs = prefs(context)

        // Solo registrar intrusos con el escudo activado.
        val shieldOn = try { prefs.getBoolean(KEY_SHIELD_ACTIVE, false) } catch (t: Throwable) { false }
        if (!shieldOn) return

        // Dispositivos en la whitelist no son intrusos.
        if (address.isNotBlank() && isWhitelisted(prefs, address)) return

        val action = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> "conexión Bluetooth"
            BluetoothDevice.ACTION_FOUND -> "dispositivo detectado"
            else -> "evento Bluetooth"
        }
        val time = try {
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        } catch (t: Throwable) { "" }

        val shownName = if (name.isBlank()) "Dispositivo desconocido" else name
        val shownAddr = if (address.isBlank()) "?" else address
        recordIntrusion(context, "$time - $shownName ($shownAddr): $action - no está en dispositivos de confianza")
        showIntrusionNotification(context, shownName, shownAddr, action)
    }

    // =====================================================================
    // BluetoothAdapter: SIEMPRE try-catch + verificación de permiso previa
    // =====================================================================
    private fun safeBluetoothAdapter(context: Context): BluetoothAdapter? {
        if (!hasBluetoothPermission(context)) return null
        return try {
            // acceso a BluetoothAdapter dentro de try-catch
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            manager?.adapter
        } catch (t: Throwable) {
            null
        }
    }

    private fun isBluetoothEnabledSafe(context: Context): Boolean {
        return try {
            safeBluetoothAdapter(context)?.isEnabled == true
        } catch (t: Throwable) {
            false
        }
    }

    // =====================================================================
    // Permiso Bluetooth: Android 12+ BLUETOOTH_CONNECT / Android 10-11 BLUETOOTH
    // =====================================================================
    private fun hasBluetoothPermission(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                context.checkSelfPermission(Manifest.permission.BLUETOOTH) ==
                    PackageManager.PERMISSION_GRANTED
            }
        } catch (t: Throwable) {
            false
        }
    }

    // =====================================================================
    // SharedPreferences compartidas con MainActivity
    // =====================================================================
    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun isWhitelisted(prefs: SharedPreferences, address: String): Boolean {
        return try {
            val set = prefs.getStringSet(KEY_WHITELIST, emptySet()) ?: emptySet()
            set.contains(address)
        } catch (t: Throwable) { false }
    }

    companion object {
        // Notificación
        private const val CHANNEL_ID = "bluesky_guard"
        private const val NOTIFICATION_ID = 1001
        // Canal y id para notificaciones heads-up de intrusos.
        private const val INTRUSION_CHANNEL_ID = "bluesky_intrusion"
        private const val INTRUSION_NOTIFICATION_ID = 1002

        // SharedPreferences (compartidas con MainActivity)
        const val PREFS_NAME = "bluesky_prefs"
        const val KEY_WHITELIST = "whitelist"
        const val KEY_INTRUSIONS = "intrusions"
        const val KEY_SHIELD_ACTIVE = "shield_active"

        // Máximo de entradas conservadas en el historial
        private const val MAX_INTRUSIONS = 100

        /** Añade una entrada al historial de intrusos (nunca lanza). */
        fun recordIntrusion(context: Context, entry: String) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val existing = prefs.getString(KEY_INTRUSIONS, "") ?: ""
                val lines = existing.split("\n").filter { it.isNotBlank() }
                val updated = (lines + entry).takeLast(MAX_INTRUSIONS)
                prefs.edit().putString(KEY_INTRUSIONS, updated.joinToString("\n")).apply()
            } catch (t: Throwable) {
                // nunca propagar
            }
        }
    }
}
