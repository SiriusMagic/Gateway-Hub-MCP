package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.BuildAsk.Kind

/** The electric calculators, a piece of furniture through a door or a corner, the circle and the room by hand, said aloud ([BuildOrder] has the materials). Pure. */
internal object BuildMore {
    private const val L = Measures.LEN
    private const val N = Measures.N
    private const val GAUGE = "(14|12|10|8|6|4|3|2|1|[1-4]/0)"

    fun electric(text: String): Args? {
        val t = Rest(text)
        val thing = "(?:cables?|alambres?|hilos?|conductores?)"
        if (t.has(thing) && t.has("caben|cabe|entran|llenado|meter")) {
            val ask = BuildAsk(t)
            val size = EmtWords.size(t)?.takeIf { it.isNotEmpty() } ?: return null
            t.take("caben|cabe|entran|llenado|meter"); t.take("puedo")
            val m = t.take("(?:(\\d{1,3}) )?$thing(?: (?:thhn|thwn|de cobre))*(?: (?:del?|calibre|numero|awg|#))* $GAUGE(?: awg)?") ?: return null
            if (m[2] !in setOf("14", "12", "10", "8", "6")) return null
            ask.put("size", size); ask.put("wire1", m[2]); ask.put("count1", m[1].ifEmpty { null })
            return if (t.only(Rest.NOISE + "maximo")) Args().put("calculator", "conduit_fill").put("inputs", Json.of(ask.inputs)).put("_ask", if (m[1].isEmpty()) "most" else "fits") else null
        }
        if (t.take("caida de (?:tension|voltaje)|(?:tension|voltaje) se pierde|(?:tension|voltaje) pierdo") != null) {
            val ask = BuildAsk(t)
            val phase = t.take("(?:en )?(monofasic[oa]|trifasic[oa])")?.get(1)
            if (phase != null) ask.put("phase", if (phase.startsWith("tri")) "three" else "single")
            ask.number("volts", "(?:(?:a|en|con|de|y) )?($N)volt")
            if (!ask.number("amps", "(?:(?:a|en|con|de|y) )?($N)amp")) return null
            if (!ask.number("gauge", "(?:(?:en|con|y) )?(?:un )?(?:cable|alambre|calibre|awg)(?: (?:del?|calibre|numero|awg))* $GAUGE(?: awg)?")) return null
            if (!ask.length("length", Kind.LONG, "(?:(?:a|en|de|con|y) )?$L(?: de (?:largo|distancia|cable))?")) return null
            val out = Args().put("calculator", "voltage_drop")
            return if (t.only(Rest.NOISE + "circuito") && ask.done(out)) out.put("inputs", Json.of(ask.inputs)) else null
        }
        // Ohm's law: exactly two of the four, and a question about another one.
        val asked = t.take("amperios|amperes|amps|vatios|watts|voltios|volts|ohmios|ohms|resistencia|corriente|potencia|voltaje|intensidad") ?: return null
        val given = listOf("volts" to "volt", "amps" to "amp", "ohms" to "ohm", "watts" to "watt").mapNotNull { (k, u) -> t.take("($N)$u")?.let { k to it[1] } }
        if (given.size != 2 || !t.only(Rest.NOISE + setOf("consume", "consumen", "corriente", "pasa", "pasan", "circula", "gasta", "carga", "resistencia", "si"))) return null
        val want = when (asked[0].take(3)) { "amp", "cor", "int" -> "amps"; "vat", "wat", "pot" -> "watts"; "vol" -> "volts"; else -> "ohms" }
        if (given.any { it.first == want }) return null
        return Args().put("calculator", "ohm").put("inputs", Json.of(given.toMap())).put("_ask", want)
    }

    /** «¿Cabe un sofá de 200 por 90 por 80 por una puerta de 75?» */
    fun fits(text: String): Args? {
        val ask = BuildAsk(Rest(text)); val t = ask.t
        if (t.take("cabe|cabra|pasa|pasara|entra|entrara") == null) return null
        t.take("sofa|sillon|mueble|cama|mesa|nevera|refrigerador|refrigeradora|lavadora|ropero|armario|escritorio|caja|colchon|comoda|estante|librero")
        val door = t.has("puerta")
        if (door) {
            val m = t.take("(?:por |en )?(?:la |una )?puerta(?: que mide)? (?:de )?$L(?: de ancho)?(?: por $L(?: de alto)?)?") ?: return null
            if (!ask.dims(listOf("length", "width", "height"), List(3) { Kind.SMALL })) return null
            return finish(ask, "fits_door", listOfNotNull("door_width" to m[1], m[2].ifEmpty { null }?.let { "door_height" to it }))
        }
        if (!t.has("esquina|pasillos?|corredor|corredores")) return null
        val m = t.take("(?:pasillos?|corredor|corredores) (?:de )?$L (?:y|por|a) (?:(?:otro|uno) )?(?:de )?$L") ?: return null
        t.take("(?:(?:por|en) )?(?:la )?esquina(?: de)?")
        if (!ask.dims(listOf("length", "width", "height"), List(3) { Kind.SMALL })) return null
        return finish(ask, "fits_corner", listOf("hall_a" to m[1], "hall_b" to m[2]))
    }
    private fun finish(ask: BuildAsk, id: String, more: List<Pair<String, String>>): Args? {
        more.forEach { (k, l) -> ask.small(k, l) }
        val out = Args().put("calculator", id)
        return if (ask.t.only(Rest.NOISE) && ask.done(out)) out.put("inputs", Json.of(ask.inputs)) else null
    }

    /** «Área de un círculo de 2 metros de diámetro» (the rest of the areas are level_area's). */
    fun circle(text: String): Args? {
        val t = Rest(text)
        t.take("(?:area|superficie|metros cuadrados) (?:de|del|tiene) (?:un |el )?circulo") ?: return null
        val m = t.take("(?:de |con )?$L de (diametro|radio)") ?: return null
        if (!t.only(Rest.NOISE)) return null
        val (v, u) = Measures.length(m[1]) ?: return null
        val d = if (m[2] == "radio") v * 2 else v
        return Args().put("calculator", "area").put("inputs", Json.of(mapOf("shape" to "circle", "diameter" to if (u.isEmpty()) d else "${Measures.plain(d)} $u")))
            .apply { if (u.isNotEmpty()) put("unit", if (u in BuildAsk.METRIC) "m" else "ft") }
    }

    private val roomDirs = mapOf("arriba" to "up", "abajo" to "down", "derecha" to "right", "izquierda" to "left")
    private const val ROOM = "cuarto|habitacion|sala|cocina|dormitorio|recamara|bano|local|oficina|terreno|patio"

    /** `level_room`: «cuarto: derecha 4 metros, arriba 3, izquierda 4: ¿qué superficie tiene?», with the ceiling if it is said. */
    fun room(raw: String): Args? {
        if (raw.length > 400) return null
        val t = Rest(Measures.read(raw, join = true))
        if (t.take(ROOM) == null) return null
        val ceiling = t.take("(?:(?:con|y) )?(?:(?:el|un) )?techo (?:(?:a|de) )?(?:una altura de )?$L")?.get(1)
        val noise = Rest.NOISE + setOf("superficie", "area", "metros", "cuadrados", "perimetro", "volumen", "hacia", "luego", "despues", "pared", "paredes", "camina", "ve", "tamano")
        val words = t.words().filter { it !in noise }
        // Each wall is a direction and a length, always in the same order.
        val walls = words.chunked(2).map { p ->
            if (p.size < 2) return null
            val (dir, l) = if (p[0] in roomDirs) p[0] to p[1] else p[1] to p[0]
            (roomDirs[dir] ?: return null) to (Measures.length(l) ?: return null)
        }
        if (walls.size !in 2..40 || words.indices.map { words[it] in roomDirs }.chunked(2).distinct().size != 1) return null
        val height = ceiling?.let { Measures.length(it)!! }
        val all = walls.map { it.second } + listOfNotNull(height)
        val units = all.map { it.second }.filter { it.isNotEmpty() }.distinct()
        if (units.size > 1 && all.any { it.second.isEmpty() }) return null
        fun say(l: Pair<Double, String>): Any { val u = l.second.ifEmpty { units.firstOrNull().orEmpty() }; return if (u.isEmpty()) l.first else "${Measures.plain(l.first)} $u" }
        return Args().put("walls", Json.of(walls.map { (d, l) -> mapOf("direction" to d, "length" to say(l)) })).apply {
            height?.let { put("ceiling_height", say(it)) }
            if (units.isNotEmpty()) put("unit", if (units.all { it in BuildAsk.METRIC }) "m" else "ft")
        }
    }
}
