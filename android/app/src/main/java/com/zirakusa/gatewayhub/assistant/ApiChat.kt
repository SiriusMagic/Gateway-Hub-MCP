package com.zirakusa.gatewayhub.assistant

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.assistant.local.ChatMessage
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import com.zirakusa.gatewayhub.assistant.local.McpArguments
import com.zirakusa.gatewayhub.assistant.local.McpSelection
import com.zirakusa.gatewayhub.assistant.local.McpTool
import com.zirakusa.gatewayhub.assistant.local.PhoneTool
import com.zirakusa.gatewayhub.assistant.refill.RefillStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * The «API» chat: only a model behind an API answers (DeepSeek, or the person's own OpenAI‑compatible server set up in
 * Rellenado), never Mocos's rules nor the phone's model. With Harness › «MCP para la API» on, it may use the family
 * apps' tools on this phone: what only reads runs at once (its answer goes to the API); a change waits for the
 * person's «Confirmar» ([ApiChange]).
 */
interface ApiTalk {
    /** A key (or the person's own server) is set up. */
    val ready: Boolean
    /** «DeepSeek», or the model of the person's server. */
    val name: String
    val busy: Boolean
    /** Asks with the conversation so far; [done] gets the answer, or null when it failed (and why, a string id). */
    fun ask(text: String, done: (String?, Int) -> Unit)
    /** As [ask]; a tool that changes something is handed to [review] (instead of [done]) to be confirmed. */
    fun ask(text: String, review: (ApiChange) -> Unit, done: (String?, Int) -> Unit) = ask(text, done)
    fun stop()
    /** «Nuevo chat»: the API forgets the conversation. */
    fun forget()
}

/** A family tool the API chose that changes something: shown on the card; [run] only after «Confirmar». */
class ApiChange internal constructor(val title: String, val arguments: String, internal val run: suspend () -> String)

/** The family's tools for the API chat (only while Harness › «MCP para la API» is on). */
internal interface ApiTools {
    val on: Boolean
    suspend fun list(): List<PhoneTool>
    suspend fun call(tool: PhoneTool, arguments: JSONObject): JSONObject
}

/** Pure: the request, the tools as the API sees them, its answer, and the name of who answers. */
internal object ApiChatRules {
    const val MAX_HISTORY = 12
    /** Rounds of tool calls in one answer (reads that prepare the next step). */
    const val MAX_STEPS = 4
    const val MAX_TOOLS = 16
    /** A tool's answer, as long as the API sees it. */
    const val MAX_RESULT = 4_000
    const val SYSTEM = "Eres un asistente útil en un teléfono Android. Responde en el idioma de la persona, claro y breve. " +
        "No afirmes haber hecho acciones en el teléfono: aquí solo conversas."
    const val SYSTEM_TOOLS = "Eres un asistente útil en un teléfono Android. Responde en el idioma de la persona, claro y breve. " +
        "Puedes usar las herramientas de las apps de la familia instaladas en este teléfono cuando la petición lo necesite. " +
        "Lo que solo lee se ejecuta al momento; lo que cambia algo se le muestra a la persona para que lo confirme. " +
        "No inventes identificadores: búscalos antes con una herramienta. No afirmes haber hecho algo que no se confirmó."

    fun body(model: String, history: List<ChatMessage>, text: String): String = body(model, messages(history, text, false), null)

    /** The conversation as the API reads it (system first). */
    fun messages(history: List<ChatMessage>, text: String, tools: Boolean) = JSONArray().apply {
        put(JSONObject().put("role", "system").put("content", if (tools) SYSTEM_TOOLS else SYSTEM))
        (history.takeLast(MAX_HISTORY) + ChatMessage("user", text)).forEach { put(JSONObject().put("role", it.role).put("content", it.text)) }
    }

    fun body(model: String, messages: JSONArray, tools: JSONArray?): String = JSONObject()
        .put("model", model)
        .put("messages", messages)
        .apply { if (tools != null && tools.length() > 0) put("tools", tools).put("tool_choice", "auto") }
        .put("temperature", 0.7)
        .put("max_tokens", 2_000)
        .put("stream", false)
        .toString()

    /** «stone» + «player_state» → «stone__player_state» (what function names may hold: letters, digits, _ and -). */
    fun toolName(key: String, tool: String) = "${key}__$tool".replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)

    /** OpenAI‑style functions for [tools], keyed by the name the API will use. */
    fun functions(tools: Map<String, McpTool>): JSONArray = JSONArray(tools.map { (name, t) ->
        JSONObject().put("type", "function").put("function", JSONObject().put("name", name)
            .put("description", "${t.title}. ${t.description}".take(400) + if (t.readOnly) "" else " (Cambia algo: la persona lo confirma.)")
            .put("parameters", t.schema))
    })

    /** The family tools that fit [text] best (at most [MAX_TOOLS]), keyed by their API name. */
    fun pick(text: String, tools: List<PhoneTool>): Map<String, PhoneTool> {
        val named = tools.associateBy { toolName(it.key, it.tool.name) }
        val listed = named.map { (name, t) -> t.tool.copy(name = name, title = "${t.app.label}: ${t.tool.title}") }
        return McpSelection.candidates(text, listed).take(MAX_TOOLS).associate { it.name to named.getValue(it.name) }
    }

    data class Call(val id: String, val name: String, val arguments: String)

    /** The API's answer: its words, or the tools it wants to call (with the message to send back as it came). */
    sealed interface Answer {
        data class Text(val text: String) : Answer
        data class Calls(val message: JSONObject, val calls: List<Call>) : Answer
    }

    fun answer(raw: String): Answer {
        val message = runCatching { JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message") }.getOrNull()
            ?: throw DeepSeek.Failed(DeepSeek.Failure.FORMAT)
        val calls = message.optJSONArray("tool_calls")?.let { a -> (0 until a.length()).mapNotNull { i ->
            val c = a.optJSONObject(i) ?: return@mapNotNull null
            val f = c.optJSONObject("function") ?: return@mapNotNull null
            Call(c.optString("id"), f.optString("name"), f.optString("arguments", "{}"))
        } }.orEmpty()
        if (calls.isNotEmpty()) return Answer.Calls(message, calls)
        val text = message.optString("content").takeIf { !message.isNull("content") }.orEmpty().trim()
        if (text.isEmpty()) throw DeepSeek.Failed(DeepSeek.Failure.FORMAT)
        return Answer.Text(text)
    }

    /** The arguments the API wrote, when they are an object that fits the tool's schema; null otherwise. */
    fun arguments(tool: McpTool, text: String): JSONObject? =
        runCatching { JSONObject(text.ifBlank { "{}" }) }.getOrNull()?.takeIf { McpArguments.valid(tool.schema, it) }

    fun toolMessage(id: String, content: String) = JSONObject().put("role", "tool").put("tool_call_id", id).put("content", content.take(MAX_RESULT))

    /** The model to name and to ask: the person's own (custom server) or DeepSeek's. */
    fun model(custom: String?) = custom?.trim()?.takeIf { it.isNotEmpty() } ?: DeepSeek.MODEL
    fun name(custom: String?) = custom?.trim()?.takeIf { it.isNotEmpty() } ?: "DeepSeek"
}

/** [ApiTalk] with the API of «Rellenado» (its address is never one a model gives; the key stays in the Keystore). */
internal class ApiChat(context: Context, private val scope: CoroutineScope, private val tools: ApiTools? = null) : ApiTalk {
    private val app = context.applicationContext
    private val io = CoroutineScope(Dispatchers.IO)
    private var history = emptyList<ChatMessage>()
    private var job: Job? = null
    override var busy by mutableStateOf(false); private set

    override val ready get() = RefillStore.api(app) != null
    override val name get() = ApiChatRules.name(RefillStore.api(app)?.third)

    override fun ask(text: String, done: (String?, Int) -> Unit) = ask(text, { done(null, com.zirakusa.gatewayhub.R.string.chat_api_failed) }, done)

    override fun ask(text: String, review: (ApiChange) -> Unit, done: (String?, Int) -> Unit) {
        if (busy) return
        val api = RefillStore.api(app) ?: return done(null, com.zirakusa.gatewayhub.R.string.chat_api_needed)
        val (endpoint, key, custom) = api
        val model = ApiChatRules.model(custom)
        busy = true
        job = scope.launch {
            try {
                val family = if (tools?.on == true) ApiChatRules.pick(text, tools.list()) else emptyMap()
                val functions = ApiChatRules.functions(family.mapValues { it.value.tool })
                val messages = ApiChatRules.messages(history, text, family.isNotEmpty())
                var reply: String? = null
                for (step in 0..ApiChatRules.MAX_STEPS) {
                    // The socket ignores cancellation: the call runs apart and «Detener» stops waiting at once.
                    val body = ApiChatRules.body(model, messages, functions.takeIf { step < ApiChatRules.MAX_STEPS })
                    val call = io.async { DeepSeek.post(endpoint, key, body) }
                    val answer = try { ApiChatRules.answer(call.await()) } finally { call.cancel() }
                    if (answer is ApiChatRules.Answer.Text) { reply = answer.text; break }
                    answer as ApiChatRules.Answer.Calls
                    messages.put(answer.message)
                    for (c in answer.calls) {
                        val target = family[c.name]
                        val args = target?.let { ApiChatRules.arguments(it.tool, c.arguments) }
                        val result = when {
                            target == null -> JSONObject().put("error", "UNKNOWN_TOOL")
                            args == null -> JSONObject().put("error", "BAD_ARGUMENTS")
                            !target.tool.readOnly -> {
                                // A change: the person decides. The conversation keeps what was asked.
                                history = (history + ChatMessage("user", text)).takeLast(ApiChatRules.MAX_HISTORY)
                                review(ApiChange("${target.app.label}: ${target.tool.title}", args.toString(2)) {
                                    Speech.say(target.tool.name, tools!!.call(target, args), java.time.LocalDate.now(), args)
                                })
                                return@launch
                            }
                            else -> runCatching { tools!!.call(target, args) }.getOrElse { JSONObject().put("error", "FAILED") }
                        }
                        messages.put(ApiChatRules.toolMessage(c.id, result.toString()))
                    }
                }
                val answer = reply ?: throw DeepSeek.Failed(DeepSeek.Failure.FORMAT)
                history = (history + ChatMessage("user", text) + ChatMessage("assistant", answer)).takeLast(ApiChatRules.MAX_HISTORY)
                done(answer, 0)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (f: DeepSeek.Failed) {
                done(null, when (f.failure) {
                    DeepSeek.Failure.KEY -> com.zirakusa.gatewayhub.R.string.chat_api_key
                    DeepSeek.Failure.BALANCE, DeepSeek.Failure.BUSY -> com.zirakusa.gatewayhub.R.string.chat_api_quota
                    else -> com.zirakusa.gatewayhub.R.string.chat_api_failed
                })
            } catch (_: Exception) {
                done(null, com.zirakusa.gatewayhub.R.string.chat_api_failed)
            } finally {
                busy = false
            }
        }
    }

    override fun stop() { job?.cancel(); busy = false }
    override fun forget() { history = emptyList() }
}
