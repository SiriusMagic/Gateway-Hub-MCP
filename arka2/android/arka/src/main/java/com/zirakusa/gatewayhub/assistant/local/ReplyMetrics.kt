package com.zirakusa.gatewayhub.assistant.local

import java.util.Locale

/**
 * One answer's numbers, under its bubble: tokens per second while writing, milliseconds per token and the time to the
 * first token (TTFT), as PocketPal shows them. Pure.
 */
data class ReplyMetrics(val promptTokens: Int, val tokens: Int, val firstTokenMs: Long, val totalMs: Long) {
    /** Writing speed after the first token (the prompt's reading time is TTFT's). */
    val tokensPerSecond: Double? get() {
        val writing = totalMs - firstTokenMs
        return if (tokens > 1 && writing > 0) (tokens - 1) * 1000.0 / writing else null
    }
    val msPerToken: Double? get() = tokensPerSecond?.let { 1000.0 / it }

    /** «12,3 tok/s · 81 ms/token · TTFT 0,42 s · 37 tokens» (comma decimals, like the rest of Arka). */
    fun label(locale: Locale = Locale.forLanguageTag("es")): String = listOfNotNull(
        tokensPerSecond?.let { String.format(locale, "%.1f tok/s", it) },
        msPerToken?.let { String.format(locale, "%.0f ms/token", it) },
        String.format(locale, "TTFT %.2f s", firstTokenMs / 1000.0),
        "$tokens tokens",
    ).joinToString(" · ")

    fun toJson(): org.json.JSONObject = org.json.JSONObject().put("prompt", promptTokens).put("tokens", tokens)
        .put("ttft", firstTokenMs).put("total", totalMs)

    companion object {
        fun fromJson(o: org.json.JSONObject?): ReplyMetrics? = o?.let {
            runCatching { ReplyMetrics(it.getInt("prompt"), it.getInt("tokens"), it.getLong("ttft"), it.getLong("total")) }.getOrNull()
        }?.takeIf { it.tokens >= 0 && it.firstTokenMs >= 0 && it.totalMs >= it.firstTokenMs }
    }
}
