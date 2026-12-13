package com.bluesky.android

import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pruebas automatizadas de la pantalla principal de BlueSky.
 *
 * Verifica que:
 *  - La actividad principal carga sin fallar.
 *  - Existe el interruptor "Activar escudo BlueSky" y es un Switch.
 *  - Siguen presentes los demás botones principales ("Actualizar dispositivos vinculados",
 *    "Limpiar historial de intrusos", botón de información "i").
 *  - El botón "Simular fallo (Prueba)" fue eliminado por completo (no lanza fallos intencionales).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityTest {

    /** Texto visible de una vista (TextView, Button y Switch heredan de TextView). */
    private fun viewText(v: View): String? = if (v is TextView) v.text.toString() else null

    /**
     * Busca recursivamente la primera vista cuyo texto coincida exactamente con [wanted].
     * Las vistas de esta pantalla se crean de forma programática (sin id), por lo que se
     * navega por la jerarquía de vistas en lugar de usar findViewById.
     */
    private fun findViewByText(root: View, wanted: String): View? {
        if (viewText(root) == wanted) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findViewByText(root.getChildAt(i), wanted)
                if (found != null) return found
            }
        }
        return null
    }

    @Test
    fun pantallaPrincipalCargaSinErrores() {
        val activity = Robolectric.setupActivity(MainActivity::class.java)
        assertNotNull("MainActivity debe iniciarse correctamente", activity)
        assertNotNull("La vista de contenido de la actividad debe existir",
            activity.findViewById<View>(android.R.id.content))
    }

    @Test
    fun existeInterruptorActivarEscudoBlueSky() {
        val activity = Robolectric.setupActivity(MainActivity::class.java)
        val root = activity.findViewById<View>(android.R.id.content)
        val interruptor = findViewByText(root, "Activar escudo BlueSky")
        assertNotNull("Debe existir el interruptor 'Activar escudo BlueSky'", interruptor)
        assertTrue("El interruptor 'Activar escudo BlueSky' debe ser un Switch",
            interruptor is Switch)
    }

    @Test
    fun noExisteBotonSimularFalloPrueba() {
        val activity = Robolectric.setupActivity(MainActivity::class.java)
        val root = activity.findViewById<View>(android.R.id.content)
        val boton = findViewByText(root, "Simular fallo (Prueba)")
        assertNull("El botón 'Simular fallo (Prueba)' debe haber sido eliminado por completo",
            boton)
    }

    @Test
    fun existenBotonesPrincipalesDeLaPantalla() {
        val activity = Robolectric.setupActivity(MainActivity::class.java)
        val root = activity.findViewById<View>(android.R.id.content)

        assertNotNull("Falta el botón 'Actualizar dispositivos vinculados'",
            findViewByText(root, "Actualizar dispositivos vinculados"))
        assertNotNull("Falta el botón 'Limpiar historial de intrusos'",
            findViewByText(root, "Limpiar historial de intrusos"))
        assertNotNull("Falta el botón de información 'i'", findViewByText(root, "i"))
    }
}
