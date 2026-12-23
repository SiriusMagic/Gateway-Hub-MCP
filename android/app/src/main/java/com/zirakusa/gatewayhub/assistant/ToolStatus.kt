package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject

/**
 * What Lucía says when a family app's tool is not done yet (the person still has to confirm it on that app) or refused
 * for a reason the person should hear in Spanish. Never «Listo» for something still waiting. Pure.
 */
internal object ToolStatus {
    private val waiting = setOf("waiting_for_person", "waiting", "pending", "pending_confirmation", "needs_confirmation",
        "awaiting_confirmation", "awaiting_person")

    /** The app answered, but the person still has to tap there ([JSONObject] `status`). */
    fun isWaiting(r: JSONObject) = r.optString("status").lowercase() in waiting

    fun waitingText(app: FamilyApp) = if (app.id == "walkie") "Falta que lo confirmes en el walkie." else "Falta que lo confirmes en ${app.name}."

    /** The app answered that it has no such tool: it is older than what was asked. */
    fun isMissing(code: String) = code == "UNKNOWN_TOOL"

    /** Spanish for the codes the apps return; null keeps the app's own message. */
    fun errorText(app: FamilyApp, code: String): String? = when (app.id) {
        // Herramientas (level_*) and Brújula (compass_*) refuse in English and never about people.
        "nivel" -> when (code) {
            "BAD_ARGUMENT" -> "con esas medidas no se puede; revísalas."
            "IMPOSSIBLE" -> "con esos números no sale; revísalos."
            "NOT_FOUND" -> "eso ya no está guardado."
            else -> null
        }
        "brujula" -> when (code) {
            "NO_SENSOR" -> "este teléfono no tiene el sensor que hace falta."
            "NO_READING" -> "el sensor no respondió; prueba otra vez en un momento."
            "NOT_FOUND" -> "no encuentro ese punto guardado."
            else -> null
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
        else -> null
    }
}
