package com.zirakusa.gatewayhub.assistant.local

import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

data class ChatMessage(val role: String, val text: String)

enum class ConversationTone(val instruction: String) {
    NATURAL("Habla de manera natural y clara."),
    WARM("Habla con calidez y empatía; reconoce los sentimientos que la persona expresa."),
    DIRECT("Habla de manera directa y breve.")
}

internal object NativeLlama {
    init { System.loadLibrary("lucia_llama") }

    external fun load(path: String): Long
    external fun unload(model: Long)
    /** [grammar]: GBNF the answer must follow (null: free text). [floats]/[ints]: [GenerationSettings] (null: Arka's fixed ones). */
    external fun begin(model: Long, prompt: ByteArray, threads: Int, limit: Int, deterministic: Boolean, grammar: String?,
        floats: FloatArray?, ints: IntArray?): Long
    /** Like [begin] with one image, read by the model's vision projector ([projector], an mmproj GGUF). */
    external fun beginImage(model: Long, projector: String, prompt: ByteArray, image: ByteArray, threads: Int, limit: Int,
        floats: FloatArray?, ints: IntArray?): Long
    external fun prefill(session: Long): Boolean
    external fun promptTokens(session: Long): Int
    external fun next(session: Long): ByteArray?
    external fun end(session: Long)
    /** One benchmark repetition: {prompt ms, generation ms}, or null. */
    external fun bench(model: Long, pp: Int, tg: Int, threads: Int): DoubleArray?
}

/** One image for a vision model: its bytes (JPEG/PNG…) and the projector file that reads it. */
class VisionInput(val image: ByteArray, val projector: File)

/** Serializes native work so closing, changing models, or cancelling cannot free an in-use handle. */
class LocalLanguageModel {
    private val mutex = Mutex()
    private var loadedFile: File? = null
    private var weights = 0L

    suspend fun generate(
        template: Template,
        file: File,
        messages: List<ChatMessage>,
        deterministic: Boolean = false,
        grammar: String? = null,
        /** Most tokens to write (null: 512 when [deterministic], else 320); the prompt gets the rest of the context. */
        limit: Int? = null,
        onText: suspend (String) -> Unit = {}
    ): String = generateFull(template, file, messages, deterministic, grammar, limit, null, null) { text, _ -> onText(text) }.text

    /**
     * Like [generate], with the model's [settings] (sampling, context, threads, «Pensar») and an optional [vision] image.
     * [onText] gets the answer so far and the reasoning so far (null when there is none).
     */
    suspend fun generateFull(
        template: Template,
        file: File,
        messages: List<ChatMessage>,
        deterministic: Boolean = false,
        grammar: String? = null,
        limit: Int? = null,
        settings: GenerationSettings? = null,
        vision: VisionInput? = null,
        onText: suspend (String, String?) -> Unit = { _, _ -> }
    ): Generation = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureActive()
            if (loadedFile != file || weights == 0L) {
                release()
                weights = NativeLlama.load(file.absolutePath)
                check(weights != 0L)
                loadedFile = file; loadedName = file.name
            }
            ensureActive()
            val custom = settings?.takeUnless { deterministic }
            // The person's template for this model, if they chose one; their stop words end the answer.
            @Suppress("NAME_SHADOWING") val template = custom?.template?.let { t -> Template.entries.firstOrNull { it.name == t } } ?: template
            val stops = custom?.stopWords.orEmpty()
            val thinking = custom?.thinking == true
            val tokens = custom?.maxTokens ?: limit?.coerceIn(64, MAX_LIMIT) ?: if (deterministic) 512 else 320
            val threads = custom?.threads?.takeIf { it > 0 } ?: Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            val start = System.nanoTime()
            fun begin(ints: IntArray?) = if (vision != null) NativeLlama.beginImage(weights, vision.projector.absolutePath,
                prompt(template, messages, thinking, image = true).toByteArray(), vision.image, threads, tokens,
                custom?.floats(), ints)
            else NativeLlama.begin(weights, prompt(template, messages, thinking).toByteArray(), threads, tokens, deterministic, grammar,
                custom?.floats(), ints)
            var session = begin(custom?.ints())
            // The q8_0 KV cache didn't open (this build or phone can't): once more with f16, and the caller turns it off.
            var kvFellBack = false
            if (session == 0L && custom?.kvQ8 == true) {
                session = begin(custom.copy(kvQ8 = false).ints())
                kvFellBack = session != 0L
            }
            check(session != 0L)
            try {
                do { ensureActive() } while (NativeLlama.prefill(session))
                val output = ByteArrayOutputStream()
                var last = ReplyParts(null, "", false)
                var count = 0
                var first = 0L
                while (true) {
                    ensureActive()
                    val piece = NativeLlama.next(session) ?: break
                    if (count++ == 0) first = System.nanoTime()
                    output.write(piece)
                    val (written, stopped) = GenerationSettings.cut(output.toString(Charsets.UTF_8.name()), stops)
                    val parts = ReplyParts.split(written)
                    if (parts != last) {
                        last = parts
                        onText(parts.answer, parts.reasoning)
                    }
                    if (stopped) break
                }
                val end = System.nanoTime()
                val ms = { t: Long -> (t - start) / 1_000_000 }
                Generation(last.answer, last.reasoning,
                    ReplyMetrics(NativeLlama.promptTokens(session), count, if (count > 0) ms(first) else ms(end), ms(end)), kvFellBack)
            } finally {
                NativeLlama.end(session)
            }
        }
    }

    /** [repetitions] runs of [pp] prompt and [tg] written tokens on [file]: each {prompt ms, generation ms}. */
    suspend fun bench(file: File, pp: Int, tg: Int, repetitions: Int, threads: Int, onRun: suspend (Int) -> Unit = {}): List<DoubleArray> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (loadedFile != file || weights == 0L) {
                    release()
                    weights = NativeLlama.load(file.absolutePath)
                    check(weights != 0L)
                    loadedFile = file; loadedName = file.name
                }
                (1..repetitions).map { i ->
                    ensureActive()
                    onRun(i)
                    checkNotNull(NativeLlama.bench(weights, pp, tg, threads))
                }
            }
        }

    suspend fun close() = withContext(Dispatchers.IO) { mutex.withLock { release() } }

    private fun release() {
        if (weights != 0L) NativeLlama.unload(weights)
        loadedFile = null; loadedName = null
        weights = 0L
    }

    /** The model file now in memory (null: none), for «Liberar modelo». */
    var loadedName by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set

    companion object {
        /** The native context is 4096 tokens: at most this many go to the answer. */
        const val MAX_LIMIT = 1536

        /**
         * The one engine of the process: Lucía's conversation and other apps' text requests (Notas) share the loaded
         * weights, one at a time ([mutex]), instead of loading a model twice.
         */
        val shared by lazy { LocalLanguageModel() }

        val supported: Boolean get() = Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a") && android.os.Process.is64Bit()

        internal fun prompt(model: LocalModel, messages: List<ChatMessage>) = prompt(model.template, messages)

        /** Special markers people could type are removed, so a message can't pretend to be another turn. */
        private val markers = Regex("<\\|[a-z_]+\\|>|<(?:start|end)_of_turn>|</?s>|\\[/?INST]|<bos>|<eos>")

        /** mtmd's default marker: where an image goes in the prompt. */
        const val IMAGE_MARKER = "<__media__>"

        /**
         * The chat in [template]'s format. [thinking]: Qwen3's thinking block is left open for the model (otherwise an
         * empty one selects the non-thinking mode). [image]: the person's last message starts with [IMAGE_MARKER].
         */
        internal fun prompt(template: Template, messages: List<ChatMessage>, thinking: Boolean = false, image: Boolean = false): String = buildString {
            val clean = messages.map { it.copy(text = it.text.replace(markers, "").replace(IMAGE_MARKER, "")) }
            val lastUser = clean.indexOfLast { it.role == "user" }
            val safe = if (image && lastUser >= 0) clean.mapIndexed { i, m -> if (i == lastUser) m.copy(text = IMAGE_MARKER + "\n" + m.text) else m } else clean
            when (template) {
                // Qwen2.5, Qwen3, Qwen3.5 and Nanbeige4.3 use ChatML. The empty thinking block selects the non-thinking mode.
                Template.CHATML, Template.QWEN3 -> {
                    for ((role, text) in safe) append("<|im_start|>").append(role).append('\n').append(text).append("<|im_end|>\n")
                    append("<|im_start|>assistant\n")
                    if (template == Template.QWEN3 && !thinking) append("<think>\n\n</think>\n\n")
                }
                Template.LLAMA3 -> {
                    append("<|begin_of_text|>")
                    for ((role, text) in safe) append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n").append(text).append("<|eot_id|>")
                    append("<|start_header_id|>assistant<|end_header_id|>\n\n")
                }
                Template.PHI3 -> {
                    for ((role, text) in safe) append("<|").append(role).append("|>\n").append(text).append("<|end|>\n")
                    append("<|assistant|>\n")
                }
                // Gemma and Mistral have no system turn: it goes before the first message of the person.
                Template.GEMMA, Template.MISTRAL -> {
                    val system = safe.filter { it.role == "system" }.joinToString("\n\n") { it.text }
                    var first = true
                    if (template == Template.GEMMA) append("<bos>") else append("<s>")
                    for ((role, text) in safe.filter { it.role != "system" }) {
                        val said = if (first && role == "user" && system.isNotBlank()) "$system\n\n$text" else text
                        if (role == "user") first = false
                        if (template == Template.GEMMA) append("<start_of_turn>").append(if (role == "assistant") "model" else "user").append('\n').append(said).append("<end_of_turn>\n")
                        else if (role == "user") append("[INST] ").append(said).append(" [/INST]") else append(said).append("</s>")
                    }
                    if (template == Template.GEMMA) append("<start_of_turn>model\n")
                }
            }
        }
    }
}
