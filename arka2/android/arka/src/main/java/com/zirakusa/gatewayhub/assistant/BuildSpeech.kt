package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma.t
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
    private val names = mapOf("area" to Dos("áreas", "areas"), "volume" to Dos("volumen", "volume"), "slab" to Dos("losa", "slab"), "footing" to Dos("zapata", "footing"), "column" to Dos("columnas", "columns"), "stairs" to Dos("escalera", "stairs"), "studs" to Dos("montantes", "studs"),
        "boards" to Dos("placas de pared", "wallboard"), "pitch" to Dos("pendiente del techo", "roof pitch"), "rafter" to Dos("cabio", "rafter"), "roof_area" to Dos("superficie del techo", "roof area"), "masonry" to Dos("bloques y mortero", "blocks and mortar"), "tile" to Dos("azulejo", "tile"),
        "paint" to Dos("pintura", "paint"), "gravel" to Dos("grava", "gravel"), "excavation" to Dos("excavación", "excavation"), "balusters" to Dos("balaustres", "balusters"), "ohm" to Dos("ley de Ohm", "Ohm’s law"), "power" to Dos("potencia", "power"), "voltage_drop" to Dos("caída de tensión", "voltage drop"),
        "conduit_fill" to Dos("llenado de tubo EMT", "EMT conduit fill"), "pipe_fall" to Dos("caída de un tubo", "pipe fall"), "offset" to Dos("desvío simple", "simple offset"), "rolling_offset" to Dos("desvío rodado", "rolling offset"), "parallel_bends" to Dos("curvas concéntricas", "concentric bends"),
        "fits_door" to Dos("mueble por una puerta", "furniture through a door"), "fits_corner" to Dos("mueble en una esquina", "furniture around a corner"))
    private val inputs = mapOf("waste" to Dos("desperdicio", "waste"), "bag_yield" to Dos("rendimiento del saco", "yield per bag"), "riser" to Dos("contrahuella", "riser"), "tread" to Dos("huella", "tread"), "spacing" to Dos("separación", "spacing"), "plates" to Dos("filas de soleras", "rows of plates"),
        "sheet_height" to Dos("alto de la placa", "sheet height"), "sheet_width" to Dos("ancho de la placa", "sheet width"), "ridge" to Dos("grueso de la cumbrera", "ridge thickness"), "pack" to Dos("lo que cubre el paquete", "coverage per pack"), "unit_length" to Dos("largo del bloque", "block length"),
        "unit_height" to Dos("alto del bloque", "block height"), "thickness" to Dos("grueso", "thickness"), "joint" to Dos("junta", "joint"), "tile_length" to Dos("largo del azulejo", "tile length"), "tile_width" to Dos("ancho del azulejo", "tile width"), "per_box" to Dos("piezas por caja", "pieces per box"),
        "coats" to Dos("manos", "coats"), "coverage" to Dos("rendimiento de la pintura", "paint coverage"), "density" to Dos("densidad", "density"), "swell" to Dos("esponjamiento", "swell"), "bar" to Dos("ancho del balaustre", "baluster width"), "max_gap" to Dos("hueco máximo", "largest gap"), "slope" to Dos("pendiente", "slope"),
        "diameter1" to Dos("diámetro del cable", "wire diameter"), "volts" to Dos("voltaje", "voltage"), "phase" to Dos("fase", "phase"), "count" to Dos("cantidad", "quantity"), "count1" to Dos("número de cables", "number of wires"), "door_height" to Dos("alto de la puerta", "door height"), "ceiling" to Dos("alto del techo", "ceiling height"),
        "overhang" to Dos("alero", "overhang"), "batter" to Dos("talud", "batter"), "sides" to Dos("caras", "sides"), "openings" to Dos("huecos", "openings"), "doors" to Dos("puertas", "doors"), "corners" to Dos("esquinas", "corners"), "factor" to Dos("factor de potencia", "power factor"))
    private val units = mapOf("waste" to " %", "slope" to " %", "swell" to " %", "volts" to Dos(" voltios", " volts"), "density" to " t/m³")
    private fun assumed(k: String, v: String) = "${inputs[k] ?: k} " + (if (k == "phase") if (v == "three") t("trifásica", "three-phase") else t("monofásica", "single-phase") else v.replace("m3", "m³").replace("ft3", "ft³").replace("m2", "m²").replace("ft2", "ft²") + units[k]?.toString().orEmpty())

    private fun calc(r: JSONObject, args: JSONObject): String {
        val res = r.optJSONObject("results") ?: JSONObject()
        fun dato(k: String) = res.optJSONObject(k)?.optString("text")?.takeIf { it.isNotBlank() }
        fun ok(k: String) = res.optJSONObject(k)?.takeIf { it.has("ok") }?.optBoolean("ok")
        val ask = args.optString("_ask"); val id = r.optString("calculator")
        val text = when (id) {
            "slab", "footing", "column" -> dato("bags")?.let { t("Hacen falta $it sacos: ${dato("volume")} de concreto.", "You need $it bags: ${dato("volume")} of concrete.") }
            "stairs" -> dato("risers")?.let { t("Son $it subidas de ${dato("riser_real")} y ${dato("treads")} huellas; ocupa ${dato("run")} de largo y la zanca mide ${dato("stringer")}.", "It is $it risers of ${dato("riser_real")} and ${dato("treads")} treads; it takes up ${dato("run")} in length and the stringer is ${dato("stringer")}.") }
            "studs" -> dato("studs")?.let { t("Hacen falta $it montantes y ${dato("plate_length")} de soleras.", "You need $it studs and ${dato("plate_length")} of plates.") }
            "boards" -> dato("sheets")?.let { t("Hacen falta $it placas para ${dato("area")}.", "You need $it sheets for ${dato("area")}.") }
            "masonry" -> dato("units")?.let { t("Hacen falta $it piezas para ${dato("area")}, y ${dato("mortar")} de mortero.", "You need $it pieces for ${dato("area")}, and ${dato("mortar")} of mortar.") }
            "tile" -> dato("tiles")?.let { t("Hacen falta $it piezas, ${dato("boxes")} cajas, para ${dato("area")}.", "You need $it pieces, ${dato("boxes")} boxes, for ${dato("area")}.") }
            "paint" -> dato("paint")?.let { t("Hacen falta $it de pintura para ${dato("area")}.", "You need $it of paint for ${dato("area")}.") }
            "gravel" -> dato("volume")?.let { t("Hacen falta $it, unas ${dato("weight")}.", "You need $it, about ${dato("weight")}.") }
            "excavation" -> dato("volume")?.let { t("Son $it, y suelta ocupa ${dato("loose")}.", "It is $it, and loose it takes up ${dato("loose")}.") }
            "balusters" -> dato("bars")?.let { t("Hacen falta $it balaustres, con ${dato("gap")} de hueco entre ellos.", "You need $it balusters, with a gap of ${dato("gap")} between them.") }
            "pitch" -> dato("angle")?.let { t("La pendiente es de $it: ${dato("percent")}, o ${dato("per12")} en 12.", "The slope is $it: ${dato("percent")}, or ${dato("per12")} in 12.") }
            "rafter" -> dato("rafter_total")?.let { t("El cabio mide $it con el alero, con un ángulo de ${dato("angle")}.", "The rafter is $it with the overhang, at an angle of ${dato("angle")}.") }
            "pipe_fall" -> dato("fall")?.let { t("Tiene que bajar $it.", "It has to drop $it.") }
            "area" -> dato("area")?.let { t("Son $it.", "It is $it.") }
            "ohm" -> (dato(ask) ?: dato("amps"))?.let { t("Son $it.", "It is $it.") }
            "voltage_drop" -> dato("drop")?.let { t("Se pierden $it, un ${dato("percent")}; llegan ${dato("end_volts")}.", "You lose $it, ${dato("percent")}; ${dato("end_volts")} arrive.") + when (ok("drop_ok")) { true -> t(" Está dentro del 3 % recomendado.", " It is within the recommended 3%."); false -> t(" Pasa del 3 % recomendado: usa un cable más grueso.", " It is over the recommended 3%: use a thicker wire."); null -> "" } }
            "conduit_fill" -> if (ask == "most") dato("most")?.let { t("Caben $it como máximo de ese cable solo.", "At most $it fit, of that wire only.") } else
                when (ok("fill_ok")) { true -> t("Sí caben: ocupan ${dato("fill")} y el límite es ${dato("limit")}.", "They fit: they fill ${dato("fill")} and the limit is ${dato("limit")}."); false -> t("No caben: ocupan ${dato("fill")} y el límite es ${dato("limit")}. Como máximo, ${dato("most")}.", "They don’t fit: they fill ${dato("fill")} and the limit is ${dato("limit")}. At most, ${dato("most")}."); null -> null }
            "fits_door", "fits_corner" -> when (ok("fits")) {
                true -> (if (res.optJSONObject("fits")?.optBoolean("only_tilted") == true) t("Cabe, pero solo inclinado", "It fits, but only tilted") else t("Sí cabe", "It fits")) + (dato("spare")?.takeIf { res.optJSONObject("fits")?.optBoolean("only_tilted") != true }?.let { t(": sobran $it", ": $it to spare") } ?: "") + "."
                false -> t("No cabe", "It doesn’t fit") + (dato("missing")?.let { t(": faltan $it", ": $it short") } ?: "") + "."
                null -> null
            }
            else -> null
        } ?: res.keys().asSequence().mapNotNull { k -> dato(k)?.let { "${k.replace('_', ' ')}: $it" } }.joinToString("; ").ifBlank { return t("Herramientas no me dio un resultado.", "Herramientas gave me no result.") } + "."
        val typical = r.optJSONArray("typical_assumed").texts()
        val given = r.optJSONObject("assumed") ?: JSONObject()
        // The count of wires was only a start for «¿cuántos caben?».
        val imperial = dato("paint")?.endsWith("L") == false
        fun assumed(k: String) = BuildSpeech.assumed(k, given.optString(k)) + if (k != "coverage") "" else if (imperial) t(" ft² por galón", " ft² per gallon") else t(" m² por litro", " m² per liter")
        val skip = setOf("wire2", "diameter2", "count2") + if (ask == "most") setOf("count1") else emptySet()
        val others = given.keys().asSequence().filter { it !in typical && it !in skip && given.optString(it) !in setOf("0", "") && !(it == "count" && given.optString(it) == "1") }.toList()
        return listOfNotNull(text.replace("Hacen falta 1 ", "Hace falta 1 ").replace("You need 1 bags", "You need 1 bag"),
            typical.takeIf { it.isNotEmpty() }?.let { l -> t("Ojo, usé valores típicos que no me diste: ${l.joinToString(", ") { assumed(it) }}. Mira los de tu producto y tu obra.", "Note: I used typical values you didn’t give me: ${l.joinToString(", ") { assumed(it) }}. Check those of your product and your site.") },
            others.takeIf { it.isNotEmpty() }?.let { l -> t("También supuse ${l.joinToString(", ") { assumed(it) }}.", "I also assumed ${l.joinToString(", ") { assumed(it) }}.") },
            t("Comprueba la norma local; no sustituye a un electricista ni a un técnico.", "Check the local code; this doesn’t replace an electrician or a technician.").takeIf { r.optString("note").isNotBlank() }).joinToString(" ")
    }

    private fun calculators(r: JSONObject): String = r.optJSONArray("calculators").items().map { names[it.optString("id")]?.toString() ?: it.optString("id") }
        .let { if (it.isEmpty()) t("No hay calculadoras de obra.", "There are no building calculators.") else t("Hay ${it.size} calculadoras de obra: ${it.joinToString(", ")}.", "There are ${it.size} building calculators: ${it.joinToString(", ")}.") }

    private fun room(r: JSONObject): String {
        val (area, around) = r.optString("text").split(" · ").let { it[0] to it.getOrNull(1) }
        return t("La superficie es de $area", "The area is $area") + (around?.let { t(" y el perímetro de $it", " and the perimeter is $it") } ?: "") + "." +
            (r.number("closing_wall_m")?.takeIf { it > 0 }?.let { t(" La última pared, que cierra sola, mide ${num(it, 2)} m.", " The last wall, which closes by itself, is ${num(it, 2)} m.") } ?: "") +
            (r.number("walls_m2")?.let { w -> t(" Las paredes suman ${num(w, 2)} m²", " The walls add up to ${num(w, 2)} m²") + (r.number("volume_m3")?.let { t(" y el volumen es de ${num(it, 2)} m³", " and the volume is ${num(it, 2)} m³") } ?: "") + "." } ?: "")
    }

    // ---- Materiales y proyectos ----
    private fun materials(r: JSONObject, args: JSONObject): String {
        val all = r.optJSONArray("items").items()
        if (r.optInt("total") == 0) return t("Tu lista de materiales está vacía.", "Your materials list is empty.")
        val pending = args.optBoolean("pending_only")
        if (pending && all.isEmpty()) return t("No te falta nada por comprar.", "You have nothing left to buy.")
        val what = all.map { "${it.optString("name")} ${it.optString("quantity")}".trim() + if (!pending && it.optBoolean("done")) t(" (comprado)", " (bought)") else "" }
        return (if (pending) t("Te ${if (all.size == 1) "falta" else "faltan"} ${all.size} por comprar: ", "${all.size} left to buy: ") else t("Hay ${all.size} en la lista, ${r.optInt("pending")} por comprar: ", "There are ${all.size} on the list, ${r.optInt("pending")} to buy: ")) + some(what, all.size)
    }

    private val kinds = mapOf("emt" to Dos("tubo", "conduit"), "plan" to Dos("plan", "plan"), "form" to Dos("formulario", "form"), "measurement" to Dos("medición", "measurement"), "capture" to Dos("captura", "capture"), "material" to Dos("material", "material"))
    private fun projects(r: JSONObject): String {
        if (r.has("things")) {
            val all = r.optJSONArray("things").items()
            return if (all.isEmpty()) t("El proyecto ${r.optString("name")} está vacío.", "The project ${r.optString("name")} is empty.") else
                t("En el proyecto ${r.optString("name")} hay ${all.size}: ", "In the project ${r.optString("name")} there are ${all.size}: ") + some(all.map { "${kinds[it.optString("kind")] ?: it.optString("kind")} ${it.optString("name")}" }, all.size)
        }
        val all = r.optJSONArray("projects").items(); val total = r.optInt("total", all.size)
        return if (all.isEmpty()) t("No tienes proyectos en Herramientas.", "You have no projects in Herramientas.") else t("Tienes $total ${if (total == 1) "proyecto" else "proyectos"}: ", "You have $total ${if (total == 1) "project" else "projects"}: ") + some(all.map { it.optString("name") }, total)
    }
}
