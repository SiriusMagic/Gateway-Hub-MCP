package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject

/** What DeepSeek found for a phrase Lucía did not understand: an allowed intent, its app, and 2–3 other ways to say it. */
internal data class RecoveredIntent(val said: String, val intentId: String, val appTarget: String, val canonicalPhrase: String,
    val variants: List<String>, val confidence: Double)

/** Why a phrase could not be recovered (or saved), shown as a clear notice; nothing else changes. */
internal enum class RecoveryFailure { NO_KEY, KEY, BALANCE, BUSY, NETWORK, FORMAT, NO_MATCH, NOT_ALLOWED, REJECTED, STORAGE }

/** One phrase's «Regenerar con DeepSeek» / «Enviar a DeepSeek»: asking, found, saved in the rules, or failed. */
internal sealed interface Recovery {
    data object Working : Recovery
    data class Found(val intent: RecoveredIntent) : Recovery
    /** [added]: phrases kept in the dataset; [where]: «Descargas/model/» or null when only inside Arka. */
    data class Saved(val intent: RecoveredIntent, val added: Int, val where: String?) : Recovery
    data class Failed(val failure: RecoveryFailure, val intent: RecoveredIntent? = null) : Recovery
}

/**
 * «Regenerar con DeepSeek»: the phrase and the catalog of every allowed intent (Lucía's own and each family app's tools)
 * go to DeepSeek, which must answer in strict JSON. Its answer is untrusted: [parse] checks the exact schema, that the
 * intent is on the allow-list, that the app and canonical phrase are that intent's own, the 2–3 variants and the
 * confidence; [phrases] turns a result into dataset phrases, which still pass [IntentDataset.valid] before being kept. Pure.
 */
internal object IntentRecovery {
    const val NONE = "none"
    const val LUCIA = "lucia"
    const val MIN_CONFIDENCE = 0.5
    const val BATCH = 10
    private val KEYS = setOf("id", "intent_id", "app_target", "canonical_phrase", "variants", "confidence")

    private val SYSTEM = """
        Clasificas órdenes para Lucía, una asistente de voz de un teléfono Android (español de Ecuador).
        Recibes un catálogo de intenciones válidas (intent_id, app_target, canonical_phrase, what) y frases que Lucía no entendió.
        Para cada frase elige la única intención del catálogo que pide exactamente lo mismo; si ninguna corresponde, usa
        intent_id "none". No inventes intenciones, apps ni frases canónicas: cópialas tal cual del catálogo.
        variants: 2 o 3 formas naturales y cortas (máximo 12 palabras) de decir la misma frase, en su mismo idioma, con los
        mismos nombres y números escritos en cifras; sin emojis ni comillas. confidence: de 0 a 1.
        Responde solo con JSON estricto, sin texto extra:
        {"results":[{"id":0,"intent_id":"<id>","app_target":"<app>","canonical_phrase":"<frase>","variants":["…","…"],"confidence":0.9}]}
        Si no corresponde: {"id":0,"intent_id":"none","app_target":"none","canonical_phrase":"","variants":[],"confidence":0}
    """.trimIndent()

    /** The app an intent belongs to («lucia» for her own actions). */
    fun appOf(intent: String) = DatasetIntents.app(intent) ?: LUCIA

    /** Every allowed intent, as DeepSeek reads it. */
    fun catalog(): JSONArray = JSONArray(DatasetIntents.canonical.map { (id, phrase) ->
        JSONObject().put("intent_id", id).put("app_target", appOf(id)).put("canonical_phrase", phrase)
            .apply { Examples.rules.firstOrNull { DatasetIntents.of(it) == id }?.label?.let { put("what", it) } }
    })

    /** The chat request for [said] (numbered, so each answer finds its phrase). */
    fun request(said: List<String>): String {
        val phrases = JSONArray(said.mapIndexed { i, s -> JSONObject().put("id", i).put("text", s.take(200)) })
        val user = "Catálogo:\n${catalog()}\n\nFrases:\n$phrases"
        return JSONObject()
            .put("model", com.zirakusa.gatewayhub.assistant.local.DeepSeek.MODEL)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", SYSTEM))
                .put(JSONObject().put("role", "user").put("content", user)))
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("temperature", 0.2)
            .put("max_tokens", 2000)
            .put("stream", false)
            .toString()
    }

    /** The message content of a chat answer, or null when the answer is not one. */
    private fun content(answer: String): JSONObject? = runCatching {
        val text = JSONObject(answer).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        JSONObject(text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
    }.getOrNull()

    /** One result per phrase of [said], in its order: found, or why not. A broken answer fails every phrase as FORMAT. */
    fun parse(answer: String, said: List<String>): List<Recovery> {
        val format = Recovery.Failed(RecoveryFailure.FORMAT)
        val root = content(answer)
        val list = root?.opt("results") as? JSONArray
        if (root == null || list == null || root.keys().asSequence().any { it != "results" }) return said.map { format }
        val byId = HashMap<Int, JSONObject>()
        for (i in 0 until minOf(list.length(), 100)) {
            val o = list.opt(i) as? JSONObject ?: continue
            val id = o.opt("id") as? Int ?: continue
            if (id in said.indices && id !in byId) byId[id] = o
        }
        return said.mapIndexed { i, s -> byId[i]?.let { check(it, s) } ?: format }
    }

    /** The strict checks of one result. */
    private fun check(o: JSONObject, said: String): Recovery {
        val format = Recovery.Failed(RecoveryFailure.FORMAT)
        if (o.keys().asSequence().toSet() != KEYS) return format
        val intent = o.opt("intent_id") as? String ?: return format
        val app = o.opt("app_target") as? String ?: return format
        val canonical = o.opt("canonical_phrase") as? String ?: return format
        val list = o.opt("variants") as? JSONArray ?: return format
        val confidence = (o.opt("confidence") as? Number)?.toDouble()?.takeIf { it in 0.0..1.0 } ?: return format
        val variants = (0 until list.length()).map { list.opt(it) as? String ?: return format }
        if (intent == NONE) return Recovery.Failed(RecoveryFailure.NO_MATCH)
        val own = DatasetIntents.canonical[intent] ?: return Recovery.Failed(RecoveryFailure.NOT_ALLOWED)
        if (app != appOf(intent) || IntentDataset.key(canonical) != IntentDataset.key(own)) return Recovery.Failed(RecoveryFailure.NOT_ALLOWED)
        val clean = variants.map { it.trim().trimEnd('.') }
        if (clean.size !in 2..3 || clean.any { it.isBlank() || it.length > IntentDataset.MAX_TEXT }) return format
        val found = RecoveredIntent(said, intent, app, own, clean, confidence)
        return if (confidence < MIN_CONFIDENCE) Recovery.Failed(RecoveryFailure.NO_MATCH, found) else Recovery.Found(found)
    }

    /**
     * The dataset phrases for [r]: what the person said (theirs) and the variants (a model's), each with its language and
     * with the canonical phrase's numbers in place of theirs, so «despiértame a las 6» is kept as the shape of
     * «… a las 7» and later carries any hour. The dataset validates them again before keeping any.
     */
    fun phrases(r: RecoveredIntent): List<DatasetPhrase> =
        (listOf(r.said to false) + r.variants.map { it to true }).map { (text, generated) ->
            DatasetPhrase(r.intentId, alignNumbers(text.trim().trimEnd('.', '?', '!').trimStart('¿', '¡').trim(), r.canonicalPhrase), lang(text), generated)
        }

    /**
     * [text] with [canonical]'s numbers, in order, when both have as many. Numbers said in words («a las seis») are only
     * seen once normalized, so then the normalized sentence is kept. Otherwise [text] is unchanged.
     */
    fun alignNumbers(text: String, canonical: String): String {
        val digits = Regex("\\d+")
        val wanted = digits.findAll(Words.normalize(canonical)).map { it.value }.toList()
        if (wanted.isEmpty()) return text
        fun replaced(source: String): String? {
            val found = digits.findAll(source).toList()
            if (found.size != wanted.size) return null
            val out = StringBuilder(source)
            for (i in found.indices.reversed()) out.replace(found[i].range.first, found[i].range.last + 1, wanted[i])
            return out.toString()
        }
        return replaced(text) ?: replaced(IntentDataset.key(text)) ?: text
    }

    private val english = setOf("the", "what", "set", "play", "turn", "please", "my", "is", "for", "to", "of", "on", "off", "open",
        "call", "how", "much", "next", "song", "wake", "up", "show", "take", "photo", "time", "today", "it", "i", "you", "and", "with")
    private val spanish = setOf("el", "la", "los", "las", "de", "del", "que", "pon", "ponme", "por", "para", "un", "una", "mi", "mis",
        "es", "y", "con", "dime", "quiero", "hoy", "abre", "cancion", "musica", "hora", "favor", "al", "se", "lo", "le")

    /** «es» or «en», by the most common little words (Spanish when unsure). */
    fun lang(text: String): String {
        val words = IntentDataset.key(text).split(' ')
        return if (words.count { it in english } > words.count { it in spanish }) "en" else "es"
    }
}
