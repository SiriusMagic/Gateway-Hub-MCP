package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject

/** Who classified a phrase: DeepSeek, or the local model when DeepSeek could not ([notice] says why). */
internal data class Classifier(val local: String? = null, val notice: RecoveryFailure? = null)

/**
 * What the classifier found for a phrase Lucía did not understand: an allowed intent, its app, the canonical phrase (ours,
 * a template when the intent has variables), 2–3 variants, the values it took out ([params]), language, confidence and
 * why ([reason]).
 */
internal data class RecoveredIntent(val said: String, val intentId: String, val appTarget: String, val canonicalPhrase: String,
    val variants: List<String>, val confidence: Double, val language: String = "es", val params: Map<String, String> = emptyMap(),
    val reason: String = "", val by: Classifier = Classifier())

/** Why a phrase could not be recovered or saved, shown as a clear notice; nothing is written then. */
internal enum class RecoveryFailure { NO_KEY, KEY, BALANCE, BUSY, NETWORK, FORMAT, NO_MATCH, LOW_CONFIDENCE, NOT_ALLOWED, VARIANTS, COLLISION, REJECTED, STORAGE }

/** One phrase's «Regenerar con DeepSeek» / «Enviar a DeepSeek»: asking, found, saved in the rules, or failed. */
internal sealed interface Recovery {
    data object Working : Recovery
    data class Found(val intent: RecoveredIntent) : Recovery
    /** [added]: variants kept in `learned_intents.lucia`; [where]: «Descargas/model/» or null when only inside Arka. */
    data class Saved(val intent: RecoveredIntent, val added: Int, val where: String?, val human: Boolean = false) : Recovery
    /**
     * [reason]: the classifier's own words, when it gave them; [detail]: the variant that failed; [notice]: why DeepSeek
     * was not used, when the local model answered instead; [noLocal]: DeepSeek failed and there is no local model.
     */
    data class Failed(val failure: RecoveryFailure, val intent: RecoveredIntent? = null, val reason: String? = null,
        val detail: String? = null, val notice: RecoveryFailure? = null, val noLocal: Boolean = false) : Recovery
}

/**
 * The structured client's rules: the closed catalog of allowed intents goes in the system prompt, the answer must be one
 * strict JSON object ([KEYS], exact types) and only then is it checked: matched and confident enough, an allowed intent
 * of its own app, 1–3 variants of 2–80 characters. Anything else is a notice with the classifier's reason. Pure.
 */
internal object IntentRecovery {
    const val UNKNOWN = "UNKNOWN"
    const val LUCIA = "lucia"
    const val MIN_CONFIDENCE = 0.75
    const val TEMPERATURE = 0.1
    private val KEYS = setOf("matched", "intent_id", "app_target", "canonical_phrase", "variants", "extracted_params", "language",
        "confidence", "reason")

    /** The app an intent belongs to («lucia» for her own actions). */
    fun appOf(intent: String) = DatasetIntents.app(intent) ?: LUCIA

    /** Every allowed intent, as the model reads it: id, app, canonical phrase or template, and what it does. */
    fun catalog(): JSONArray = JSONArray(DatasetIntents.canonical.keys.map { id ->
        JSONObject().put("intent_id", id).put("app_target", appOf(id)).put("canonical_phrase", DatasetIntents.template(id))
            .put("descripcion", Examples.rules.firstOrNull { DatasetIntents.of(it) == id }?.label ?: DatasetIntents.canonical[id])
    })

    /** The system prompt, with [catalog] injected where it says. */
    fun system(catalog: String = catalog().toString()) = """
        Eres un clasificador estricto de intenciones para un ecosistema de aplicaciones Android (Lucía, Stone, Stone Video, Notas, Calculadora).
        Tu única tarea es mapear la frase del usuario a UNA de las acciones permitidas en el catálogo proporcionado y generar variantes naturales para entrenar el motor local.

        REGLAS ESTRICTAS (PROHIBIDO ROMPERLAS):
        1. Responde ÚNICAMENTE con un objeto JSON válido. No incluyas bloques Markdown (```json), explicaciones fuera del JSON ni texto adicional.
        2. NUNCA inventes un `intent_id` ni un `app_target`. Solo puedes elegir un `intent_id` que exista literalmente en el CATÁLOGO PERMITIDO.
        3. Si la frase es ruido de micrófono, está incompleta, es ambigua o pide algo que no existe en el catálogo, devuelve `"matched": false` e `"intent_id": "UNKNOWN"`.
        4. Si la frase incluye valores variables (como volumen, minutos, texto o contacto), extráelos en `extracted_params` y redacta `canonical_phrase` y `variants` usando placeholders genéricos si aplica, o formas naturales equivalentes en el idioma detectado (`language`). Si la `canonical_phrase` del catálogo tiene marcadores como {contacto} o {cuerpo}, escríbelos tal cual en las variantes (también en inglés u otro idioma) y usa esos mismos nombres como claves de `extracted_params`.
        5. Genera máximo 3 `variants` cortas, naturales y útiles para reconocimiento por voz.
        6. Asigna `confidence` entre 0.0 y 1.0 según qué tan clara sea la equivalencia con el catálogo.

        CATÁLOGO PERMITIDO:
        $catalog

        ESQUEMA DE SALIDA OBLIGATORIO:
        {
          "matched": boolean,
          "intent_id": "string (exacto del catálogo o 'UNKNOWN')",
          "app_target": "string (exacto del catálogo o 'none')",
          "canonical_phrase": "string",
          "variants": ["string"],
          "extracted_params": {},
          "language": "string (código ISO ej. 'es', 'en')",
          "confidence": number,
          "reason": "string (máximo 15 palabras)"
        }
    """.trimIndent()

    /** The user message: only the phrase. */
    fun user(said: String) = said.trim().take(200)

    /** The chat completions request for one phrase: deepseek-chat, temperature 0.1, JSON object only. */
    fun request(said: String): String = JSONObject()
        .put("model", com.zirakusa.gatewayhub.assistant.local.DeepSeek.MODEL)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", system()))
            .put(JSONObject().put("role", "user").put("content", user(said))))
        .put("response_format", JSONObject().put("type", "json_object"))
        .put("temperature", TEMPERATURE)
        .put("max_tokens", 600)
        .put("stream", false)
        .toString()

    /** The message content of a chat completions answer, or null when the answer is not one. */
    fun content(answer: String): String? = runCatching {
        JSONObject(answer).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }.getOrNull()

    /** DeepSeek's whole answer, checked. */
    fun parse(answer: String, said: String, by: Classifier = Classifier()): Recovery =
        content(answer)?.let { check(it, said, by) } ?: Recovery.Failed(RecoveryFailure.FORMAT, notice = by.notice)

    /** One classification (the message content, from DeepSeek or the local model), checked strictly. */
    fun check(content: String, said: String, by: Classifier = Classifier()): Recovery {
        val format = Recovery.Failed(RecoveryFailure.FORMAT, notice = by.notice)
        val o = runCatching { JSONObject(content.trim()) }.getOrNull() ?: return format
        if (o.keys().asSequence().toSet() != KEYS) return format
        val matched = o.opt("matched") as? Boolean ?: return format
        val intent = o.opt("intent_id") as? String ?: return format
        val app = o.opt("app_target") as? String ?: return format
        val canonical = o.opt("canonical_phrase") as? String ?: return format
        val list = o.opt("variants") as? JSONArray ?: return format
        val rawParams = o.opt("extracted_params") as? JSONObject ?: return format
        val language = (o.opt("language") as? String)?.lowercase() ?: return format
        val confidence = (o.opt("confidence") as? Number)?.toDouble()?.takeIf { it in 0.0..1.0 } ?: return format
        val reason = (o.opt("reason") as? String)?.trim()?.take(160) ?: return format
        val variants = (0 until list.length()).map { (list.opt(it) as? String)?.trim() ?: return format }
        if (rawParams.length() > 8) return format
        val params = rawParams.keys().asSequence().associateWith { k ->
            when (val v = rawParams.opt(k)) { is String -> v.trim().take(120); is Number -> v.toString(); else -> return format }
        }
        if (language !in IntentDataset.LANGUAGES || canonical.length > 200) return format
        fun failed(f: RecoveryFailure, found: RecoveredIntent? = null, detail: String? = null) =
            Recovery.Failed(f, found, reason.ifBlank { null }, detail, by.notice)
        // a) matched and confident; b) an allowed intent of its own app; c) 1–3 variants of 2–80 characters.
        if (!matched || intent == UNKNOWN) return failed(RecoveryFailure.NO_MATCH)
        val ours = DatasetIntents.template(intent) ?: return failed(RecoveryFailure.NOT_ALLOWED)
        if (app != appOf(intent)) return failed(RecoveryFailure.NOT_ALLOWED)
        val found = RecoveredIntent(said, intent, app, ours, variants, confidence, language, params, reason, by)
        if (confidence < MIN_CONFIDENCE) return failed(RecoveryFailure.LOW_CONFIDENCE, found)
        if (variants.isEmpty() || variants.size > LearnedRules.MAX_FROM_MODEL) return failed(RecoveryFailure.VARIANTS, found)
        variants.firstOrNull { it.length !in 2..LearnedRules.MAX_VARIANT || !Templates.wellFormed(it) }
            ?.let { return failed(RecoveryFailure.VARIANTS, found, it) }
        return Recovery.Found(found)
    }

    /**
     * The person's own words as they are saved: the values taken out put back as variables («échale un timbrazo a Kuri» →
     * «… a {contacto}») and the canonical phrase's numbers in place of theirs, so the rule carries any value later.
     */
    fun saidAsRule(r: RecoveredIntent): String {
        val slots = Templates.slots(r.canonicalPhrase).toSet()
        val text = r.said.trim().trimEnd('.', '?', '!').trimStart('¿', '¡').trim()
        return alignNumbers(Templates.templatize(text, r.params, slots), Templates.literal(r.canonicalPhrase))
    }

    /** The variants as they are saved: numbers aligned like [saidAsRule]. */
    fun variantsAsRule(r: RecoveredIntent) = r.variants.map { alignNumbers(it.trimEnd('.'), Templates.literal(r.canonicalPhrase)) }

    /**
     * [text] with [canonical]'s numbers, in order, when both have as many. Numbers said in words («a las seis») are only
     * seen once normalized, so then the normalized sentence is kept. Otherwise [text] is unchanged.
     */
    fun alignNumbers(text: String, canonical: String): String {
        val digits = Regex("\\d+")
        val wanted = digits.findAll(Words.normalize(canonical)).map { it.value }.toList()
        if (wanted.isEmpty() || Templates.has(text)) return text
        fun replaced(source: String): String? {
            val found = digits.findAll(source).toList()
            if (found.size != wanted.size) return null
            val out = StringBuilder(source)
            for (i in found.indices.reversed()) out.replace(found[i].range.first, found[i].range.last + 1, wanted[i])
            return out.toString()
        }
        return replaced(text) ?: replaced(IntentDataset.key(text)) ?: text
    }
}
