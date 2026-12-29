package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma.t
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
        if (tool.startsWith("walkie_")) return t("Falta que lo confirmes en el walkie.", "You still have to confirm it in the walkie.")
        val where = app ?: when (tool.substringBefore('_')) { "sms" -> "SMS"; "phone" -> t("Teléfono", "Phone"); "contacts" -> t("Contactos", "Contacts"); "calendar" -> t("Calendario", "Calendar"); "files" -> "Filem"; else -> t("la app", "the app") }
        if (!proposed(r)) return t("Falta que lo confirmes en $where.", "You still have to confirm it in $where.")
        val what = (r.opt("needs_confirmation") as? JSONArray)?.let { a -> (0 until a.length()).mapNotNull { WHAT[a.optString(it)]?.toString() } }.orEmpty()
        return (if (tool == "sms_send_request") t("El mensaje no se ha enviado: falta que lo aceptes en $where.", "The message has not been sent: you still have to accept it in $where.")
            else if (what.isNotEmpty()) t("Falta que lo aceptes en $where (${what.joinToString(" y ")}): todavía no está hecho.", "You still have to accept it in $where (${what.joinToString(" and ")}): it is not done yet.")
            else t("Todavía no está hecho: falta que lo aceptes en $where.", "It is not done yet: you still have to accept it in $where.")) +
            if (r.opt("emergency") == true) t(" Es un número de emergencias: si es urgente, llama.", " It is an emergency number: if it is urgent, call.") else ""
    }
    private val WHAT = mapOf("archived" to Dos("archivar", "archive"), "muted" to Dos("silenciar", "mute"))

    /** An answer as a model gets it: one still waiting says so in plain words, or the model would tell it as done. */
    fun forModel(app: String, tool: String, r: JSONObject): JSONObject = if (!isWaiting(r)) r else
        JSONObject().put("done", false).put("tell_the_person", waitingText(app, tool, r)).put("answer", r)

    /** The app answered that it has no such tool: it is older than what was asked. */
    fun isMissing(code: String) = code == "UNKNOWN_TOOL"

    /** Spanish for the codes the apps return; null keeps the app's own message. */
    fun errorText(app: FamilyApp, code: String): String? = when (app.id) {
        // Herramientas (level_*) and Brújula (compass_*) refuse in English and never about people.
        "nivel" -> when (code) {
            "BAD_ARGUMENT" -> t("con esas medidas no se puede; revísalas.", "those measurements don’t work; check them.")
            "IMPOSSIBLE" -> t("con esos números no sale; revísalos.", "those numbers don’t work out; check them.")
            "NOT_FOUND" -> t("eso ya no está guardado.", "that is no longer saved.")
            "NOTHING_SAVED" -> t("todavía no hay ninguna medida guardada.", "there is no saved measurement yet.")
            else -> ChannelErrors.text(app.name, code)
        }
        "brujula" -> when (code) {
            "NO_SENSOR" -> t("este teléfono no tiene el sensor que hace falta.", "this phone doesn’t have the sensor it needs.")
            "NO_READING" -> t("el sensor no respondió; prueba otra vez en un momento.", "the sensor didn’t answer; try again in a moment.")
            "NOT_FOUND" -> t("no encuentro eso guardado en Brújula.", "I can’t find that saved in Brújula.")
            "NO_PLANE" -> t("esa medida no tiene rumbo, así que no se puede calcular.", "that measurement has no strike, so it can’t be worked out.")
            else -> ChannelErrors.text(app.name, code)
        }
        "bench" -> if (code == "NO_READING") t("el teléfono no respondió a tiempo; prueba otra vez.", "the phone didn’t answer in time; try again.") else ChannelErrors.text(app.name, code)
        "focus" -> if (code == "NOT_TRAINING") t("no hay ningún entrenamiento en marcha. Empiézalo tú en la app.", "there is no workout going on. Start it yourself in the app.") else ChannelErrors.text(app.name, code)
        "gigas", "ventas" -> when (code) {
            "NO_CODE" -> t("todavía no hay ningún código guardado. Ábrela y escribe el de tu ticket.", "there is no code saved yet. Open it and write the one on your ticket.")
            "NO_SESSION" -> t("entra primero como vendedor o como dueño, y prueba otra vez.", "enter first as seller or owner, then try again.")
            "NO_SERVER" -> t("no llego al servidor. Conéctate a la red donde está.", "I can’t reach the server. Connect to its network.")
            "NOT_FOUND" -> t("ese código no existe.", "that code doesn’t exist.")
            "BAD_ARGUMENT" -> t("ese código no está completo: son 8 letras o números.", "that code isn’t complete: it has 8 letters or numbers.")
            "SERVER_ERROR" -> t("el servidor tuvo un problema; prueba otra vez.", "the server had a problem; try again.")
            else -> ChannelErrors.text(app.name, code)
        }
        "stone" -> when (code) {
            "STONE_CLOSED" -> t("ábrela y prueba otra vez.", "open it and try again.")
            "USER_DENIED" -> t("no se aprobó en su pantalla, así que no se hizo nada.", "it wasn’t approved on its screen, so nothing was done.")
            else -> familyText(app, code)
        }
        else -> familyText(app, code)
    }

    private fun familyText(app: FamilyApp, code: String): String? = when (code) {
        "NOT_VERIFIED" -> t("Ese teléfono todavía no ha demostrado que es el mismo de antes.", "That phone hasn’t proved yet that it is the same one as before.")
        "BUSY" -> if (app.id == "walkie") t("Ya hay una llamada en curso o esperando en el walkie: cuélgala primero.", "There is already a call going on or waiting in the walkie: hang it up first.")
            else t("${app.name} está ocupada con otra petición.", "${app.name} is busy with another request.")
        "CANNOT_CALL" -> t("Esa persona no puede recibir llamadas del walkie ahora (versión antigua, o solo acepta a sus favoritos o a nadie).", "That person can’t get walkie calls now (old version, or they only accept their favorites or nobody).")
        "RADIO_OFF" -> t("El walkie está apagado: enciéndelo primero.", "The walkie is off: turn it on first.")
        "NOBODY_NEAR" -> t("No hay nadie conectado en el walkie.", "Nobody is connected in the walkie.")
        "NOT_FOUND" -> t("No encuentro a esa persona en ${app.name}.", "I can’t find that person in ${app.name}.")
        "AMBIGUOUS" -> t("Hay varias personas con ese nombre en ${app.name}: di el nombre completo.", "There are several people with that name in ${app.name}: say the full name.")
        "NO_CALL" -> t("No hay ninguna llamada del walkie.", "There is no walkie call.")
        "NOTHING_SAVED" -> t("No hay nada guardado en el walkie.", "Nothing is saved in the walkie.")
        else -> ChannelErrors.text(app.name, code)
    }
}
