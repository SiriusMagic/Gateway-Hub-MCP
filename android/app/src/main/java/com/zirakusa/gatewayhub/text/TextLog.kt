package com.zirakusa.gatewayhub.text

import org.json.JSONArray
import org.json.JSONObject

/**
 * Diagnostics of the text service: one entry per request with who asked, operation, style, engine, time and result —
 * sizes only, never the text of a note. The last [KEEP] are kept ([save]/[load]: Arka's private preferences).
 */
class TextLog(private val load: () -> String? = { null }, private val save: (String) -> Unit = {}, private val print: (String) -> Unit = {}) {
    data class Entry(
        val at: Long, val trackingId: String, val requestId: String?, val caller: String?, val source: String?,
        val operation: String?, val style: String?, val attempt: Int, val inputChars: Int, val outputChars: Int,
        val engine: String?, val status: String, val code: Int, val elapsedMs: Long, val detail: String?,
    ) {
        fun toJson(): JSONObject = JSONObject().put("at", at).put("tracking_id", trackingId).put("request_id", requestId ?: JSONObject.NULL)
            .put("caller", caller ?: JSONObject.NULL).put("source", source ?: JSONObject.NULL)
            .put("operation", operation ?: JSONObject.NULL).put("style", style ?: JSONObject.NULL).put("attempt", attempt)
            .put("input_chars", inputChars).put("output_chars", outputChars).put("engine", engine ?: JSONObject.NULL)
            .put("status", status).put("code", code).put("elapsed_ms", elapsedMs).put("detail", detail ?: JSONObject.NULL)

        companion object {
            fun of(r: TextResponse, request: TextRequest?, caller: String?, inputChars: Int, at: Long) = Entry(
                at, r.trackingId, r.requestId, caller, request?.source, request?.operation?.wire, request?.style?.wire,
                request?.attempt ?: 0, inputChars, r.text?.length ?: 0, r.engine, r.status.name, r.status.code, r.elapsedMs, r.message,
            )
        }
    }

    private val lock = Any()

    fun add(e: Entry) {
        val line = e.toJson().toString()
        print(line)
        synchronized(lock) {
            val old = runCatching { JSONArray(load() ?: "[]") }.getOrDefault(JSONArray())
            val kept = JSONArray()
            for (i in maxOf(0, old.length() - KEEP + 1) until old.length()) kept.put(old.get(i))
            save(kept.put(JSONObject(line)).toString())
        }
    }

    /** Newest last, as JSON objects. */
    fun entries(): List<JSONObject> = synchronized(lock) {
        val list = runCatching { JSONArray(load() ?: "[]") }.getOrDefault(JSONArray())
        (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    }

    companion object { const val KEEP = 50 }
}
