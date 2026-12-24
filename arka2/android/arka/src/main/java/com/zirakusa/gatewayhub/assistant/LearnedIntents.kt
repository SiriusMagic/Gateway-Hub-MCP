package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the model taught the rules: a sentence they did not know → the orders they do know («ponme algo para bailar» →
 * «pon música bailable»). The next time, the saved rule answers at once, without the model. Pure; [IntentMemory] keeps it.
 */
internal class LearnedIntents(entries: Map<String, List<String>> = emptyMap()) {
    private val map = LinkedHashMap(entries)
    val size get() = map.size

    @Synchronized
    fun recall(said: String): List<String>? = map[key(said)]

    /** Remembers [orders] for [said] (the newest wins; the oldest go past [MAX]). */
    @Synchronized
    fun learn(said: String, orders: List<String>): Boolean {
        val k = key(said)
        val clean = orders.map(String::trim).filter(String::isNotBlank).take(MAX_ORDERS)
        if (k.isBlank() || clean.isEmpty() || map[k] == clean) return false
        map.remove(k)
        map[k] = clean
        while (map.size > MAX) map.remove(map.keys.first())
        return true
    }

    @Synchronized
    fun forget(said: String): Boolean = map.remove(key(said)) != null

    /** Adds [other]'s entries; [other] wins on the same sentence. */
    @Synchronized
    fun merge(other: LearnedIntents) = other.map.forEach { (k, v) -> map.remove(k); map[k] = v }

    @Synchronized
    fun toJson(): String = JSONObject().put("version", 1).put("intents", JSONArray(map.map { (said, orders) ->
        JSONObject().put("said", said).put("orders", JSONArray(orders))
    })).toString(2)

    companion object {
        const val MAX = 300
        const val MAX_ORDERS = 3
        const val FILE = "lucia-intenciones.json"

        /** «¿Pónme ALGO para bailar?» and «ponme algo para bailar» are the same sentence. */
        fun key(text: String) = Words.normalize(text).replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

        /** Reads the saved file; anything broken is skipped, never trusted. */
        fun fromJson(text: String?): LearnedIntents = LearnedIntents().also { learned ->
            val list = runCatching { JSONObject(text ?: return@also).optJSONArray("intents") }.getOrNull() ?: return@also
            for (i in 0 until minOf(list.length(), MAX)) {
                val o = list.optJSONObject(i) ?: continue
                val orders = o.optJSONArray("orders") ?: continue
                learned.learn(o.optString("said").take(200), (0 until orders.length()).map { orders.optString(it).take(200) })
            }
        }
    }
}

/** Where learned intents live: the shared folder when linked (Arka and Arka Prueba share them), inside Arka otherwise. */
internal interface IntentMemory {
    fun recall(said: String): List<String>?
    fun learn(said: String, orders: List<String>)
    fun forget(said: String)
    /** «Descargas/model/» when saved in the shared folder; null when only inside Arka. */
    val where: String?
}
