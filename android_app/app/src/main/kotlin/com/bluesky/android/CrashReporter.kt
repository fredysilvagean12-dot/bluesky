package com.bluesky.android

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captura global de fallos no controlados y envío diferido a Supabase.
 *
 * - En [install], registra un [Thread.UncaughtExceptionHandler] antes de
 *   inicializar la interfaz de usuario.
 * - Si ocurre un crash, persiste los datos básicos del fallo en
 *   `context.filesDir/pending_crash_report.json` de forma síncrona y delega
 *   siempre al manejador previo del sistema.
 * - En el siguiente arranque, [sendPendingCrashAsync] envía el reporte en un
 *   hilo secundario usando [HttpURLConnection] (sin dependencias externas) y
 *   solo elimina el archivo local si Supabase responde 2xx.
 */
object CrashReporter {

    private const val TAG = "BlueSkyCrashReporter"
    private const val CRASH_FILE_NAME = "pending_crash_report.json"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val PLACEHOLDER_URL = "https://TU_PROYECTO.supabase.co"
    private const val PLACEHOLDER_KEY = "TU_SUPABASE_ANON_KEY"

    private val installed = AtomicBoolean(false)
    private val sending = AtomicBoolean(false)

    private data class HttpResult(val statusCode: Int, val body: String)

    /**
     * Instala el manejador global de excepciones no controladas una sola vez.
     */
    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return

        val appContext = context.applicationContext ?: context
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        val crashHandler = Thread.UncaughtExceptionHandler { thread, throwable ->
            try {
                writeCrashReport(appContext, throwable)
            } catch (t: Throwable) {
                Log.e(TAG, "No se pudo guardar el reporte de fallo local: ${t.message}", t)
            } finally {
                if (previousHandler != null) {
                    previousHandler.uncaughtException(thread, throwable)
                }
            }
        }

        Thread.setDefaultUncaughtExceptionHandler(crashHandler)
        Log.d(TAG, "CrashReporter instalado correctamente.")
    }

    /**
     * Verifica en segundo plano si hay un reporte pendiente y lo envía a Supabase.
     */
    fun sendPendingCrashAsync(context: Context) {
        val appContext = context.applicationContext ?: context
        val crashFile = File(appContext.filesDir, CRASH_FILE_NAME)
        if (!crashFile.exists()) {
            Log.d(TAG, "No hay reportes de fallo pendientes por enviar.")
            return
        }

        val supabaseUrl = BuildConfig.SUPABASE_URL.trim()
        val supabaseAnonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        if (!hasValidCredentials(supabaseUrl, supabaseAnonKey)) {
            Log.e(
                TAG,
                "No se puede enviar el fallo pendiente: credenciales de Supabase vacías o con placeholder en BuildConfig " +
                    "(urlEmpty=${supabaseUrl.isBlank()}, keyEmpty=${supabaseAnonKey.isBlank()}, " +
                    "urlPlaceholder=${supabaseUrl == PLACEHOLDER_URL}, keyPlaceholder=${supabaseAnonKey == PLACEHOLDER_KEY})."
            )
            return
        }

        if (!sending.compareAndSet(false, true)) return

        Thread(
            {
                try {
                    val payload = try {
                        crashFile.readText(Charsets.UTF_8)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error leyendo el reporte de fallo local: ${t.message}", t)
                        ""
                    }

                    if (payload.isBlank()) {
                        Log.e(TAG, "El archivo de reporte local estaba vacío; se eliminará.")
                        crashFile.delete()
                        return@Thread
                    }

                    val endpoint = "${supabaseUrl.trimEnd('/')}/rest/v1/app_crashes"
                    Log.d(TAG, "Enviando reporte de fallo pendiente a Supabase: $endpoint")

                    val result = postJson(endpoint, supabaseAnonKey, payload)
                    if (result.statusCode in 200..299) {
                        Log.d(
                            TAG,
                            "Reporte de fallo enviado a Supabase con éxito. Código HTTP: ${result.statusCode}"
                        )
                        crashFile.delete()
                    } else {
                        Log.e(
                            TAG,
                            "Error al enviar reporte de fallo a Supabase. Código HTTP: ${result.statusCode}, " +
                                "respuesta: ${result.body}"
                        )
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Fallo de red o excepción al enviar reporte a Supabase: ${t.message}", t)
                    // Conservar el archivo local para reintentar en el próximo inicio.
                } finally {
                    sending.set(false)
                }
            },
            "BlueSkyCrashReporter"
        ).start()
    }

    private fun writeCrashReport(context: Context, throwable: Throwable) {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val deviceModel = "$manufacturer $model".trim().ifEmpty { "unknown" }

        // Columnas exactas de la tabla public.app_crashes en Supabase:
        // android_version, device_model, app_version, error_message, stack_trace
        val json = JSONObject().apply {
            put("android_version", Build.VERSION.RELEASE ?: "unknown")
            put("device_model", deviceModel)
            put("app_version", resolveAppVersion(context))
            put("error_message", throwable.message ?: throwable.javaClass.name)
            put("stack_trace", throwable.stackTraceToString())
        }

        val crashFile = File(context.filesDir, CRASH_FILE_NAME)
        crashFile.writeText(json.toString(), Charsets.UTF_8)
        Log.e(TAG, "Fallo crítico guardado localmente en ${crashFile.absolutePath}", throwable)
    }

    private fun resolveAppVersion(context: Context): String {
        val buildVersion = BuildConfig.VERSION_NAME
        if (buildVersion.isNotBlank()) return buildVersion

        return try {
            val pm = context.packageManager
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            packageInfo.versionName ?: "unknown"
        } catch (_: Throwable) {
            "unknown"
        }
    }

    private fun hasValidCredentials(url: String, anonKey: String): Boolean {
        if (url.isBlank() || anonKey.isBlank()) return false
        if (url == PLACEHOLDER_URL || anonKey == PLACEHOLDER_KEY) return false
        if (!url.startsWith("https://") && !url.startsWith("http://")) return false
        return true
    }

    private fun postJson(endpoint: String, anonKey: String, jsonBody: String): HttpResult {
        var connection: HttpURLConnection? = null
        return try {
            val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setFixedLengthStreamingMode(bodyBytes.size)
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Authorization", "Bearer $anonKey")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Prefer", "return=minimal")
            }

            connection.outputStream.use { out ->
                out.write(bodyBytes)
                out.flush()
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = try {
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            } catch (_: Throwable) {
                ""
            }
            HttpResult(code, body)
        } finally {
            connection?.disconnect()
        }
    }
}
