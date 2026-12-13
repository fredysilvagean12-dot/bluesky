import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Firma de release: lee android_app/key.properties si existe.
// Plantilla sin contraseñas en android_app/key.properties.example
// NUNCA se commitea key.properties ni el keystore (.jks/.keystore).
val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}
val hasReleaseSigning = keystorePropertiesFile.exists()

// Configuración de Supabase: lee android_app/local.properties o variables de entorno.
// Plantilla en android_app/local.properties.example (local.properties está en .gitignore).
val localPropertiesFile = rootProject.file("local.properties")
val localProperties = Properties()
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}

fun resolveConfigValue(key: String, defaultValue: String): String {
    val fromProp = (project.findProperty(key) as String?)?.trim()
    if (!fromProp.isNullOrEmpty()) return fromProp
    val fromLocal = localProperties.getProperty(key)?.trim()
    if (!fromLocal.isNullOrEmpty()) return fromLocal
    val fromEnv = System.getenv(key)?.trim()
    if (!fromEnv.isNullOrEmpty()) return fromEnv
    return defaultValue
}

fun escapeBuildConfigString(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

val placeholderSupabaseUrl = "https://TU_PROYECTO.supabase.co"
val placeholderSupabaseAnonKey = "TU_SUPABASE_ANON_KEY"
val supabaseUrl = resolveConfigValue("SUPABASE_URL", placeholderSupabaseUrl)
val supabaseAnonKey = resolveConfigValue("SUPABASE_ANON_KEY", placeholderSupabaseAnonKey)

println(
    "BlueSky BuildConfig -> SUPABASE_URL configurada: ${supabaseUrl.isNotBlank() && supabaseUrl != placeholderSupabaseUrl}, " +
        "SUPABASE_ANON_KEY configurada: ${supabaseAnonKey.isNotBlank() && supabaseAnonKey != placeholderSupabaseAnonKey}"
)

android {
    namespace = "com.bluesky.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bluesky.android"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "SUPABASE_URL", "\"${escapeBuildConfigString(supabaseUrl)}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${escapeBuildConfigString(supabaseAnonKey)}\"")
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                keyAlias = keystoreProperties["keyAlias"] as String?
                keyPassword = keystoreProperties["keyPassword"] as String?
                storePassword = keystoreProperties["storePassword"] as String?
                storeFile = keystoreProperties["storeFile"]?.let { rootProject.file(it.toString()) }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = false
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    // No AndroidX, Compose, Material3, ni otras dependencias externas en código de producción.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.11.1")
}
