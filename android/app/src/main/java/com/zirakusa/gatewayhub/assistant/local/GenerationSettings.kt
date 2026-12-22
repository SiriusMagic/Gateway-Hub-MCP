// Adaptado de PocketPal (MIT): ranges of src/utils/completionSettingsVersions.ts and contextInitParamsVersions.ts.
// Copyright (c) 2024 Asghar Ghorbani. See assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.assistant.local

import org.json.JSONObject

/**
 * How the phone's model writes (sampling) and loads (context, threads), and its system prompt: one set per model. The
 * defaults are the values Arka always used (top-k 20, top-p 0.8, temperature 0.7, 4096 tokens of context, 320 to answer),
 * so nothing changes until the person moves a slider. Pure: [problems] lists what is out of range, [fixed] clamps it.
 *
 * GPU layers are not here: Arka's llama.cpp is built for the CPU only (no Vulkan/OpenCL backend), so there is nothing to
 * offload to.
 */
data class GenerationSettings(
    val temperature: Float = 0.7f,
    val topP: Float = 0.8f,
    val topK: Int = 20,
    val minP: Float = 0f,
    val repeatPenalty: Float = 1f,
    val repeatLastN: Int = 64,
    val maxTokens: Int = 320,
    val contextSize: Int = 4096,
    /** 0: automatic (the big cores, at most 4). */
    val threads: Int = 0,
    /** -1: a new one each time. */
    val seed: Int = -1,
    /** Empty: Arka's own («Eres Lucía…»). */
    val systemPrompt: String = "",
    /** «Pensar»: reasoning models (Qwen3, Qwen3.5…) think before they answer; the thought shows in a folded block. */
    val thinking: Boolean = false,
    /** The chat template by name ([Template]); empty: the model's own. */
    val template: String = "",
    /** Text that ends the answer as soon as the model writes it (each 1–32 characters, at most [MAX_STOPS]). */
    val stopWords: List<String> = emptyList(),
    /** KV cache: false = f16 (llama.cpp's default), true = q8_0 (about half the memory, Flash Attention on). */
    val kvQ8: Boolean = false,
) {
    enum class Field { TEMPERATURE, TOP_P, TOP_K, MIN_P, REPEAT_PENALTY, REPEAT_LAST_N, MAX_TOKENS, CONTEXT, THREADS, SEED, SYSTEM_PROMPT,
        TEMPLATE, STOP_WORDS }

    /** Every field out of its range (empty when all is well), in the order they appear on screen. */
    fun problems(cores: Int = MAX_THREADS): List<Field> = buildList {
        if (temperature !in 0f..2f || temperature.isNaN()) add(Field.TEMPERATURE)
        if (topP !in 0f..1f || topP.isNaN()) add(Field.TOP_P)
        if (topK !in 1..128) add(Field.TOP_K)
        if (minP !in 0f..1f || minP.isNaN()) add(Field.MIN_P)
        if (repeatPenalty !in MIN_PENALTY..2f || repeatPenalty.isNaN()) add(Field.REPEAT_PENALTY)
        if (repeatLastN !in 0..256) add(Field.REPEAT_LAST_N)
        if (maxTokens !in MIN_TOKENS..maxAnswer(contextSize)) add(Field.MAX_TOKENS)
        if (contextSize !in MIN_CONTEXT..MAX_CONTEXT) add(Field.CONTEXT)
        if (threads !in 0..cores.coerceIn(1, MAX_THREADS)) add(Field.THREADS)
        if (seed < -1) add(Field.SEED)
        if (systemPrompt.length > MAX_PROMPT) add(Field.SYSTEM_PROMPT)
        if (template.isNotEmpty() && Template.entries.none { it.name == template }) add(Field.TEMPLATE)
        if (stopWords.size > MAX_STOPS || stopWords.any { it.isEmpty() || it.length > 32 }) add(Field.STOP_WORDS)
    }

    /** The nearest valid settings (what the slider's text field does when it loses focus). */
    fun fixed(cores: Int = MAX_THREADS): GenerationSettings {
        val context = contextSize.coerceIn(MIN_CONTEXT, MAX_CONTEXT)
        return copy(
            temperature = temperature.orDefault(0.7f).coerceIn(0f, 2f), topP = topP.orDefault(0.8f).coerceIn(0f, 1f),
            topK = topK.coerceIn(1, 128), minP = minP.orDefault(0f).coerceIn(0f, 1f),
            repeatPenalty = repeatPenalty.orDefault(1f).coerceIn(MIN_PENALTY, 2f), repeatLastN = repeatLastN.coerceIn(0, 256),
            contextSize = context, maxTokens = maxTokens.coerceIn(MIN_TOKENS, maxAnswer(context)),
            threads = threads.coerceIn(0, cores.coerceIn(1, MAX_THREADS)), seed = seed.coerceAtLeast(-1),
            systemPrompt = systemPrompt.take(MAX_PROMPT),
            template = template.takeIf { t -> Template.entries.any { it.name == t } } ?: "",
            stopWords = cleanStops(stopWords),
        )
    }

    /** What the native sampler takes: {temperature, top-p, min-p, repeat penalty} and {top-k, context, seed, last n}. */
    internal fun floats() = floatArrayOf(temperature, topP, minP, repeatPenalty)
    internal fun ints() = intArrayOf(topK, contextSize, seed, repeatLastN, if (kvQ8) 1 else 0)

    fun toJson(): JSONObject = JSONObject().put("temperature", temperature.toDouble()).put("top_p", topP.toDouble())
        .put("top_k", topK).put("min_p", minP.toDouble()).put("repeat_penalty", repeatPenalty.toDouble())
        .put("repeat_last_n", repeatLastN).put("max_tokens", maxTokens).put("context", contextSize).put("threads", threads)
        .put("seed", seed).put("system_prompt", systemPrompt).put("thinking", thinking).put("template", template)
        .put("stop", org.json.JSONArray(stopWords)).put("kv_q8", kvQ8)

    companion object {
        const val MIN_CONTEXT = 512
        const val MAX_CONTEXT = 32768
        const val MIN_TOKENS = 16
        const val MAX_THREADS = 16
        const val MAX_PROMPT = 4000
        const val MIN_PENALTY = 0.1f
        const val MAX_STOPS = 8

        /** Stop words as kept: 1–32 characters (line breaks count), no repeats, at most [MAX_STOPS]. */
        fun cleanStops(list: List<String>) = list.filter { it.isNotEmpty() && it.length <= 32 }.distinct().take(MAX_STOPS)

        /** «<|im_end|>, ###, Usuario:» → the list (comma-separated; «\\n» is a line break). */
        fun parseStops(text: String) = cleanStops(text.split(',').map { it.trim().replace("\\n", "\n") })

        /**
         * [text] up to the first stop word (and whether one was found). A stop word only partly written at the end is
         * held back too, so it never flashes on screen.
         */
        fun cut(text: String, stops: List<String>): Pair<String, Boolean> {
            val hit = stops.mapNotNull { s -> text.indexOf(s).takeIf { it >= 0 } }.minOrNull()
            if (hit != null) return text.substring(0, hit) to true
            val partial = stops.flatMap { s -> (1 until s.length).filter { text.endsWith(s.substring(0, it)) } }.maxOrNull() ?: 0
            return text.substring(0, text.length - partial) to false
        }

        /** At most half the context goes to the answer: the prompt and the conversation need the rest. */
        fun maxAnswer(context: Int) = (context.coerceIn(MIN_CONTEXT, MAX_CONTEXT) / 2)

        private fun Float.orDefault(d: Float) = if (isNaN()) d else this

        /** What [toJson] wrote, clamped; anything missing keeps its default. Never throws. */
        fun fromJson(text: String?): GenerationSettings {
            val o = runCatching { JSONObject(text ?: return GenerationSettings()) }.getOrNull() ?: return GenerationSettings()
            val d = GenerationSettings()
            return GenerationSettings(
                o.optDouble("temperature", d.temperature.toDouble()).toFloat(), o.optDouble("top_p", d.topP.toDouble()).toFloat(),
                o.optInt("top_k", d.topK), o.optDouble("min_p", d.minP.toDouble()).toFloat(),
                o.optDouble("repeat_penalty", d.repeatPenalty.toDouble()).toFloat(), o.optInt("repeat_last_n", d.repeatLastN),
                o.optInt("max_tokens", d.maxTokens), o.optInt("context", d.contextSize), o.optInt("threads", d.threads),
                o.optInt("seed", d.seed), o.optString("system_prompt", ""), o.optBoolean("thinking", false),
                o.optString("template", ""), o.optJSONArray("stop")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(),
                o.optBoolean("kv_q8", false),
            ).fixed()
        }
    }
}
