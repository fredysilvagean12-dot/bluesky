# BlueSky - Defensive Bluetooth monitor for Termux (Android)

Defensive CLI security tool that watches Bluetooth devices connected to the local terminal and responds to unauthorized devices.

## Installation

```bash
chmod +x install.sh
./install.sh
```

This creates the `bluesky` command in `$PREFIX/bin/bluesky`.

## Usage

```bash
bluesky --setup     # Configure whitelist interactively
bluesky --guard     # Continuous surveillance (sampling every 0.5 s)
bluesky --history   # History of detected intrusions
```

## Project Rules

- Only standard Python 3 libraries (`asyncio`, `subprocess`, `json`, `re`, `os`, `pathlib`, `datetime`).
- No `pkg install` / `apt install` / `pip install` or internet `curl` requests.
- Configuration and logs exclusively in `~/.config/bluesky/`.
- The private copy (`~/bluesky_privado/`) contains `EXPLICACION_TECNICA.md`.

---

## App Android nativa — BlueSky Guard (`android_app/`)

Además de la CLI para Termux, el repositorio incluye una **app Android nativa** (Kotlin + Gradle, sin AndroidX ni Compose) bajo el paquete `com.bluesky.android`, compatible con **Android 10 (API 29) en adelante**.

### Funcionalidad
- Escudo Bluetooth defensivo en primer plano (foreground service) que vigila dispositivos vinculados y detecta intrusos.
- Interfaz oscura creada 100% programáticamente (sin pantalla blanca al iniciar).
- Barra superior (TopAppBar) con el nombre de la app y un botón de información con enlace a la Política de Privacidad, respetando los márgenes del sistema (WindowInsets / barra de estado).
- Lista de dispositivos vinculados con checkbox para agregarlos a **dispositivos de confianza** (antes "whitelist") y un botón **"Desvincular"** junto a cada uno para eliminarlo de la lista (e intenta quitar el emparejamiento Bluetooth).
- Historial de intrusos persistente en SharedPreferences hasta que el usuario pulsa **"Limpiar historial de intrusos"**. Ese botón se ve **plomo (gris deshabilitado)** con 0 eventos y **azul activo** con 1 o más eventos.
- Notificación **heads-up** (parte superior de la pantalla) al detectar un intruso, indicando qué dispositivo intenta conectarse, con **sonido y vibración predeterminados del sistema** según el perfil de volumen del usuario (sonido, vibración o silencio). El servicio en primer plano muestra el **ícono de la app** en la barra de estado.

### Permisos en tiempo de ejecución (Android 10-11 vs Android 12+)
- **Android 10-11 (API 29-30):** permiso clásico `BLUETOOTH`.
- **Android 12+ (API 31+):** permiso de runtime `BLUETOOTH_CONNECT` (y `BLUETOOTH_SCAN` para escaneo).
- `POST_NOTIFICATIONS` para notificaciones (requerido desde Android 13).
- Toda lectura de `BluetoothAdapter` / `bondedDevices` va dentro de `try-catch` y tras verificar el permiso correspondiente.

### Compilación y firma
- `minSdk = 29`, `targetSdk = 34`, `compileSdk = 34`.
- Gradle 8.9, AGP 8.5.0, Kotlin 1.9.24, JDK 17.
- No se usa Gradle Wrapper (`gradle-wrapper.jar` no está en el repo).
- **GitHub Actions:** workflow `.github/workflows/build-release.yml` compila el Android App Bundle (`.aab`) y el APK release firmado; `.github/workflows/build_apk.yml` compila el APK de depuración.
- Los secretos de firma (`KEYSTORE_BASE64`, `KEY_ALIAS`, `KEY_PASSWORD`, `STORE_PASSWORD`) se configuran en GitHub Secrets y **nunca** se suben al repositorio. Ver `DEPLOY.md`.

### Cambios en esta versión
0. **Nuevo logo:** glifo **Bluetooth + candadito en color celeste (`#38BDF8`)** sobre fondo oscuro (`#0F172A`), tanto en el icono de la app (`ic_launcher_foreground.xml` / `ic_launcher_background.xml`) como en el icono monocromo de las notificaciones (`ic_stat_bluesky.xml`).
0. **Notificación por cada intruso:** el servicio escucha `ACL_CONNECTED`, `PAIRING_REQUEST`, `BOND_STATE_CHANGED` (en estado `BOND_BONDING`) y `FOUND`; cada dispositivo no autorizado genera una notificación **heads-up independiente** (ID único + tag por dirección, sin sobrescribir avisos anteriores) y se solicita `POST_NOTIFICATIONS` en Android 13+. Se aplica una ventana anti-duplicados de 15 s por dispositivo+acción para no inundar al usuario.
0. **Eficiencia:** el servicio es 100% basado en eventos (sin escaneos activos ni sondeos periódicos), crea los canales de notificación una sola vez, usa `android.text.format.DateFormat` (formateador cacheado), deduplica eventos con `ConcurrentHashMap` acotada y evita refrescos duplicados al iniciar la pantalla; además respeta safe area superior e inferior.
1. Mensaje de permiso Bluetooth amigable, sin nombres técnicos (`BLUETOOTH_CONNECT` / `BLUETOOTH`).
2. "whitelist" renombrado a **"dispositivos de confianza"** en toda la interfaz.
3. Barra superior (TopAppBar) con nombre de la app y botón de info con enlace a la Política de Privacidad, respetando WindowInsets.
4. Botón junto a cada dispositivo vinculado para **desvincular / eliminar de la lista de confianza**.
5. "Conceder permiso Bluetooth" como botón sólido principal; "Actualizar dispositivos" oculto si no hay permiso.
6. Historial de intrusos permanente hasta pulsar "Limpiar historial"; botón plomo con 0 eventos y azul con 1+.
7. Servicio en segundo plano con ícono de la app en la barra de estado y notificación heads-up con sonido/vibración del sistema al detectar un intruso.
8. `minSdk = 29` con permisos compatibles para Android 10-11 y Android 12+.