package com.zirakusa.gatewayhub.assistant.local

import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

/**
 * DeepSeek, only to widen Lucía's dataset when the person asks («Ampliar con IA»). The address is this one constant,
 * never one that comes from a model or a file; the key is read from the Keystore at call time and never logged.
 * Building the request and reading the answer are pure ([request], [variants]); what comes back is untrusted and goes
 * through the dataset's validation before anything is kept.
 */
internal object DeepSeek {
    const val HOST = "api.deepseek.com"
    private const val ENDPOINT = "https://$HOST/chat/completions"
    const val MODEL = "deepseek-chat"
    const val BATCH = 10
    private const val MAX_ANSWER = 512 * 1024

    enum class Failure { KEY, BALANCE, BUSY, NETWORK, FORMAT }
    class Failed(val failure: Failure) : IOException(failure.name)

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
            .put("model", MODEL)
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
     * The phrases in DeepSeek's answer, only for [allowed] intents and marked as generated. Shape only: the dataset
     * still checks each one ([com.zirakusa.gatewayhub.assistant.IntentDataset.valid]).
     */
    fun variants(answer: String, allowed: Set<String>): List<DatasetPhrase> {
        val content = runCatching {
            JSONObject(answer).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }.getOrNull() ?: throw Failed(Failure.FORMAT)
        return variantsIn(content, allowed)
    }

    /** The phrases in one answer's content (DeepSeek's, or the local model's own JSON). */
    fun variantsIn(content: String, allowed: Set<String>): List<DatasetPhrase> {
        val list = runCatching { JSONObject(content.trim().removePrefix("```json").removeSuffix("```").trim()).getJSONArray("variants") }
            .getOrNull() ?: throw Failed(Failure.FORMAT)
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
        .put("model", MODEL)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user)))
        .put("temperature", temperature)
        .put("max_tokens", maxTokens)
        .put("stream", false)
        .toString()

    /** The text of the first choice in a chat answer. */
    fun content(answer: String): String = runCatching {
        JSONObject(answer).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }.getOrNull() ?: throw Failed(Failure.FORMAT)

    /** Sends [body] to DeepSeek with [key]; blocking (call it off the main thread). */
    fun send(key: String, body: String): String = post(ENDPOINT, key, body)

    /**
     * One chat completions call to [endpoint] (DeepSeek's, or the person's own OpenAI‑compatible server: always https,
     * never an address from a model). [key] may be null for a server without one.
     */
    fun post(endpoint: String, key: String?, body: String): String {
        val connection = URL(endpoint).openConnection() as? HttpsURLConnection ?: throw Failed(Failure.NETWORK)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 180_000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            key?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
            when (val status = connection.responseCode) {
                200 -> return connection.inputStream.bufferedReader().use { r ->
                    val text = CharArray(MAX_ANSWER + 1).let { buffer -> String(buffer, 0, maxOf(0, readAll(r, buffer))) }
                    if (text.length > MAX_ANSWER) throw Failed(Failure.FORMAT) else text
                }
                401, 403 -> throw Failed(Failure.KEY)
                402 -> throw Failed(Failure.BALANCE)
                429, 500, 502, 503 -> throw Failed(Failure.BUSY)
                else -> throw Failed(if (status in 300..399) Failure.NETWORK else Failure.FORMAT)
            }
        } catch (e: Failed) {
            throw e
        } catch (_: IOException) {
            throw Failed(Failure.NETWORK)
        } finally {
            connection.disconnect()
        }
    }

    private fun readAll(reader: java.io.Reader, buffer: CharArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = reader.read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }
}
