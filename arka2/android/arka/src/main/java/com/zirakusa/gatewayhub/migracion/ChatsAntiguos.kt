package com.zirakusa.gatewayhub.migracion

import android.content.res.Resources
import android.util.JsonReader
import android.util.JsonToken
import com.zirakusa.gatewayhub.Idioma.t
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.Reply
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.Talk
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Los chats de Arka 1.1.2 (`chats.json`), convertidos a texto para copiarlos al historial. Solo lee: el original no se
 * toca. De un fichero dañado o cortado sale todo lo que se entienda, y se cuenta lo que no.
 */
internal object ChatsAntiguos {
    const val FICHERO = "chats.json"
    /** Una página pasa de aquí solo si un chat, él solo, ya pasa. */
    private const val LETRAS_POR_PAGINA = 1_000_000
    private const val HONDO = 12
    private const val TITULO = 80

    /** Nombres que 1.1.2 ya tenía que traducir de versiones aún más antiguas. */
    private val CAMBIADOS = mapOf("NEED_ACCESSIBILITY" to Say.SCREEN_BUTTONS.name)
    private val QUITADOS = setOf("SCREEN_OFF", "SCREENSHOT")
    private val DEL_MODELO = setOf("LOCAL_MODEL", "API")

    val AJENO get() = t("⚠ En este chat contestó un servidor que añadiste en la versión anterior de Arka. Lo que dice puede venir de fuera de este teléfono.",
        "⚠ A server you added in the previous version of Arka answered in this chat. What it says may come from outside this phone.")

    /** Recuerda si lo que falló fue leer el fichero, y no lo que hay escrito en él. */
    private class Disco(de: InputStream) : FilterInputStream(de) {
        var fallo = false
        override fun read(b: ByteArray, desde: Int, n: Int): Int = try { super.read(b, desde, n) } catch (e: IOException) { fallo = true; throw e }
    }
    private class Chat { val datos = HashMap<String, Any?>(); val turnos = ArrayList<Any?>() }

    /**
     * Los chats desde el número [desde], hasta llenar una página: `{chats, sigue, danados}`. `sigue` es el número por el
     * que pedir la siguiente, o -1. El número de cada chat no cambia nunca: con él se reconoce el que ya está copiado.
     */
    fun pagina(fichero: File, desde: Int, res: Resources, ahora: Long, letras: Int = LETRAS_POR_PAGINA): JSONObject {
        val chats = JSONArray()
        var danados = 0
        var sigue = -1
        val fecha = fichero.lastModified().takeIf { it in 1..ahora } ?: ahora
        val disco = Disco(fichero.inputStream())
        if (fichero.length() == 0L) disco.close() else JsonReader(disco.bufferedReader()).use { r ->
            var n = 0
            var medio: Chat? = null
            var llevo = 0
            fun entrega(c: Chat) {
                val (json, entero) = convertir(c, n, fecha, ahora, res)
                if (json != null) { chats.put(json); llevo += json.toString().length }
                if (!entero) danados++
            }
            try {
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() != "chats") { r.skipValue(); continue }
                    r.beginArray()
                    while (r.hasNext()) {
                        if (n < desde) r.skipValue()
                        else {
                            if (llevo >= letras) { sigue = n; break }
                            if (r.peek() == JsonToken.BEGIN_OBJECT) {
                                val c = Chat().also { medio = it }
                                leer(r, c)
                                medio = null
                                entrega(c)
                            } else { r.skipValue(); danados++ }
                        }
                        n++
                    }
                    if (sigue >= 0) break
                    r.endArray()
                }
            } catch (e: Exception) {
                // Dañado o cortado aquí: vale lo leído hasta este punto. Un fallo del disco sí se repite otro día.
                if (disco.fallo || (e !is IOException && e !is IllegalStateException)) throw e
                val c = medio
                if (c != null && c.turnos.isNotEmpty()) { c.datos["cortado"] = true; entrega(c) } else danados++
            }
        }
        return JSONObject().put("chats", chats).put("sigue", sigue).put("danados", danados)
    }

    private fun leer(r: JsonReader, c: Chat) {
        r.beginObject()
        while (r.hasNext()) {
            val nombre = r.nextName()
            if (nombre == "turns" && r.peek() == JsonToken.BEGIN_ARRAY) {
                r.beginArray()
                while (r.hasNext()) c.turnos += valor(r, 0)
                r.endArray()
            } else c.datos[nombre] = valor(r, 0)
        }
        r.endObject()
    }

    /** Textos y números como texto; lo que esté anidado sin fin no se lee. */
    private fun valor(r: JsonReader, hondo: Int): Any? = when (r.peek()) {
        JsonToken.BEGIN_OBJECT -> if (hondo > HONDO) { r.skipValue(); null } else {
            val m = HashMap<String, Any?>()
            r.beginObject(); while (r.hasNext()) m[r.nextName()] = valor(r, hondo + 1); r.endObject()
            m
        }
        JsonToken.BEGIN_ARRAY -> if (hondo > HONDO) { r.skipValue(); null } else {
            val l = ArrayList<Any?>()
            r.beginArray(); while (r.hasNext()) l += valor(r, hondo + 1); r.endArray()
            l
        }
        JsonToken.BOOLEAN -> r.nextBoolean()
        JsonToken.NULL -> { r.nextNull(); null }
        else -> r.nextString()
    }

    private fun texto(v: Any?) = (v as? String)?.takeIf { it.isNotBlank() }
    private fun textos(v: Any?) = (v as? List<*>).orEmpty().filterIsInstance<String>()

    /** El chat listo para copiar (nulo si no tenía nada que enseñar) y si salió entero. */
    private fun convertir(c: Chat, n: Int, fecha: Long, ahora: Long, res: Resources): Pair<JSONObject?, Boolean> {
        var entero = c.datos["cortado"] != true
        val mensajes = JSONArray()
        for (t in c.turnos) {
            val antes = mensajes.length()
            (t as? Map<*, *>)?.let { turno(it, mensajes, res) }
            if (mensajes.length() == antes) entero = false
        }
        if (mensajes.length() == 0) return null to entero
        val dicho = (0 until mensajes.length()).map { mensajes.getJSONObject(it) }.firstOrNull { it.getString("de") == "persona" }?.getString("texto")
        val titulo = (texto(c.datos["title"]) ?: dicho.orEmpty()).replace(Regex("\\s+"), " ").trim().take(TITULO)
        val ajeno = c.datos["tainted"] == true
        return JSONObject().put("id", "arka1-$n-" + (texto(c.datos["id"])?.toLongOrNull() ?: 0))
            .put("titulo", if (ajeno) "⚠ $titulo" else titulo)
            .put("cuando", texto(c.datos["at"])?.toLongOrNull()?.takeIf { it in 1..ahora } ?: fecha)
            .put("aviso", if (ajeno) AJENO else "").put("mensajes", mensajes) to entero
    }

    private fun turno(t: Map<*, *>, mensajes: JSONArray, res: Resources) {
        val delModelo = texto(t["source"]) in DEL_MODELO && texto(t["say"]) == Say.GENERATED.name
        val adjuntos = textos(t["attachments"])
        val dicho = listOfNotNull(texto(t["asked"]) ?: texto(t["heard"]),
            adjuntos.takeIf { it.isNotEmpty() }?.joinToString(prefix = t("[Adjuntos: ", "[Attachments: "), postfix = "]")).joinToString("\n")
        if (dicho.isNotEmpty()) mensajes.put(JSONObject().put("de", "persona").put("texto", dicho).put("deArka", !delModelo).put("voz", t["voice"] == true))
        val respuesta = respuesta(t, res)
        val razona = texto(t["reasoning"])
        if (respuesta.isBlank() && razona == null) return
        mensajes.put(JSONObject().put("de", if (delModelo) "modelo" else "arka").put("texto", respuesta)
            .put("razona", razona.orEmpty()).put("modelo", texto(t["model"]).orEmpty())
            .put("app", Catalog.apps.firstOrNull { it.id == t["app"] }?.name.orEmpty()).put("fallo", t["ok"] == false))
    }

    /** Lo que se leía en 1.1.2; si esa respuesta ya no existe, sus datos tal cual. */
    private fun respuesta(t: Map<*, *>, res: Resources): String {
        val say = texto(t["say"]) ?: ""
        if (say in QUITADOS) return t("Hecho.", "Done.")
        val args = textos(t["args"]); val lineas = textos(t["lines"])
        return runCatching {
            Talk.text(Reply(Say.valueOf(CAMBIADOS[say] ?: say), args, lineas, texto(t["volume"])?.toIntOrNull()), res)
        }.getOrElse { (args + lineas).joinToString("\n") }
    }
}
