package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.security.CrashLog
import com.zirakusa.gatewayhub.ui.HubTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The two chats («Asistente»: only the rules; «Modelo»: only the model), the new bar, and «Errores de Arka». */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class ChatsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun eachChatKeepsItsOwnConversation() {
        val state = AssistantState(Brain(FakeHands()))
        state.openChat(ChatKind.ASSISTANT)
        assertEquals(AnswerMode.RULES, state.modeNow())
        state.send("qué hora es", byVoice = false)
        assertEquals(1, state.turns.size)
        state.openChat(ChatKind.MODEL)
        assertTrue(state.turns.isEmpty())                       // the model's chat starts empty
        assertEquals(AnswerMode.RULES, state.modeNow())         // no model on this phone: nothing but the rules could run
        state.openChat(ChatKind.ASSISTANT)
        assertEquals("qué hora es", state.turns.single().heard) // and the assistant's comes back
        assertEquals(ChatKind.ASSISTANT, ChatKind.from("raro"))
    }

    @Test fun theBarAndTheTabs() {
        val state = AssistantState(Brain(FakeHands())).apply { openChat(ChatKind.ASSISTANT) }
        var chosen: ChatKind? = null
        compose.setContent { HubTheme { AssistantScreen(state, AssistantActions(chatChosen = { chosen = it })) } }
        compose.onNodeWithText("Reglas de Lucía").assertExists()                  // the chip: who answers here
        compose.onNodeWithContentDescription("Nuevo chat y modelos").assertExists()
        compose.onNodeWithContentDescription("Hablar").assertExists()
        compose.onNodeWithContentDescription("Enviar").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-assistant.png")
        compose.onNodeWithText("Modelo").performClick()
        assertEquals(ChatKind.MODEL, state.chat); assertEquals(ChatKind.MODEL, chosen)
        compose.onNodeWithText("Sin modelo").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-model.png")
    }

    @Test fun crashesAreKeptShortAndNewestFirst() {
        val error = IllegalStateException("Key \"a1\" was already used", IllegalArgumentException("root"))
        var text: String? = null
        (1..7).forEach { text = CrashLog.append(text, CrashLog.format(it * 1000L, "main", error)) }
        val crashes = CrashLog.parse(text)
        assertEquals(CrashLog.MAX, crashes.size)
        assertEquals(7000L, crashes.first().at)
        assertEquals("java.lang.IllegalStateException: Key \"a1\" was already used", crashes.first().error)
        assertTrue(crashes.first().trace.first().startsWith("Causa: java.lang.IllegalArgumentException: root"))
        assertTrue(crashes.first().report().startsWith("Arka · main · 7000"))
        assertTrue(CrashLog.parse("basura").isEmpty())
    }
}
