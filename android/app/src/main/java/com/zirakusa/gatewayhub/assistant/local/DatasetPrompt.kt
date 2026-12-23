package com.zirakusa.gatewayhub.assistant.local

import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.data.ExitRules
import com.zirakusa.gatewayhub.data.InternetExit
import org.json.JSONArray
import org.json.JSONObject

/**
 * «Ampliar con IA»: what is asked to widen Lucía's dataset, and how the answer is read. Pure. The request carries no
 * model: [InternetExit.chat] puts the person's. What comes back is untrusted and goes through the dataset's validation
 * before anything is kept.
 */
internal object DatasetPrompt {
    const val BATCH = 10

    private val SYSTEM = """
        Generas datos de entrenamiento para Lucía, una asistente de voz de un teléfono Android (español de Ecuador).
        Para cada intención recibes su id, la frase canónica y qué hace. Escribe otras formas naturales de pedir
        exactamente lo mismo: sinónimos, formas coloquiales y modismos (Ecuador, Latinoamérica y España) y también en inglés.
        Reglas: la misma acción y los mismos datos (nombres, lugares y números escritos en cifras, iguales a la frase
        canónica); frases cortas (máximo 12 palabras), sin emojis ni comillas; nada de acciones nuevas.
        Si la frase canónica tiene marcadores como {contacto} o {cuerpo}, escríbelos tal cual en cada variante (también en
        inglés), una vez cada uno, en vez de un nombre o un mensaje concreto.
        Responde solo con JSON: {"variants":[{"intent":"<id>","text":"<frase>","lang":"es"|"en"}]}
    """.trimIndent()

    /** The system and user messages: [es] Spanish and [en] English phrases per intent (also for the local model). */
    fun prompt(asks: List<DatasetAsk>, es: Int = 4, en: Int = 2): Pair<String, String> {
        val intents = JSONArray(asks.map { a ->
            JSONObject().put("intent", a.intent).put("phrase", a.phrase).apply { a.what?.let { put("what", it) } }
        })
        return SYSTEM to "Escribe $es variantes en español y $en en inglés para cada intención:\n$intents"
    }

    /** The chat request: [es] Spanish and [en] English phrases per intent, as JSON. */
    fun request(asks: List<DatasetAsk>, es: Int = 4, en: Int = 2): String {
        val (system, user) = prompt(asks, es, en)
        return JSONObject()
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("temperature", 1.0)
            .put("max_tokens", 4000)
            .put("stream", false)
            .toString()
    }

    /**
     * The phrases in the answer, only for [allowed] intents and marked as generated. Shape only: the dataset
     * still checks each one ([com.zirakusa.gatewayhub.assistant.IntentDataset.valid]).
     */
    fun variants(answer: String, allowed: Set<String>): List<DatasetPhrase> {
        val content = ExitRules.content(answer) ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
        return variantsIn(content, allowed)
    }

    /** The phrases in one answer's content (the exit's model, or the phone's own JSON). */
    fun variantsIn(content: String, allowed: Set<String>): List<DatasetPhrase> {
        val list = runCatching { JSONObject(content.trim().removePrefix("```json").removeSuffix("```").trim()).getJSONArray("variants") }
            .getOrNull() ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
        return (0 until minOf(list.length(), 400)).mapNotNull { i ->
            val o = list.opt(i) as? JSONObject ?: return@mapNotNull null
            val intent = o.opt("intent") as? String
            val text = (o.opt("text") as? String)?.trim()?.trimEnd('.')?.take(200)
            val lang = (o.opt("lang") as? String)?.lowercase()
            if (intent == null || intent !in allowed || text.isNullOrBlank() || lang == null) null
            else DatasetPhrase(intent, text, lang, generated = true)
        }
    }

    /** A plain chat request (Notas' «Generar»): the answer is text, not JSON. */
    fun chatRequest(system: String, user: String, temperature: Double, maxTokens: Int): String = JSONObject()
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user)))
        .put("temperature", temperature)
        .put("max_tokens", maxTokens)
        .put("stream", false)
        .toString()
}
