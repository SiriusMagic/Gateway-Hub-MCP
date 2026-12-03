package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.assistant.overlay.Next
import com.zirakusa.gatewayhub.assistant.overlay.OverlayActions
import com.zirakusa.gatewayhub.assistant.overlay.OverlayPanel
import com.zirakusa.gatewayhub.assistant.overlay.OverlayRules
import com.zirakusa.gatewayhub.assistant.overlay.OverlayState
import com.zirakusa.gatewayhub.assistant.overlay.Phase
import com.zirakusa.gatewayhub.ui.HubTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The floating bubble of «Oye Lucía»: what follows each answer, how long it stays, the orb's loudness, and how it looks. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class OverlayTest {
    @get:Rule val compose = createComposeRule()

    private fun turn(say: Say, action: Action = Action.TIME) = Turn("qué hora es", true, Command(action), null, Reply(say), say != Say.NOT_UNDERSTOOD, 0)

    @Test fun whatFollowsAnAnswer() {
        assertEquals(Next.CLOSE, OverlayRules.after(turn(Say.TIME), asking = false, askingToCall = false))
        assertEquals(Next.ERROR, OverlayRules.after(turn(Say.NOT_UNDERSTOOD, Action.UNKNOWN), false, false))
        assertEquals(Next.ERROR, OverlayRules.after(turn(Say.UNKNOWN_APP, Action.OPEN), false, false))
        // A question listens again for the answer; a call asks «¿llamo?» and listens for sí/no.
        assertEquals(Next.LISTEN_AGAIN, OverlayRules.after(turn(Say.CONFIRM), asking = true, askingToCall = false))
        assertEquals(Next.LISTEN_AGAIN, OverlayRules.after(turn(Say.CONFIRM_CALL, Action.CALL), asking = true, askingToCall = true))
        assertEquals(Next.LISTEN_AGAIN, OverlayRules.after(turn(Say.ASK_CALL_CONTACT, Action.CALL), false, false))
        // Permissions, counting and «Puertos» («revisa la seguridad») need the full screen.
        listOf(Say.NEED_CONTACTS, Say.NEED_PHONE, Say.NEED_CALL_PERMISSION, Say.NEED_ACCESSIBILITY, Say.NEED_WRITE_SETTINGS, Say.COUNTING, Say.SECURITY)
            .forEach { assertEquals(it.name, Next.OPEN_LUCIA, OverlayRules.after(turn(it), false, false)) }
    }

    @Test fun timesAndLoudness() {
        assertEquals(1_800L, OverlayRules.closeDelay("Hecho."))
        assertEquals(2_750L, OverlayRules.closeDelay("x".repeat(30)))
        assertEquals(6_000L, OverlayRules.closeDelay("x".repeat(400)))
        assertEquals(0L, OverlayRules.closeDelay("Captura hecha.", Say.SCREENSHOT))
        // Eased, never above 1, and a quiet voice still shows (square root).
        assertEquals(0f, OverlayRules.loudness(0f, 0f), 0f)
        assertEquals(0.3f, OverlayRules.loudness(0f, 1f), 1e-6f)
        assertEquals(0.15f, OverlayRules.loudness(0f, 0.25f), 1e-6f)
        var l = 0f; repeat(40) { l = OverlayRules.loudness(l, 5f) }
        assertTrue(l <= 1f && l > 0.99f)
        assertEquals(900, OverlayRules.dragLimit(2_000))
    }

    @Test fun listeningThinkingAnswerAndProblem() {
        val ui = OverlayState("Luna").apply { visible = true; words = "pon música de Shakira"; loudness = 0.7f }
        var cancelled = 0; var sent = 0; var opened = 0
        compose.setContent { HubTheme { OverlayPanel(ui, OverlayActions(cancel = { cancelled++ }, send = { sent++ }, openLucia = { opened++ })) } }
        compose.onNodeWithText("Luna te escucha").assertExists()
        compose.onNodeWithText("pon música de Shakira").assertExists()
        compose.mainClock.advanceTimeBy(700)
        compose.onRoot().captureRoboImage("build/screenshots/lucia-overlay-listening.png")
        compose.onNodeWithText("Enviar").performClick(); assertEquals(1, sent)
        compose.onNodeWithText("Cancelar").performClick(); assertEquals(1, cancelled)

        ui.phase = Phase.PROCESSING
        compose.onNodeWithText("Un momento…").assertExists()
        compose.mainClock.advanceTimeBy(500)
        compose.onRoot().captureRoboImage("build/screenshots/lucia-overlay-thinking.png")

        ui.phase = Phase.ANSWER; ui.answer = "Reproduciendo Shakira en Stone."
        compose.onNodeWithText("Reproduciendo Shakira en Stone.").assertExists()
        compose.onNodeWithText("Cerrar").assertExists()

        ui.phase = Phase.ERROR; ui.words = "ponle salsa al perro"; ui.answer = "No te entendí. ¿Me lo dices de otra forma?"
        compose.onNodeWithText("No te entendí").assertExists()
        compose.onNodeWithText("Abrir Luna").performClick(); assertEquals(1, opened)
        compose.onNodeWithText("Reintentar").assertExists()
        compose.mainClock.advanceTimeBy(500)
        compose.onRoot().captureRoboImage("build/screenshots/lucia-overlay-error.png")

        ui.visible = false
        compose.mainClock.advanceTimeBy(400)
        assertFalse(compose.onAllNodes(androidx.compose.ui.test.hasText("Reintentar")).fetchSemanticsNodes().isNotEmpty())
    }
}
