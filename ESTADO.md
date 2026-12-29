# ESTADO.md — Proyecto BlueSky (Android nativo, Kotlin)

## Lo completado
- **Logo cambiado** a Bluetooth + candadito en color celeste (`#38BDF8`) sobre fondo oscuro (`#0F172A`): `ic_launcher_foreground.xml`, `ic_launcher_background.xml` y nuevo icono monocromo `ic_stat_bluesky.xml` para las notificaciones.
- **Notificaciones de intrusos mejoradas** en `BlueSkyGuardService.kt`: se detectan `ACTION_ACL_CONNECTED`, `ACTION_PAIRING_REQUEST`, `ACTION_BOND_STATE_CHANGED` (BOND_BONDING) y `ACTION_FOUND`; cada intruso genera una notificación heads-up independiente (ID incremental + tag por dirección) en lugar de sobrescribir la anterior; canales creados una sola vez; anti-duplicados de 15 s por dispositivo+acción.
- **Eficiencia mejorada**: servicio 100% basado en eventos (sin escaneo activo ni temporizadores), `android.text.format.DateFormat` cacheado, `ConcurrentHashMap` acotada, sin refresco duplicado en el primer arranque de `MainActivity`, y safe area superior/inferior respetada con WindowInsets.
- **Permisos**: `MainActivity.requestBluetoothPermissions()` solicita `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (API 31+) y `POST_NOTIFICATIONS` (API 33+) para que los avisos se muestren realmente.
- **Validación previa sin compilar localmente**: XML bien formado (5 archivos), llaves/paréntesis equilibrados en Kotlin, referencias `R.drawable.*` verificadas.
- **Pruebas**: nueva `BlueSkyGuardServiceTest.kt` (recursos del logo + límite de 100 intrusos) junto a `MainActivityTest.kt`.
- Documentación actualizada en `README.md` y `REPORTE_PROYECTO.md`.

## Archivos modificados
- `android_app/app/src/main/res/drawable/ic_launcher_foreground.xml` — glifo Bluetooth + candado celeste.
- `android_app/app/src/main/res/drawable/ic_launcher_background.xml` — fondo oscuro `#0F172A`.
- `android_app/app/src/main/res/drawable/ic_stat_bluesky.xml` — icono monocromo de notificaciones (nuevo).
- `android_app/app/src/main/kotlin/com/bluesky/android/BlueSkyGuardService.kt` — detección de intentos de conexión/emparejamiento, notificaciones únicas y optimizaciones.
- `android_app/app/src/main/kotlin/com/bluesky/android/MainActivity.kt` — solicitud de permisos de notificaciones/escaneo, evitar refresco duplicado, safe area inferior.
- `android_app/app/src/test/java/com/bluesky/android/BlueSkyGuardServiceTest.kt` — pruebas nuevas (nuevo).
- `README.md`, `REPORTE_PROYECTO.md`, `ESTADO.md` — documentación y estado.

## Siguiente paso exacto
Hacer `git add . && git commit && git push origin master`, supervisar los dos workflows en GitHub Actions (`gh run watch` / `gh run view --log-failed`) hasta confirmar en verde **APK** (`build_apk.yml`) y **AAB + APK release** (`build-release.yml`). Si algún paso falla, corregir, volver a hacer push y repetir hasta estado verde.
