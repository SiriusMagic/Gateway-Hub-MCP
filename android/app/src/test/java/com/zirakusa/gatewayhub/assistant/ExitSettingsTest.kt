package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.data.FakeHttps
import com.zirakusa.gatewayhub.data.FakeKeystore
import com.zirakusa.gatewayhub.data.FakeNet
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.data.chatAnswer
import com.zirakusa.gatewayhub.data.newProcess
import com.zirakusa.gatewayhub.ui.HubTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Configuración › Salida a internet, as the person sees it, and the order that opens it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class ExitSettingsTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun fresh() { FakeKeystore.install(); newProcess() }
    @After fun done() { FakeKeystore.remove(); newProcess() }

    @Test fun offFromTheFactorySetUpTurnedOnAndTried() {
        val state = AssistantState(Brain(FakeHands()))
        state.openArkaPage(ArkaOrders.Page.EXIT.name)
        assertEquals(SettingsSection.API, state.settingsSection)
        FakeNet { FakeHttps(it, body = chatAnswer("ok")) }.use { net ->
            compose.setContent { HubTheme { SettingsScreen(state, AssistantActions()) } }
            compose.onNodeWithText("Apagada: nada sale").assertExists()
            compose.onRoot().captureRoboImage("build/screenshots/settings-exit-off.png")
            val switch = compose.onAllNodes(isToggleable()).onFirst()
            switch.assertIsOff().performClick()
            compose.onNodeWithText("Primero guarda la dirección y el modelo.").assertExists(); switch.assertIsOff()
            compose.onNodeWithText("Probar").assertIsNotEnabled()
            compose.onNodeWithText("Dirección de tu Worker (https)").performTextInput("http://mio.example.dev")
            compose.onNodeWithText("Guardar").performScrollTo().performClick()
            compose.onAllNodesWithText("Escribe una dirección https:// sin usuario ni «?».").onFirst().assertExists()
            assertFalse(InternetExit.configured(context))
            compose.onNodeWithText("Dirección de tu Worker (https)").performScrollTo().performTextInput("https://mio.example.dev")   // joins what was there: still wrong
            compose.onNodeWithText("Guardar").performScrollTo().performClick()
            assertFalse(InternetExit.configured(context))
            assertTrue(net.asked.isEmpty())
        }
    }

    @Test fun onceSavedItIsTurnedOnAndTried() {
        val state = AssistantState(Brain(FakeHands()))
        state.openSettings(SettingsSection.API)
        FakeNet { FakeHttps(it, body = chatAnswer("ok")) }.use { net ->
            compose.setContent { HubTheme { SettingsScreen(state, AssistantActions()) } }
            compose.onNodeWithText("Dirección de tu Worker (https)").performTextInput("https://mio.example.dev")
            compose.onNodeWithText("Nombre del modelo").performTextInput("mi-modelo")
            compose.onNodeWithText("Clave (si la pide)").performScrollTo().performTextInput("clave-de-prueba-1234")
            val shown = compose.onNodeWithText("Clave (si la pide)").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
            assertEquals("•".repeat(20), shown)                                                    // typed hidden
            compose.onNodeWithText("Guardar").performScrollTo().performClick()
            compose.onNodeWithText("Guardado. La clave queda cifrada en el teléfono.").assertExists()
            assertTrue(InternetExit.hasKey(context)); assertFalse(InternetExit.on(context)); assertTrue(net.asked.isEmpty())
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Permitir la salida"))
            val switch = compose.onAllNodes(isToggleable()).onFirst()
            switch.performClick(); switch.assertIsOn(); assertTrue(net.asked.isEmpty())
            compose.onRoot().captureRoboImage("build/screenshots/settings-exit-on.png")
            compose.onNodeWithText("Probar").performScrollTo().assertIsEnabled().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Tu Worker respondió bien.").fetchSemanticsNodes().isNotEmpty() }
            assertEquals("https://mio.example.dev/v1/chat/completions", net.asked.single().url.toString())
            compose.onNodeWithText("Borrar clave").performScrollTo().performClick()
            assertFalse(InternetExit.hasKey(context))
        }
    }

    @Test fun theOrderOnlyOpensThePage() {
        for (t in listOf("abre la salida a internet", "salida a internet", "configura la salida a internet"))
            Parser.parse(t).let { assertEquals(t, Action.ARKA_PAGE, it.action); assertEquals(t, "EXIT", it["page"]) }
        for (t in listOf("enciende la salida a internet", "apaga la salida a internet", "borra las credenciales"))
            assertFalse(t, Parser.parse(t)["page"] == "EXIT")
    }
}
