package com.zirakusa.gatewayhub.assistant.asr

import kotlin.math.abs
import kotlin.math.max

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
