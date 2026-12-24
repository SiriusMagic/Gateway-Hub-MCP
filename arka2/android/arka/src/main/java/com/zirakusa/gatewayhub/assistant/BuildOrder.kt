package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.BuildAsk.Kind

/**
 * Herramientas' building calculators, said aloud → `level_build_calc`. The measures
 * that decide the answer have to be said; what the tool fills in by itself comes back in its answer and is said there. A
 * phrase with a number that fits nowhere is not an order. Pure.
 */
internal object BuildOrder {
    private const val L = Measures.LEN
    private const val N = Measures.N
    private val LL = listOf(Kind.LONG, Kind.LONG)
    private const val ONE = "(\\d{1,3}|un|una)"

    /** One calculator: the words that ask for it (taken out), and what it needs; false when something is missing. */
    private class Calc(val id: String, val words: String, val read: BuildAsk.() -> Boolean)

    private const val BAGS = "(?:(?:sacos?|bultos?|bolsas?|concreto|hormigon|cemento|mezcla)(?: de (?:cemento|concreto|hormigon|mezcla))?)"
    private const val WALL = "(?:pared|paredes|muro|muros|tabique|cuarto|habitacion)"
    private const val THICK = "(?:espesor|grosor|grueso|alto|fondo|profundidad|profundo)"
    private val calcs = listOf(
        Calc("slab", "losa|plancha de concreto|piso de concreto|firme de concreto") {
            t.take(BAGS); waste()
            if (!dims(listOf("length", "width", "thickness"), LL + Kind.SMALL)) {
                if (!dims(listOf("length", "width"), LL)) false
                else { length("thickness", Kind.SMALL, "(?:(?:y|con|de|por|a) )*(?:(?:un )?$THICK de )?$L(?: de $THICK)?"); true }
            } else { t.take("de $THICK"); true }
        },
        Calc("footing", "zapatas?|cimientos?") { t.take(BAGS); waste(); number("count", "(\\d{1,3}) ;"); dims(listOf("length", "width", "depth"), listOf(Kind.LONG, Kind.SMALL, Kind.SMALL)) },
        Calc("column", "columnas?") {
            t.take(BAGS); waste(); number("count", "(\\d{1,3}) ;")
            val round = t.take("redondas?") != null; val square = t.take("cuadradas?") != null
            put("shape", if (square) "square" else "round")
            length("height", Kind.LONG, "(?:(?:y|con|por) )?(?:de )?$L de (?:alto|altura|largo)|(?:alto|altura) de $L") &&
                (if (square) length("side", Kind.SMALL, "(?:de )?$L(?: de lado)?") else length("diameter", Kind.SMALL, "(?:de )?$L de (?:diametro|ancho)|diametro de $L") || round && length("diameter", Kind.SMALL, "de $L"))
        },
        Calc("stairs", "escaleras?|escalones|peldanos") {
            t.take("(?:escalones|peldanos|escalera)")
            length("rise", Kind.LONG, "(?:subir|sube|salvar|alto de|altura de|desnivel de) (?:una altura de )?$L(?: de (?:alto|altura|desnivel))?|$L de (?:alto|altura|desnivel)")
        },
        Calc("studs", "montantes|parales|postes metalicos") {
            length("spacing", Kind.SMALL, "(?:a )?(?:cada|separados) (?:a )?$L")
            number("doors", "$ONE puertas?"); number("corners", "$ONE esquinas?")
            t.take(WALL); length("length", Kind.LONG, "(?:de )?$L(?: de largo)?")
        },
        Calc("boards", "(?:placas|hojas|laminas|tablas|tableros)(?: de (?:yeso|drywall|tablaroca|durlock|pladur|gypsum))?|tablaroca|drywall") {
            waste(); put("sides", t.take("(?:por )?(?:los |las )?(?:2|ambos|ambas) (?:lados|caras)")?.let { "2" }); t.take(WALL)
            dims(listOf("length", "height"), LL) && openings()
        },
        Calc("masonry", "bloques|ladrillos") { waste(); t.take(WALL); dims(listOf("length", "height"), LL) && openings() },
        Calc("tile", "azulejos|baldosas|losetas|ceramicas?|piezas de (?:ceramica|porcelanato)") {
            waste()
            // «con piezas de 60 por 30» / «azulejos de 60 por 30» (the word before was already taken out).
            val tile = t.take("(?:piezas|azulejos|baldosas|losetas) de $L por $L") ?: if (t.has("(?:de )?$L por $L .*$L por $L.*")) t.take("; de $L por $L") else null
            t.take("(?:piso|suelo|pared|cuarto|bano|cocina|sala|habitacion|patio)")
            dims(listOf("length", "width"), LL).also { if (it && tile != null) tileSize(tile) }
        },
        Calc("paint", "pintura|pintar") { number("coats", "$ONE (?:manos?|capas?)"); t.take("litros de|galones de|litros|galones"); t.take(WALL); dims(listOf("length", "height"), LL) && openings() },
        Calc("gravel", "grava|gravilla") { waste(); t.take("(?:patio|camino|entrada|terreno|area)")
            if (dims(listOf("length", "width", "depth"), LL + Kind.SMALL)) { t.take("de $THICK"); true }
            else dims(listOf("length", "width"), LL) && length("depth", Kind.SMALL, "(?:(?:y|con|de|por) )*(?:(?:un )?$THICK de )?$L(?: de $THICK)?") },
        Calc("excavation", "excavacion|excavar|zanja|hoyo|cavar") { t.take("tierra(?: sale| hay que sacar| saco)?"); t.take("excavacion|excavar|zanja|hoyo|cavar")
            dims(listOf("length", "width", "depth"), LL + Kind.LONG).also { t.take("de $THICK") } },
        Calc("balusters", "balaustres|barrotes") { length("max_gap", Kind.SMALL, "(?:con )?(?:huecos?|separacion|espacios?) (?:maxim[oa]s? )?de $L")
            t.take("(?:baranda|barandilla|barandal|pasamanos)"); length("length", Kind.LONG, "(?:de )?$L(?: de largo)?") },
        Calc("pitch", "pendiente|inclinacion") { t.take("(?:techo|tejado|rampa|cubierta)")
            length("rise", Kind.LONG, "(?:sube|que sube) $L") && length("run", Kind.LONG, "(?:en|por cada|cada) $L(?: de largo)?") },
        Calc("rafter", "cabios?|cabrios?|tijerales?") { length("overhang", Kind.LONG, "(?:(?:con|y) )?(?:un )?alero de $L")
            number("pitch12", "(?:(?:con|y) )?(?:una )?pendiente (?:de )?($N)(?: (?:en|sobre|por) 12)?"); t.take("(?:techo|casa|claro|luz)")
            "pitch12" in inputs && length("span", Kind.LONG, "(?:de )?$L(?: de ancho)?") },
        Calc("pipe_fall", "(?:caida|desnivel|baja|bajar|cae|pendiente)(?: (?:de|del|debe tener|tiene))?") {
            t.take("(?:desague|drenaje|tubo|tuberia)(?: de (?:desague|drenaje|agua))?") != null && run {
                number("slope", "(?:(?:con|a|al) )?(?:(?:un|el|una) )?(?:; )?(?:del? |al )?($N)pct(?: de pendiente| de caida)?"); length("length", Kind.LONG, "(?:de )?$L(?: de largo)?") }
        },
    )
    private fun BuildAsk.openings(): Boolean { number("openings", "(?:(?:con|menos|y) )?($N(?:m2|ft2)) de (?:puertas?|ventanas?|huecos?)(?: y (?:puertas?|ventanas?))?")
        (inputs["openings"] as? String)?.let { inputs["openings"] = it.replace(Regex("(m2|ft2)$"), " $1") }; return true }
    private fun BuildAsk.tileSize(m: List<String>) {
        // A tile is a small size of its own: its unit never comes from the floor's.
        val (a, b) = Measures.length(m[1])!! to Measures.length(m[2])!!
        fun say(v: Double, u: String): Any = if (u.isEmpty()) v else "${Measures.plain(v)} $u"
        inputs["tile_length"] = say(a.first, a.second.ifEmpty { b.second }); inputs["tile_width"] = say(b.first, b.second)
    }

    /** `level_build_calc`: which calculator and its inputs, or null. */
    fun calc(raw: String): Args? {
        if (raw.length > 400) return null
        val text = Measures.read(raw)
        Rest(text).let { t -> if (t.take("(?:lista de )?calculadoras de obra") != null && t.only(Rest.NOISE + setOf("tienes", "sabes", "existen"))) return Args() }
        if (text.none(Char::isDigit)) return null
        BuildMore.electric(text)?.let { return it }
        BuildMore.fits(text)?.let { return it }
        for (c in calcs) {
            val ask = BuildAsk(Rest(text))
            if (ask.t.take(c.words) == null) continue
            val out = Args().put("calculator", c.id)
            if (c.read(ask) && ask.t.only(Rest.NOISE + setOf("piso", "suelo", "cubrir", "rellenar", "caja", "cajas", "cantidad", "techo", "tejado", "tierra")) && ask.done(out))
                return out.put("inputs", Json.of(ask.inputs))
        }
        BuildMore.circle(text)?.let { return it }
        return null
    }
}
