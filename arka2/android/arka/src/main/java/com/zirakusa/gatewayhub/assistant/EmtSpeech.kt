package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma.t
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Lucía says after a bend: the cut and each mark in order. A bend that is not possible gives its reason and no mark,
 * what the person did not say is named, and the notes about the code stay. Pure.
 */
internal object EmtSpeech {
    private val CODE get() = t("Comprueba la norma local; no sustituye a un electricista.", "Check the local code; this doesn’t replace an electrician.")

    /** «1/2 pulgada», «1 1/4 pulgadas». */
    private fun size(key: String) = key.replace('-', ' ') + if (key == "1" || key == "1/2" || key == "3/4") t(" pulgada", " inch") else t(" pulgadas", " inches")

    fun bend(r: JSONObject, args: JSONObject): String {
        val size = size(r.optString("size"))
        val name = r.optString("name").takeIf { it.isNotBlank() }?.let { t("«$it», tubo de $size", "“$it”, $size conduit") } ?: t("Tubo de $size", "$size conduit")
        val open = args.optString("_open")
        // What only comes from the length that was not said is not said either.
        val warnings = r.optJSONArray("warnings").items().filter { open.isEmpty() || it.optString("code") != "COUPLING" }.map(::warning)
        val unsaid = if (args.has("size") || r.has("name")) "" else t(" (no dijiste el tamaño)", " (you didn’t say the size)")
        val taken = args.optString("_taken").takeIf { it.isNotEmpty() }?.let { t("Tomé $it.", "I took ${it.replace(" y ", " and ").replace(" como ", " as ").replace("centímetros", "centimeters").replace("milímetros", "millimeters")}.") }
        if (!r.optBoolean("possible")) return (listOfNotNull(t("$name$unsaid: así no se puede doblar, no hay marcas.", "$name$unsaid: it can’t be bent that way, there are no marks."), taken) + warnings).joinToString(" ")
        val marks = r.optJSONArray("marks").items()
        if (marks.any { it.number("mark_in") == null || it.number("angle_degrees") == null }) return t("Herramientas no me dio las marcas completas: míralas en Herramientas › Doblado EMT.", "Herramientas didn’t give me all the marks: see them in Herramientas › Doblado EMT.")
        val out = mutableListOf<String>()
        when {
            marks.isEmpty() -> out += t("$name$unsaid: no lleva curvas.", "$name$unsaid: it has no bends.") + (r.number("cut_length_in")?.let { t(" Corta ${inches(it)}.", " Cut ${inches(it)}.") } ?: "")
            open == "distance" -> {
                out += t("$name$unsaid. No dijiste a qué distancia va: pon la primera marca donde te toque y mide las demás desde ella.", "$name$unsaid. You didn’t say how far it goes: put the first mark where you need it and measure the others from it.")
                marks.forEachIndexed { i, m -> out += (if (i == 0) t("Marca 1: ", "Mark 1: ") else t("Marca ${i + 1}, a ${inches(m.getDouble("mark_in") - marks[0].getDouble("mark_in"))} de la primera: ", "Mark ${i + 1}, ${inches(m.getDouble("mark_in") - marks[0].getDouble("mark_in"))} from the first: ")) + how(m, i) }
            }
            else -> {
                out += "$name$unsaid. " + if (open == "rest") t("No dijiste cuánto sigue el tubo, así que no te doy el corte.", "You didn’t say how much conduit follows, so I can’t give you the cut.") else
                    (r.number("cut_length_in")?.let { t("Corta ${inches(it)}", "Cut ${inches(it)}") } ?: t("No me dio el corte", "It gave me no cut")) + (if (args.has("_after")) t(", con ${args.optString("_after")} pulgadas después de la última curva", ", with ${args.optString("_after")} inches after the last bend") else "") + "."
                out += t("Mide desde ", "Measure from ") + (if (r.optString("measured_from") == "end") t("el final", "the far end") else t("la punta por la que empiezas", "the end you start from")) + t(" y pon ahí la flecha, con el gancho hacia ese extremo.", " and put the arrow there, with the hook towards that end.")
                marks.forEachIndexed { i, m ->
                    val tube = m.optInt("tube", 1)
                    out += t("Marca ${i + 1} a ${inches(m.getDouble("mark_in"))}", "Mark ${i + 1} at ${inches(m.getDouble("mark_in"))}") + (if (tube > 1 && open.isEmpty()) m.number("mark_on_tube_in")?.let { t(" (${inches(it)} del tubo $tube)", " (${inches(it)} on conduit $tube)") }.orEmpty() else "") + ": " + how(m, i)
                }
            }
        }
        taken?.let { out += it }
        if (args.has("_angle") && marks.isNotEmpty()) out += t("No dijiste el ángulo: usé ${args.optString("_angle")} grados.", "You didn’t say the angle: I used ${args.optString("_angle")} degrees.")
        out += warnings
        // The tool doesn't say whether this number is the person's own or the factory's: neither is claimed.
        r.optJSONObject("bender")?.number("take_up_in")?.let { if (marks.isNotEmpty()) out += t("Calculado con una toma de ${inches(it)}; compruébala en tu dobladora.", "Worked out with a take-up of ${inches(it)}; check it on your bender.") }
        out += (if (warnings.any { "358.26" in it }) "" else t("Máximo 360 grados entre cajas (NEC 358.26). ", "At most 360 degrees between boxes (NEC 358.26). ")) + CODE
        return out.joinToString(" ")
    }

    private fun how(m: JSONObject, i: Int): String {
        val turn = m.number("rotate_degrees")
        val rotate = when {
            i == 0 -> ""
            turn == null -> t("mira en Herramientas cuánto girar el tubo; ", "see in Herramientas how far to rotate the conduit; ")
            abs(turn) < 0.05 -> t("sin girar el tubo, ", "without rotating the conduit, ")
            abs(abs(turn) - 180) < 0.05 -> t("gira el tubo media vuelta y ", "rotate the conduit half a turn and ")
            else -> t("gira el tubo ${degrees(abs(turn))} a la ${if (turn > 0) "derecha" else "izquierda"} y ", "rotate the conduit ${degrees(abs(turn))} to the ${if (turn > 0) "right" else "left"} and ")
        }
        return t("${rotate}dobla a ${degrees(m.getDouble("angle_degrees"))}.", "${rotate}bend to ${degrees(m.getDouble("angle_degrees"))}.")
    }

    private fun warning(w: JSONObject): String {
        val leg = w.optInt("leg"); val v = w.number("value") ?: 0.0
        return when (w.optString("code")) {
            "REVERSAL" -> t("El tramo $leg vuelve sobre el anterior: ve antes en otra dirección.", "Leg $leg turns back over the one before: go another way first.")
            "TOO_SHORT" -> t("El tramo $leg es demasiado corto para las curvas: necesita al menos ${inches(v)}.", "Leg $leg is too short for the bends: it needs at least ${inches(v)}.")
            "MARK_OFF" -> t("El tramo $leg es más corto que la toma de la dobladora: necesita al menos ${inches(v)}, o marca desde el otro extremo.", "Leg $leg is shorter than the bender’s take-up: it needs at least ${inches(v)}, or mark from the other end.")
            "SHOE" -> t("Aviso: en la curva $leg queda poco tubo recto para apoyar la zapata (${inches(v)}).", "Warning: at bend $leg there is little straight conduit to rest the shoe (${inches(v)}).")
            "OVER_90" -> t("Aviso: la curva $leg pasa de 90 grados (${degrees(v)}); muchas dobladoras de mano no llegan.", "Warning: bend $leg is over 90 degrees (${degrees(v)}); many hand benders can’t reach it.")
            "OVER_360" -> t("Aviso: suma ${degrees(v)} de curvas y el máximo entre cajas es 360 (NEC 358.26): pon una caja en medio.", "Warning: the bends add up to ${degrees(v)} and the most between boxes is 360 (NEC 358.26): put a box in between.")
            "COUPLING" -> t("Aviso: es más largo que un tubo; pon un cople a ${inches(v)}.", "Warning: it is longer than one conduit; put a coupling at ${inches(v)}.")
            "COLLIDES" -> t("Aviso: el tubo choca consigo mismo.", "Warning: the conduit runs into itself.")
            else -> t("Aviso: hay algo más que revisar en Herramientas › Doblado EMT antes de doblar.", "Warning: there is something else to check in Herramientas › Doblado EMT before bending.")
        }
    }

    fun routes(r: JSONObject): String {
        val all = r.optJSONArray("routes").items(); val total = r.optInt("total", all.size)
        if (all.isEmpty()) return t("No tienes tubos guardados en Herramientas › Doblado EMT.", "You have no saved conduits in Herramientas › Doblado EMT.")
        return t("Tienes $total ${if (total == 1) "tubo guardado" else "tubos guardados"}: ", "You have $total saved ${if (total == 1) "conduit" else "conduits"}: ") + some(all.map { t("${it.optString("name")}, de ${size(it.optString("size"))}", "${it.optString("name")}, ${size(it.optString("size"))}") }, total)
    }
}
