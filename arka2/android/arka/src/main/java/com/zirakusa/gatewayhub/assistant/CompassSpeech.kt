package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma.t
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONObject

/** What Lucía says after Brújula 1.1.0's Alineación and Giro. Pure. */
internal object CompassSpeech {
    private val edges = mapOf("left" to Dos("izquierdo", "left"), "right" to Dos("derecho", "right"), "top" to Dos("de arriba", "top"), "bottom" to Dos("de abajo", "bottom"))
    private fun side(s: String) = if (s == "left") t("a la izquierda", "to the left") else t("a la derecha", "to the right")

    fun aligned(r: JSONObject, args: JSONObject): String {
        val locked = r.optBoolean("heading_locked"); val turn = r.number("turn_degrees")
        val go = turn?.let { t("gira ${degrees(abs(it).roundToInt().toDouble())} ${side(r.optString("turn_side"))}", "turn ${degrees(abs(it).roundToInt().toDouble())} ${side(r.optString("turn_side"))}") }
        if (args.optString("_ask") == "turn") return when {
            !locked -> t("No hay ningún rumbo fijado: tócalo en la esfera de Brújula.", "No heading is set: tap it on the dial in Brújula.")
            go == null -> t("No pude leer el rumbo ahora: prueba otra vez.", "I couldn’t read the heading now: try again.")
            r.optString("turn_side") == "on_course" -> t("Ya estás en el rumbo fijado.", "You are already on the set heading.")
            else -> go.replaceFirstChar { it.uppercase() } + "."
        }
        if (r.optBoolean("aligned")) return if (locked) t("Sí: está plano y en el rumbo fijado.", "Yes: it is flat and on the set heading.") else t("Sí, está plano. No hay ningún rumbo fijado.", "Yes, it is flat. No heading is set.")
        val missing = r.optJSONArray("missing").texts().mapNotNull { when (it) {
            "turn" -> go
            "raise_edge" -> r.number("raise_degrees")?.let { d -> degrees(d.coerceAtLeast(1.0).roundToInt().toDouble()).let { g -> (edges[r.optString("raise_edge")]?.toString() ?: r.optString("raise_edge")).let { b -> t("levanta el borde $b $g", "raise the $b edge $g") } } }
            "lay_flat" -> t("ponlo plano, boca arriba", "lay it flat, face up")
            "heading_unavailable" -> t("no pude leer el rumbo", "I couldn’t read the heading")
            else -> null
        } }
        return t("Todavía no", "Not yet") + (if (missing.isEmpty()) "." else ": ${missing.joinToString(t(" y ", " and "))}.")
    }

    fun turn(r: JSONObject, args: JSONObject): String {
        val phase = r.optString("phase")
        if (phase == "idle") return t("No hay ningún giro en marcha: empiézalo en Brújula › Giro.", "No turn is being measured: start one in Brújula › Giro.")
        val turned = r.number("degrees") ?: return t("Brújula no me dio el giro.", "Brújula didn’t give me the turn.")
        val whole = r.optInt("turns"); val sets = r.optInt("sets"); val left = r.number("remaining_degrees")
        val far = if (r.optString("side") == "none") t("Todavía no has girado", "You haven’t turned yet") else t("Has girado ${degrees(abs(turned).roundToInt().toDouble())} ${side(r.optString("side"))}", "You have turned ${degrees(abs(turned).roundToInt().toDouble())} ${side(r.optString("side"))}")
        val text = when (args.optString("_ask")) {
            "turns" -> if (whole == 0) t("Aún no completas una vuelta. $far", "You haven’t completed a turn yet. $far") else t("Llevas ${abs(whole)} ${if (abs(whole) == 1) "vuelta" else "vueltas"}. $far", "${abs(whole)} ${if (abs(whole) == 1) "turn" else "turns"} so far. $far")
            "sets" -> t("Llevas $sets ${if (sets == 1) "serie" else "series"}. $far", "$sets ${if (sets == 1) "set" else "sets"} so far. $far")
            "left" -> if (left == null) t("El giro es libre, sin objetivo. $far", "The turn is free, with no goal. $far") else if (left <= 0) t("Ya llegaste al objetivo. $far", "You have reached the goal. $far") else
                t("Te faltan ${degrees(left.roundToInt().toDouble())} para el objetivo de ${degrees(r.optDouble("goal_degrees"))}", "${degrees(left.roundToInt().toDouble())} left to the goal of ${degrees(r.optDouble("goal_degrees"))}")
            else -> far
        }
        return text + "." + (when (phase) { "paused" -> t(" Está en pausa.", " It is paused."); "done" -> t(" Ya terminó.", " It has finished."); else -> "" }) +
            if (r.optBoolean("affected_by_metal")) t(" Lo mide con la brújula: el metal cercano puede moverlo.", " It is measured with the compass: nearby metal can shift it.") else ""
    }
}
