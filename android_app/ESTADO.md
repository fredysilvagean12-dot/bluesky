# ESTADO.md — BlueSky `android_app`

## Lo completado
- Revisado `git status` / `git diff`: working tree limpio, rama `master` al día con `origin/master`.
- Verificado que el botón **'Simular fallo (Prueba)' está ELIMINADO** de `app/src/main/kotlin/com/bluesky/android/MainActivity.kt` (no aparece en el archivo; commit `10b567d`).
- Verificado que existe el **test automatizado con Robolectric**: `app/src/test/java/com/bluesky/android/MainActivityTest.kt` (`@RunWith(RobolectricTestRunner::class)`, Robolectric 4.11.1 como dependencia de test, incluye el test `noExisteBotonSimularFalloPrueba`).
- Detectado que **faltaba el workflow de GitHub Actions** (no existía `.github/workflows/`).
- Creado `.github/workflows/build.yml`: compila el **APK** (`assembleDebug`, debug) y el **AAB** (`bundleRelease`, release firmado con keystore generado en CI), y sube **ambos como artefactos descargables**.
- El Gradle wrapper no fue necesario generar localmente; el workflow lo genera en el runner de GitHub (red rápida).
- Cambio commiteado y subido: `f4b2658 ci(android): añadir workflow de GitHub Actions que genera APK y AAB` → `origin/master`.

## Archivos modificados
- CREADO: `.github/workflows/build.yml` (workflow CI: APK + AAB)

## Siguiente paso exacto
- (Opcional, recomendado) Verificar en GitHub Actions que el workflow corre verde y genera los artefactos APK y AAB: `gh run watch` o `gh run view --log-failed` si falla.
- No hay cambios pendientes: `git status` limpio y rama al día con `origin/master`.
