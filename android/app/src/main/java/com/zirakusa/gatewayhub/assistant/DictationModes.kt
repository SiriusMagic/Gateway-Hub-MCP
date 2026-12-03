package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.R
import java.io.File
import java.net.URI

/**
 * Which model turns the voice into text. [BASIC] is not offered: it is what runs while no Whisper model is installed
 * (or on 32-bit phones), with the small recognizer inside the app that also hears «Oye Lucía».
 */
internal enum class DictationMode { BASIC, SMALL_Q8, TURBO_Q5, TURBO_Q8, LARGE_Q5, IMPORTED }

/**
 * The four Whisper levels (ggerganov/whisper.cpp on Hugging Face, pinned revision, SHA-256 checked), sized to leave
 * RAM free and avoid heat on the phone. [heavy] ones ask before downloading or loading on a phone with little memory.
 */
internal enum class WhisperModel(
    val mode: DictationMode, val label: Int, val detail: Int, val bytes: Long, val digest: String, val fileName: String,
    val heavy: Boolean, private val repository: String = "ggerganov/whisper.cpp",
    private val revision: String = "5359861c739e955e79d9a303bcbc70fb988958b1",
) {
    /** Nivel 1: mid-range phones or battery saving. */
    SMALL_Q8(DictationMode.SMALL_Q8, R.string.asr_small_q8, R.string.asr_small_q8_detail, 264_464_607,
        "49c8fb02b65e6049d5fa6c04f81f53b867b5ec9540406812c643f177317f779f", "ggml-small-q8_0.bin", heavy = false),
    /** Nivel 2 (default): large-v3-turbo has 4 decoder layers, fast enough for live orders (Infinix GT 30 Pro). */
    TURBO_Q5(DictationMode.TURBO_Q5, R.string.asr_turbo_q5, R.string.asr_turbo_q5_detail, 574_041_195,
        "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2", "ggml-large-v3-turbo-q5_0.bin", heavy = false),
    /** Nivel 3: 8-bit turbo, for 12 GB+ phones (Snapdragon 8 Elite). */
    TURBO_Q8(DictationMode.TURBO_Q8, R.string.asr_turbo_q8, R.string.asr_turbo_q8_detail, 874_188_075,
        "317eb69c11673c9de1e1f0d459b253999804ec71ac4c23c17ecf5fbe24e259a1", "ggml-large-v3-turbo-q8_0.bin", heavy = true),
    /** Nivel 4: 32 decoder layers; for saved recordings and translating into English. */
    LARGE_Q5(DictationMode.LARGE_Q5, R.string.asr_large_q5, R.string.asr_large_q5_detail, 1_081_140_203,
        "d75795ecff3f83b5faa89d1900604ad8c780abd5739fae406de19f23ecd98ad1", "ggml-large-v3-q5_0.bin", heavy = true);

    val url get() = URI("https://huggingface.co/$repository/resolve/$revision/$fileName").toURL()
    val megabytes get() = (bytes + 500_000) / 1_000_000
    /** large-v3-turbo only transcribes in the spoken language: never ask it to translate. */
    val turbo get() = "turbo" in fileName

    /** The same file someone downloaded by hand (browser, Hugging Face) and moved to the shared folder. */
    fun matches(name: String, size: Long) = name.equals(fileName, ignoreCase = true) && size == bytes

    companion object {
        val DEFAULT = TURBO_Q5
        val supported get() = android.os.Process.is64Bit() && "arm64-v8a" in android.os.Build.SUPPORTED_64_BIT_ABIS
        fun of(mode: DictationMode) = entries.firstOrNull { it.mode == mode }
        /** Files of the old catalog (Whisper Base and the Small Q3/Q6 of another repository), kept as «other models». */
        val legacy = listOf("ggml-base-q5_1.bin", "ggml-small-q3_k.bin", "ggml-small-q6_k.bin")
    }
}

/**
 * What kind of speech model a file is. Only whisper.cpp GGML (.bin) runs today; .gguf (for example
 * parakeet-tdt-0.6b-v3-q8_0.gguf with another native library) is recognised so the folder can list it and say it is not
 * supported yet, instead of rejecting it as broken.
 */
internal enum class AsrFormat {
    WHISPER_GGML, GGUF, UNKNOWN;

    val runs get() = this == WHISPER_GGML

    companion object {
        private const val MAGIC_GGML = 0x67676d6c        // "lmgg" little-endian: whisper.cpp
        private const val MAGIC_GGUF = 0x46554747        // "GGUF"

        fun of(name: String, magic: Int?): AsrFormat = when {
            magic == MAGIC_GGML -> WHISPER_GGML
            magic == MAGIC_GGUF -> GGUF
            magic == null && name.endsWith(".bin", ignoreCase = true) -> WHISPER_GGML
            magic == null && name.endsWith(".gguf", ignoreCase = true) -> GGUF
            else -> UNKNOWN
        }
    }
}

/**
 * The memory check before downloading or loading a heavy model: a warning (never a block) when less than 1.5 GB is free
 * right now or the phone has less than 8 GB. Android reports a little less than the advertised size (an «8 GB» phone
 * says about 7.3–7.7 GB), so 7 GB is the line.
 */
internal object RamCheck {
    const val FREE_MIN = 1_500_000_000L
    const val TOTAL_MIN = 7_000_000_000L

    fun warn(model: WhisperModel, total: Long, available: Long) = model.heavy && (available < FREE_MIN || total < TOTAL_MIN)
}

/** Another Whisper file: imported into Arka ([file]) or found in the shared folder ([uri]). [id] is what is remembered. */
internal data class VoiceChoice(val id: String, val label: String, val file: File? = null, val uri: String? = null)

internal data class DictationEngine(val label: String, val transcriber: UtteranceTranscriber)

internal fun voiceModelLabel(file: File): String = file.nameWithoutExtension.substringAfter('_')

/** «ggml-medium-es.bin» → «ggml-medium-es». */
internal fun voiceModelLabel(name: String): String = name.substringBeforeLast('.')
