package com.bluesky.android

import android.app.Application

/**
 * Punto de entrada de proceso de BlueSky.
 *
 * Inicializa la captura global de fallos antes de crear cualquier Activity o
 * Service y programa en segundo plano el envío de reportes pendientes.
 */
class BlueSkyApp : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        CrashReporter.sendPendingCrashAsync(this)
    }
}
