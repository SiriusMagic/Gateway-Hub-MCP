package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject

/**
 * What Lucía says when a family app's tool is not done yet (the person still has to confirm it on that app) or refused
 * for a reason the person should hear in Spanish. Never «Listo» for something still waiting. Pure.
 */
internal object ToolStatus {
    private val waiting = setOf("waiting_for_person", "waiting", "pending", "pending_confirmation", "needs_confirmation",
        "awaiting_confirmation", "awaiting_person")

    /**
     * The app answered, but nothing (or not all) is done: it waits for the person's tap there. Each app says it its own way:
     * `status` (Walkie-Talkie, Reloj), `proposed` or `needs_confirmation` (SMS, Teléfono), `pending` (Calendario).
     */
    fun isWaiting(r: JSONObject) = r.optString("status").lowercase() in waiting || r.opt("pending") == true || proposed(r) ||
        r.optInt("pending_deletes") > 0

    private fun proposed(r: JSONObject) = r.opt("proposed") == true || when (val n = r.opt("needs_confirmation")) {
        null, JSONObject.NULL, false, "", "false" -> false
        is JSONArray -> n.length() > 0
        else -> true
    }

    /** What is still missing, never as if it were done. [app]: its name (null: from the [tool]'s prefix). */
    fun waitingText(app: String?, tool: String, r: JSONObject): String {
        if (tool.startsWith("walkie_")) return "Falta que lo confirmes en el walkie."
        val where = app ?: when (tool.substringBefore('_')) { "sms" -> "SMS"; "phone" -> "Teléfono"; "contacts" -> "Contactos"; "calendar" -> "Calendario"; "files" -> "Filem"; else -> "la app" }
        if (!proposed(r)) return "Falta que lo confirmes en $where."
        val what = (r.opt("needs_confirmation") as? JSONArray)?.let { a -> (0 until a.length()).mapNotNull { WHAT[a.optString(it)] } }.orEmpty()
        return (if (tool == "sms_send_request") "El mensaje no se ha enviado: falta que lo aceptes en $where."
            else if (what.isNotEmpty()) "Falta que lo aceptes en $where (${what.joinToString(" y ")}): todavía no está hecho."
            else "Todavía no está hecho: falta que lo aceptes en $where.") +
            if (r.opt("emergency") == true) " Es un número de emergencias: si es urgente, llama." else ""
    }
    private val WHAT = mapOf("archived" to "archivar", "muted" to "silenciar")

    /** An answer as a model gets it: one still waiting says so in plain words, or the model would tell it as done. */
    fun forModel(app: String, tool: String, r: JSONObject): JSONObject = if (!isWaiting(r)) r else
        JSONObject().put("done", false).put("tell_the_person", waitingText(app, tool, r)).put("answer", r)

    /** The app answered that it has no such tool: it is older than what was asked. */
    fun isMissing(code: String) = code == "UNKNOWN_TOOL"

    /** Spanish for the codes the apps return; null keeps the app's own message. */
    fun errorText(app: FamilyApp, code: String): String? = when (app.id) {
        // Herramientas (level_*) and Brújula (compass_*) refuse in English and never about people.
        "nivel" -> when (code) {
            "BAD_ARGUMENT" -> "con esas medidas no se puede; revísalas."
            "IMPOSSIBLE" -> "con esos números no sale; revísalos."
            "NOT_FOUND" -> "eso ya no está guardado."
            else -> ChannelErrors.text(app.name, code)
        }
        "brujula" -> when (code) {
            "NO_SENSOR" -> "este teléfono no tiene el sensor que hace falta."
            "NO_READING" -> "el sensor no respondió; prueba otra vez en un momento."
            "NOT_FOUND" -> "no encuentro ese punto guardado."
            else -> ChannelErrors.text(app.name, code)
        }
        else -> familyText(app, code)
    }

    private fun familyText(app: FamilyApp, code: String): String? = when (code) {
        "NOT_VERIFIED" -> "Ese teléfono todavía no ha demostrado que es el mismo de antes."
        "BUSY" -> if (app.id == "walkie") "Ya hay una llamada en curso o esperando en el walkie: cuélgala primero."
            else "${app.name} está ocupada con otra petición."
        "CANNOT_CALL" -> "Esa persona no puede recibir llamadas del walkie ahora (versión antigua, o solo acepta a sus favoritos o a nadie)."
        "RADIO_OFF" -> "El walkie está apagado: enciéndelo primero."
        "NOBODY_NEAR" -> "No hay nadie conectado en el walkie."
        "NOT_FOUND" -> "No encuentro a esa persona en ${app.name}."
        "AMBIGUOUS" -> "Hay varias personas con ese nombre en ${app.name}: di el nombre completo."
        "NO_CALL" -> "No hay ninguna llamada del walkie."
        "NOTHING_SAVED" -> "No hay nada guardado en el walkie."
        else -> ChannelErrors.text(app.name, code)
    }
}
