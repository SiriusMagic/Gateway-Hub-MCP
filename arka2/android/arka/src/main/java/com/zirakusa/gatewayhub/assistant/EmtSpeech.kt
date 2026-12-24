package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * What Lucía says after a bend: the cut and each mark in order. A bend that is not possible gives its reason and no mark,
 * what the person did not say is named, and the notes about the code stay. Pure.
 */
internal object EmtSpeech {
    private const val CODE = "Comprueba la norma local; no sustituye a un electricista."

    /** «1/2 pulgada», «1 1/4 pulgadas». */
    private fun size(key: String) = key.replace('-', ' ') + if (key == "1" || key == "1/2" || key == "3/4") " pulgada" else " pulgadas"

    fun bend(r: JSONObject, args: JSONObject): String {
        val size = size(r.optString("size"))
        val name = r.optString("name").takeIf { it.isNotBlank() }?.let { "«$it», tubo de $size" } ?: "Tubo de $size"
        val open = args.optString("_open")
        // What only comes from the length that was not said is not said either.
        val warnings = r.optJSONArray("warnings").items().filter { open.isEmpty() || it.optString("code") != "COUPLING" }.map(::warning)
        val unsaid = if (args.has("size") || r.has("name")) "" else " (no dijiste el tamaño)"
        val taken = args.optString("_taken").takeIf { it.isNotEmpty() }?.let { "Tomé $it." }
        if (!r.optBoolean("possible")) return (listOfNotNull("$name$unsaid: así no se puede doblar, no hay marcas.", taken) + warnings).joinToString(" ")
        val marks = r.optJSONArray("marks").items()
        if (marks.any { it.number("mark_in") == null || it.number("angle_degrees") == null }) return "Herramientas no me dio las marcas completas: míralas en Herramientas › Doblado EMT."
        val out = mutableListOf<String>()
        when {
            marks.isEmpty() -> out += "$name$unsaid: no lleva curvas." + (r.number("cut_length_in")?.let { " Corta ${inches(it)}." } ?: "")
            open == "distance" -> {
                out += "$name$unsaid. No dijiste a qué distancia va: pon la primera marca donde te toque y mide las demás desde ella."
                marks.forEachIndexed { i, m -> out += (if (i == 0) "Marca 1: " else "Marca ${i + 1}, a ${inches(m.getDouble("mark_in") - marks[0].getDouble("mark_in"))} de la primera: ") + how(m, i) }
            }
            else -> {
                out += "$name$unsaid. " + if (open == "rest") "No dijiste cuánto sigue el tubo, así que no te doy el corte." else
                    (r.number("cut_length_in")?.let { "Corta ${inches(it)}" } ?: "No me dio el corte") + (if (args.has("_after")) ", con ${args.optString("_after")} pulgadas después de la última curva" else "") + "."
                out += "Mide desde " + (if (r.optString("measured_from") == "end") "el final" else "la punta por la que empiezas") + " y pon ahí la flecha, con el gancho hacia ese extremo."
                marks.forEachIndexed { i, m ->
                    val tube = m.optInt("tube", 1)
                    out += "Marca ${i + 1} a ${inches(m.getDouble("mark_in"))}" + (if (tube > 1 && open.isEmpty()) m.number("mark_on_tube_in")?.let { " (${inches(it)} del tubo $tube)" }.orEmpty() else "") + ": " + how(m, i)
                }
            }
        }
        taken?.let { out += it }
        if (args.has("_angle") && marks.isNotEmpty()) out += "No dijiste el ángulo: usé ${args.optString("_angle")} grados."
        out += warnings
        // The tool doesn't say whether this number is the person's own or the factory's: neither is claimed.
        r.optJSONObject("bender")?.number("take_up_in")?.let { if (marks.isNotEmpty()) out += "Calculado con una toma de ${inches(it)}; compruébala en tu dobladora." }
        out += (if (warnings.any { "358.26" in it }) "" else "Máximo 360 grados entre cajas (NEC 358.26). ") + CODE
        return out.joinToString(" ")
    }

    private fun how(m: JSONObject, i: Int): String {
        val turn = m.number("rotate_degrees")
        val rotate = when {
            i == 0 -> ""
            turn == null -> "mira en Herramientas cuánto girar el tubo; "
            abs(turn) < 0.05 -> "sin girar el tubo, "
            abs(abs(turn) - 180) < 0.05 -> "gira el tubo media vuelta y "
            else -> "gira el tubo ${degrees(abs(turn))} a la ${if (turn > 0) "derecha" else "izquierda"} y "
        }
        return "${rotate}dobla a ${degrees(m.getDouble("angle_degrees"))}."
    }

    private fun warning(w: JSONObject): String {
        val leg = w.optInt("leg"); val v = w.number("value") ?: 0.0
        return when (w.optString("code")) {
            "REVERSAL" -> "El tramo $leg vuelve sobre el anterior: ve antes en otra dirección."
            "TOO_SHORT" -> "El tramo $leg es demasiado corto para las curvas: necesita al menos ${inches(v)}."
            "MARK_OFF" -> "El tramo $leg es más corto que la toma de la dobladora: necesita al menos ${inches(v)}, o marca desde el otro extremo."
            "SHOE" -> "Aviso: en la curva $leg queda poco tubo recto para apoyar la zapata (${inches(v)})."
            "OVER_90" -> "Aviso: la curva $leg pasa de 90 grados (${degrees(v)}); muchas dobladoras de mano no llegan."
            "OVER_360" -> "Aviso: suma ${degrees(v)} de curvas y el máximo entre cajas es 360 (NEC 358.26): pon una caja en medio."
            "COUPLING" -> "Aviso: es más largo que un tubo; pon un cople a ${inches(v)}."
            "COLLIDES" -> "Aviso: el tubo choca consigo mismo."
            else -> "Aviso: hay algo más que revisar en Herramientas › Doblado EMT antes de doblar."
        }
    }

    fun routes(r: JSONObject): String {
        val all = r.optJSONArray("routes").items(); val total = r.optInt("total", all.size)
        if (all.isEmpty()) return "No tienes tubos guardados en Herramientas › Doblado EMT."
        return "Tienes $total ${if (total == 1) "tubo guardado" else "tubos guardados"}: " + some(all.map { "${it.optString("name")}, de ${size(it.optString("size"))}" }, total)
    }
}
