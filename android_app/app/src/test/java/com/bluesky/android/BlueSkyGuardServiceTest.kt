package com.bluesky.android

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Pruebas de recursos del escudo y del historial de intrusos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlueSkyGuardServiceTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun iconosBluetoothYCandadoExisten() {
        assertNotNull(
            "Debe existir el icono foreground (Bluetooth + candado en celeste)",
            context.getDrawable(R.drawable.ic_launcher_foreground)
        )
        assertNotNull(
            "Debe existir el fondo del icono",
            context.getDrawable(R.drawable.ic_launcher_background)
        )
        assertNotNull(
            "Debe existir el icono monocromo de notificaciones",
            context.getDrawable(R.drawable.ic_stat_bluesky)
        )
    }

    @Test
    fun historialDeIntrusosSeGuardaYSeLimita() {
        val prefs = context.getSharedPreferences(BlueSkyGuardService.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(BlueSkyGuardService.KEY_INTRUSIONS, "").apply()

        repeat(105) { i ->
            BlueSkyGuardService.recordIntrusion(context, "intruso-$i")
        }

        val lines = prefs.getString(BlueSkyGuardService.KEY_INTRUSIONS, "")!!
            .split("\n").filter { it.isNotBlank() }
        assertEquals("El historial no debe superar 100 entradas", 100, lines.size)
        assertTrue("Debe conservar el intruso más reciente", lines.last() == "intruso-104")
    }
}
