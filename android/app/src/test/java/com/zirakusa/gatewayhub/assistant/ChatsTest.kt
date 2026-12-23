package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.security.CrashLog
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

/** The three chats («Asistente»: only the rules; «Modelo»: only the model; «API»: only the API), the bar, the drawer and «Errores de Arka». */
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
        state.openChat(ChatKind.ASSISTANT)
        assertEquals("qué hora es", state.turns.single().heard) // and the assistant's comes back
        assertEquals(ChatKind.ASSISTANT, ChatKind.from("raro"))
    }

    /** A fake API: answers at once, or says it is not set up. */
    private class FakeApi(override var ready: Boolean = true) : ApiTalk {
        val asked = mutableListOf<String>(); var forgot = 0
        override val name = "mi-modelo"
        override val busy = false
        override fun ask(text: String, done: (String?, Int) -> Unit) { asked += text; done("Hola, soy la API: $text", 0) }
        override fun stop() = Unit
        override fun forget() { forgot++ }
    }

    @Test fun eachChatAnswersOnlyWithItsOwn() {
        // Whatever «Quién entiende lo que dices» says (here: «Ambos»), each chat is only itself.
        val api = FakeApi()
        val state = AssistantState(Brain(FakeHands())).apply { mode = AnswerMode.BOTH; message = { "m$it" }; this.api = api }
        state.openChat(ChatKind.MODEL)
        assertEquals(AnswerMode.MODEL, state.modeNow())
        state.send("qué hora es", byVoice = false)              // an order Lucía's rules know…
        val t = state.turns.single()
        assertEquals(Action.CHAT, t.command.action)             // …but in «Modelo» the rules never answer
        assertEquals(TurnSource.LOCAL_MODEL, t.source)
        assertEquals("m${com.zirakusa.gatewayhub.R.string.chat_model_needed}", t.reply.args.single())   // no model here: it says so
        assertTrue(api.asked.isEmpty())

        state.openChat(ChatKind.API)
        state.send("qué hora es", byVoice = false)
        val a = state.turns.single()
        assertEquals(TurnSource.API, a.source); assertEquals("mi-modelo", a.model); assertEquals(Action.CHAT, a.command.action)
        assertEquals("Hola, soy la API: qué hora es", a.reply.args.single())
        state.newChat(); assertEquals(1, api.forgot)
        api.ready = false
        state.send("hola", byVoice = false)
        assertEquals("m${com.zirakusa.gatewayhub.R.string.chat_api_needed}", state.turns.single().reply.args.single())
        assertEquals(listOf("qué hora es"), api.asked)

        state.openChat(ChatKind.ASSISTANT)
        assertEquals(AnswerMode.RULES, state.modeNow())
        state.send("qué hora es", byVoice = false)
        assertEquals(TurnSource.RULE, state.turns.single().source)
    }

    @Test fun pausingTheModel() {
        var saved: Boolean? = null
        val state = AssistantState(Brain(FakeHands())).apply { message = { "m$it" }; onPause = { saved = it } }
        state.openChat(ChatKind.MODEL)
        state.pauseModel(true)
        assertTrue(state.modelPaused); assertEquals(true, saved)
        state.send("cuéntame un chiste", byVoice = false)
        assertEquals("m${com.zirakusa.gatewayhub.R.string.chat_model_paused}", state.turns.single().reply.args.single())
        state.pauseModel(false); assertEquals(false, saved)
    }

    @Test fun theApiRequest() {
        val history = (1..20).map { com.zirakusa.gatewayhub.assistant.local.ChatMessage(if (it % 2 == 0) "assistant" else "user", "t$it") }
        val body = org.json.JSONObject(ApiChatRules.body(ApiChatRules.messages(history, "hola", false), null))
        val messages = body.getJSONArray("messages")
        assertFalse(body.has("model")); assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals(ApiChatRules.MAX_HISTORY + 2, messages.length())
        assertEquals("hola", messages.getJSONObject(messages.length() - 1).getString("content"))
    }

    @Test fun theBarAndTheTabs() {
        val state = AssistantState(Brain(FakeHands())).apply { openChat(ChatKind.ASSISTANT) }
        var chosen: ChatKind? = null
        compose.setContent { HubTheme { AssistantScreen(state, AssistantActions(chatChosen = { chosen = it })) } }
        compose.onNodeWithText("Reglas de Mocos").assertExists()                  // the chip: who answers here
        compose.onNodeWithContentDescription("Nuevo chat y modelos").assertExists()
        compose.onNodeWithContentDescription("Hablar").assertExists()
        compose.onNodeWithContentDescription("Enviar").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-assistant.png")
        compose.onAllNodesWithText("Modelo").onFirst().performClick()
        assertEquals(ChatKind.MODEL, state.chat); assertEquals(ChatKind.MODEL, chosen)
        compose.onNodeWithText("Sin modelo").assertExists()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Pausar modelo").performClick()
        assertTrue(state.modelPaused)
        compose.onNodeWithText("Sin modelo · en pausa").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-model.png")
        compose.onAllNodesWithText("API").onFirst().performClick()
        assertEquals(ChatKind.API, state.chat)
        compose.onNodeWithText("Sin API").assertExists()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Pausar modelo").assertDoesNotExist()       // only in «Modelo»
        compose.onRoot().captureRoboImage("build/screenshots/chat-api.png")
    }

    /**
     * The side menu: «Arka» and the round search; the pages; «Recientes» with every conversation on one line; and, fixed
     * at the bottom, «Nuevo chat» (gold pill) and «Configuración».
     */
    @Test fun theDrawerHasThePagesRecentChatsAndSettings() {
        val saved = mutableListOf<List<SavedChat>>()
        val state = AssistantState(Brain(FakeHands())).apply { openChat(ChatKind.ASSISTANT); onHistory = { saved += it } }
        state.send("qué hora es", byVoice = false)
        state.send("pon una alarma a las 7 y media", byVoice = false)
        assertEquals(1, state.history.size)                                         // one conversation, kept as it grows
        assertEquals("qué hora es", state.history.single().title)
        assertEquals(2, state.history.single().turns.size)
        compose.setContent { HubTheme { AssistantScreen(state, AssistantActions()) } }
        compose.onNodeWithContentDescription("Abrir menú").performClick()
        listOf("Arka", "Chat", "Recientes", "Nuevo chat").forEach { compose.onNodeWithText(it).assertExists() }
        // Only «Chat»: the other pages live in Configuración.
        listOf("Reconocimiento de intenciones", "Carpeta de modelos", "Apps del ecosistema (IPC)").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onAllNodesWithText("qué hora es").assertCountEquals(2)               // the chat and its line in «Recientes»
        compose.onAllNodesWithText("Configuración").assertCountEquals(0)              // not in the list: only the gear below
        compose.onNodeWithContentDescription("Configuración").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/chat-drawer.png")
        // «Nuevo chat»: an empty one; the other stays in «Recientes» and opens again with its turns.
        compose.onNodeWithText("Nuevo chat").performClick()
        assertEquals(0, state.turns.size)
        state.send("enciende la linterna", byVoice = false)
        assertEquals(listOf("enciende la linterna", "qué hora es"), state.history.map { it.title })
        compose.onNodeWithContentDescription("Abrir menú").performClick()
        compose.onNodeWithText("qué hora es").performClick()
        assertEquals(2, state.turns.size)
        assertEquals(state.history.last().id, state.currentId)
        // The round search filters pages and chats.
        compose.onNodeWithContentDescription("Abrir menú").performClick()
        compose.onNodeWithContentDescription("Buscar").performClick()
        compose.onNodeWithContentDescription("Buscar páginas y chats").performTextInput("linterna")
        compose.onNodeWithText("enciende la linterna").assertExists()
        compose.onAllNodesWithText("qué hora es").assertCountEquals(1)               // only the open chat: its line is filtered out
        compose.onRoot().captureRoboImage("build/screenshots/chat-drawer-search.png")
        compose.onNodeWithContentDescription("Cerrar búsqueda").performClick()
        // A long press offers «Eliminar conversación».
        compose.onNodeWithText("enciende la linterna").performTouchInput { longClick() }
        compose.onNodeWithText("Eliminar conversación").performClick()
        assertEquals(listOf("qué hora es"), state.history.map { it.title })
        assertEquals(listOf("qué hora es"), saved.last().map { it.title })           // written for chats.json
        compose.onNodeWithContentDescription("Configuración").performClick()
        assertEquals(AssistantPage.SETTINGS, state.page)
    }

    /** «Recientes» survives a restart: every turn written and read back the same; damaged entries are dropped. */
    @Test fun recentChatsRoundTrip() {
        val state = AssistantState(Brain(FakeHands())).apply { openChat(ChatKind.MODEL) }
        val turn = Turn("qué hora es", true, Command(Action.TIME, mapOf("a" to "b"), origin = Origin.PERSON), Catalog.apps.first(), Reply(Say.TIME, listOf("7:30"),
            listOf("línea"), 5), true, 1234L, source = TurnSource.API, asked = "dime la hora", model = "mi-modelo")
        val chats = listOf(SavedChat(2, ChatKind.API, "dime la hora", 99L, listOf(turn)), SavedChat(1, ChatKind.ASSISTANT, "x", 9L,
            listOf(turn.copy(app = null, asked = null, model = null, reply = Reply(Say.DATE)))))
        assertEquals(chats, ChatHistory.fromJson(ChatHistory.toJson(chats)))
        assertTrue(ChatHistory.fromJson("no").isEmpty())
        assertEquals(1, ChatHistory.fromJson(ChatHistory.toJson(chats).replace("\"DATE\"", "\"NADA\"")).size)  // a broken turn: its chat goes
        assertEquals(ChatHistory.MAX, (1..40L).fold(emptyList<SavedChat>()) { l, i -> ChatHistory.put(l, chats.first().copy(id = i)) }.size)
        assertTrue(ChatHistory.put(emptyList(), chats.first().copy(turns = emptyList())).isEmpty())   // never an empty one
        assertEquals(listOf(2L), ChatHistory.search(chats, "DÍME").map { it.id })
        assertEquals(listOf(2L, 1L), ChatHistory.search(chats, "hora").map { it.id })            // the words said count too
        assertEquals("dime la hora", ChatHistory.title(listOf(turn.copy(asked = "  dime   la hora "))))
        assertTrue(state.history.isEmpty())
    }

    /** A chat of 1.0.1 with the tab, the hub's orders and the screen orders that are gone still opens whole. */
    @Test fun chatsOfOlderVersionsAreKept() {
        val turn = Turn("busca mis notas", false, Command(Action.PHONE_MCP, origin = Origin.MODEL), null, Reply(Say.GENERATED, listOf("Viaje")), true, 5L, source = TurnSource.LOCAL_MODEL)
        val json = ChatHistory.toJson(listOf(SavedChat(1, ChatKind.API, "notas", 9L, listOf(turn, turn, turn))))
            .replace("\"kind\":\"API\"", "\"kind\":\"CONTRACTS\"")
            .replaceFirst("\"PHONE_MCP\"", "\"HUB\"").replaceFirst("\"LOCAL_MODEL\"", "\"HUB\"").replaceFirst("\"GENERATED\"", "\"SCREENSHOT\"")
        val chat = ChatHistory.fromJson(json).single()
        assertEquals(ChatKind.ASSISTANT, chat.kind); assertEquals(3, chat.turns.size)
        assertTrue(chat.turns.all { it.command.action == Action.PHONE_MCP && it.source == TurnSource.LOCAL_MODEL })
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
