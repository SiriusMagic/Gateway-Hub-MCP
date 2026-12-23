package com.zirakusa.gatewayhub.assistant

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.assistant.local.ChatMessage
import com.zirakusa.gatewayhub.assistant.local.McpArguments
import com.zirakusa.gatewayhub.assistant.local.McpSelection
import com.zirakusa.gatewayhub.assistant.local.McpTool
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpError
import com.zirakusa.gatewayhub.assistant.local.PhoneTool
import com.zirakusa.gatewayhub.data.ExitFilter
import com.zirakusa.gatewayhub.data.InternetExit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * The «API» chat: only the model behind «Salida a internet» answers (the person's own Worker, [InternetExit]), never Mocos's rules nor the phone's model. It may always use Arka's own hands ([ApiHands]: open any
 * app of the phone, play music, media buttons, torch), which run at once like Lucía's orders. With Harness › «MCP para la API» on, it
 * may also use the family apps' tools on this phone: what only reads runs at once (its answer goes to the API); a change
 * waits for the person's «Confirmar» ([ApiChange]).
 */
interface ApiTalk {
    /** The exit is on and set up. */
    val ready: Boolean
    /** The model of the person's own address. */
    val name: String
    val busy: Boolean
    /** Asks with the conversation so far; [done] gets the answer, or null when it failed (and why, a string id). */
    fun ask(text: String, done: (String?, Int) -> Unit)
    /** As [ask]; a tool that changes something is handed to [review] (instead of [done]) to be confirmed. */
    fun ask(text: String, review: (ApiChange) -> Unit, done: (String?, Int) -> Unit) = ask(text, done)
    fun stop()
    /** «Nuevo chat»: the API forgets the conversation (and its taint). */
    fun forget()
    /**
     * A person-added server answered in this conversation: from then on, until a new chat, its tools ask «Confirmar»
     * even if trusted. Kept with the saved chat ([restoreTaint] when it is opened again).
     */
    val tainted: Boolean get() = false
    fun restoreTaint(on: Boolean) = Unit
}

/** A family tool the API chose that changes something: shown on the card; [run] only after «Confirmar». */
class ApiChange internal constructor(val title: String, val arguments: String, internal val run: suspend () -> String)

/** The family's tools for the API chat (only while Harness › «MCP para la API» is on). */
internal interface ApiTools {
    val on: Boolean
    suspend fun list(): List<PhoneTool>
    suspend fun call(tool: PhoneTool, arguments: JSONObject): JSONObject
}

/** A tool of an MCP server the person added («Servidores MCP»), under the name the API sees ([name]). */
internal class RemoteTool(val server: String, val name: String, val tool: McpTool, val trusted: Boolean, val run: (JSONObject) -> String,
    /** What the server says of the tool (its annotation): shown only; it never spares a «Confirmar» ([RemoteGate]). */
    val readOnly: Boolean = false)

/** Whether a person-added server's tool runs now or waits for «Confirmar». Pure. */
internal object RemoteGate {
    /**
     * Only a tool the person trusts runs at once, and never once a person-added server's answer is in the conversation
     * ([tainted]: data nobody vouches for, which could be steering the model). The server's own «read-only» hint counts
     * for nothing: only the person's trust does.
     */
    fun runsNow(tool: RemoteTool, tainted: Boolean) = tool.trusted && !tainted
}

/** The tools of the person's own MCP servers (only those switched on). Blocking calls: run off the main thread. */
internal interface RemoteTools {
    suspend fun list(): List<RemoteTool>
}

/**
 * One question to the exit's model with its tool round trips (chat completions). [post] sends a request and gives the
 * answer; blocking: call [send] off the main thread.
 */
internal class ApiWire(private val post: (String) -> String, history: List<ChatMessage>, text: String, tools: Map<String, McpTool>, extra: String = "") {
    private val messages = ApiChatRules.messages(history, text, tools.isNotEmpty(), extra)
    private val functions = ApiChatRules.functions(tools)
    /** Sends the conversation so far and reads the answer; on the [last] step the API must answer in words. */
    fun send(last: Boolean): ApiChatRules.Answer = ApiChatRules.answer(post(ApiChatRules.body(messages, functions.takeIf { !last })))
    /** The answer that asked for tools joins the conversation, before their results. */
    fun called(answer: ApiChatRules.Answer.Calls) { messages.put(answer.message) }
    /** A tool's answer, hidden before it is cut to size: half a card number would no longer look like one. */
    fun result(id: String, content: String) { messages.put(ApiChatRules.toolMessage(id, ExitFilter.clean(content))) }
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
        "Puedes usar herramientas en este teléfono cuando la petición lo necesite: las de Arka abren cualquier app del teléfono " +
        "(de la familia u otra instalada, como Spotify, YouTube o TikTok), reproducen música, pausan o pasan canciones y " +
        "encienden o apagan la linterna al momento; las de las apps de la familia, si están, leen o cambian sus datos. " +
        "Lo que solo lee se ejecuta al momento; un cambio en los datos de una app se le muestra a la persona para que lo confirme. " +
        "No inventes identificadores: búscalos antes con una herramienta. No afirmes haber hecho algo que no se confirmó: si una " +
        "respuesta trae done=false, error, proposed o needs_confirmation, no está hecho; di qué falta."

    /** The conversation as the API reads it (system first, with what the person chose to tell it: [extra]). */
    fun messages(history: List<ChatMessage>, text: String, tools: Boolean, extra: String = "") = JSONArray().apply {
        put(JSONObject().put("role", "system").put("content", listOf(if (tools) SYSTEM_TOOLS else SYSTEM, extra).filter { it.isNotEmpty() }.joinToString("\n\n")))
        (history.takeLast(MAX_HISTORY) + ChatMessage("user", text)).forEach { put(JSONObject().put("role", it.role).put("content", it.text)) }
    }

    /** The request, without a model ([InternetExit.chat] puts the person's). */
    fun body(messages: JSONArray, tools: JSONArray?): String = JSONObject()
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
    fun pick(text: String, all: List<PhoneTool>): Map<String, PhoneTool> {
        // Messages, notifications, calls, contacts and Walkie-Talkie are never read for a model outside the phone.
        val tools = all.filterNot { ExitFilter.privateSource(it.key, it.tool.name) }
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
            ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
        val calls = message.optJSONArray("tool_calls")?.let { a -> (0 until a.length()).mapNotNull { i ->
            val c = a.optJSONObject(i) ?: return@mapNotNull null
            val f = c.optJSONObject("function") ?: return@mapNotNull null
            Call(c.optString("id"), f.optString("name"), f.optString("arguments", "{}"))
        } }.orEmpty()
        if (calls.isNotEmpty()) return Answer.Calls(message, calls)
        val text = message.optString("content").takeIf { !message.isNull("content") }.orEmpty().trim()
        if (text.isEmpty()) throw InternetExit.Failed(InternetExit.Failure.FORMAT)
        return Answer.Text(text)
    }

    /** The arguments the API wrote, when they are an object that fits the tool's schema; null otherwise. */
    fun arguments(tool: McpTool, text: String): JSONObject? =
        runCatching { JSONObject(text.ifBlank { "{}" }) }.getOrNull()?.takeIf { McpArguments.valid(tool.schema, it) }

    fun toolMessage(id: String, content: String) = JSONObject().put("role", "tool").put("tool_call_id", id).put("content", content.take(MAX_RESULT))
}

/**
 * [ApiTalk] through [InternetExit] (its address is never one a model gives; the key stays in the Keystore). [hands]
 * are Arka's own ([ApiHands]); without them (tests) the API has only the family's tools.
 */
internal class ApiChat(context: Context, private val scope: CoroutineScope, private val tools: ApiTools? = null,
    private val hands: Hands? = null, private val remote: RemoteTools? = null, private val extra: () -> String = { "" }) : ApiTalk {
    private val app = context.applicationContext
    private val io = CoroutineScope(Dispatchers.IO)
    private var history = emptyList<ChatMessage>()
    private var job: Job? = null
    override var busy by mutableStateOf(false); private set
    @Volatile override var tainted = false; private set
    override fun restoreTaint(on: Boolean) { tainted = on }

    override val ready get() = InternetExit.ready(app)
    override val name get() = InternetExit.model(app)

    override fun ask(text: String, done: (String?, Int) -> Unit) = ask(text, { done(null, com.zirakusa.gatewayhub.R.string.chat_api_failed) }, done)

    override fun ask(text: String, review: (ApiChange) -> Unit, done: (String?, Int) -> Unit) {
        if (busy) return
        if (!ready) return done(null, com.zirakusa.gatewayhub.R.string.chat_api_needed)
        busy = true
        job = scope.launch {
            try {
                val family = if (tools?.on == true) ApiChatRules.pick(text, tools.list()) else emptyMap()
                val own = if (hands != null) ApiHands.tools else emptyMap()
                // The person's own servers: their tools, unless trusted, wait for «Confirmar» as the family's changes do.
                val servers = runCatching { remote?.list().orEmpty() }.getOrDefault(emptyList()).associateBy { it.name }
                val offered = own + family.mapValues { it.value.tool } + servers.mapValues { it.value.tool }
                val wire = ApiWire({ InternetExit.chat(app, it) }, history, text, offered, extra())
                var reply: String? = null
                for (step in 0..ApiChatRules.MAX_STEPS) {
                    // The socket ignores cancellation: the call runs apart and «Detener» stops waiting at once.
                    val call = io.async { wire.send(last = step == ApiChatRules.MAX_STEPS) }
                    val answer = try { call.await() } finally { call.cancel() }
                    if (answer is ApiChatRules.Answer.Text) { reply = answer.text; break }
                    answer as ApiChatRules.Answer.Calls
                    wire.called(answer)
                    for (c in answer.calls) {
                        val mine = own[c.name]
                        if (mine != null) {
                            val args = ApiChatRules.arguments(mine, c.arguments)
                            wire.result(c.id, (args?.let { ApiHands.run(hands!!, c.name, it) } ?: JSONObject().put("error", "BAD_ARGUMENTS")).toString())
                            continue
                        }
                        servers[c.name]?.let { t ->
                            val args = ApiChatRules.arguments(t.tool, c.arguments)
                                ?: return@let wire.result(c.id, JSONObject().put("error", "BAD_ARGUMENTS").toString())
                            if (RemoteGate.runsNow(t, tainted)) {
                                val out = runCatching { io.async { t.run(args) }.await() }.getOrElse { "ERROR: FAILED" }
                                wire.result(c.id, com.zirakusa.gatewayhub.assistant.agent.RemoteMcpRules.untrusted(t.server, out))
                                tainted = true
                                return@let
                            }
                            history = (history + ChatMessage("user", text)).takeLast(ApiChatRules.MAX_HISTORY)
                            review(ApiChange("${t.server}: ${t.tool.title}", args.toString(2)) {
                                kotlinx.coroutines.withContext(Dispatchers.IO) { t.run(args) }.also { tainted = true }
                            })
                            return@launch
                        }
                        if (c.name in servers) continue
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
                            else -> try { ToolStatus.forModel(target.app.label, target.tool.name, tools!!.call(target, args)) }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: PhoneMcpError) { ChannelErrors.forModel(target.app.label, e.code, e.said) }
                                catch (_: Exception) { JSONObject().put("error", "FAILED") }
                        }
                        wire.result(c.id, result.toString())
                    }
                }
                val answer = reply ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
                history = (history + ChatMessage("user", text) + ChatMessage("assistant", answer)).takeLast(ApiChatRules.MAX_HISTORY)
                done(answer, 0)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (f: InternetExit.Failed) {
                done(null, when (f.failure) {
                    InternetExit.Failure.OFF -> com.zirakusa.gatewayhub.R.string.chat_api_needed
                    InternetExit.Failure.KEY -> com.zirakusa.gatewayhub.R.string.chat_api_key
                    InternetExit.Failure.BALANCE, InternetExit.Failure.BUSY -> com.zirakusa.gatewayhub.R.string.chat_api_quota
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
    override fun forget() { history = emptyList(); tainted = false }
}
