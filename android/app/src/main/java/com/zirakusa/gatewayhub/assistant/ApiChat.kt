package com.zirakusa.gatewayhub.assistant

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.assistant.local.ChatMessage
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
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
 * Ajustes › Rellenado), never Lucía's rules nor the phone's model. It only talks: it runs nothing on the phone.
 */
interface ApiTalk {
    /** A key (or the person's own server) is set up. */
    val ready: Boolean
    /** «DeepSeek», or the model of the person's server. */
    val name: String
    val busy: Boolean
    /** Asks with the conversation so far; [done] gets the answer, or null when it failed (and why, a string id). */
    fun ask(text: String, done: (String?, Int) -> Unit)
    fun stop()
    /** «Nuevo chat»: the API forgets the conversation. */
    fun forget()
}

/** Pure: the request and the name of who answers. */
object ApiChatRules {
    const val MAX_HISTORY = 12
    const val SYSTEM = "Eres un asistente útil en un teléfono Android. Responde en el idioma de la persona, claro y breve. " +
        "No afirmes haber hecho acciones en el teléfono: aquí solo conversas."

    fun body(model: String, history: List<ChatMessage>, text: String): String = JSONObject()
        .put("model", model)
        .put("messages", JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", SYSTEM))
            (history.takeLast(MAX_HISTORY) + ChatMessage("user", text)).forEach { put(JSONObject().put("role", it.role).put("content", it.text)) }
        })
        .put("temperature", 0.7)
        .put("max_tokens", 2_000)
        .put("stream", false)
        .toString()

    /** The model to name and to ask: the person's own (custom server) or DeepSeek's. */
    fun model(custom: String?) = custom?.trim()?.takeIf { it.isNotEmpty() } ?: DeepSeek.MODEL
    fun name(custom: String?) = custom?.trim()?.takeIf { it.isNotEmpty() } ?: "DeepSeek"
}

/** [ApiTalk] with the API of «Rellenado» (its address is never one a model gives; the key stays in the Keystore). */
internal class ApiChat(context: Context, private val scope: CoroutineScope) : ApiTalk {
    private val app = context.applicationContext
    private val io = CoroutineScope(Dispatchers.IO)
    private var history = emptyList<ChatMessage>()
    private var job: Job? = null
    override var busy by mutableStateOf(false); private set

    override val ready get() = RefillStore.api(app) != null
    override val name get() = ApiChatRules.name(RefillStore.api(app)?.third)

    override fun ask(text: String, done: (String?, Int) -> Unit) {
        if (busy) return
        val api = RefillStore.api(app) ?: return done(null, com.zirakusa.gatewayhub.R.string.chat_api_needed)
        val (endpoint, key, custom) = api
        val body = ApiChatRules.body(ApiChatRules.model(custom), history, text)
        busy = true
        job = scope.launch {
            // The socket ignores cancellation: the call runs apart and «Detener» stops waiting at once.
            val call = io.async { DeepSeek.post(endpoint, key, body) }
            try {
                val answer = DeepSeek.content(call.await()).trim()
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
                call.cancel(); busy = false
            }
        }
    }

    override fun stop() { job?.cancel(); busy = false }
    override fun forget() { history = emptyList() }
}
