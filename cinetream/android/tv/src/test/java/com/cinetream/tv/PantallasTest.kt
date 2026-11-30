package com.cinetream.tv

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Capturas de las pantallas de la app de la tele, contra un servidor de Cinetream que corre en la computadora.
 * Necesita CINETREAM_PRUEBA_SERVIDOR (por ejemplo http://127.0.0.1:3510) y, para las pantallas con cuenta,
 * CINETREAM_PRUEBA_SESION (el valor de la cookie cinetream_sesion de una cuenta de prueba).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class PantallasTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val servidor = System.getenv("CINETREAM_PRUEBA_SERVIDOR")
    private val carpeta = System.getenv("CINETREAM_PRUEBA_CAPTURAS") ?: "build/capturas"

    private fun preparar(sesion: String?) {
        assumeTrue("Falta CINETREAM_PRUEBA_SERVIDOR", servidor != null)
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("cinetream", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("servidor", servidor).apply {
            if (sesion != null) putString("sesion", sesion)
        }.commit()
    }

    private fun esperar(texto: String, ms: Long = 20_000) = compose.waitUntil(ms) {
        compose.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Before fun limpiar() { ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("progreso", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun ingresoConCodigo() {
        preparar(sesion = null)
        ActivityScenario.launch(MainActivity::class.java).use {
            esperar("TU CÓDIGO")
            compose.waitUntil(20_000) { compose.onAllNodes(hasText("······")).fetchSemanticsNodes().isEmpty() }
            compose.onRoot().captureRoboImage("$carpeta/1-ingreso.png")
        }
    }

    @Test fun inicioFichaYAjustes() {
        val sesion = System.getenv("CINETREAM_PRUEBA_SESION")
        assumeTrue("Falta CINETREAM_PRUEBA_SESION", sesion != null)
        preparar(sesion)
        ActivityScenario.launch(MainActivity::class.java).use {
            esperar("Recién agregadas")
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$carpeta/2-inicio.png")
            // Con el buscador: se escribe «Sintel» y se elige el resultado (como con el control: OK)
            compose.onAllNodes(hasText("Buscar") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Sintel")
            esperar("1 resultados")
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$carpeta/6-buscar.png")
            compose.onAllNodes(hasText("Sintel", substring = true, ignoreCase = true) and hasClickAction() and !hasSetTextAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            esperar("Reproducir")
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("$carpeta/3-ficha.png")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            esperar("Recién agregadas")
            compose.onAllNodes(hasText("Ajustes") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            esperar("Tu cuenta")
            compose.onRoot().captureRoboImage("$carpeta/5-ajustes.png")
        }
    }

    @Test fun limiteDePantallas() {
        val sesion = System.getenv("CINETREAM_PRUEBA_SESION")
        assumeTrue(sesion != null && System.getenv("CINETREAM_PRUEBA_LIMITE") != null)
        preparar(sesion)
        val intent = Intent(ApplicationProvider.getApplicationContext(), ReproductorActivity::class.java)
            .putExtra("id", "sintel").putExtra("titulo", "Sintel").putExtra("video", "$servidor/videos/no-existe.mp4").putExtra("anuncios", false)
        ActivityScenario.launch<ReproductorActivity>(intent).use {
            esperar("Cortar ahí y ver acá")
            compose.onRoot().captureRoboImage("$carpeta/4-limite-de-pantallas.png")
        }
    }
}
