package com.zirakusa.gatewayhub

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.data.HubJson
import com.zirakusa.gatewayhub.ui.EmptyState
import com.zirakusa.gatewayhub.ui.ErrorState
import com.zirakusa.gatewayhub.ui.HomeScreen
import com.zirakusa.gatewayhub.ui.HubActions
import com.zirakusa.gatewayhub.ui.HubTab
import com.zirakusa.gatewayhub.ui.HubTheme
import com.zirakusa.gatewayhub.ui.LoginScreen
import com.zirakusa.gatewayhub.ui.OfflineBanner
import com.zirakusa.gatewayhub.ui.SkeletonList
import com.zirakusa.gatewayhub.ui.UiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Estados y errores» as the owner sees them in Arka; images in build/screenshots/estado-*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class StatesScreenTest {
    @get:Rule val compose = createComposeRule()
    private val hub = HubJson.state(STATE_JSON)
    private val connected = UiState(hubUrl = "https://stone-hub.example.workers.dev", connected = true, hub = hub)
    private class Counting : HubActions {
        var refreshed = 0
        override fun refresh() { refreshed++ }; override fun logout() {}; override fun dismissMessage() {}; override fun dismissCreated() {}
        override fun setPaused(id: String, paused: Boolean) {}; override fun revoke(id: String) {}
        override fun createAgent(name: String, apps: List<String>, readOnly: Boolean, days: Int) {}
        override fun pauseAll() {}; override fun setLockdown(on: Boolean) {}
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent { HubTheme { content() } }
    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage("build/screenshots/estado-$name.png") }

    @Test fun theHubThatCannotBeReadHasAWayOutAndRetry() {
        val actions = Counting()
        show { HomeScreen(connected.copy(hub = null, error = "El hub respondió algo inesperado."), actions) }
        compose.onNodeWithText("No se pudo leer el hub").assertIsDisplayed()
        // The same words are also in the snackbar for a moment; the error screen keeps them.
        compose.onAllNodesWithText("El hub respondió algo inesperado.").onFirst().assertExists()
        compose.onNodeWithText("Ir a Lucía").assertIsDisplayed()
        shot("hub-error")
        compose.onNodeWithText("Reintentar").performClick()
        assertEquals(1, actions.refreshed)
    }

    @Test fun emptySaysWhatToDoAndItsButtonWorks() {
        var added = 0
        show { EmptyState(Icons.Outlined.Inbox, "Nada aquí", "Toca «Actualizar».", actionLabel = "Actualizar") { added++ } }
        compose.onNodeWithText("Nada aquí").assertIsDisplayed()
        compose.onNodeWithText("Actualizar").performClick()
        assertEquals(1, added)
    }

    @Test fun noAgentsSaysWhatToDo() {
        show { HomeScreen(connected.copy(hub = hub.copy(agents = emptyList())), Counting(), HubTab.AGENTS) }
        compose.onNodeWithText("Aún no hay agentes").assertIsDisplayed()
        shot("agentes-vacio")
    }

    @Test fun anAgentLinkInTheLoginIsSaidUnderTheField() {
        show { LoginScreen(UiState(hubUrl = "https://stone-hub.example.workers.dev")) { } }
        compose.onNode(hasSetTextAction()).performTextInput("gw_" + "x".repeat(30))
        compose.onNodeWithText("Eso es el enlace de un agente", substring = true).assertIsDisplayed()
        shot("login-campo")
    }

    @Test fun theSharedPiecesShowWhatTheySay() {
        var back = 0
        compose.mainClock.autoAdvance = false
        show { Column {
            OfflineBanner(offline = true)
            SkeletonList(rows = 2)
            ErrorState(onBack = { back++ })
        } }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Sin conexión", substring = true).assertExists()
        compose.onNodeWithContentDescription("Cargando").assertExists()
        compose.onNodeWithText("Algo salió mal").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/estado-piezas.png")
        compose.onNodeWithText("Volver").performClick()
        assertEquals(1, back)
    }
}
