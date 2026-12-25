package com.zirakusa.arkaservidor.motor

import com.zirakusa.telefonoservidor.Tramas
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Lo único que llega al motor: mensajes, herramientas y muestreo, cada cosa con su tipo y su tope. Se escribe de nuevo a
 * partir de lo recibido; lo que no está en esta lista se queda aquí. Sin gramáticas, plantillas ni rutas.
 */
object Peticion {
    class Mala : Exception("PETICION")

    private const val HONDO = 32
    private const val MENSAJES = 256
    private const val HERRAMIENTAS = 32
    private const val LETRAS_DE_HERRAMIENTAS = 64 * 1024
    private val PAPELES = setOf("system", "user", "assistant", "tool")
    private val NOMBRE = Regex("[A-Za-z0-9_.-]{1,64}")
    private val NUMEROS = mapOf("temperature" to 0.0..5.0, "top_p" to 0.0..1.0, "min_p" to 0.0..1.0, "typical_p" to 0.0..1.0,
        "xtc_threshold" to 0.0..1.0, "xtc_probability" to 0.0..1.0, "penalty_repeat" to 0.1..5.0, "penalty_freq" to -5.0..5.0, "penalty_present" to -5.0..5.0)
    private val ENTEROS = mapOf("top_k" to 0..1000, "penalty_last_n" to 0..1024, "reasoning_budget_tokens" to -1..100_000, "n_predict" to -1..100_000)
    /** Un esquema se vuelve gramática: una repetición enorme o una expresión retorcida gastarían memoria y tiempo sin fin. */
    private val SIN_LIMITE = setOf("minItems", "maxItems", "minLength", "maxLength", "minProperties", "maxProperties", "pattern", "patternProperties", "\$ref")

    fun limpia(recibido: ByteArray): ByteArray = try {
        if (Tramas.honda(recibido, HONDO)) throw Mala()
        limpia(JSONObject(String(recibido))).toString().toByteArray()
    } catch (_: JSONException) { throw Mala() }

    private fun limpia(p: JSONObject) = JSONObject().apply {
        put("messages", mensajes(p.getJSONArray("messages")))
        p.optJSONArray("tools")?.takeIf { it.length() > 0 }?.let {
            put("tools", herramientas(it))
            if (p.opt("tool_choice") in setOf("auto", "none", "required")) put("tool_choice", p.getString("tool_choice"))
        }
        for ((k, entre) in NUMEROS) numero(p, k)?.let { put(k, it.coerceIn(entre)) }
        for ((k, entre) in ENTEROS) numero(p, k)?.let { put(k, it.toInt().coerceIn(entre)) }
        numero(p, "seed")?.let { put("seed", it.toLong().coerceIn(-1, 0xffffffffL)) }
        for (k in listOf("enable_thinking", "parallel_tool_calls")) (p.opt(k) as? Boolean)?.let { put(k, it) }
        (p.opt("reasoning_budget_message") as? String)?.let { put("reasoning_budget_message", it.take(300)) }
        p.optJSONArray("stop")?.let { s ->
            put("stop", JSONArray((0 until minOf(s.length(), 16)).mapNotNull { (s.opt(it) as? String)?.takeIf { x -> x.length in 1..64 } }))
        }
    }

    private fun numero(p: JSONObject, k: String) = (p.opt(k) as? Number)?.toDouble()?.takeIf { it.isFinite() }

    private fun mensajes(m: JSONArray): JSONArray {
        if (m.length() !in 1..MENSAJES) throw Mala()
        return JSONArray((0 until m.length()).map { i ->
            val de = m.optJSONObject(i) ?: throw Mala()
            val papel = (de.opt("role") as? String)?.takeIf { it in PAPELES } ?: throw Mala()
            JSONObject().put("role", papel).put("content", texto(de.opt("content"))).apply {
                (de.opt("reasoning_content") as? String)?.takeIf { papel == "assistant" }?.let { put("reasoning_content", it) }
                (de.opt("tool_call_id") as? String)?.takeIf { papel == "tool" }?.let { put("tool_call_id", it.take(64)) }
                (de.opt("name") as? String)?.takeIf { papel == "tool" && NOMBRE.matches(it) }?.let { put("name", it) }
                de.optJSONArray("tool_calls")?.takeIf { papel == "assistant" && it.length() > 0 }?.let { put("tool_calls", llamadas(it)) }
            }
        })
    }

    /** Solo letras: de una lista de partes se quedan las de texto. */
    private fun texto(c: Any?): String = when (c) {
        null, JSONObject.NULL -> ""
        is String -> c
        is JSONArray -> (0 until c.length()).mapNotNull { c.optJSONObject(it)?.takeIf { x -> x.opt("type") == "text" }?.opt("text") as? String }.joinToString("\n")
        else -> throw Mala()
    }

    private fun llamadas(l: JSONArray): JSONArray {
        if (l.length() > HERRAMIENTAS) throw Mala()
        return JSONArray((0 until l.length()).map { i ->
            val de = l.optJSONObject(i) ?: throw Mala()
            val f = de.optJSONObject("function") ?: throw Mala()
            val con = f.opt("arguments") as? String ?: "{}"
            if (Tramas.honda(con.toByteArray(), HONDO)) throw Mala()
            JSONObject().put("type", "function").put("id", (de.opt("id") as? String).orEmpty().take(64)).put("function", JSONObject().put("name", nombre(f)).put("arguments", con))
        })
    }

    private fun herramientas(h: JSONArray): JSONArray {
        if (h.length() > HERRAMIENTAS || h.toString().length > LETRAS_DE_HERRAMIENTAS) throw Mala()
        return JSONArray((0 until h.length()).map { i ->
            val f = h.optJSONObject(i)?.optJSONObject("function") ?: throw Mala()
            JSONObject().put("type", "function").put("function", JSONObject().put("name", nombre(f)).put("description", (f.opt("description") as? String).orEmpty())
                .put("parameters", esquema(f.optJSONObject("parameters") ?: JSONObject().put("type", "object").put("properties", JSONObject()), false)))
        })
    }

    private fun nombre(f: JSONObject) = (f.opt("name") as? String)?.takeIf(NOMBRE::matches) ?: throw Mala()

    /** Dentro de `properties` las claves son nombres de la herramienta, no palabras del esquema. */
    private fun esquema(o: JSONObject, nombres: Boolean): JSONObject = JSONObject().apply {
        for (k in o.keys()) if (nombres || k !in SIN_LIMITE) put(k, valor(o.get(k), k in setOf("properties", "\$defs", "definitions") && !nombres))
    }

    private fun valor(v: Any, nombres: Boolean): Any = when (v) {
        is JSONObject -> esquema(v, nombres)
        is JSONArray -> JSONArray((0 until v.length()).map { valor(v.get(it), false) })
        else -> v
    }
}
