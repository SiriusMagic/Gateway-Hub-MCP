package com.zirakusa.gatewayhub.assistant.asr

import com.zirakusa.gatewayhub.assistant.WhisperModel
import java.io.File
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * How many threads Whisper gets: only the big cores (big.LITTLE), so the little ones keep the screen smooth. Live orders
 * use at most 4 (no heat, no throttling); saved files up to 6.
 */
internal object AsrThreads {
    /** Cores whose top frequency is at least 75 % of the fastest one. Dimensity 8350: 4; Snapdragon 8 Elite: 8. */
    fun big(maxFrequencies: List<Long>, cores: Int): Int {
        val known = maxFrequencies.filter { it > 0 }
        if (known.isEmpty()) return max(1, cores / 2)
        val top = known.max()
        return known.count { it >= top * 3 / 4 }
    }

    fun live(big: Int) = big.coerceIn(1, 4)
    fun file(big: Int) = big.coerceIn(1, 6)

    private val bigCores by lazy {
        val cores = Runtime.getRuntime().availableProcessors()
        big((0 until cores).map { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrDefault(0L)
        }, cores)
    }
    val live get() = live(bigCores)
    val file get() = file(bigCores)
}

/**
 * How long Lucía waits once the person is quiet, and whether the last pass is the precise one (beam search, whole audio
 * context). [QUICK] is the old way (0.7 s, quick pass); [NORMAL] gives a pause to think and a better Spanish; [PATIENT]
 * is for people who speak slowly or with long pauses.
 */
enum class ListenPace(val pauseMs: Int, val precise: Boolean) {
    QUICK(700, false), NORMAL(1_200, true), PATIENT(2_000, true);

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

/**
 * The live microphone in windows: a partial text about every second for the screen, a window committed every [window]
 * samples (with [overlap] of the previous one, so no word is cut in two), and the end after [silence] of quiet once the
 * person spoke, [noVoice] with nothing said, or [longest] in all. Pure: sample counts in, a plan out.
 */
internal class LiveChunker(
    private val rate: Int = 16_000,
    val window: Int = rate * 4,
    val overlap: Int = rate * 4 / 5,
    private val partialEvery: Int = rate,
    val silence: Int = rate * 7 / 10,
    private val noVoice: Int = rate * 4,
    val longest: Int = rate * 15,
) {
    sealed interface Plan {
        data object Wait : Plan
        data class Partial(val from: Int, val to: Int) : Plan
        data class Commit(val from: Int, val to: Int) : Plan
        data class Final(val from: Int, val to: Int) : Plan
        data object Nothing : Plan   // ended without a voice
    }

    var committed = 0; private set
    private var lastPartial = 0

    /** [total] samples so far; [lastVoice] where a voice was last heard (-1: not yet); [busy]: a pass is running. */
    fun next(total: Int, lastVoice: Int, busy: Boolean): Plan {
        val spoke = lastVoice >= 0
        if (!spoke && total >= noVoice) return Plan.Nothing
        if ((spoke && total - lastVoice >= silence) || total >= longest) return if (spoke) Plan.Final(start(), total) else Plan.Nothing
        if (busy || !spoke) return Plan.Wait
        if (total - committed >= window) return Plan.Commit(start(), committed + window)
        if (total - lastPartial >= partialEvery && total - start() >= rate / 2) { lastPartial = total; return Plan.Partial(start(), total) }
        return Plan.Wait
    }

    /** The window up to [to] was transcribed and kept. */
    fun committed(to: Int) { committed = to }

    /** The person ended it by hand (a tap or a release): what was said since the last window, or nothing if no voice. */
    fun finish(total: Int, lastVoice: Int): Plan = if (lastVoice >= 0) Plan.Final(start(), total) else Plan.Nothing

    private fun start() = max(0, committed - overlap)
}

/** Joins two windows that overlap: the words repeated at the seam (up to 6, accents and case ignored) appear once. */
internal object Stitch {
    fun join(before: String, after: String): String {
        val a = before.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        val b = after.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        if (a.isEmpty()) return b.joinToString(" ")
        if (b.isEmpty()) return a.joinToString(" ")
        for (k in min(6, min(a.size, b.size)) downTo 1) {
            if ((0 until k).all { same(a[a.size - k + it], b[it]) }) return (a + b.drop(k)).joinToString(" ")
        }
        return (a + b).joinToString(" ")
    }

    private fun same(x: String, y: String) = plain(x) == plain(y)
    private fun plain(word: String) = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]"), "")
}

/** Audio as Whisper wants it: mono, 16 kHz, floats in [-1, 1]. Streaming, so long files never sit whole in memory. */
internal object Pcm {
    const val RATE = 16_000

    fun floats(samples: ShortArray, count: Int = samples.size) = FloatArray(count) { samples[it] / 32768f }

    /** Interleaved 16-bit samples of [channels] channels → mono floats (the average). */
    fun mono(interleaved: ShortArray, count: Int, channels: Int): FloatArray {
        val c = max(1, channels)
        return FloatArray(count / c) { i -> var s = 0f; for (k in 0 until c) s += interleaved[i * c + k]; s / c / 32768f }
    }

    fun mono(interleaved: FloatArray, count: Int, channels: Int): FloatArray {
        val c = max(1, channels)
        return FloatArray(count / c) { i -> var s = 0f; for (k in 0 until c) s += interleaved[i * c + k]; (s / c).coerceIn(-1f, 1f) }
    }

    /**
     * Where to cut a block between [from] and [to]: the middle of its quietest 100 ms, so a word is not split between two
     * blocks. [to] when the stretch is too short to choose.
     */
    fun quietest(pcm: FloatArray, from: Int, to: Int, frame: Int = RATE / 10): Int {
        if (to - from < frame * 2) return to
        var best = to; var bestEnergy = Double.MAX_VALUE
        var start = from
        while (start + frame <= to) {
            var e = 0.0
            for (i in start until start + frame) e += abs(pcm[i]).toDouble()
            if (e < bestEnergy) { bestEnergy = e; best = start + frame / 2 }
            start += frame / 2
        }
        return best
    }
}

/**
 * Any sample rate → 16 kHz, keeping its state between blocks. Down: each output sample is the average of the input it
 * covers (a box filter, so high pitches do not fold into the voice). Up (8 kHz phone recordings): straight lines between
 * samples.
 */
internal class Resampler(private val from: Int, private val to: Int = Pcm.RATE) {
    private var acc = 0.0
    private var count = 0
    private var phase = 0.0
    private var position = 0.0
    private var last = 0f
    private var started = false

    fun push(input: FloatArray): FloatArray {
        if (from == to || from <= 0) return input
        val out = ArrayList<Float>(input.size * to / from + 2)
        if (from > to) {
            val step = to.toDouble() / from
            for (s in input) {
                acc += s; count++; phase += step
                if (phase >= 1.0 - 1e-9) { out += (acc / count).toFloat(); acc = 0.0; count = 0; phase -= 1.0 }
            }
        } else {
            val step = from.toDouble() / to
            for (s in input) {
                if (!started) { last = s; started = true; continue }
                while (position < 1.0) { out += (last + (s - last) * position).toFloat(); position += step }
                position -= 1.0
                last = s
            }
        }
        return out.toFloatArray()
    }
}

/** The text of a whole file, with its timed segments (for subtitles). */
internal data class Transcript(val segments: List<Segment>, val language: String? = null) {
    data class Segment(val startMs: Long, val endMs: Long, val text: String)

    val text get() = segments.joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim()

    /** SubRip subtitles (Stone Video, Grabadora export). */
    fun srt(): String = buildString {
        segments.filter { it.text.isNotBlank() }.forEachIndexed { i, s ->
            append(i + 1).append('\n').append(time(s.startMs)).append(" --> ").append(time(max(s.endMs, s.startMs + 500))).append('\n')
            append(s.text.trim()).append("\n\n")
        }
    }

    companion object {
        fun time(ms: Long): String {
            val t = max(0, ms)
            return "%02d:%02d:%02d,%03d".format(t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000)
        }
    }
}

/**
 * Which model writes a saved file: the most precise one installed (Large-v3, then Turbo Q8), since nobody is waiting;
 * otherwise the one chosen for dictation.
 */
internal object FileModel {
    fun pick(installed: Set<WhisperModel>, selected: WhisperModel?): WhisperModel? =
        listOf(WhisperModel.LARGE_Q5, WhisperModel.TURBO_Q8).firstOrNull { it in installed } ?: selected ?: installed.maxByOrNull { it.bytes }
}
