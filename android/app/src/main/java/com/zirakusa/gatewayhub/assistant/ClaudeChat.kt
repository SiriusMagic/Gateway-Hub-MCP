package com.zirakusa.gatewayhub.assistant

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.jsonMapper
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolChoiceNone
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import com.zirakusa.gatewayhub.assistant.local.ChatMessage
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import com.zirakusa.gatewayhub.assistant.local.McpTool
import java.time.Duration
import org.json.JSONArray
import org.json.JSONObject

/** Claude declined to answer (its safety classifiers); nothing else is tried. */
internal class ApiRefused : Exception()

/**
 * Claude (Anthropic) for the «API» chat, with the official SDK: its address is the SDK's own (api.anthropic.com), never
 * one a model gives; the key comes from the Keystore at call time and is never logged. Pure apart from [ClaudeWire.send].
 */
internal object ClaudeRules {
    const val MODEL = "claude-opus-5-5"
    const val NAME = "Claude"
    const val MAX_TOKENS = 16_000L
    private val TIMEOUT: Duration = Duration.ofMinutes(3)

    fun client(key: String): AnthropicClient = AnthropicOkHttpClient.builder().apiKey(key).timeout(TIMEOUT).build()

    /** The conversation so far as Claude reads it: plain text turns, the first one the person's, then [text]. */
    fun messages(history: List<ChatMessage>, text: String): MutableList<BetaMessageParam> {
        val turns = (history.takeLast(ApiChatRules.MAX_HISTORY) + ChatMessage("user", text)).dropWhile { it.role != "user" }
        return turns.mapTo(mutableListOf()) { if (it.role == "assistant") BetaMessageParam.ofAssistant(it.text) else BetaMessageParam.ofUser(it.text) }
    }

    /** One tool as Claude sees it: the same name, description and JSON schema the other APIs get. */
    fun tool(name: String, t: McpTool): BetaTool {
        val properties = BetaTool.InputSchema.Properties.builder()
        t.schema.optJSONObject("properties")?.let { p -> p.keys().forEach { properties.putAdditionalProperty(it, JsonValue.from(plain(p.get(it)))) } }
        val required = t.schema.optJSONArray("required")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        return BetaTool.builder().name(name)
            .description("${t.title}. ${t.description}".take(400) + if (t.readOnly) "" else " (Cambia algo: la persona lo confirma.)")
            .inputSchema(BetaTool.InputSchema.builder().properties(properties.build()).required(required).build())
            .build()
    }

    /** org.json → plain maps and lists, which the SDK's [JsonValue] understands. */
    fun plain(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { plain(value.get(it)) }
        is JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
        JSONObject.NULL -> null
        else -> value
    }

    /** The request: tools stay the same on every step (they are part of what Claude's reasoning is tied to). */
    fun params(system: String, messages: List<BetaMessageParam>, tools: List<BetaTool>, last: Boolean): MessageCreateParams =
        MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(MAX_TOKENS)
            .system(system)
            .messages(messages)
            .apply { tools.forEach { addTool(it) } }
            // The last step must answer in words: the tools stay, but none may be called.
            .apply { if (last && tools.isNotEmpty()) toolChoice(BetaToolChoiceNone.builder().build()) }
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
            // When a safety classifier declines, the server retries with the model it chooses for that case.
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .fallbacksDefault()
            .build()

    /** Claude's answer: its words, or the tools it wants to call (arguments as JSON text, checked later). */
    fun answer(m: BetaMessage): ApiChatRules.Answer {
        if (m.stopReason().orElse(null) == BetaStopReason.REFUSAL) throw ApiRefused()
        val calls = m.content().mapNotNull { b -> b.toolUse().orElse(null) }
            .map { ApiChatRules.Call(it.id(), it.name(), jsonMapper().writeValueAsString(it._input())) }
        if (calls.isNotEmpty()) return ApiChatRules.Answer.Calls(JSONObject(), calls)
        val text = m.content().mapNotNull { b -> b.text().orElse(null)?.text() }.joinToString("\n").trim()
        if (text.isEmpty()) throw DeepSeek.Failed(DeepSeek.Failure.FORMAT)
        return ApiChatRules.Answer.Text(text)
    }

    /** The SDK's errors as the chat's own failures (a 400 for missing credit is «sin saldo»). */
    fun failure(e: Exception): DeepSeek.Failure = when (e) {
        is AnthropicServiceException -> when (e.statusCode()) {
            401, 403 -> DeepSeek.Failure.KEY
            429, 500, 502, 503, 529 -> DeepSeek.Failure.BUSY
            400 -> if (e.message.orEmpty().contains("credit balance", ignoreCase = true)) DeepSeek.Failure.BALANCE else DeepSeek.Failure.FORMAT
            else -> DeepSeek.Failure.FORMAT
        }
        is AnthropicIoException -> DeepSeek.Failure.NETWORK
        else -> DeepSeek.Failure.FORMAT
    }
}

/**
 * One question to Claude, with its tool round trips. Append‑only: Claude's own turns go back exactly as they came
 * (with their reasoning), and the results of one round travel together in one message.
 */
internal class ClaudeWire(private val key: String, history: List<ChatMessage>, text: String, private val system: String,
    tools: Map<String, McpTool>) : ApiWire {
    private val messages = ClaudeRules.messages(history, text)
    private val tools = tools.map { (name, t) -> ClaudeRules.tool(name, t) }
    private val results = mutableListOf<BetaContentBlockParam>()
    private var last: BetaMessage? = null

    override fun send(last: Boolean): ApiChatRules.Answer {
        if (results.isNotEmpty()) { messages += BetaMessageParam.ofUserOfContentBlockParams(results.toList()); results.clear() }
        val client = ClaudeRules.client(key)
        val message = try {
            client.beta().messages().create(ClaudeRules.params(system, messages, tools, last))
        } catch (e: AnthropicServiceException) {
            throw DeepSeek.Failed(ClaudeRules.failure(e))
        } catch (e: AnthropicIoException) {
            throw DeepSeek.Failed(ClaudeRules.failure(e))
        } finally {
            client.close()
        }
        this.last = message
        return ClaudeRules.answer(message)
    }

    override fun called(answer: ApiChatRules.Answer.Calls) { last?.let { messages += it.toParam() } }

    override fun result(id: String, content: String) {
        results += BetaContentBlockParam.ofToolResult(BetaToolResultBlockParam.builder().toolUseId(id).content(content.take(ApiChatRules.MAX_RESULT)).build())
    }
}
