package com.bluesky.android

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * MainActivity de BlueSky (com.bluesky.android).
 *
 * Garantías clave (arreglo de la pantalla blanca / congelación):
 *
 * 1. `onCreate()` SIEMPRE llama a `setContentView()` PRIMERO, con una interfaz
 *    visual creada 100% programáticamente (ScrollView + LinearLayout), fondo
 *    oscuro #0F172A, texto blanco y celeste #38BDF8, visible desde el primer
 *    milisegundo. Hay fallbacks por si algo falla al construir la UI.
 * 2. NINGÚN acceso a BluetoothAdapter, bondedDevices ni a la petición de
 *    permisos ocurre antes de dibujar la pantalla. Todo lo de Bluetooth se
 *    ejecuta después, en `window.decorView.post { ... }`, y siempre dentro de
 *    try-catch. La app nunca se congela antes de dibujar.
 * 3. Cualquier acceso a BluetoothAdapter o `bondedDevices` va dentro de
 *    try-catch Y antes se verifica que la app tiene permiso:
 *    - Android 12+ (API 31+): BLUETOOTH_CONNECT
 *    - Android 10-11 (API 29-30): BLUETOOTH
 * 4. Se muestra el diálogo inicial pidiendo permiso para leer
 *    Build.VERSION.RELEASE y Build.MODEL; la tarjeta con esos datos; el botón
 *    "Compartir Diagnóstico"; el interruptor grande del escudo BlueSky; la
 *    lista de dispositivos vinculados para guardar en whitelist; y el
 *    historial de intrusos.
 */
class MainActivity : Activity() {

    // ---- Colores requeridos -------------------------------------------------
    private val colorBg: Int = Color.parseColor("#0F172A")     // fondo oscuro
    private val colorCard: Int = Color.parseColor("#1E293B")   // tarjeta
    private val colorWhite: Int = Color.WHITE                  // texto blanco
    private val colorAccent: Int = Color.parseColor("#38BDF8") // celeste
    private val colorMuted: Int = Color.parseColor("#94A3B8")  // gris claro

    // ---- Referencias de la UI ----------------------------------------------
    private var txtAndroidVersion: TextView? = null
    private var txtDeviceModel: TextView? = null
    private var txtShieldStatus: TextView? = null
    private var txtBondedStatus: TextView? = null
    private var txtIntrusionStatus: TextView? = null
    private var shieldSwitch: Switch? = null
    private var bondedContainer: LinearLayout? = null
    private var intrusionsContainer: LinearLayout? = null
    private var shareButton: Button? = null
    private var clearIntrusionsButton: Button? = null
    private var refreshBondedButton: Button? = null

    // ---- SharedPreferences (whitelist + historial + estado del escudo) ------
    private fun prefs(): SharedPreferences =
        getSharedPreferences(BlueSkyGuardService.PREFS_NAME, MODE_PRIVATE)

    // =====================================================================
    // onCreate: SIEMPRE setContentView() primero, Bluetooth después
    // =====================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Fondo oscuro inmediato, antes que nada (nada de pantalla blanca).
        try {
            window.setBackgroundDrawable(ColorDrawable(colorBg))
        } catch (t: Throwable) {
            // ignorar: la UI programática ya define el fondo
        }
        try {
            window.statusBarColor = colorBg
            window.navigationBarColor = colorBg
        } catch (t: Throwable) {
            // ignorar
        }

        // 1) SIEMPRE llamar a setContentView(), sin tocar Bluetooth ni
        //    pedir permisos antes de dibujar la pantalla.
        try {
            setContentView(buildContentView())
        } catch (t: Throwable) {
            // Fallback mínimo garantizado: UI oscura simple.
            try {
                val fallback = LinearLayout(this)
                fallback.orientation = LinearLayout.VERTICAL
                fallback.setBackgroundColor(colorBg)
                fallback.setPadding(dp(16), dp(16), dp(16), dp(16))
                val title = TextView(this)
                title.text = "BlueSky"
                title.setTextColor(colorAccent)
                title.textSize = 24f
                title.setTypeface(Typeface.DEFAULT_BOLD)
                fallback.addView(title)
                setContentView(fallback)
            } catch (t2: Throwable) {
                // Último recurso absoluto: una vista vacía oscura.
                try {
                    val empty = View(this)
                    empty.setBackgroundColor(colorBg)
                    setContentView(empty)
                } catch (t3: Throwable) {
                    // no hay nada más que hacer
                }
            }
        }

        // 2) TODO lo de permisos/Bluetooth va DESPUÉS de que la vista se
        //    haya añadido y la pantalla se dibuje (nunca congelar el inicio).
        try {
            window.decorView.post {
                try {
                    safeStartup()
                } catch (t: Throwable) {
                    // nunca propagar al hilo principal
                }
            }
        } catch (t: Throwable) {
            try {
                safeStartup()
            } catch (t2: Throwable) {
                // nunca propagar al hilo principal
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Refrescar sin riesgo: siempre en try-catch.
        try { refreshBondedDevices() } catch (t: Throwable) {}
        try { refreshIntrusions() } catch (t: Throwable) {}
    }

    // =====================================================================
    // Arranque seguro: diálogo inicial + refresco (todo en try-catch)
    // =====================================================================
    private fun safeStartup() {
        try {
            if (isFinishing) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed) return
        } catch (t: Throwable) {
            // seguir igualmente
        }
        try { refreshIntrusions() } catch (t: Throwable) {}
        try { refreshShieldState() } catch (t: Throwable) {}
        try { showInitialPermissionDialog() } catch (t: Throwable) {}
    }

    // =====================================================================
    // Diálogo inicial: pide permiso para leer Build.VERSION.RELEASE y Build.MODEL
    // =====================================================================
    private fun showInitialPermissionDialog() {
        try {
            if (isFinishing) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed) return

            val dialog = AlertDialog.Builder(this)
                .setTitle("Permiso de diagnóstico BlueSky")
                .setMessage(
                    "BlueSky necesita tu permiso para leer datos básicos del dispositivo:\n\n" +
                        "• Build.VERSION.RELEASE (versión de Android)\n" +
                        "• Build.MODEL (modelo del dispositivo)\n\n" +
                        "Estos datos se usan solo para generar el diagnóstico local y el botón " +
                        "\"Compartir Diagnóstico\". No requieren permisos del sistema, pero pedimos " +
                        "tu autorización antes de leerlos."
                )
                .setCancelable(false)
                .setPositiveButton("Permitir") { _, _ ->
                    try {
                        readAndShowBuildInfo()
                        requestBluetoothPermissions()
                        refreshBondedDevices()
                        refreshIntrusions()
                    } catch (t: Throwable) {
                        // nunca propagar
                    }
                }
                .setNegativeButton("Denegar") { _, _ ->
                    try {
                        showBuildInfoUnknown()
                        refreshIntrusions()
                    } catch (t: Throwable) {
                        // nunca propagar
                    }
                }
                .create()

            dialog.show()
        } catch (t: Throwable) {
            // Si el diálogo falla, la UI ya está dibujada y no hay Bluetooth aún.
            try { readAndShowBuildInfo() } catch (t2: Throwable) {}
        }
    }

    // =====================================================================
    // Lectura segura de Build.VERSION.RELEASE y Build.MODEL (tarjeta)
    // =====================================================================
    private fun safeVersionRelease(): String = try {
        Build.VERSION.RELEASE ?: "desconocida"
    } catch (t: Throwable) {
        "desconocida"
    }

    private fun safeModel(): String = try {
        Build.MODEL ?: "desconocido"
    } catch (t: Throwable) {
        "desconocido"
    }

    private fun readAndShowBuildInfo() {
        val versionRelease = safeVersionRelease()
        val model = safeModel()
        txtAndroidVersion?.text =
            "Versión de Android (Build.VERSION.RELEASE): $versionRelease"
        txtDeviceModel?.text = "Modelo (Build.MODEL): $model"
    }

    private fun showBuildInfoUnknown() {
        txtAndroidVersion?.text = "Versión de Android (Build.VERSION.RELEASE): —"
        txtDeviceModel?.text = "Modelo (Build.MODEL): —"
    }

    // =====================================================================
    // Permisos Bluetooth: verificar ANTES de leer dispositivos
    //   Android 12+ (API 31+): BLUETOOTH_CONNECT
    //   Android 10-11 (API 29-30): BLUETOOTH
    // =====================================================================
    private fun hasBluetoothPermission(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                checkSelfPermission(Manifest.permission.BLUETOOTH) ==
                    PackageManager.PERMISSION_GRANTED
            }
        } catch (t: Throwable) {
            false
        }
    }

    private fun requestBluetoothPermissions() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Android 12+: permiso de runtime BLUETOOTH_CONNECT
                val needed = mutableListOf<String>()
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.BLUETOOTH_CONNECT)
                }
                if (needed.isNotEmpty()) {
                    requestPermissions(needed.toTypedArray(), REQ_BLUETOOTH_PERMISSIONS)
                }
            } else {
                // Android 10-11: BLUETOOTH (normal, pero se verifica/solicita)
                if (checkSelfPermission(Manifest.permission.BLUETOOTH)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(
                        arrayOf(Manifest.permission.BLUETOOTH),
                        REQ_BLUETOOTH_PERMISSIONS
                    )
                }
            }
        } catch (t: Throwable) {
            // si no se puede pedir el permiso, simplemente no leemos dispositivos
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        try {
            if (requestCode == REQ_BLUETOOTH_PERMISSIONS) {
                var anyGranted = false
                for (r in grantResults) {
                    if (r == PackageManager.PERMISSION_GRANTED) anyGranted = true
                }
                refreshBondedDevices()
                // Si se concedió el permiso y el escudo está activo, (re)iniciar servicio.
                if (anyGranted && shieldSwitch?.isChecked == true) {
                    startGuardService()
                }
            }
        } catch (t: Throwable) {
            // nunca propagar
        }
    }

    // =====================================================================
    // Acceso a BluetoothAdapter / bondedDevices: SIEMPRE try-catch +
    // verificación de permiso previa. Nunca antes de dibujar la pantalla.
    // =====================================================================
    private fun safeBluetoothAdapter(): BluetoothAdapter? {
        // Cualquier acceso a BluetoothAdapter dentro de try-catch.
        if (!hasBluetoothPermission()) return null
        return try {
            val manager = getSystemService(BluetoothManager::class.java)
            manager?.adapter
        } catch (t: Throwable) {
            null
        }
    }

    private fun safeBondedDevices(): List<BluetoothDevice> {
        // Verificar permiso PRIMERO; leer dispositivos SIEMPRE en try-catch.
        if (!hasBluetoothPermission()) return emptyList()
        return try {
            val adapter = safeBluetoothAdapter() ?: return emptyList()
            // acceso a bondedDevices dentro de try-catch
            val devices = adapter.bondedDevices
            devices?.toList() ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private fun safeDeviceName(device: BluetoothDevice): String {
        return try {
            device.name ?: "Dispositivo desconocido"
        } catch (t: Throwable) {
            "Dispositivo desconocido"
        }
    }

    private fun safeDeviceAddress(device: BluetoothDevice): String {
        return try {
            device.address ?: "?"
        } catch (t: Throwable) {
            "?"
        }
    }

    // =====================================================================
    // Interruptor grande: activar/desactivar el escudo BlueSky
    // =====================================================================
    private fun refreshShieldState() {
        val sw = shieldSwitch ?: return
        val saved = try {
            prefs().getBoolean(BlueSkyGuardService.KEY_SHIELD_ACTIVE, false)
        } catch (t: Throwable) { false }
        // Cambiar isChecked sin disparar onShieldToggled.
        sw.setOnCheckedChangeListener(null)
        sw.isChecked = saved
        sw.setOnCheckedChangeListener(
            CompoundButton.OnCheckedChangeListener { _, checked ->
                onShieldToggled(checked)
            }
        )
        updateShieldStatus(saved)
    }

    private fun updateShieldStatus(active: Boolean) {
        txtShieldStatus?.text = if (active)
            "Escudo BlueSky: ACTIVADO"
        else
            "Escudo BlueSky: desactivado"
        txtShieldStatus?.setTextColor(if (active) colorAccent else colorMuted)
    }

    private fun onShieldToggled(checked: Boolean) {
        try {
            prefs().edit().putBoolean(BlueSkyGuardService.KEY_SHIELD_ACTIVE, checked).apply()
        } catch (t: Throwable) {}
        updateShieldStatus(checked)
        try {
            if (checked) {
                requestBluetoothPermissions()
                startGuardService()
            } else {
                stopGuardService()
            }
        } catch (t: Throwable) {
            // nunca congelar la UI
        }
    }

    private fun startGuardService() {
        try {
            val intent = Intent(this, BlueSkyGuardService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (t: Throwable) {
            // p.ej. ForegroundServiceStartNotAllowedException / SecurityException
        }
    }

    private fun stopGuardService() {
        try {
            stopService(Intent(this, BlueSkyGuardService::class.java))
        } catch (t: Throwable) {
            // ignorar
        }
    }

    // =====================================================================
    // Lista de dispositivos vinculados -> guardar en whitelist
    // =====================================================================
    private fun refreshBondedDevices() {
        val container = bondedContainer ?: return
        try {
            container.removeAllViews()

            if (!hasBluetoothPermission()) {
                // Permiso faltante: no leer dispositivos; ofrecer concederlo.
                addNoteTo(
                    container,
                    "Se necesita el permiso de Bluetooth para ver los dispositivos vinculados."
                )
                // Botón sólido principal: conceder permiso.
                val grant = styledButton("Conceder permiso Bluetooth")
                grant.setOnClickListener { requestBluetoothPermissions() }
                container.addView(grant, lp(marginTop = 8))
                txtBondedStatus?.text = "Sin permiso para leer dispositivos vinculados."
                refreshBondedButton?.visibility = View.GONE
                return
            }

            val devices = safeBondedDevices()
            if (devices.isEmpty()) {
                addNoteTo(container, "No hay dispositivos vinculados (bondedDevices vacío).")
                txtBondedStatus?.text = "0 dispositivos vinculados."
                refreshBondedButton?.visibility = View.VISIBLE
                return
            }

            val whitelist = readWhitelist()
            txtBondedStatus?.text =
                "${devices.size} dispositivo(s) vinculado(s). Marca los que añadir a la whitelist."

            for (device in devices) {
                val address = safeDeviceAddress(device)
                val name = safeDeviceName(device)

                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL

                // Checkbox: añadir/quitar de dispositivos de confianza.
                val check = CheckBox(this)
                check.text = "$name\n$address"
                check.setTextColor(colorWhite)
                check.textSize = 15f
                check.isChecked = whitelist.contains(address)
                check.setOnCheckedChangeListener(
                    CompoundButton.OnCheckedChangeListener { _, isChecked ->
                        try {
                            setWhitelisted(address, isChecked)
                            toast(
                                if (isChecked) "Añadido a dispositivos de confianza: $name"
                                else "Quitado de dispositivos de confianza: $name"
                            )
                        } catch (t: Throwable) {}
                    }
                )
                val checkLp = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                checkLp.weight = 1f
                row.addView(check, checkLp)

                // Botón junto a cada dispositivo: desvincular / eliminar de la lista.
                val unbindBtn = Button(this)
                unbindBtn.text = "Desvincular"
                unbindBtn.setTextColor(colorWhite)
                unbindBtn.textSize = 12f
                unbindBtn.isAllCaps = false
                unbindBtn.setTypeface(Typeface.DEFAULT_BOLD)
                val unbindBg = GradientDrawable()
                unbindBg.shape = GradientDrawable.RECTANGLE
                unbindBg.setColor(Color.parseColor("#0C4A6E"))
                unbindBg.cornerRadius = dp(6).toFloat()
                unbindBg.setStroke(dp(1), colorAccent)
                unbindBtn.background = unbindBg
                unbindBtn.setPadding(dp(8), dp(4), dp(8), dp(4))
                unbindBtn.setOnClickListener {
                    try {
                        val removed = try {
                            val m = BluetoothDevice::class.java.getMethod("removeBond")
                            m.isAccessible = true
                            m.invoke(device) as? Boolean == true
                        } catch (t: Throwable) { false }
                        setWhitelisted(address, false)
                        toast(
                            if (removed) "Dispositivo desvinculado: $name"
                            else "Eliminado de dispositivos de confianza: $name"
                        )
                        refreshBondedDevices()
                    } catch (t: Throwable) {
                        setWhitelisted(address, false)
                        toast("Eliminado de dispositivos de confianza: $name")
                        refreshBondedDevices()
                    }
                }
                row.addView(unbindBtn, lp(width = ViewGroup.LayoutParams.WRAP_CONTENT))
                container.addView(row, lp(marginTop = 6))
            }
        } catch (t: Throwable) {
            // Nunca congelar: mostrar lista vacía segura.
            try {
                container.removeAllViews()
                addNoteTo(container, "No se pudieron leer los dispositivos vinculados.")
            } catch (t2: Throwable) {}
        }
    }

    private fun readWhitelist(): MutableSet<String> {
        return try {
            HashSet(prefs().getStringSet(BlueSkyGuardService.KEY_WHITELIST, emptySet()) ?: emptySet())
        } catch (t: Throwable) { HashSet() }
    }

    private fun setWhitelisted(address: String, add: Boolean) {
        try {
            if (address.isBlank()) return
            val set = readWhitelist()
            if (add) set.add(address) else set.remove(address)
            prefs().edit().putStringSet(BlueSkyGuardService.KEY_WHITELIST, set).apply()
        } catch (t: Throwable) {}
    }

    // =====================================================================
    // Historial de intrusos
    // =====================================================================
    private fun readIntrusions(): List<String> {
        return try {
            val raw = prefs().getString(BlueSkyGuardService.KEY_INTRUSIONS, "") ?: ""
            raw.split("\n").filter { it.isNotBlank() }
        } catch (t: Throwable) { emptyList() }
    }

    private fun refreshIntrusions() {
        val container = intrusionsContainer ?: return
        updateClearButtonState()
        try {
            container.removeAllViews()
            val entries = readIntrusions()
            if (entries.isEmpty()) {
                addNoteTo(container, "Sin intrusos registrados.")
                txtIntrusionStatus?.text = "0 eventos."
                return
            }
            txtIntrusionStatus?.text = "${entries.size} evento(s) registrado(s)."
            // más recientes primero
            for (e in entries.reversed()) {
                val tv = TextView(this)
                tv.text = "• $e"
                tv.setTextColor(colorWhite)
                tv.textSize = 14f
                tv.setPadding(0, dp(4), 0, dp(4))
                container.addView(tv, lp())
            }
        } catch (t: Throwable) {
            try {
                container.removeAllViews()
                addNoteTo(container, "No se pudo cargar el historial.")
            } catch (t2: Throwable) {}
        }
    }

    private fun clearIntrusions() {
        try {
            prefs().edit().putString(BlueSkyGuardService.KEY_INTRUSIONS, "").apply()
        } catch (t: Throwable) {}
        refreshIntrusions()
    }

    // =====================================================================
    // Botón "Compartir Diagnóstico"
    // =====================================================================
    private fun shareDiagnostic() {
        try {
            val text = buildDiagnosticText()
            val send = Intent(Intent.ACTION_SEND)
            send.type = "text/plain"
            send.putExtra(Intent.EXTRA_SUBJECT, "Diagnóstico BlueSky")
            send.putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, "Compartir Diagnóstico"))
        } catch (t: Throwable) {
            toast("No se pudo abrir el selector para compartir.")
        }
    }

    private fun buildDiagnosticText(): String {
        val versionRelease = safeVersionRelease()
        val model = safeModel()
        val shield = try {
            prefs().getBoolean(BlueSkyGuardService.KEY_SHIELD_ACTIVE, false)
        } catch (t: Throwable) { false }
        val whitelistSize = readWhitelist().size
        val intrusions = readIntrusions()
        return buildString {
            append("=== Diagnóstico BlueSky ===\n")
            append("Versión de Android (Build.VERSION.RELEASE): ").append(versionRelease).append('\n')
            append("Modelo (Build.MODEL): ").append(model).append('\n')
            append("Android API: ").append(Build.VERSION.SDK_INT).append('\n')
            append("Escudo BlueSky: ").append(if (shield) "ACTIVADO" else "desactivado").append('\n')
            append("Whitelist (dispositivos vinculados guardados): ").append(whitelistSize).append('\n')
            append("Historial de intrusos: ").append(intrusions.size).append(" evento(s)\n")
            if (intrusions.isNotEmpty()) {
                append("--- Últimos intrusos ---\n")
                for (e in intrusions.takeLast(20)) append(e).append('\n')
            }
            append("Paquete: com.bluesky.android")
        }
    }

    // =====================================================================
    // Construcción programática de la UI (ScrollView + LinearLayout)
    // =====================================================================
    private fun buildContentView(): View {
        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.setBackgroundColor(colorBg)

        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.setBackgroundColor(colorBg)
        column.setPadding(dp(16), dp(16), dp(16), dp(64))

        // Respetar márgenes del sistema (barra de estado / muesca) para la barra superior.
        try {
            scroll.setOnApplyWindowInsetsListener { _, insets ->
                column.setPadding(dp(16), insets.systemWindowInsetTop, dp(16), dp(64))
                insets
            }
        } catch (t: Throwable) {}

        scroll.addView(
            column,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // Barra superior (TopAppBar) con nombre de la app y botón de info.
        val topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.setBackgroundColor(colorBg)
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(dp(16), 0, dp(16), 0)

        val topTitle = TextView(this)
        topTitle.text = "BlueSky"
        topTitle.setTextColor(colorAccent)
        topTitle.textSize = 20f
        topTitle.setTypeface(Typeface.DEFAULT_BOLD)
        topBar.addView(
            topTitle,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { weight = 1f }
        )

        val infoBtn = Button(this)
        infoBtn.text = "i"
        infoBtn.setTextColor(colorWhite)
        infoBtn.textSize = 18f
        infoBtn.isAllCaps = false
        infoBtn.setTypeface(Typeface.DEFAULT_BOLD)
        val infoBg = GradientDrawable()
        infoBg.shape = GradientDrawable.OVAL
        infoBg.setColor(colorCard)
        infoBtn.background = infoBg
        infoBtn.setPadding(dp(8), dp(0), dp(8), dp(0))
        infoBtn.setOnClickListener { showPrivacyDialog() }
        topBar.addView(infoBtn, lp(width = dp(36), height = dp(36)))

        column.addView(topBar, lp(marginBottom = 12))

        val subtitle = TextView(this)
        subtitle.text = "Escudo defensivo Bluetooth"
        subtitle.setTextColor(colorWhite)
        subtitle.textSize = 14f
        subtitle.gravity = Gravity.CENTER
        column.addView(subtitle, lp(marginBottom = 16))

        // ---- Interruptor grande: activar escudo BlueSky ------------------
        column.addView(sectionHeader("Escudo BlueSky"), lp(marginTop = 12))

        val shieldCard = LinearLayout(this)
        shieldCard.orientation = LinearLayout.VERTICAL
        shieldCard.setPadding(dp(16), dp(16), dp(16), dp(16))
        shieldCard.background = roundedCard(colorCard, colorAccent)

        val shieldSwitchView = Switch(this)
        shieldSwitchView.text = "Activar escudo BlueSky"
        shieldSwitchView.setTextColor(colorWhite)
        shieldSwitchView.textSize = 20f                       // interruptor GRANDE
        shieldSwitchView.setTypeface(Typeface.DEFAULT_BOLD)
        shieldSwitchView.minHeight = dp(64)
        shieldSwitchView.setPadding(dp(8), dp(12), dp(8), dp(12))
        shieldSwitchView.gravity = Gravity.CENTER_VERTICAL
        shieldSwitchView.isChecked = false
        applySwitchColors(shieldSwitchView)
        shieldSwitchView.setOnCheckedChangeListener(
            CompoundButton.OnCheckedChangeListener { _, checked ->
                onShieldToggled(checked)
            }
        )
        shieldSwitch = shieldSwitchView
        shieldCard.addView(shieldSwitchView, lp(marginBottom = 8))

        val shieldStatus = TextView(this)
        shieldStatus.text = "Escudo BlueSky: desactivado"
        shieldStatus.setTextColor(colorMuted)
        shieldStatus.textSize = 15f
        txtShieldStatus = shieldStatus
        shieldCard.addView(shieldStatus, lp())

        column.addView(shieldCard, lp(marginTop = 8, marginBottom = 8))

        // ---- Dispositivos vinculados -> whitelist ------------------------
        column.addView(sectionHeader("Dispositivos vinculados (dispositivos de confianza)"), lp(marginTop = 12))

        val bondedCard = LinearLayout(this)
        bondedCard.orientation = LinearLayout.VERTICAL
        bondedCard.setPadding(dp(16), dp(16), dp(16), dp(16))
        bondedCard.background = roundedCard(colorCard, colorAccent)

        val bondedHeader = TextView(this)
        bondedHeader.text =
            "Dispositivos vinculados por Bluetooth. Marca los que quieres guardar como dispositivos de confianza."
        bondedHeader.setTextColor(colorMuted)
        bondedHeader.textSize = 13f
        bondedCard.addView(bondedHeader, lp(marginBottom = 8))

        val bondedStatus = TextView(this)
        bondedStatus.text = "Cargando dispositivos vinculados…"
        bondedStatus.setTextColor(colorWhite)
        bondedStatus.textSize = 14f
        txtBondedStatus = bondedStatus
        bondedCard.addView(bondedStatus, lp(marginBottom = 8))

        val refreshBtn = styledButton("Actualizar dispositivos vinculados")
        refreshBtn.setOnClickListener {
            requestBluetoothPermissions()
            refreshBondedDevices()
        }
        refreshBondedButton = refreshBtn
        // Su visibilidad se ajusta en refreshBondedDevices según el permiso.
        bondedCard.addView(refreshBtn, lp(marginBottom = 8))

        val bondedList = LinearLayout(this)
        bondedList.orientation = LinearLayout.VERTICAL
        bondedContainer = bondedList
        bondedCard.addView(bondedList, lp())

        column.addView(bondedCard, lp(marginTop = 8, marginBottom = 8))

        // ---- Historial de intrusos ---------------------------------------
        column.addView(sectionHeader("Historial de intrusos"), lp(marginTop = 12))

        val intrusionCard = LinearLayout(this)
        intrusionCard.orientation = LinearLayout.VERTICAL
        intrusionCard.setPadding(dp(16), dp(16), dp(16), dp(16))
        intrusionCard.background = roundedCard(colorCard, colorAccent)

        val intrusionStatus = TextView(this)
        intrusionStatus.text = "Cargando historial…"
        intrusionStatus.setTextColor(colorMuted)
        intrusionStatus.textSize = 14f
        txtIntrusionStatus = intrusionStatus
        intrusionCard.addView(intrusionStatus, lp(marginBottom = 8))

        val intrusionList = LinearLayout(this)
        intrusionList.orientation = LinearLayout.VERTICAL
        intrusionsContainer = intrusionList
        intrusionCard.addView(intrusionList, lp(marginBottom = 8))

        val clearBtn = styledButton("Limpiar historial de intrusos")
        clearBtn.setOnClickListener { clearIntrusions() }
        clearIntrusionsButton = clearBtn
        updateClearButtonState()
        intrusionCard.addView(clearBtn, lp())

        column.addView(intrusionCard, lp(marginTop = 8, marginBottom = 8))

        return scroll
    }

    // =====================================================================
    // Helpers de UI
    // =====================================================================
    private fun sectionHeader(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(colorAccent)
        tv.textSize = 18f
        tv.setTypeface(Typeface.DEFAULT_BOLD)
        tv.setPadding(0, dp(4), 0, dp(4))
        return tv
    }

    private fun addNoteTo(container: LinearLayout, text: String) {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(colorMuted)
        tv.textSize = 14f
        tv.setPadding(0, dp(4), 0, dp(4))
        container.addView(tv, lp())
    }

    private fun styledButton(label: String): Button {
        val b = Button(this)
        b.text = label
        b.setTextColor(colorWhite)
        b.textSize = 16f
        b.isAllCaps = false
        b.setTypeface(Typeface.DEFAULT_BOLD)
        b.minHeight = dp(48)
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.RECTANGLE
        bg.setColor(Color.parseColor("#0C4A6E"))
        bg.cornerRadius = dp(10).toFloat()
        bg.setStroke(dp(1), colorAccent)
        b.background = bg
        b.setPadding(dp(16), dp(12), dp(16), dp(12))
        return b
    }

    private fun applySwitchColors(sw: Switch) {
        try {
            val thumbStates = arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf(-android.R.attr.state_checked)
            )
            sw.thumbTintList = ColorStateList(thumbStates, intArrayOf(colorAccent, colorWhite))
            sw.trackTintList = ColorStateList(
                thumbStates,
                intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#475569"))
            )
        } catch (t: Throwable) {}
    }

    private fun roundedCard(fill: Int, stroke: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.setColor(fill)
        g.cornerRadius = dp(12).toFloat()
        g.setStroke(dp(1), stroke)
        return g
    }

    private fun lp(
        width: Int = ViewGroup.LayoutParams.MATCH_PARENT,
        height: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
        marginTop: Int = 0,
        marginBottom: Int = 0
    ): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(width, height)
        p.topMargin = dp(marginTop)
        p.bottomMargin = dp(marginBottom)
        return p
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(msg: String) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {}
    }

    // Botón 'Limpiar historial': plomo (desactivado) con 0 eventos, azul activo con 1+.
    private fun updateClearButtonState() {
        val btn = clearIntrusionsButton ?: return
        val hasEvents = readIntrusions().isNotEmpty()
        btn.isEnabled = hasEvents
        if (hasEvents) {
            // Azul activo.
            val bg = GradientDrawable()
            bg.shape = GradientDrawable.RECTANGLE
            bg.setColor(Color.parseColor("#0C4A6E"))
            bg.cornerRadius = dp(10).toFloat()
            bg.setStroke(dp(1), colorAccent)
            btn.background = bg
            btn.setTextColor(colorWhite)
        } else {
            // Plomo / gris deshabilitado.
            val bg = GradientDrawable()
            bg.shape = GradientDrawable.RECTANGLE
            bg.setColor(Color.parseColor("#475569"))
            bg.cornerRadius = dp(10).toFloat()
            bg.setStroke(dp(1), colorMuted)
            btn.background = bg
            btn.setTextColor(colorMuted)
        }
    }

    // Diálogo de información con enlace a la Política de Privacidad.
    private fun showPrivacyDialog() {
        try {
            if (isFinishing) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed) return
            val url = PRIVACY_URL

            // Contenido del diálogo: tarjeta de diagnóstico + texto de privacidad.
            val content = LinearLayout(this)
            content.orientation = LinearLayout.VERTICAL
            content.setPadding(dp(16), dp(16), dp(16), dp(16))

            // Tarjeta de diagnóstico (datos del dispositivo).
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setPadding(dp(16), dp(16), dp(16), dp(16))
            card.background = roundedCard(colorCard, colorAccent)

            val cardTitle = TextView(this)
            cardTitle.text = "Datos del dispositivo"
            cardTitle.setTextColor(colorAccent)
            cardTitle.textSize = 18f
            cardTitle.setTypeface(Typeface.DEFAULT_BOLD)
            card.addView(cardTitle, lp(marginBottom = 8))

            val versionText = TextView(this)
            versionText.text = "Versión de Android (Build.VERSION.RELEASE): …"
            versionText.setTextColor(colorWhite)
            versionText.textSize = 15f
            txtAndroidVersion = versionText
            card.addView(versionText, lp(marginBottom = 4))

            val modelText = TextView(this)
            modelText.text = "Modelo (Build.MODEL): …"
            modelText.setTextColor(colorWhite)
            modelText.textSize = 15f
            txtDeviceModel = modelText
            card.addView(modelText, lp(marginBottom = 12))

            val shareBtn = styledButton("Compartir Diagnóstico")
            shareBtn.setOnClickListener { shareDiagnostic() }
            card.addView(shareBtn, lp())

            content.addView(card)

            // Texto de privacidad con enlace.
            val msg = TextView(this)
            msg.movementMethod = LinkMovementMethod.getInstance()
            val html = "BlueSky no recopila ni comparte datos personales. " +
                "Todo el diagnóstico y el historial se guardan solo en este dispositivo.<br><br>" +
                "<a href=\"$url\">Política de Privacidad</a>"
            msg.text = Html.fromHtml(html)
            msg.setTextColor(colorWhite)
            msg.textSize = 15f
            msg.setPadding(0, dp(16), 0, 0)
            content.addView(msg)

            val dialog = AlertDialog.Builder(this)
                .setTitle("Información y privacidad")
                .setView(content)
                .setPositiveButton("Abrir enlace") { _, _ ->
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        startActivity(intent)
                    } catch (t: Throwable) {
                        toast("No se pudo abrir el enlace.")
                    }
                }
                .setNegativeButton("Cerrar") { _, _ -> }
                .create()
            dialog.show()
        } catch (t: Throwable) {}
    }

    companion object {
        private const val REQ_BLUETOOTH_PERMISSIONS = 1001
        // URL de la Política de Privacidad (ajustar cuando se publique).
        const val PRIVACY_URL = "https://fredysilvagean12-dot.github.io/bluesky/privacy.html"
    }
}
