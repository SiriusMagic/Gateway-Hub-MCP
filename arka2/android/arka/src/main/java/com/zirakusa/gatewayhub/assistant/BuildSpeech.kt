package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject

/**
 * What Lucía says after Herramientas 1.1.0 and Brújula 1.1.0's tools. Only what the tool answered: a bend that is not
 * possible gives its reason and no mark, what the person did not say is named, and the notes about the code stay. Pure.
 */
internal object BuildSpeech {
    /** The answer in words, or null for a tool that is not one of these. */
    fun say(tool: String, r: JSONObject, args: JSONObject): String? = when (tool) {
        "level_emt_bend" -> EmtSpeech.bend(r, args)
        "level_emt_routes" -> if (r.has("routes")) EmtSpeech.routes(r) else EmtSpeech.bend(r, args)
        "level_build_calc" -> if (r.has("calculators")) calculators(r) else calc(r, args)
        "level_room" -> room(r)
        "level_materials" -> materials(r, args)
        "level_projects" -> projects(r)
        "compass_level" -> CompassSpeech.aligned(r, args)
        "compass_turn" -> CompassSpeech.turn(r, args)
        else -> null
    }

    // ---- Calculadoras de obra ----
    private val names = mapOf("area" to "áreas", "volume" to "volumen", "slab" to "losa", "footing" to "zapata", "column" to "columnas", "stairs" to "escalera", "studs" to "montantes",
        "boards" to "placas de pared", "pitch" to "pendiente del techo", "rafter" to "cabio", "roof_area" to "superficie del techo", "masonry" to "bloques y mortero", "tile" to "azulejo",
        "paint" to "pintura", "gravel" to "grava", "excavation" to "excavación", "balusters" to "balaustres", "ohm" to "ley de Ohm", "power" to "potencia", "voltage_drop" to "caída de tensión",
        "conduit_fill" to "llenado de tubo EMT", "pipe_fall" to "caída de un tubo", "offset" to "desvío simple", "rolling_offset" to "desvío rodado", "parallel_bends" to "curvas concéntricas",
        "fits_door" to "mueble por una puerta", "fits_corner" to "mueble en una esquina")
    private val inputs = mapOf("waste" to "desperdicio", "bag_yield" to "rendimiento del saco", "riser" to "contrahuella", "tread" to "huella", "spacing" to "separación", "plates" to "filas de soleras",
        "sheet_height" to "alto de la placa", "sheet_width" to "ancho de la placa", "ridge" to "grueso de la cumbrera", "pack" to "lo que cubre el paquete", "unit_length" to "largo del bloque",
        "unit_height" to "alto del bloque", "thickness" to "grueso", "joint" to "junta", "tile_length" to "largo del azulejo", "tile_width" to "ancho del azulejo", "per_box" to "piezas por caja",
        "coats" to "manos", "coverage" to "rendimiento de la pintura", "density" to "densidad", "swell" to "esponjamiento", "bar" to "ancho del balaustre", "max_gap" to "hueco máximo", "slope" to "pendiente",
        "diameter1" to "diámetro del cable", "volts" to "voltaje", "phase" to "fase", "count" to "cantidad", "count1" to "número de cables", "door_height" to "alto de la puerta", "ceiling" to "alto del techo",
        "overhang" to "alero", "batter" to "talud", "sides" to "caras", "openings" to "huecos", "doors" to "puertas", "corners" to "esquinas", "factor" to "factor de potencia")
    private val units = mapOf("waste" to " %", "slope" to " %", "swell" to " %", "volts" to " voltios", "density" to " t/m³")
    private fun assumed(k: String, v: String) = "${inputs[k] ?: k} " + (if (k == "phase") if (v == "three") "trifásica" else "monofásica" else v.replace("m3", "m³").replace("ft3", "ft³").replace("m2", "m²").replace("ft2", "ft²") + units[k].orEmpty())

    private fun calc(r: JSONObject, args: JSONObject): String {
        val res = r.optJSONObject("results") ?: JSONObject()
        fun t(k: String) = res.optJSONObject(k)?.optString("text")?.takeIf { it.isNotBlank() }
        fun ok(k: String) = res.optJSONObject(k)?.takeIf { it.has("ok") }?.optBoolean("ok")
        val ask = args.optString("_ask"); val id = r.optString("calculator")
        val text = when (id) {
            "slab", "footing", "column" -> t("bags")?.let { "Hacen falta $it sacos: ${t("volume")} de concreto." }
            "stairs" -> t("risers")?.let { "Son $it subidas de ${t("riser_real")} y ${t("treads")} huellas; ocupa ${t("run")} de largo y la zanca mide ${t("stringer")}." }
            "studs" -> t("studs")?.let { "Hacen falta $it montantes y ${t("plate_length")} de soleras." }
            "boards" -> t("sheets")?.let { "Hacen falta $it placas para ${t("area")}." }
            "masonry" -> t("units")?.let { "Hacen falta $it piezas para ${t("area")}, y ${t("mortar")} de mortero." }
            "tile" -> t("tiles")?.let { "Hacen falta $it piezas, ${t("boxes")} cajas, para ${t("area")}." }
            "paint" -> t("paint")?.let { "Hacen falta $it de pintura para ${t("area")}." }
            "gravel" -> t("volume")?.let { "Hacen falta $it, unas ${t("weight")}." }
            "excavation" -> t("volume")?.let { "Son $it, y suelta ocupa ${t("loose")}." }
            "balusters" -> t("bars")?.let { "Hacen falta $it balaustres, con ${t("gap")} de hueco entre ellos." }
            "pitch" -> t("angle")?.let { "La pendiente es de $it: ${t("percent")}, o ${t("per12")} en 12." }
            "rafter" -> t("rafter_total")?.let { "El cabio mide $it con el alero, con un ángulo de ${t("angle")}." }
            "pipe_fall" -> t("fall")?.let { "Tiene que bajar $it." }
            "area" -> t("area")?.let { "Son $it." }
            "ohm" -> (t(ask) ?: t("amps"))?.let { "Son $it." }
            "voltage_drop" -> t("drop")?.let { "Se pierden $it, un ${t("percent")}; llegan ${t("end_volts")}." + when (ok("drop_ok")) { true -> " Está dentro del 3 % recomendado."; false -> " Pasa del 3 % recomendado: usa un cable más grueso."; null -> "" } }
            "conduit_fill" -> if (ask == "most") t("most")?.let { "Caben $it como máximo de ese cable solo." } else
                when (ok("fill_ok")) { true -> "Sí caben: ocupan ${t("fill")} y el límite es ${t("limit")}."; false -> "No caben: ocupan ${t("fill")} y el límite es ${t("limit")}. Como máximo, ${t("most")}."; null -> null }
            "fits_door", "fits_corner" -> when (ok("fits")) {
                true -> (if (res.optJSONObject("fits")?.optBoolean("only_tilted") == true) "Cabe, pero solo inclinado" else "Sí cabe") + (t("spare")?.takeIf { res.optJSONObject("fits")?.optBoolean("only_tilted") != true }?.let { ": sobran $it" } ?: "") + "."
                false -> "No cabe" + (t("missing")?.let { ": faltan $it" } ?: "") + "."
                null -> null
            }
            else -> null
        } ?: res.keys().asSequence().mapNotNull { k -> t(k)?.let { "${k.replace('_', ' ')}: $it" } }.joinToString("; ").ifBlank { return "Herramientas no me dio un resultado." } + "."
        val typical = r.optJSONArray("typical_assumed").texts()
        val given = r.optJSONObject("assumed") ?: JSONObject()
        // The count of wires was only a start for «¿cuántos caben?».
        val imperial = t("paint")?.endsWith("L") == false
        fun assumed(k: String) = BuildSpeech.assumed(k, given.optString(k)) + if (k != "coverage") "" else if (imperial) " ft² por galón" else " m² por litro"
        val skip = setOf("wire2", "diameter2", "count2") + if (ask == "most") setOf("count1") else emptySet()
        val others = given.keys().asSequence().filter { it !in typical && it !in skip && given.optString(it) !in setOf("0", "") && !(it == "count" && given.optString(it) == "1") }.toList()
        return listOfNotNull(text.replace("Hacen falta 1 ", "Hace falta 1 "),
            typical.takeIf { it.isNotEmpty() }?.let { l -> "Ojo, usé valores típicos que no me diste: ${l.joinToString(", ") { assumed(it) }}. Mira los de tu producto y tu obra." },
            others.takeIf { it.isNotEmpty() }?.let { l -> "También supuse ${l.joinToString(", ") { assumed(it) }}." },
            "Comprueba la norma local; no sustituye a un electricista ni a un técnico.".takeIf { r.optString("note").isNotBlank() }).joinToString(" ")
    }

    private fun calculators(r: JSONObject): String = r.optJSONArray("calculators").items().map { names[it.optString("id")] ?: it.optString("id") }
        .let { if (it.isEmpty()) "No hay calculadoras de obra." else "Hay ${it.size} calculadoras de obra: ${it.joinToString(", ")}." }

    private fun room(r: JSONObject): String {
        val (area, around) = r.optString("text").split(" · ").let { it[0] to it.getOrNull(1) }
        return "La superficie es de $area" + (around?.let { " y el perímetro de $it" } ?: "") + "." +
            (r.number("closing_wall_m")?.takeIf { it > 0 }?.let { " La última pared, que cierra sola, mide ${num(it, 2)} m." } ?: "") +
            (r.number("walls_m2")?.let { w -> " Las paredes suman ${num(w, 2)} m²" + (r.number("volume_m3")?.let { " y el volumen es de ${num(it, 2)} m³" } ?: "") + "." } ?: "")
    }

    // ---- Materiales y proyectos ----
    private fun materials(r: JSONObject, args: JSONObject): String {
        val all = r.optJSONArray("items").items()
        if (r.optInt("total") == 0) return "Tu lista de materiales está vacía."
        val pending = args.optBoolean("pending_only")
        if (pending && all.isEmpty()) return "No te falta nada por comprar."
        val what = all.map { "${it.optString("name")} ${it.optString("quantity")}".trim() + if (!pending && it.optBoolean("done")) " (comprado)" else "" }
        return (if (pending) "Te ${if (all.size == 1) "falta" else "faltan"} ${all.size} por comprar: " else "Hay ${all.size} en la lista, ${r.optInt("pending")} por comprar: ") + some(what, all.size)
    }

    private val kinds = mapOf("emt" to "tubo", "plan" to "plan", "form" to "formulario", "measurement" to "medición", "capture" to "captura", "material" to "material")
    private fun projects(r: JSONObject): String {
        if (r.has("things")) {
            val all = r.optJSONArray("things").items()
            return if (all.isEmpty()) "El proyecto ${r.optString("name")} está vacío." else
                "En el proyecto ${r.optString("name")} hay ${all.size}: " + some(all.map { "${kinds[it.optString("kind")] ?: it.optString("kind")} ${it.optString("name")}" }, all.size)
        }
        val all = r.optJSONArray("projects").items(); val total = r.optInt("total", all.size)
        return if (all.isEmpty()) "No tienes proyectos en Herramientas." else "Tienes $total ${if (total == 1) "proyecto" else "proyectos"}: " + some(all.map { it.optString("name") }, total)
    }
}
