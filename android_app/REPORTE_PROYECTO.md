# REPORTE_PROYECTO.md — BlueSky `android_app`

## 1. Resumen de creación
Se revisó el proyecto Android existente en `/data/data/com.termux/files/home/bluesky/android_app`. Se confirmó que el botón temporal 'Simular fallo (Prueba)' ya había sido eliminado de `MainActivity.kt` y que ya existe un test automatizado con Robolectric que valida, entre otras cosas, la ausencia de ese botón. Lo que faltaba era la configuración de integración continua, por lo que se creó el workflow de GitHub Actions que genera y publica como artefactos tanto el APK (debug) como el AAB (release firmado). No se compilaron artefactos localmente (regla de la nube: compilación solo en GitHub Actions).

## 2. Arquitectura y carpetas
- `app/src/main/kotlin/com/bluesky/android/MainActivity.kt` — pantalla principal (UI programática, sin Compose), escudo Bluetooth, dispositivos vinculados, whitelist, historial de intrusos y diagnóstico.
- `app/src/test/java/com/bluesky/android/MainActivityTest.kt` — pruebas con Robolectric + JUnit 4.
- `app/build.gradle.kts` — configuración de la app (compileSdk 34, minSdk 29, dependencias de prueba JUnit + Robolectric).
- `build.gradle.kts` / `settings.gradle.kts` — proyectos raíz (AGP 8.5.0, Kotlin 1.9.24).
- `.github/workflows/build.yml` — CI: JDK 17, Android SDK API 34, Gradle wrapper, keystore de release en CI, `assembleDebug` + `bundleRelease`, subida de artefactos APK y AAB.

## 3. Códigos y librerías utilizadas
- Lenguajes: Kotlin, Groovy/KTS (Gradle).
- Framework: Android Gradle Plugin 8.5.0, Kotlin Android 1.9.24.
- Pruebas: JUnit 4.13.2, Robolectric 4.11.1.
- CI/CD: GitHub Actions (`actions/checkout@v4`, `actions/setup-java@v4` JDK 17 Temurin, `android-actions/setup-android@v3`, `actions/cache@v4`, `actions/upload-artifact@v4`).
- Flujo de pantalla: aplicación (no juego), orientación vertical por defecto, barras de estado/navegación visibles, respeto de Safe Area mediante `WindowInsets` en la UI programática de `MainActivity`.
- Artefactos generados por la nube: APK y AAB (descargables desde GitHub Actions).

## 4. Guía de uso y compilación
- Repositorio: `https://github.com/fredysilvagean12-dot/bluesky.git` (ruta del módulo Android: `android_app/`).
- La compilación ocurre automáticamente en GitHub Actions ante `push`/`pull_request` a `master` o mediante `workflow_dispatch`.
- Los artefactos descargables son:
  1. **APK** (`bluesky-apk`, `app/build/outputs/apk/debug/app-debug.apk`) — para pruebas e instalación directa.
  2. **AAB** (`bluesky-aab`, `app/build/outputs/bundle/release/app-release.aab`) — listo para Google Play Store.
- Para consultar/descargar: pestaña "Actions" del repositorio → ejecutar del workflow → artefactos.
- Nota: el keystore de release se genera en CI con fines de prueba; para publicación real en Play Store se debe usar la firma propia y configurar los secretos `STORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS` y `KEYSTORE_BASE64`.
