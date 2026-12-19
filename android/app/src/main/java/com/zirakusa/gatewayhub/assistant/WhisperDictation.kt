package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.asr.AsrThreads
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal data class VoiceSample(val label: String, val text: String?, val endToTextMs: Long)
internal data class DictationComparison(val samples: List<VoiceSample>)

/** The bridge to lucia_whisper.cpp: one model in memory, a live mode and a file mode (see the C++ file). */
internal object NativeWhisper {
    init { System.loadLibrary("lucia_whisper") }

    /** What the file mode reports: each new segment (UTF-8, times in ms of the whole file) and the block's progress. */
    interface SegmentListener {
        fun segment(text: ByteArray, startMs: Long, endMs: Long)
        fun progress(percent: Int)
    }

    external fun canLoad(path: String): Boolean
    external fun load(key: String, path: String): Boolean
    external fun release()
    external fun live(key: String, path: String, pcm: FloatArray, length: Int, threads: Int, precise: Boolean, cancelled: AtomicBoolean): ByteArray?
    external fun fileOpen(key: String, path: String, threads: Int, beam: Int, translate: Boolean, language: String): Long
    external fun fileChunk(handle: Long, pcm: FloatArray, length: Int, offsetMs: Long, listener: SegmentListener, cancelled: AtomicBoolean): Int
    external fun fileClose(handle: Long)
    external fun describe(): IntArray?
}

internal fun compatibleWhisper(file: File): Boolean {
    if (!VoiceModelFile.hasLayout(file)) return false
    return try {
        NativeWhisper.canLoad(file.absolutePath)
    } catch (_: LinkageError) {
        false
    } catch (_: RuntimeException) {
        false
    }
}

/**
 * Keeps the chosen model in memory while it is being used and frees it after [IDLE_MINUTES] without use, so a 0.5–1 GB
 * model does not stay in RAM all day. [warm] loads it ahead (while the person is still talking).
 */
internal object WhisperEngine {
    const val IDLE_MINUTES = 3L
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "lucia-whisper-idle").apply { isDaemon = true } }
    private val users = AtomicInteger(0)
    @Volatile private var pending: ScheduledFuture<*>? = null

    fun <T> use(work: () -> T): T {
        users.incrementAndGet()
        pending?.cancel(false)
        try {
            return work()
        } finally {
            if (users.decrementAndGet() == 0) pending = timer.schedule({ if (users.get() == 0) release() }, IDLE_MINUTES, TimeUnit.MINUTES)
        }
    }

    fun warm(key: String, file: File): Boolean = use { safely { NativeWhisper.load(key, file.absolutePath) } ?: false }

    /** Cohere Transcribe was loaded (its library is only touched then). */
    @Volatile var cohereUsed = false

    fun release() {
        safely { NativeWhisper.release() }
        if (cohereUsed) safely { NativeCohere.release() }
    }

    internal fun <T> safely(work: () -> T): T? = try {
        work()
    } catch (_: LinkageError) {
        null
    } catch (_: RuntimeException) {
        null
    }
}

/** Turns a stretch of 16 kHz mono audio (already in [-1, 1]) into text. */
internal interface UtteranceTranscriber {
    /** [precise]: the order's last pass (beam search, whole context); partials are quick. */
    fun transcribe(pcm: FloatArray, length: Int, cancelled: AtomicBoolean, precise: Boolean = false): String?
    /** Loads the model ahead; false when it cannot run. */
    fun warm(): Boolean = true
}

/**
 * Live mode of one Whisper file: one segment, no context, in Spanish; 4 big cores at most. Partials are greedy (64 tokens);
 * the [precise] last pass uses beam search and the whole audio context.
 */
internal class WhisperDictation(private val key: String, private val file: File) : UtteranceTranscriber {
    override fun transcribe(pcm: FloatArray, length: Int, cancelled: AtomicBoolean, precise: Boolean): String? {
        if (cancelled.get() || length < Mic.RATE / 4) return null
        return WhisperEngine.use {
            WhisperEngine.safely { NativeWhisper.live(key, file.absolutePath, pcm, length, AsrThreads.live, precise, cancelled) }
                ?.toString(Charsets.UTF_8)?.let(WhisperText::clean)
        }
    }

    override fun warm() = WhisperEngine.warm(key, file)
}

internal object WhisperText {
    private val annotation = Regex("""\[[^\]]+]|\([^)]*\)|♪""")
    fun clean(text: String): String? = text.replace(annotation, "").replace(Regex("\\s+"), " ").trim().takeIf(String::isNotBlank)
}
