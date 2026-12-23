package com.zirakusa.gatewayhub.text

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import com.zirakusa.gatewayhub.assistant.local.ChatMessage
import com.zirakusa.gatewayhub.assistant.local.DatasetPrompt
import com.zirakusa.gatewayhub.assistant.local.LocalLanguageModel
import com.zirakusa.gatewayhub.assistant.local.LocalModels
import com.zirakusa.gatewayhub.data.ExitRules
import com.zirakusa.gatewayhub.data.InternetExit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What an engine wrote; [sums] are the new numbers it made on purpose (the rules' additions). */
data class TextOutput(val text: String, val engine: String, val engineName: String, val sums: Set<String> = emptySet())

/** An engine that could not finish: the status the app sees and a short reason for the log. */
class TextFailure(val status: TextStatus, val reason: String) : Exception(reason)

/** One way of writing the text. [run] is null when this engine doesn't apply or isn't set up (the next one is tried). */
interface TextEngine {
    suspend fun run(r: TextRequest): TextOutput?
}

/** 1. Arka's own rules (no model). */
object RulesEngine : TextEngine {
    const val ID = "rules"
    override suspend fun run(r: TextRequest) =
        TextRules.transform(r)?.let { TextOutput(it.text, ID, "Reglas de Arka", it.sums) }
}

/** 2. The model downloaded or linked in Arka, through the same engine as Lucía (one model in memory). */
internal class LocalModelEngine(private val app: Context) : TextEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val models by lazy { LocalModels(app, scope, canChange = { true }, onUnselected = { LocalLanguageModel.shared.close() }) }

    override suspend fun run(r: TextRequest): TextOutput? {
        if (!LocalLanguageModel.supported || r.text.length > MAX_INPUT) return null
        val (current, name) = withContext(Dispatchers.Main.immediate) {
            val m = models
            withTimeoutOrNull(3_000) { snapshotFlow { m.directory.busy }.first { !it } }
            m.fallback()
            m.current() to m.currentName
        }
        val (template, file) = current ?: return null
        val messages = listOf(ChatMessage("system", TextPrompt.system(r)), ChatMessage("user", TextPrompt.user(r)))
        val answer = try {
            LocalLanguageModel.shared.generate(template, file, messages, deterministic = !r.regenerate, limit = limit(r))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e                                                     // an IllegalStateException too: never swallowed
        } catch (e: LinkageError) {
            throw TextFailure(TextStatus.MODEL_ERROR, "native")
        } catch (e: IllegalStateException) {
            throw TextFailure(TextStatus.MODEL_ERROR, "model")
        }
        return TextOutput(TextPrompt.clean(answer), ID, name ?: "Modelo local")
    }

    companion object {
        const val ID = "local_model"
        /** About 2 500 tokens of text: with the instructions and the answer, the 4 096 of the context. */
        const val MAX_INPUT = 6_000

        fun limit(r: TextRequest): Int {
            val tokens = r.text.length / 3 + 64
            return (if (r.operation == TextOperation.EXPAND) tokens * 3 else tokens * 2).coerceIn(256, LocalLanguageModel.MAX_LIMIT)
        }
    }
}

/** 3. The person's own address («Salida a internet»), only while it is on. */
internal class ApiEngine(private val app: Context) : TextEngine {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun run(r: TextRequest): TextOutput? {
        if (!InternetExit.ready(app)) return null
        val body = DatasetPrompt.chatRequest(TextPrompt.system(r), TextPrompt.user(r), if (r.regenerate) 0.9 else 0.3,
            if (r.operation == TextOperation.EXPAND) 4_000 else 2_000)
        // The socket ignores cancellation: the call runs apart and a timeout or «Cancelar» stops waiting at once.
        val call = io.async { InternetExit.chat(app, body) }
        val answer = try {
            ExitRules.content(call.await()) ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
        } catch (f: InternetExit.Failed) {
            if (f.failure == InternetExit.Failure.OFF) return null
            throw TextFailure(when (f.failure) {
                InternetExit.Failure.BALANCE, InternetExit.Failure.BUSY -> TextStatus.QUOTA_EXCEEDED
                else -> TextStatus.MODEL_ERROR
            }, "api_${f.failure.name.lowercase()}")
        } finally {
            call.cancel()
        }
        return TextOutput(TextPrompt.clean(answer), ID, InternetExit.model(app))
    }

    companion object { const val ID = "external_api" }
}
