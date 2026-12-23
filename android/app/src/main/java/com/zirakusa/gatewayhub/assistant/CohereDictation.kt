package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.asr.AsrThreads
import com.zirakusa.gatewayhub.assistant.local.FolderVoice
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** The bridge to lucia_cohere.cpp (inside lucia_llama, next to the local model): one model in memory at a time. */
internal object NativeCohere {
    init { System.loadLibrary("lucia_llama") }

    external fun load(decoder: String, encoder: String, threads: Int): Boolean
    external fun release()
    external fun transcribe(decoder: String, encoder: String, pcm: FloatArray, length: Int, threads: Int, language: String, cancelled: AtomicBoolean): ByteArray?
}

/**
 * Cohere Transcribe 2.0 (beta engine): two GGUF files, the decoder («cohere-transcribe-2.0-nano-Q8_0.gguf») and its audio
 * encoder («mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf»), from huggingface.co/ggml-org/cohere-transcribe-2.0-nano-GGUF
 * (Apache-2.0). Arka downloads both as one ([DOWNLOAD], [com.zirakusa.gatewayhub.assistant.local.CohereStore]); a pair the
 * person puts in the shared folder works too. Pure rules: which files they are and which pair to use.
 */
internal object CohereFiles {
    /** One of the two files Arka downloads: pinned revision, size and SHA-256 as Hugging Face publishes them. */
    internal class Part(val name: String, val bytes: Long, val sha256: String) {
        val url: java.net.URL get() = java.net.URI("https://huggingface.co/ggml-org/cohere-transcribe-2.0-nano-GGUF/resolve/$REVISION/$name").toURL()
    }

    private const val REVISION = "b136349f147af4160b079e667e00601eda37a4a8"
    /** The decoder first, then the encoder. */
    val DOWNLOAD = listOf(
        Part("cohere-transcribe-2.0-nano-Q8_0.gguf", 89_564_544, "f74c2d3aad7fd4d21a35d4f073c52f773174f23f08e45714310defbc5ca711b7"),
        Part("mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", 383_457_888, "8d63b09ac86cea21f190e35a3e7dabd0a1357499590fa9c7984c6e72c51ef90c"),
    )
    val BYTES = DOWNLOAD.sumOf { it.bytes }

    const val KEY = "cohere"
    const val ID_PREFIX = "cohere:"
    private const val MIN_BYTES = 20_000_000L
    private const val MAX_BYTES = 3_000_000_000L

    data class Pair(val decoder: FolderVoice, val encoder: FolderVoice) {
        val nano get() = "nano" in decoder.name.lowercase()
        /** Both documents in one string (what the saved choice keeps). */
        val uris get() = decoder.uri + "\n" + encoder.uri
    }

    fun isDecoder(name: String) = name.lowercase().let { it.startsWith("cohere-transcribe") && it.endsWith(".gguf") }
    fun isEncoder(name: String) = name.lowercase().let { it.startsWith("mmproj-cohere-transcribe") && it.endsWith(".gguf") }
    /** A file called as one of [DOWNLOAD] must also have its exact size: one cut short is never loaded. */
    fun accepts(name: String, bytes: Long) = (isDecoder(name) || isEncoder(name)) && bytes in MIN_BYTES..MAX_BYTES &&
        DOWNLOAD.all { !it.name.equals(name, ignoreCase = true) || it.bytes == bytes }

    /** «cohere-transcribe-2.0-nano» from any of its files: the decoder and the encoder must be of the same model. */
    private fun family(name: String) = name.lowercase().removePrefix("mmproj-").removeSuffix(".gguf")
        .replace(Regex("-(?:bf16|f16|f32|q\\d.*)$"), "")

    /** Smaller first where quality holds: Q8 for both, then Q4 for the decoder; BF16 last. */
    private fun rank(name: String) = name.lowercase().let {
        when { "q8_0" in it -> 0; "q4_k_m" in it -> 1; "bf16" in it || "f16" in it -> 3; else -> 2 }
    }

    /** The pair to use among the shared folder's files: nano first (the one that runs well on a phone). */
    fun pick(files: List<FolderVoice>): Pair? {
        val decoders = files.filter { isDecoder(it.name) && accepts(it.name, it.size) }
        val encoders = files.filter { isEncoder(it.name) && accepts(it.name, it.size) }
        return decoders.sortedWith(compareBy({ "nano" !in it.name.lowercase() }, { rank(it.name) })).firstNotNullOfOrNull { d ->
            encoders.filter { family(it.name) == family(d.name) }.minByOrNull { rank(it.name) }?.let { Pair(d, it) }
        }
    }

    /** The two private files of a saved choice, or null when one is missing or not whole. */
    fun files(paths: String?): kotlin.Pair<File, File>? = split(paths)?.let { File(it.first) to File(it.second) }
        ?.takeIf { (d, e) -> d.isFile && d.length() == DOWNLOAD[0].bytes && e.isFile && e.length() == DOWNLOAD[1].bytes }

    fun split(uris: String?): kotlin.Pair<String, String>? =
        uris?.split('\n')?.takeIf { it.size == 2 && it.all(String::isNotBlank) }?.let { it[0] to it[1] }
}

/**
 * Live dictation with Cohere Transcribe: the whole utterance in one pass, in Spanish, with punctuation. Partials and the
 * last pass are the same (the model is quick enough for short orders); 4 big cores at most.
 */
internal class CohereDictation(private val decoder: File, private val encoder: File) : UtteranceTranscriber {
    override fun transcribe(pcm: FloatArray, length: Int, cancelled: AtomicBoolean, precise: Boolean): String? {
        if (cancelled.get() || length < Mic.RATE / 4) return null
        WhisperEngine.cohereUsed = true
        return WhisperEngine.use {
            WhisperEngine.safely {
                NativeCohere.transcribe(decoder.absolutePath, encoder.absolutePath, pcm, length, AsrThreads.live, "es", cancelled)
            }?.toString(Charsets.UTF_8)?.let(WhisperText::clean)
        }
    }

    override fun warm(): Boolean = WhisperEngine.also { it.cohereUsed = true }.use {
        WhisperEngine.safely { NativeCohere.load(decoder.absolutePath, encoder.absolutePath, AsrThreads.live) } ?: false
    }
}
