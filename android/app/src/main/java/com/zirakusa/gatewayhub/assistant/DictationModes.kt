package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.R
import java.io.File
import java.net.URI

internal enum class DictationMode { VOSK, WHISPER, COMPARE, WHISPER_SMALL, WHISPER_SMALL_Q6, IMPORTED }

/** Presets are independent of the conversation model catalog. */
internal enum class WhisperModel(
    val mode: DictationMode, val label: Int, val bytes: Long, val digest: String, val fileName: String,
    private val repository: String, private val revision: String
) {
    BASE(DictationMode.WHISPER, R.string.dictation_whisper, 59_707_625,
        "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
        "ggml-base-q5_1.bin", "ggerganov/whisper.cpp", "5359861c739e955e79d9a303bcbc70fb988958b1"),
    SMALL(DictationMode.WHISPER_SMALL, R.string.dictation_small, 113_846_889,
        "bbca38a3114b8420c0383783d56ef840e8dd3a69ef7a0de1698ab5aa45a2da1f",
        "ggml-small-q3_k.bin", "Pomni/whisper-small-ggml-allquants", "a154baf8f2b411c546da4fabd06f6231805a2158"),
    SMALL_Q6(DictationMode.WHISPER_SMALL_Q6, R.string.dictation_small_q6, 206_820_789,
        "80e639ef6e400f85f16f2b83707f96f7ec235a2f3b9514027e59e55224e557f1",
        "ggml-small-q6_k.bin", "Pomni/whisper-small-ggml-allquants", "a154baf8f2b411c546da4fabd06f6231805a2158");

    val url get() = URI("https://huggingface.co/$repository/resolve/$revision/$fileName").toURL()
    val megabytes get() = (bytes + 500_000) / 1_000_000

    /** The same file someone downloaded by hand (browser, Hugging Face) and moved to the shared folder. */
    fun matches(name: String, size: Long) = name.equals(fileName, ignoreCase = true) && size == bytes

    companion object {
        val supported get() = android.os.Process.is64Bit() && "arm64-v8a" in android.os.Build.SUPPORTED_64_BIT_ABIS
    }
}

/** Another Whisper file: imported into Arka ([file]) or found in the shared folder ([uri]). [id] is what is remembered. */
internal data class VoiceChoice(val id: String, val label: String, val file: File? = null, val uri: String? = null)

internal data class DictationEngine(val label: String, val transcriber: UtteranceTranscriber)

internal fun voiceModelLabel(file: File): String = file.nameWithoutExtension.substringAfter('_')

/** «ggml-medium-es.bin» → «ggml-medium-es». */
internal fun voiceModelLabel(name: String): String = name.substringBeforeLast('.')
