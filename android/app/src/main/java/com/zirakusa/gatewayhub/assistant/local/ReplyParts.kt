// Adaptado de PocketPal (MIT): the reasoning split of src/utils/reasoningCapability.ts and the turn footer of
// src/components/AssistantTurnFooter. Copyright (c) 2024 Asghar Ghorbani. See assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.assistant.local

import java.util.Locale

/** A model's raw words split into what it thought (`<think>…</think>`) and what it answers. Pure. */
data class ReplyParts(val reasoning: String?, val answer: String, val thinking: Boolean) {
    companion object {
        private const val OPEN = "<think>"
        private const val CLOSE = "</think>"

        /**
         * [raw] as it arrives (also half written): «<think>a</think>b» → a and b; «<think>a» → still thinking (a, no
         * answer); «a</think>b» (the template opened the block) → a and b; anything else is all answer. An empty thought
         * («<think>\n\n</think>», thinking off) is no reasoning.
         */
        fun split(raw: String): ReplyParts {
            val text = raw.trimStart().trimEnd('\uFFFD')
            if (text.isNotEmpty() && text.length < OPEN.length && OPEN.startsWith(text)) return ReplyParts(null, "", false)
            val opened = text.startsWith(OPEN)
            val body = if (opened) text.removePrefix(OPEN) else text
            val end = body.indexOf(CLOSE)
            return when {
                end >= 0 -> ReplyParts(body.substring(0, end).trim().ifEmpty { null }, body.substring(end + CLOSE.length).trimStart(), false)
                opened -> ReplyParts(body.trim().ifEmpty { null }, "", true)
                else -> ReplyParts(null, text, false)
            }
        }
    }
}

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

/** What one generation produced: the answer, its reasoning (if any) and its numbers. */
/** [kvFellBack]: the q8_0 KV cache didn't open and this answer used f16. */
data class Generation(val text: String, val reasoning: String?, val metrics: ReplyMetrics, val kvFellBack: Boolean = false)
