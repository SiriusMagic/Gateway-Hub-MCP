package com.zirakusa.gatewayhub.assistant

import kotlin.math.sqrt

/**
 * The assistant's name: «Mocos». Said in front of an order («Mocos, pon música») it is only the call, not part of the
 * order. Pure.
 */
enum class WakeName(val word: String, val shown: String) {
    /** «Mocos»: the only name. The old names (Lucía, Luna, Nova, Kira) are gone; a saved one reads as this. */
    MOCOS("mocos", "Mocos");

    companion object {
        fun from(@Suppress("UNUSED_PARAMETER") key: String?) = MOCOS
        private val lead = Regex("^\\s*(?:(?:oye|hola|hey)\\s+)?mocos\\b[\\s,.:;!¡¿?-]*", RegexOption.IGNORE_CASE)
        /** «Mocos, pon música» → «pon música». */
        fun strip(text: String) = text.replaceFirst(lead, "")
    }
}

/**
 * Tells voice from the room's background noise, which it keeps learning: Whisper only gets what is clearly above it, and
 * a pause in the voice ends a phrase. A short tail after the voice stops keeps the last syllables. Pure; 16‑bit samples.
 */
class EnergyGate(private val ratio: Double = 3.0, private val floorMin: Double = 120.0, private val tailChunks: Int = 6) {
    var floor = floorMin; private set
    private var tail = 0

    fun rms(samples: ShortArray, count: Int = samples.size): Double {
        if (count == 0) return 0.0
        var sum = 0.0
        for (i in 0 until count) { val s = samples[i].toDouble(); sum += s * s }
        return sqrt(sum / count)
    }

    /** True when this chunk should be decoded. */
    fun open(level: Double): Boolean {
        val loud = level > floor * ratio
        // The room's noise: learnt quickly in silence and slowly under sound, so a steady fan or TV ends up as «silence»
        // while a voice, which comes and goes, still stands out.
        val weight = if (loud) 0.005 else 0.05
        floor = (floor * (1 - weight) + level * weight).coerceAtLeast(floorMin)
        if (loud) { tail = tailChunks; return true }
        if (tail > 0) { tail--; return true }
        return false
    }
}

/** The answer to «¿la llamo?», heard by Whisper. Pure. */
object Hearing {
    /** «sí» or «no» only when the phrase is a clear answer; anything else («sí pero espera») is nothing. */
    internal fun callConfirmation(said: String): String = when (Confirmation.spokenCallAnswer(said)) {
        true -> "sí"
        false -> "no"
        null -> ""
    }
}
