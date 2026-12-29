# REPORTE_PROYECTO.md — BlueSky (repositorio raíz)

## 1. Resumen de creación
Proyecto Android nativo en Kotlin (paquete `com.bluesky.android`, módulo en `android_app/`). En esta iteración se aplicaron las mejoras solicitadas:
- **Logo Bluetooth + candado en celeste (`#38BDF8`)** sobre fondo oscuro `#0F172A` en `ic_launcher_foreground.xml` y `ic_launcher_background.xml`, más icono monocromo `ic_stat_bluesky.xml` para la barra de estado (requerido por `Notification.Builder.setSmallIcon`).
- **Notificación por cada intruso** en `BlueSkyGuardService.kt`: se escuchan `ACTION_ACL_CONNECTED`, `ACTION_PAIRING_REQUEST`, `ACTION_BOND_STATE_CHANGED` (solo `BOND_BONDING`) y `ACTION_FOUND`; cada aviso usa ID incremental y tag por dirección MAC, con sonido/vibración del perfil del sistema. `MainActivity.kt` solicita `POST_NOTIFICATIONS` (Android 13+) junto con `BLUETOOTH_CONNECT` y `BLUETOOTH_SCAN`.
- **Eficiencia:** vigilancia basada en eventos (sin `startDiscovery` ni timers), canales creados una sola vez en `onCreate`, `DateFormat.format` en vez de instanciar `SimpleDateFormat` por evento, anti-duplicados con `ConcurrentHashMap` acotada (15 s), sin refrescos duplicados en el primer arranque y padding de safe area superior/inferior.
- **Pruebas:** nueva `BlueSkyGuardServiceTest.kt` (Robolectric) que verifica los recursos del logo y el límite de 100 entradas del historial, además de `MainActivityTest.kt`.

Se verificó y cerró lo siguiente:
- Eliminado el botón temporal **'Simular fallo (Prueba)'** de `MainActivity.kt`.
- Creada/verificada la prueba automatizada con **Robolectric + JUnit 4** (`android_app/app/src/test/java/com/bluesky/android/MainActivityTest.kt`), que comprueba que la pantalla carga, que existe el interruptor "Activar escudo BlueSky", que el botón "Simular fallo (Prueba)" **no existe**, y que los botones principales siguen presentes.
- Configurado **GitHub Actions** para generar los dos artefactos descargables requeridos en cada push a `master`:
  1. **APK** (`.github/workflows/build_apk.yml` → artefacto `BlueSky.apk`, ejecuta `gradle test` + `gradle assembleDebug`).
  2. **AAB + APK release firmado** (`.github/workflows/build-release.yml` → artefactos `bluesky-release-aab` y `bluesky-release-apk`, con publicación en GitHub Releases al etiquetar `v*`).
- No se compilan artefactos localmente (compilación solo en la nube vía GitHub Actions).

## 2. Arquitectura y carpetas
- `.github/workflows/build_apk.yml` — CI en push a master: pruebas Robolectric + APK de debug.
- `.github/workflows/build-release.yml` — CI en push a master y etiqueta `v*`: APK + AAB de release firmados.
- `android_app/app/src/main/kotlin/com/bluesky/android/MainActivity.kt` — pantalla principal (UI programática).
- `android_app/app/src/main/kotlin/com/bluesky/android/BlueSkyGuardService.kt` — servicio en primer plano, detección de intrusos y notificaciones.
- `android_app/app/src/main/res/drawable/ic_launcher_foreground.xml`, `ic_launcher_background.xml`, `ic_stat_bluesky.xml` — logo Bluetooth + candado celeste e icono de notificación.
- `android_app/app/src/test/java/com/bluesky/android/MainActivityTest.kt` y `BlueSkyGuardServiceTest.kt` — pruebas Robolectric.
- `android_app/app/build.gradle.kts` — dependencias de prueba JUnit + Robolectric.
- `android_app/gradle.properties` — `android.useAndroidX=true`.

## 3. Códigos y librerías utilizadas
- Lenguajes: Kotlin, Groovy/KTS (Gradle).
- Framework: Android Gradle Plugin 8.5.0, Kotlin 1.9.24.
- Pruebas: JUnit 4.13.2, Robolectric 4.11.1.
- CI/CD: GitHub Actions (`actions/checkout@v4`, `actions/setup-java@v4` JDK 17, `gradle/actions/setup-gradle@v4`, `actions/upload-artifact@v4`, `softprops/action-gh-release@v2`).

## 4. Guía de uso y compilación
- Repositorio: `https://github.com/fredysilvagean12-dot/bluesky.git`
- La compilación ocurre automáticamente en GitHub Actions ante `push` a `master` o mediante `workflow_dispatch`.
- Artefactos descargables desde la pestaña "Actions" del repositorio:
  1. **APK** (`BlueSky.apk`) — pruebas e instalación directa.
  2. **AAB** (`bluesky-release-aab`) y **APK release** (`bluesky-release-apk`) — listos para Google Play Store.
- Para publicar en Play Store: etiquetar con un tag `v*` (ej. `git tag v1.0 && git push origin v1.0`), lo que dispara `build-release.yml` y publica un GitHub Release con los artefactos.
