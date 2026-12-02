# DEPLOY — BlueSky Android (`.aab` + `.apk` firmado)

Guía completa para compilar **futuras versiones** de la app Android de BlueSky
(`android_app/`) en formato **Android App Bundle (.aab)** y **APK de producción
release firmado (.apk)**.

Hay dos caminos:

- **Recomendado — compilar en la nube con GitHub Actions** (nada pesa en tu
  celular): [`.github/workflows/build-release.yml`](#1-compilar-en-la-nube-github-actions-recomendado).
- **Fallback local** (requiere **JDK 17 + Gradle 8.9 + Android SDK**; **no
  recomendado en Termux/Android por peso**): [comandos exactos locales](#3-comandos-exactos-para-compilar-futuras-versiones-local-opcional).

> **No se usa Gradle Wrapper.** El repo **no** contiene `gradlew`, `gradlew.bat`
> ni `gradle/wrapper/gradle-wrapper.jar`. GitHub Actions **instala Gradle
> directamente** (`gradle-version: '8.9'`) y ejecuta `gradle`. En local, instala
> Gradle 8.9. Esto evita el error
> **"At least one Gradle Wrapper Jar failed validation"** (`gradle/actions/setup-gradle`
> valida automáticamente los `gradle-wrapper.jar` del repo; aquí no hay ninguno).

---

## Requisitos del proyecto

| Elemento | Valor en `android_app/` |
|---|---|
| Tipo | Android nativo Kotlin (Gradle Kotlin DSL) |
| Gradle | **8.9** (CI lo instala; local: Gradle 8.9 instalado; **sin wrapper**) |
| Android Gradle Plugin | **8.5.0** |
| Kotlin | **1.9.24** |
| **JDK** | **17** (Temurin/OpenJDK 17) |
| `compileSdk` / `targetSdk` | **34** (Android 14) |
| `minSdk` | **29** (Android 10+) |
| `applicationId` / `namespace` | `com.bluesky.android` |
| Sin dependencias externas | No AndroidX / Compose / Material3 |

Variables de entorno (solo para build **local**):

```bash
export JAVA_HOME=...        # ruta a tu JDK 17
export ANDROID_HOME=...     # ruta al Android SDK
# o crear android_app/local.properties con: sdk.dir=/ruta/al/Android/Sdk
# local.properties NUNCA se sube a git.
# Gradle 8.9 debe estar en el PATH (binario `gradle`).
```

---

## 1) Compilar en la nube: GitHub Actions (recomendado)

**Nada pesa en tu celular.** Un runner `ubuntu-latest` instala JDK 17 +
Gradle 8.9 + Android SDK, compila y publica los artefactos.

### 1.1 Workflow

Archivo: **`.github/workflows/build-release.yml`**

- Nombre del workflow: `Build release (.aab + .apk)`
- Job: `build-release` (`ubuntu-latest`, `working-directory: android_app`)
- Pasos relevantes:
  1. `actions/checkout@v4`
  2. `actions/setup-java@v4` — Temurin **JDK 17**
  3. `gradle/actions/setup-gradle@v4` con:
     - `gradle-version: '8.9'` (instala Gradle en el runner; **no se usa wrapper**)
     - **`validate-wrappers: false`** (desactiva la validación de
       `gradle-wrapper.jar`; en v4 el input real es `validate-wrappers`, no
       `wrapper-validation-action-input`. Se incluye además
       `wrapper-validation-action-input: DISABLED` por compatibilidad; si la
       acción no lo reconoce, lo ignora, y como no hay `gradle-wrapper.jar` en
       el repo no hay nada que validar.)
     - no se usa `cache: gradle` de `setup-java` junto a `setup-gradle`
       (incompatibles según docs oficiales; `setup-gradle` gestiona el caché).
  4. **Decodifica el keystore**: `printf '%s' "$KEYSTORE_BASE64" | tr -d ' \n\r\t' | base64 --decode > keystore.jks`
  5. **Crea `key.properties`** temporal en `android_app/` (nunca se commitea)
     con `storePassword`, `keyPassword`, `keyAlias`, `storeFile=keystore.jks`
  6. **Compila**: `gradle --no-daemon --stacktrace clean bundleRelease assembleRelease`
  7. **Borra credenciales temporales** (`keystore.jks`, `key.properties`) con `if: always()`
  8. **Artifacts**: `actions/upload-artifact@v4`
     - `bluesky-release-aab` → `android_app/app/build/outputs/bundle/release/*.aab`
     - `bluesky-release-apk` → `android_app/app/build/outputs/apk/release/*.apk`
  9. **GitHub Release** (`softprops/action-gh-release@v2`) cuando hay tag `v*`,
     adjuntando `.aab` + `.apk`. `permissions: contents: write`.
- Disparadores (`on:`):
  - `workflow_dispatch` (manual desde la pestaña **Actions**)
  - `push` de **tags** `v*` (p. ej. `v1.0.0`)

#### Otro workflow activo

`.github/workflows/build_apk.yml` (`Build BlueSky APK`, debug `assembleDebug`)
usa igualmente `gradle/actions/setup-gradle@v4` + `gradle-version: '8.9'` +
**`validate-wrappers: false`** + `gradle` (no `./gradlew`), también sin wrapper
en el repo.

### 1.2 Secretos de GitHub a crear

**Settings → Secrets and variables → Actions → New repository secret**

| Secreto | Qué poner |
|---|---|
| `KEYSTORE_BASE64` | Tu `keystore.jks` entero codificado en **Base64 de una sola línea** (ver §2). |
| `KEY_ALIAS` | **Alias** de la clave dentro del keystore (el mismo `alias` del `keytool`). |
| `KEY_PASSWORD` | **Contraseña de la clave** (key password). |
| `STORE_PASSWORD` | **Contraseña del keystore** (store password). |

Las contraseñas **nunca** van en el repo, ni en `key.properties`, ni en logs;
solo en estos secretos. GitHub no expone `secrets.*` a forks ni a PRs externos.

### 1.3 Cómo disparar una build

1. Sube tus cambios a GitHub (`git push`).
2. **Sube la versión** antes de compilar (ver §4).
3. Elige uno:
   - **Manual:** Actions → *Build release (.aab + .apk)* → **Run workflow**.
   - **Tag:** `git tag v1.0.0 && git push origin v1.0.0` → build + **GitHub Release**.
4. Al terminar, descarga en la pestaña del workflow:
   - **Artifacts → `bluesky-release-aab`** (`.aab` para Google Play),
   - **Artifacts → `bluesky-release-apk`** (`.apk` firmado para instalar/testear),
   - o desde **Releases** si compilaste con tag `v*`.

### 1.4 Resultado (nombres por defecto)

- **.aab**: `android_app/app/build/outputs/bundle/release/app-release.aab`
- **.apk**: `android_app/app/build/outputs/apk/release/app-release.apk`

---

## 2) Firma: generar tu keystore `.jks` en Termux y convertirlo a Base64

La firma es **obligatoria** para release. El `.aab`/`.apk` se firma con TU clave
privada. **Guarda el keystore + contraseñas a salvo (backup offline): si lo
pierdes no podrás firmar actualizaciones.** (Con Google Play App Signing puedes
resetear la *clave de subida*, pero necesitas acceso a tu cuenta de Play.)

### 2.1 Requisitos en Termux

```bash
pkg install openjdk-17
# keytool viene con el JDK
keytool -help
```

### 2.2 Generar el keystore `.jks` (comando exacto)

```bash
keytool -genkeypair -v \
  -keystore ~/keystore.jks \
  -alias bluesky \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -storetype JKS
```

- `-keystore ~/keystore.jks`: ruta del `.jks`. Genéralo **fuera del repo**.
- `-alias bluesky`: **alias** → va al secreto `KEY_ALIAS` (o a `keyAlias`).
- `-keyalg RSA -keysize 2048 -validity 10000`: RSA 2048, ~27 años.
- Te **preguntará de forma interactiva**:
  - *contraseña del keystore* (→ `STORE_PASSWORD`; no la pongas en la línea de
    comandos para no dejarla en el historial),
  - *contraseña de la clave* (→ `KEY_PASSWORD`; Enter para reutilizar la del keystore),
  - datos del certificado: *Nombre y apellidos, Unidad, Organización, Ciudad,
    Estado, Código de país* → `Enter` para dejarlos en blanco/"Unknown".

### 2.3 Convertir el `.jks` a Base64 (una sola línea) para el secreto `KEYSTORE_BASE64`

```bash
# Termux / Linux (coreutils base64). -w 0 = sin saltos de línea:
base64 -w 0 ~/keystore.jks > ~/keystore.base64

# Ver la cadena para copiarla:
cat ~/keystore.base64
```

- Pega **todo el contenido** de `~/keystore.base64` en el secreto `KEYSTORE_BASE64`.
  (En GitHub puedes pegar también con saltos de línea; el workflow los limpia.)
- `~/keystore.base64` **no** se sube a git (está en `.gitignore` y está fuera del repo).

Verificar que el Base64 reconstruye el keystore exacto:

```bash
base64 -d ~/keystore.base64 > /data/data/com.termux/files/usr/tmp/opencode/keystore-check.jks
keytool -list -keystore /data/data/com.termux/files/usr/tmp/opencode/keystore-check.jks -alias bluesky
# pide la contraseña del keystore; si lista el alias, el Base64 es correcto.
```

> En macOS usa `base64 -i ~/keystore.jks` (o `base64 -i ~/keystore.jks | tr -d '\n'`);
> en Termux/Android el comando `base64` es el de coreutils de arriba.

### 2.4 Firma para build LOCAL (opcional)

```bash
cp android_app/key.properties.example android_app/key.properties
# edita android_app/key.properties:
#   storePassword=TU_STORE_PASSWORD
#   keyPassword=TU_KEY_PASSWORD
#   keyAlias=bluesky
#   storeFile=keystore.jks          # relativo a android_app/  -> android_app/keystore.jks
# (o ruta absoluta; el build resuelve storeFile contra android_app/)
cp ~/keystore.jks android_app/keystore.jks   # SOLO local; está en .gitignore
```

- Plantilla sin contraseñas: **`android_app/key.properties.example`** (SÍ se sube).
- `android_app/key.properties` real: **NUNCA se sube** (`.gitignore`).
- `*.jks` / `*.keystore` / `keystore.jks` / `keystore.base64`: **NUNCA se suben** (`.gitignore`).
- `local.properties` (ruta del SDK): **NUNCA se sube**.
- Carpetas de compilación (`build/`, `**/build/`, `.gradle/`, `.kotlin/`, `out/`, `bin/`,
  `.externalNativeBuild/`, `.cxx/`, `captures/`, `.idea/`, `*.iml`): **ignoradas**.

Cómo lee la firma Gradle (`android_app/app/build.gradle.kts`): si
`android_app/key.properties` existe, aplica `signingConfigs.release` a
`buildTypes.release`; si no existe, el release sale **sin firmar**.

---

## 3) Comandos exactos para compilar futuras versiones (local, opcional)

> **Recomendado usar la nube (§1).** Esto es fallback. En Termux/Android puede
> pesar mucho; necesita **JDK 17 + Gradle 8.9 + Android SDK** completos.
> **No se usa wrapper.**

```bash
cd android_app

# (una vez) asegura JDK 17, Gradle 8.9 y Android SDK
export JAVA_HOME=/ruta/a/jdk-17
export ANDROID_HOME=/ruta/al/Android/Sdk
export PATH=/ruta/a/gradle-8.9/bin:$PATH     # binario `gradle`
# o: echo "sdk.dir=/ruta/al/Android/Sdk" > local.properties

# Firma local (opcional): key.properties + keystore.jks como en §2.4

# --- Android App Bundle (.aab) para Google Play ---
gradle clean bundleRelease
# salida: app/build/outputs/bundle/release/app-release.aab

# --- APK de producción release firmado ---
gradle assembleRelease
# salida: app/build/outputs/apk/release/app-release.apk

# --- Ambos a la vez ---
gradle clean bundleRelease assembleRelease
```

Comando mínimo **exacto** para una futura versión `.aab`:

```bash
cd android_app && gradle clean bundleRelease
```

En **GitHub Actions** (§1), el comando exacto que corre es:

```bash
cd android_app && gradle --no-daemon --stacktrace clean bundleRelease assembleRelease
```

---

## 4) Subir la versión en cada release

Edita `android_app/app/build.gradle.kts` → `android.defaultConfig`:

```kotlin
versionCode = 1        // ENTERO, debe SUBIR siempre (+1) para Google Play
versionName = "1.0"    // versión visible, semver p. ej. "1.0.1"
```

Google Play **rechaza** un `versionCode` igual o menor que uno ya subido.
Antes de disparar la build (manual o con `git tag vX.Y.Z`), haz commit de este cambio.

---

## 5) Verificar la firma del artefacto

```bash
# .aab (JAR signing / v1): certificado
keytool -printcert -jarfile app-release.aab
jarsigner -verify app-release.aab

# .apk (v1/v2/v3): Android SDK build-tools; en Termux: pkg install apksigner
apksigner verify --print-certs app-release.apk

# ver el contenido del bundle
unzip -l app-release.aab | head
```

Los CN/OU/O del certificado deben ser TU dato; la huella (SHA-256) debe coincidir
siempre con la MISMA clave en cada versión. **Google Play exige que todas las
actualizaciones estén firmadas con la misma clave** (idealmente Play App Signing).

---

## 6) Preparar el commit y subirlo a GitHub

### 6.1 Comprobar que no se suben credenciales ni builds

```bash
cd /data/data/com.termux/files/home/bluesky   # raíz del repo

git status --short
# revisa que NO aparezcan: keystore.jks, *.keystore, key.properties,
# keystore.base64, local.properties, build/, .gradle/, ...

# comprobar patrones ignorados:
git check-ignore -v android_app/key.properties android_app/keystore.jks \
  android_app/build android_app/app/build .gradle || true
```

### 6.2 `.gitignore`

Se endureció `.gitignore` (raíz) y `android_app/.gitignore`:

- **Firma (NUNCA):** `*.jks`, `*.keystore`, `key.properties`, `key.properties.*`
  (con `!key.properties.example`), `keystore.jks`, `keystore.base64`, `*.p12`,
  `*.pfx`, `*.pem`, `local.properties`.
- **Builds (NUNCA):** `.gradle/`, `.kotlin/`, `build/`, `**/build/`, `out/`,
  `bin/`, `.externalNativeBuild/`, `.cxx/`, `captures/`, `.idea/`, `*.iml`,
  y salidas `*.apk`, `*.aab`, `*.ap_`.
- **Sí se sube:** `android_app/key.properties.example`, el workflow
  `.github/workflows/build-release.yml` (+ `build_apk.yml`), `DEPLOY.md`, y el
  código fuente. **No** se sube ningún `gradle-wrapper.jar` (no se usa wrapper).

### 6.3 Comandos

```bash
cd /data/data/com.termux/files/home/bluesky

git add .                       # respeta .gitignore
git status --short              # REVISA: sin keystore / key.properties / build/
git commit -m "CI: GitHub Actions release (.aab + .apk) sin wrapper; validate-wrappers=false"

# subir a GitHub (remote ya configurado como 'origin'):
git push origin master

# y disparar release en la nube con tag:
# git tag v1.0.0 && git push origin v1.0.0
```

> **Hard line / higiene:** nunca hagas `git add keystore.jks` ni
> `git add android_app/key.properties`. Si algo se subió por error, rota el
> keystore/password inmediatamente; un secreto filtrado no se puede "des-subir".

---

## 7) Checklist rápido

- [ ] JDK 17 (local) / `setup-java@v4` 17 (CI).
- [ ] **Gradle 8.9** disponible; **sin `gradle-wrapper.jar` en el repo**.
- [ ] `gradle/actions/setup-gradle@v4` con `gradle-version: '8.9'` +
      **`validate-wrappers: false`**; comando `gradle ... bundleRelease assembleRelease`.
- [ ] `keystore.jks` + contraseñas a salvo (backup offline); **no** en git.
- [ ] Secretos GitHub: `KEYSTORE_BASE64`, `KEY_ALIAS`, `KEY_PASSWORD`, `STORE_PASSWORD`.
- [ ] `android_app/key.properties.example` presente; `key.properties` ignorado.
- [ ] `versionCode` (+1) y `versionName` actualizados.
- [ ] `.gitignore` cubre `*.jks`, `*.keystore`, `key.properties`, `build/`, `.gradle/`, `.kotlin/`, `*.apk`, `*.aab`.
- [ ] Workflow `.github/workflows/build-release.yml` listo (artifacts + GitHub Release).
- [ ] Commit preparado; `git push origin master`; tag `v*` para release en la nube.
