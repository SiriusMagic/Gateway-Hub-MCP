package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject

/** Why Lucía did not understand an order. */
internal enum class MissReason {
    /** Her rules (and the dataset and learned rules) found nothing. */
    NO_MATCH,
    /** «Abre …» with an app she does not know. */
    UNKNOWN_APP,
    /** The local model failed while interpreting it. */
    MODEL_ERROR,
    /** The local model found none of her orders and only talked. */
    MODEL_NO_ORDER,
}

/** One phrase in «No reconocidas»: what was said, when it last happened ([at], epoch millis), why, and how many times. */
internal data class Missed(val said: String, val at: Long, val reason: MissReason, val times: Int = 1)

/**
 * The history of phrases Lucía did not understand, newest first and without exact duplicates: the same sentence
 * (accents, case and punctuation aside) only moves to the top with its new date and reason. Pure; [MissedLog] keeps it.
 */
internal class MissedIntents(items: List<Missed> = emptyList()) {
    var items: List<Missed> = items.take(MAX); private set

    /** Records [said]; false when there is nothing to record (no letters). */
    @Synchronized
    fun add(said: String, at: Long, reason: MissReason): Boolean {
        val text = said.trim().take(MAX_TEXT)
        val k = IntentDataset.key(text)
        if (k.isBlank() || text.none(Char::isLetter)) return false
        val before = items.firstOrNull { IntentDataset.key(it.said) == k }
        items = (listOf(Missed(text, at, reason, (before?.times ?: 0) + 1)) + items.filter { it !== before }).take(MAX)
        return true
    }

    @Synchronized
    fun remove(said: String): Boolean {
        val k = IntentDataset.key(said)
        val left = items.filter { IntentDataset.key(it.said) != k }
        return (left.size != items.size).also { items = left }
    }

    @Synchronized
    fun toJson(): String = JSONObject().put("version", 1).put("missed", JSONArray(items.map { m ->
        JSONObject().put("said", m.said).put("at", m.at).put("reason", m.reason.name).put("times", m.times)
    })).toString(2)

    companion object {
        const val MAX = 200
        const val MAX_TEXT = 200
        const val FILE = "lucia-no-reconocidas.json"

        /** Reads the saved file; anything broken is skipped, never trusted. */
        fun fromJson(text: String?): MissedIntents {
            val list = runCatching { JSONObject(text ?: return MissedIntents()).optJSONArray("missed") }.getOrNull() ?: return MissedIntents()
            val out = MissedIntents()
            for (i in (minOf(list.length(), MAX) - 1) downTo 0) {          // oldest first, so the newest ends on top
                val o = list.optJSONObject(i) ?: continue
                val reason = MissReason.entries.firstOrNull { it.name == o.optString("reason") } ?: continue
                val at = o.optLong("at", -1).takeIf { it >= 0 } ?: continue
                if (out.add(o.optString("said"), at, reason)) {
                    val times = o.optInt("times", 1).coerceIn(1, 9999)
                    out.items = listOf(out.items.first().copy(times = maxOf(times, out.items.first().times))) + out.items.drop(1)
                }
            }
            return out
        }
    }
}

/** Where «No reconocidas» lives (inside Arka only: what was said stays on the phone). */
internal interface MissedLog {
    val items: List<Missed>
    fun add(said: String, reason: MissReason)
    fun remove(said: String)
}
