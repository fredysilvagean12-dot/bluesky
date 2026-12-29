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
import android.text.format.DateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * BlueSkyGuardService
 *
 * Servicio en primer plano (foreground service) ligero y basado en eventos:
 * no realiza escaneos activos ni sondeos periódicos (cero consumo extra de
 * batería), solo escucha los broadcasts del sistema Bluetooth mientras el
 * escudo está activo y emite una notificación por cada intruso.
 *
 * Compatible con Android 10 (API 29) y superiores.
 *
 * Robustez / nunca congelarse:
 * - `startForeground`, la creación de canales y el registro de receivers van
 *   dentro de try-catch. Si Android 14 exige BLUETOOTH_CONNECT y no está
 *   concedido, se captura SecurityException y el servicio se detiene limpiamente.
 * - CUALQUIER acceso a BluetoothAdapter o a datos del dispositivo va dentro de
 *   try-catch y tras verificar permiso (BLUETOOTH_CONNECT en API 31+,
 *   BLUETOOTH en API 29-30).
 *
 * Notificaciones de intrusos:
 * - Escucha ACL_CONNECTED, PAIRING_REQUEST, BOND_STATE_CHANGED (BOND_BONDING) y
 *   FOUND. Cualquier dispositivo fuera de la whitelist genera una entrada en el
 *   historial y una notificación heads-up con sonido/vibración, con ID único
 *   para que un aviso no sobrescriba los anteriores.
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
        try { createNotificationChannel() } catch (t: Throwable) { /* ignorar */ }
        try { createIntrusionNotificationChannel() } catch (t: Throwable) { /* ignorar */ }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val btOk = try { isBluetoothEnabledSafe(this) } catch (t: Throwable) { false }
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
    // Foreground service seguro y canal único (creado una sola vez)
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
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Estado de la protección Bluetooth de BlueSky"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun buildNotification(contentText: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("BlueSky Guard activo")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_stat_bluesky)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    /** Canal de importancia alta -> heads-up con sonido/vibración del perfil del usuario. */
    private fun createIntrusionNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            INTRUSION_CHANNEL_ID,
            "BlueSky Intrusos",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Avisos de dispositivos Bluetooth no autorizados"
            enableLights(true)
            enableVibration(true)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    /**
     * Notificación independiente por intruso (ID incremental + tag por dirección)
     * para que un aviso no sobrescriba los anteriores.
     */
    private fun showIntrusionNotification(
        context: Context,
        name: String,
        address: String,
        action: String
    ) {
        try {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                INTRUSION_REQUEST_CODE,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = Notification.Builder(context, INTRUSION_CHANNEL_ID)
                .setContentTitle("Intruso Bluetooth detectado")
                .setContentText("$name ($address): $action")
                .setSubText("No está en dispositivos de confianza")
                .setSmallIcon(R.drawable.ic_stat_bluesky)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH)
                .setCategory(Notification.CATEGORY_ALARM)
                .setDefaults(Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE)
                .setContentIntent(pending)
            val mgr = context.getSystemService(NotificationManager::class.java)
            val id = notificationSeq.incrementAndGet()
            val tag = "$INTRUSION_TAG_PREFIX$address"
            mgr?.notify(tag, id, builder.build())
        } catch (t: Throwable) {
            // ignorar: no debe tumbar el servicio
        }
    }

    // =====================================================================
    // Receiver Bluetooth -> historial + notificación (todo en try-catch)
    // =====================================================================
    private fun registerBluetoothReceiver() {
        if (receiverRegistered) return
        try {
            val filter = IntentFilter()
            filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            filter.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
            filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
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
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) as? BluetoothDevice
        } catch (t: Throwable) { null }
        if (device == null) return

        // Verificar permiso ANTES de leer datos del dispositivo.
        if (!hasBluetoothPermission(context)) return

        val prefs = prefs(context)
        // Solo registrar intrusos con el escudo activado.
        val shieldOn = try { prefs.getBoolean(KEY_SHIELD_ACTIVE, false) } catch (t: Throwable) { false }
        if (!shieldOn) return

        val action = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> "intento de conexión Bluetooth"
            BluetoothDevice.ACTION_PAIRING_REQUEST -> "intento de emparejamiento Bluetooth"
            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                val state = try {
                    intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
                } catch (t: Throwable) { -1 }
                if (state != BluetoothDevice.BOND_BONDING) return
                "intento de vinculación Bluetooth"
            }
            BluetoothDevice.ACTION_FOUND -> "dispositivo detectado"
            else -> return
        }

        val address = try { device.address ?: "" } catch (t: Throwable) { "" }
        // Dispositivos en la whitelist no son intrusos.
        if (address.isNotBlank() && isWhitelisted(prefs, address)) return

        // Avisar una sola vez por evento repetido del mismo dispositivo en una
        // ventana corta: evita inundar notificaciones sin perder intentos reales.
        val now = System.currentTimeMillis()
        val dedupeKey = "$address|$action"
        val last = lastAlertAt[dedupeKey] ?: 0L
        if (now - last < ALERT_COOLDOWN_MS) return
        lastAlertAt[dedupeKey] = now
        // Limitar el mapa para no crecer sin límite.
        if (lastAlertAt.size > MAX_DEDUPE_KEYS) lastAlertAt.clear()

        val name = try { device.name ?: "Dispositivo desconocido" } catch (t: Throwable) {
            "Dispositivo desconocido"
        }
        val time = try { DateFormat.format("HH:mm:ss", Date()).toString() } catch (t: Throwable) { "" }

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
        // Notificación de estado del servicio
        private const val CHANNEL_ID = "bluesky_guard"
        private const val NOTIFICATION_ID = 1001
        // Notificaciones heads-up de intrusos
        private const val INTRUSION_CHANNEL_ID = "bluesky_intrusion"
        private const val INTRUSION_TAG_PREFIX = "bluesky_intrusion_"
        private const val INTRUSION_REQUEST_CODE = 1002
        private const val ALERT_COOLDOWN_MS = 15_000L
        private const val MAX_DEDUPE_KEYS = 64

        private val notificationSeq = AtomicInteger(1002)
        private val lastAlertAt = ConcurrentHashMap<String, Long>()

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
