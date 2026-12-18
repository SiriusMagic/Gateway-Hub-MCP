package com.zirakusa.gatewayhub.assistant

import com.anthropic.core.jsonMapper
import com.anthropic.errors.AnthropicIoException
import com.anthropic.models.beta.messages.BetaMessage
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.local.ChatMessage
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import com.zirakusa.gatewayhub.assistant.local.McpTool
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The «API» chat with Claude, and Arka's own hands that any API may use (open an app, play music, media buttons). */
@RunWith(RobolectricTestRunner::class)
class ClaudeChatTest {
    private val schema = JSONObject().put("type", "object")
        .put("properties", JSONObject().put("query", JSONObject().put("type", "string").put("maxLength", 80)))
        .put("required", JSONArray().put("query"))
    private val create = McpTool("notes_create", "Notas: Crear nota", "Crea una nota", schema, readOnly = false)

    private fun json(o: Any) = JSONObject(jsonMapper().writeValueAsString(o))
    private fun message(stop: String, vararg content: JSONObject) = jsonMapper().readValue(JSONObject()
        .put("id", "msg_1").put("type", "message").put("role", "assistant").put("model", ClaudeRules.MODEL)
        .put("content", JSONArray(content.toList())).put("stop_reason", stop).put("stop_sequence", JSONObject.NULL)
        .put("usage", JSONObject().put("input_tokens", 10).put("output_tokens", 5)).toString(), BetaMessage::class.java)

    @Test fun theConversationStartsWithThePersonAndEndsWithTheQuestion() {
        val history = listOf(ChatMessage("assistant", "suelta"), ChatMessage("user", "hola"), ChatMessage("assistant", "¿Qué tal?"))
        val turns = ClaudeRules.messages(history, "pon música").map { json(it) }
        assertEquals(listOf("user", "assistant", "user"), turns.map { it.getString("role") })
        assertEquals("pon música", turns.last().getString("content"))
    }

    @Test fun theRequestKeepsTheToolsAndOnlyForbidsThemOnTheLastStep() {
        val tools = listOf(ClaudeRules.tool("notas__notes_create", create), ClaudeRules.tool(ApiHands.OPEN, ApiHands.tools.getValue(ApiHands.OPEN)))
        val first = ClaudeRules.params("sistema", ClaudeRules.messages(emptyList(), "abre notas"), tools, last = false)
        val body = json(first._body())
        assertEquals(ClaudeRules.MODEL, body.getString("model"))
        assertEquals("medium", body.getJSONObject("output_config").getString("effort"))
        assertEquals("default", body.getString("fallbacks"))
        assertFalse(body.has("tool_choice"))
        assertTrue(first._headers().values("anthropic-beta").joinToString().contains("server-side-fallback-2026-07-01"))
        val tool = body.getJSONArray("tools").getJSONObject(0)
        assertEquals("notas__notes_create", tool.getString("name"))
        assertTrue(tool.getString("description").contains("la persona lo confirma"))
        assertEquals(80, tool.getJSONObject("input_schema").getJSONObject("properties").getJSONObject("query").getInt("maxLength"))
        assertEquals("query", tool.getJSONObject("input_schema").getJSONArray("required").getString(0))
        // Arka's own run without asking: the API is not told otherwise.
        assertFalse(body.getJSONArray("tools").getJSONObject(1).getString("description").contains("confirma"))
        val last = json(ClaudeRules.params("sistema", ClaudeRules.messages(emptyList(), "abre notas"), tools, last = true)._body())
        assertEquals("none", last.getJSONObject("tool_choice").getString("type"))
        assertEquals(2, last.getJSONArray("tools").length())
    }

    @Test fun claudesAnswerIsWordsToolsOrARefusal() {
        val text = message("end_turn", JSONObject().put("type", "text").put("text", " Hecho. "))
        assertEquals(ApiChatRules.Answer.Text("Hecho."), ClaudeRules.answer(text))
        val use = message("tool_use", JSONObject().put("type", "text").put("text", "Abro Notas."),
            JSONObject().put("type", "tool_use").put("id", "toolu_1").put("name", ApiHands.OPEN).put("input", JSONObject().put("app", "notas")))
        val calls = ClaudeRules.answer(use) as ApiChatRules.Answer.Calls
        val call = calls.calls.single()
        assertEquals("toolu_1", call.id); assertEquals(ApiHands.OPEN, call.name)
        assertEquals("notas", JSONObject(call.arguments).getString("app"))
        // The tool's arguments go through the same check as every API's.
        assertNotNull(ApiChatRules.arguments(ApiHands.tools.getValue(ApiHands.OPEN), call.arguments))
        try { ClaudeRules.answer(message("refusal")); fail() } catch (_: ApiRefused) {}
        try { ClaudeRules.answer(message("end_turn")); fail() } catch (e: DeepSeek.Failed) { assertEquals(DeepSeek.Failure.FORMAT, e.failure) }
        assertEquals(DeepSeek.Failure.NETWORK, ClaudeRules.failure(AnthropicIoException("sin red")))
    }

    @Test fun arkasHandsOpenPlayAndPress() {
        val hands = FakeHands(installed = setOf("notas", "stone"))
        assertEquals(true, ApiHands.run(hands, ApiHands.OPEN, JSONObject().put("app", "notas")).optBoolean("ok"))
        assertEquals("NOT_INSTALLED", ApiHands.run(hands, ApiHands.OPEN, JSONObject().put("app", "clima")).getString("error"))
        ApiHands.run(hands, ApiHands.PLAY, JSONObject().put("query", " Soda Stereo "))
        ApiHands.run(hands, ApiHands.PLAY, JSONObject())
        ApiHands.run(hands, ApiHands.MEDIA, JSONObject().put("key", "pause"))
        assertEquals(listOf("open notas", "music Soda Stereo", "music *", "media PAUSE"), hands.done)
        hands.done.clear()
        // Any app of the home screen by its name (Spotify, YouTube, TikTok), and the torch.
        assertEquals("Spotify", ApiHands.run(hands, ApiHands.OPEN, JSONObject().put("app", "Spotify")).getString("opened"))
        assertEquals("TikTok", ApiHands.run(hands, ApiHands.OPEN, JSONObject().put("app", "tik tok")).getString("opened"))
        assertEquals("Notas", ApiHands.run(hands, ApiHands.OPEN, JSONObject().put("app", "Notas")).getString("opened"))
        assertEquals("NOT_INSTALLED", ApiHands.run(hands, ApiHands.OPEN, JSONObject().put("app", "Netflix")).getString("error"))
        assertEquals(true, ApiHands.run(hands, ApiHands.TORCH, JSONObject().put("on", false)).optBoolean("ok"))
        assertEquals(listOf("open com.spotify.music", "open com.zhiliaoapp.musically", "open notas", "torch false"), hands.done)
        assertEquals("Abriendo Spotify.", ApiHands.say(ApiHands.OPEN, JSONObject().put("app", "spotify"), JSONObject().put("ok", true).put("opened", "Spotify")))
        assertEquals("Linterna apagada.", ApiHands.say(ApiHands.TORCH, JSONObject().put("on", false), JSONObject().put("ok", true)))
        assertTrue(ApiHands.mayFit("Abre Spotify")); assertTrue(ApiHands.mayFit("apaga la linterna")); assertFalse(ApiHands.mayFit("cuéntame un chiste"))
        // A package, a path or a wrong button never reaches the hands.
        assertEquals("UNKNOWN_APP", ApiHands.run(hands, ApiHands.OPEN, JSONObject().put("app", "com.otra.app/.Main")).getString("error"))
        assertEquals(4, hands.done.size)
        assertNull(ApiChatRules.arguments(ApiHands.tools.getValue(ApiHands.TORCH), "{\"on\":\"si\"}"))
        assertNull(ApiChatRules.arguments(ApiHands.tools.getValue(ApiHands.MEDIA), "{\"key\":\"apagar\"}"))
        assertNotNull(ApiChatRules.arguments(ApiHands.tools.getValue(ApiHands.PLAY), "{}"))
    }
}
