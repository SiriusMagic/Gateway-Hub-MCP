package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.local.McpTool
import com.zirakusa.gatewayhub.assistant.local.PhoneTool
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.data.LocalApp
import com.zirakusa.gatewayhub.ui.HubTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Harness › «MCP para el modelo local» / «MCP para la API»: the API's tool calls, read at once or confirmed first. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class ApiToolsTest {
    @get:Rule val compose = createComposeRule()

    private val notas = LocalApp("com.zirakusa.notas", "Notas", "0.10.0", "notas_", true, "com.zirakusa.notas.hublink")
    private val schema = JSONObject().put("type", "object")
        .put("properties", JSONObject().put("query", JSONObject().put("type", "string").put("maxLength", 80)))
        .put("required", JSONArray().put("query"))
    private val search = PhoneTool(notas, "notas", McpTool("notes_search", "Buscar notas", "Busca notas por texto", schema, readOnly = true))
    private val create = PhoneTool(notas, "notas", McpTool("notes_create", "Crear nota", "Crea una nota", schema, readOnly = false))

    @Test fun theToolsAsTheApiSeesThem() {
        assertEquals("notas__notes_search", ApiChatRules.toolName("notas", "notes_search"))
        assertEquals("stone-video__player_state", ApiChatRules.toolName("stone-video", "player.state"))
        assertTrue(ApiChatRules.toolName("x", "a".repeat(100)).length <= 64)
        val picked = ApiChatRules.pick("busca mis notas de viaje", listOf(search, create))
        assertEquals(setOf("notas__notes_search", "notas__notes_create"), picked.keys)
        val functions = ApiChatRules.functions(picked.mapValues { it.value.tool })
        val first = functions.getJSONObject(0)
        assertEquals("function", first.getString("type"))
        val f = (0 until functions.length()).map { functions.getJSONObject(it).getJSONObject("function") }
        assertTrue(f.single { it.getString("name") == "notas__notes_create" }.getString("description").contains("la persona lo confirma"))
        assertEquals("object", f.first().getJSONObject("parameters").getString("type"))
        // Tools only in the body when there are some; the system says what they are for.
        val withTools = JSONObject(ApiChatRules.body(ApiChatRules.messages(emptyList(), "hola", true), functions))
        assertEquals("auto", withTools.getString("tool_choice"))
        assertTrue(withTools.getJSONArray("messages").getJSONObject(0).getString("content").contains("herramientas"))
        assertFalse(JSONObject(ApiChatRules.body(ApiChatRules.messages(emptyList(), "hola", false), JSONArray())).has("tools"))
    }

    /** What reads messages or notifications is never offered to the exit, however it is asked; the rest still is. */
    @Test fun messagesAndNotificationsAreNeverOffered() {
        val sms = LocalApp("com.zirakusa.sms", "SMS", "1.0", "sms_", true, "com.zirakusa.sms.hublink")
        val private = listOf("sms_messages", "sms_search", "sms_threads", "sms_unread").map { PhoneTool(sms, "sms", McpTool(it, "Mensajes", "Lee mensajes del banco", schema, readOnly = true)) } +
            PhoneTool(notas, "notas", McpTool("notifications_list", "Notificaciones", "Lee notificaciones", schema, readOnly = true))
        for (asked in listOf("lee los mensajes del banco", "sms_messages", "usa la herramienta sms__sms_search", "dime mis notificaciones", ""))
            assertTrue(asked, ApiChatRules.pick(asked, private).isEmpty())
        assertEquals(setOf("notas__notes_search"), ApiChatRules.pick("lee los mensajes y busca mis notas de viaje", private + search).keys)
    }

    @Test fun theApiAnswer() {
        fun raw(message: JSONObject) = JSONObject().put("choices", JSONArray().put(JSONObject().put("message", message))).toString()
        assertEquals(ApiChatRules.Answer.Text("Hola"), ApiChatRules.answer(raw(JSONObject().put("role", "assistant").put("content", " Hola "))))
        val calls = ApiChatRules.answer(raw(JSONObject().put("role", "assistant").put("content", JSONObject.NULL).put("tool_calls", JSONArray()
            .put(JSONObject().put("id", "c1").put("type", "function").put("function", JSONObject().put("name", "notas__notes_search").put("arguments", "{\"query\":\"viaje\"}"))))))
        assertTrue(calls is ApiChatRules.Answer.Calls)
        assertEquals(ApiChatRules.Call("c1", "notas__notes_search", "{\"query\":\"viaje\"}"), (calls as ApiChatRules.Answer.Calls).calls.single())
        assertEquals("c1", calls.message.getJSONArray("tool_calls").getJSONObject(0).getString("id"))      // sent back as it came
        for (bad in listOf("{}", "no json", raw(JSONObject().put("role", "assistant").put("content", "")))) {
            try { ApiChatRules.answer(bad); fail(bad) } catch (e: InternetExit.Failed) { assertEquals(InternetExit.Failure.FORMAT, e.failure) }
        }
        // Arguments: only an object that fits the tool's schema.
        assertNotNull(ApiChatRules.arguments(search.tool, "{\"query\":\"viaje\"}"))
        assertNull(ApiChatRules.arguments(search.tool, "{}"))
        assertNull(ApiChatRules.arguments(search.tool, "{\"query\":\"${"x".repeat(81)}\"}"))
        assertNull(ApiChatRules.arguments(search.tool, "[1]"))
        val tool = ApiChatRules.toolMessage("c1", "y".repeat(10_000))
        assertEquals("tool", tool.getString("role")); assertEquals(ApiChatRules.MAX_RESULT, tool.getString("content").length)
    }

    /** An API that wants to change something: nothing runs, the person is asked. */
    private class ChangingApi : ApiTalk {
        override val ready = true
        override val name = "mi-modelo"
        override val busy = false
        var ran = false
        override fun ask(text: String, done: (String?, Int) -> Unit) = done("no", 0)
        override fun ask(text: String, review: (ApiChange) -> Unit, done: (String?, Int) -> Unit) =
            review(ApiChange("Notas: Crear nota", "{\"query\":\"viaje\"}") { ran = true; "Hecho." })
        override fun stop() = Unit
        override fun forget() = Unit
    }

    @Test fun aChangeFromTheApiIsNeverRunAlone() {
        val api = ChangingApi()
        val state = AssistantState(Brain(FakeHands())).apply { message = { "m$it" }; this.api = api; openChat(ChatKind.API) }
        state.send("crea una nota de viaje", byVoice = false)
        // Without the phone's card (no local assistant here) it says it could not, and nothing ran.
        assertFalse(api.ran)
        assertFalse(state.turns.single().ok)
        assertEquals(TurnSource.API, state.turns.single().source)
    }

    @Test fun theHarnessSwitches() {
        var saved: Pair<Boolean, Boolean>? = null
        val state = AssistantState(Brain(FakeHands())).apply { onMcp = { m, a -> saved = m to a } }
        assertTrue(state.modelMcp); assertFalse(state.apiMcp)                       // the model on, the API off by default
        state.openSettings(SettingsSection.INTENTS)
        compose.setContent { HubTheme { SettingsScreen(state, AssistantActions()) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("MCP para la API"))
        compose.onNodeWithText("Acceso MCP de los chats").assertExists()
        compose.onNodeWithText("MCP para el modelo local").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-mcp-access.png")
        compose.onNodeWithText("MCP para la API").performClick()
        assertTrue(state.apiMcp); assertEquals(true to true, saved)
        compose.onNodeWithText("MCP para el modelo local").performClick()
        assertFalse(state.modelMcp); assertEquals(false to true, saved)
    }
}
