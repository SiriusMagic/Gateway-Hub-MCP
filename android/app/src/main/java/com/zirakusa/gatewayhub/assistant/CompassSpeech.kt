package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** What Lucía says after Brújula 1.1.0's Alineación and Giro. Pure. */
internal object CompassSpeech {
    private val edges = mapOf("left" to "izquierdo", "right" to "derecho", "top" to "de arriba", "bottom" to "de abajo")
    private fun side(s: String) = if (s == "left") "a la izquierda" else "a la derecha"

    fun aligned(r: JSONObject, args: JSONObject): String {
        val locked = r.optBoolean("heading_locked"); val turn = r.number("turn_degrees")
        val go = turn?.let { "gira ${degrees(abs(it).roundToInt().toDouble())} ${side(r.optString("turn_side"))}" }
        if (args.optString("_ask") == "turn") return when {
            !locked -> "No hay ningún rumbo fijado: tócalo en la esfera de Brújula."
            go == null -> "No pude leer el rumbo ahora: prueba otra vez."
            r.optString("turn_side") == "on_course" -> "Ya estás en el rumbo fijado."
            else -> go.replaceFirstChar { it.uppercase() } + "."
        }
        if (r.optBoolean("aligned")) return if (locked) "Sí: está plano y en el rumbo fijado." else "Sí, está plano. No hay ningún rumbo fijado."
        val missing = r.optJSONArray("missing").texts().mapNotNull { when (it) {
            "turn" -> go
            "raise_edge" -> r.number("raise_degrees")?.let { d -> "levanta el borde ${edges[r.optString("raise_edge")] ?: r.optString("raise_edge")} ${degrees(d.coerceAtLeast(1.0).roundToInt().toDouble())}" }
            "lay_flat" -> "ponlo plano, boca arriba"
            "heading_unavailable" -> "no pude leer el rumbo"
            else -> null
        } }
        return "Todavía no" + (if (missing.isEmpty()) "." else ": ${missing.joinToString(" y ")}.")
    }

    fun turn(r: JSONObject, args: JSONObject): String {
        val phase = r.optString("phase")
        if (phase == "idle") return "No hay ningún giro en marcha: empiézalo en Brújula › Giro."
        val turned = r.number("degrees") ?: return "Brújula no me dio el giro."
        val whole = r.optInt("turns"); val sets = r.optInt("sets"); val left = r.number("remaining_degrees")
        val far = if (r.optString("side") == "none") "Todavía no has girado" else "Has girado ${degrees(abs(turned).roundToInt().toDouble())} ${side(r.optString("side"))}"
        val text = when (args.optString("_ask")) {
            "turns" -> if (whole == 0) "Aún no completas una vuelta. $far" else "Llevas ${abs(whole)} ${if (abs(whole) == 1) "vuelta" else "vueltas"}. $far"
            "sets" -> "Llevas $sets ${if (sets == 1) "serie" else "series"}. $far"
            "left" -> if (left == null) "El giro es libre, sin objetivo. $far" else if (left <= 0) "Ya llegaste al objetivo. $far" else
                "Te faltan ${degrees(left.roundToInt().toDouble())} para el objetivo de ${degrees(r.optDouble("goal_degrees"))}"
            else -> far
        }
        return text + "." + (when (phase) { "paused" -> " Está en pausa."; "done" -> " Ya terminó."; else -> "" }) +
            if (r.optBoolean("affected_by_metal")) " Lo mide con la brújula: el metal cercano puede moverlo." else ""
    }
}
