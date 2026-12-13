# ESTADO.md — Proyecto BlueSky (Android nativo, Kotlin)

## Lo completado
- Se buscó el texto exacto "Simular fallo (Prueba)" y "Activar escudo BlueSky" en todo el proyecto.
- Se encontró la pantalla principal en `android_app/app/src/main/kotlin/com/bluesky/android/MainActivity.kt`.
- Se eliminó por completo el botón "Simular fallo (Prueba)" y su función asociada (el `onClickListener` que lanzaba `RuntimeException("Prueba de reporte de fallo BlueSky")`).
- Se verificó con búsqueda de texto que no queden referencias al botón eliminado ni a sus textos asociados (`testCrashBtn`, "Simular fallo", "Prueba de reporte de fallo").
- Se identificó que el proyecto es una **app Android nativa en Kotlin** (paquete `com.bluesky.android`, `compileSdk=34`, `minSdk=29`), sin dependencias externas de producción (no AndroidX, ni Compose).
- Se creó una prueba automatizada (`android_app/app/src/test/java/com/bluesky/android/MainActivityTest.kt`) con JUnit 4 + Robolectric que verifica:
  - La pantalla principal carga sin errores.
  - Existe el interruptor "Activar escudo BlueSky" y es un `Switch`.
  - No existe el botón "Simular fallo (Prueba)".
  - Siguen presentes los demás botones: "Actualizar dispositivos vinculados", "Limpiar historial de intrusos" y el botón de información "i".
- Se añadieron dependencias de prueba (JUnit 4.13.2, Robolectric 4.11.1) y `isIncludeAndroidResources = true` a `build.gradle.kts`.
- Se añadió el paso `gradle test` al workflow `.github/workflows/build_apk.yml` para ejecutar las pruebas en CI antes de empaquetar el APK.
- Los workflows de GitHub Actions ya generan los dos artefactos descargables requeridos:
  1. APK (`.github/workflows/build_apk.yml` → artefacto `BlueSky.apk`)
  2. AAB + APK firmado release (`.github/workflows/build-release.yml` → `.aab` y `.apk`, con publicación en GitHub Releases al hacer tag `v*`)

## Archivos modificados
- `android_app/app/src/main/kotlin/com/bluesky/android/MainActivity.kt` — se eliminó el botón "Simular fallo (Prueba)" y su listener.
- `android_app/app/build.gradle.kts` — se agregaron `testOptions` (`includeAndroidResources`) y dependencias de prueba (JUnit 4 + Robolectric).
- `android_app/app/src/test/java/com/bluesky/android/MainActivityTest.kt` — nuevo test automatizado.
- `.github/workflows/build_apk.yml` — se agregó el paso `gradle test` antes de `assembleDebug`.
- `.github/workflows/build-release.yml` — inyección de credenciales Supabase (cambio previo ya presente en el árbol).
- `android_app/app/src/main/kotlin/com/bluesky/android/CrashReporter.kt` — mejoras de logging y manejo de errores (cambio previo ya presente en el árbol).

## Siguiente paso exacto
1. Hacer `git add -A`, `git commit` y `git push origin master`.
2. Verificar en GitHub Actions (pestaña Actions) que el workflow `Build BlueSky APK` compile el APK y que las pruebas `gradle test` pasen (estado verde).
3. Si falla, leer el error con `gh run view --log-failed`, corregir los archivos, volver a hacer `git push` y repetir hasta que el APK y el AAB compilen con éxito (estado verde).
