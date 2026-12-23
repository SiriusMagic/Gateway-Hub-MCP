package com.zirakusa.gatewayhub.assistant

import kotlin.math.tan

/**
 * EMT bending said aloud → Herramientas' `level_emt_bend`: a route («12 pulgadas abajo, 30 a la derecha y 14 arriba») or one
 * of its presets (stub, offset, saddles, back to back). Everything said has to be understood: a phrase with a loose number,
 * a size EMT doesn't have or units that can be read two ways is not an order, so no mark ever comes from a guess. What the
 * tool needs and was not said goes as «_open» (see [BuildSpeech.bend]), and the answer never gives a number that depends on it. Pure.
 */
internal object EmtOrder {
    private const val L = Measures.LEN

    fun read(raw: String): Args? {
        if (raw.length > 400 || !EmtWords.hint.containsMatchIn(raw.lowercase())) return null
        val t = Rest(Measures.read(raw, join = true))
        val size = EmtWords.size(t)
        val out = Args()
        if (!size.isNullOrEmpty()) out.put("size", size)
        val end = t.take("(?:(?:midiendo|marcando|medido|medidas|marcas?|marcar) )?desde (?:el )?(?:final|otro extremo|ultimo tramo|otro lado|extremo final)") != null
        if (end) out.put("measure_from", "end")
        t.take("(?:midiendo|medido|medidas|medida) (?:al|por el|por) (eje|centro|interior|dentro|dorso|exterior|fuera)")?.let {
            out.put("reference", when (it[1]) { "eje", "centro" -> "axis"; "interior", "dentro" -> "inner"; else -> "back" }) }
        // About a tube: it is said, or it is bent, marked or cut.
        val about = size != null || t.has("dobl\\w*|marc\\w+|cort\\w+|stub")
        val found = when {
            t.has("espalda con espalda|back to back") -> backToBack(t, out)
            t.has("silla|montura|saddle") -> saddle(t, out, end)
            t.has("desvio|offset|bayoneta") -> offset(t, out, end, about)
            t.has("stub|subida|bajada") || t.has("(?:curva|codo|doblez|un|una|hago|marco) (?:de |a )?90(?:deg)? (?:de|a) $L") -> if (about) stub(t, out, end) else null
            about -> route(t, out)
            else -> null
        }
        return found?.takeIf { t.only(EmtWords.NOISE) }
    }

    /**
     * What was said, in one unit: a plain number is inches, or takes the inches, centimetres or millimetres said for the others
     * (these two go as «_taken», to be said in the answer). Next to metres, feet, yards or two units it can be read two ways: null.
     */
    private fun lengths(said: List<String>, out: Args): List<Any>? {
        val all = said.map { Measures.length(it) ?: return null }
        val units = all.map { it.second }.filter { it.isNotEmpty() }.distinct()
        val bare = all.filter { it.second.isEmpty() }.map { Measures.plain(it.first).replace('.', ',') }.distinct()
        if (bare.isNotEmpty() && (units.size > 1 || units.any { it == "ft" || it == "yd" || it == "m" })) return null
        val metric = mapOf("cm" to "centímetros", "mm" to "milímetros")[units.firstOrNull()]
        if (bare.isNotEmpty() && metric != null) out.put("_taken", (if (bare.size == 1) bare[0] else bare.dropLast(1).joinToString("; ") + " y " + bare.last()) + " como $metric")
        return all.map { (v, u) -> val unit = u.ifEmpty { units.firstOrNull() ?: "in" }; if (unit == "in") v else "${Measures.plain(v)} $unit" }
    }
    private fun inches(v: Any): Double = if (v is Double) v else v.toString().split(' ').let { (n, u) ->
        n.toDouble() * when (u) { "ft" -> 12.0; "yd" -> 36.0; "cm" -> 1 / 2.54; "mm" -> 1 / 25.4; else -> 1 / 0.0254 } }

    /** Legs in order, each a length and a direction in either order; «a 45 grados» right after a leg bends only that much. */
    private fun route(t: Rest, out: Args): Args? {
        val joints = setOf(";", "y", "luego", "despues", "entonces")
        val words = t.words().filter { it !in EmtWords.NOISE || it in joints }
        class Leg(val dir: String, val length: String, var turn: Double? = null)
        val legs = mutableListOf<Leg>()
        var i = 0
        while (i < words.size) {
            val w = words[i]; val next = words.getOrNull(i + 1)
            when {
                w in joints -> { i++; continue }
                Measures.length(w) != null && next in EmtWords.dirs -> legs += Leg(EmtWords.dirs.getValue(next!!), w)
                w in EmtWords.dirs && next != null && Measures.length(next) != null -> legs += Leg(EmtWords.dirs.getValue(w), next)
                else -> return null
            }
            i += 2
            words.getOrNull(i)?.takeIf { it.endsWith("deg") }?.let { legs.last().turn = it.removeSuffix("deg").toDouble(); i++ }
        }
        // The first leg is not bent towards anything; a single one is a straight tube.
        if (legs.size !in 2..20 || legs.first().turn != null) return null
        val lengths = lengths(legs.map { it.length }, out) ?: return null
        out.put("route", Json.of(legs.mapIndexed { k, leg -> buildMap { put("direction", leg.dir); put("length", lengths[k]); leg.turn?.let { put("turn_degrees", it) } } }))
        legs.forEach { l -> t.take(Regex.escape(l.length)); l.turn?.let { a -> t.take(Regex.escape(Measures.plain(a)) + "deg") } }
        EmtWords.dirs.keys.forEach { d -> while (t.take(d) != null) Unit }
        return out
    }

    /** The preset with its lengths read together (one unit); [numbers] are the angle and the like. */
    private fun preset(out: Args, type: String, said: Map<String, String>, numbers: Map<String, Double> = emptyMap(), extra: (List<Any>) -> Map<String, Any> = { emptyMap() }): Args? {
        val lengths = lengths(said.values.toList(), out) ?: return null
        return out.put("preset", Json.of(mapOf<String, Any>("type" to type) + said.keys.zip(lengths) + numbers + extra(lengths)))
    }

    private fun stub(t: Rest, out: Args, end: Boolean): Args? {
        t.take("(?:de |a )?90deg")
        val height = (t.take("(?:stub up|stub|subida|bajada)(?: ; )?(?: de| a)? $L(?: de alto| de altura)?") ?: t.take("(?:90 )(?:de|a) $L") ?: t.take("(?:curva|codo|doblez|un|una) ; (?:de|a) $L"))?.get(1) ?: return null
        val rest = t.take("(?:y |con |por |mas )*(?:el resto de |resto de |otras |otros )?$L(?: de resto| de largo| del otro lado| horizontal| horizontales| mas| de tramo)?")?.get(1)
        if (rest != null) return preset(out, "stub_90", mapOf("height" to height, "distance" to rest))
        // From the other end the mark depends on the rest of the tube.
        if (end) return null
        out.put("_open", "rest")
        return preset(out, "stub_90", mapOf("height" to height)) { mapOf("distance" to "60 in") }
    }

    private fun angle(t: Rest, out: Args): Map<String, Double> =
        (t.take("(?:(?:a|de|con|en) )?(?:(?:un |el )?angulos? de |curvas de |dobleces de )?(${Measures.N})deg")?.get(1))?.let { mapOf("angle" to it.toDouble()) }
            ?: emptyMap<String, Double>().also { out.put("_angle", "30") }
    private const val END = "(?:extremo|punta|borde|orilla|principio|inicio|obstaculo|centro)"
    private fun distance(t: Rest) = (t.take("(?:y )?a $L (?:del|de la|desde el|desde la) $END(?: del (?:obstaculo|tubo))?") ?: t.take("(?:y )?a ($L)(?<=[a-z])"))?.get(1)

    /** Without a distance: far enough for the bends to fit; only what does not depend on it is said. */
    private fun placed(type: String, t: Rest, out: Args, end: Boolean, height: String, width: String? = null): Args? {
        val angle = angle(t, out)
        if (angle.isEmpty() && type == "saddle_3") out.put("_angle", "45")
        val at = distance(t)
        val after = t.take("(?:con |y |dejando )?$L (?:de tubo )?despues")?.get(1)
        val said = buildMap { put("height", height); width?.let { put("width", it) }; at?.let { put("distance", it) }; after?.let { put("after", it) } }
        if (at != null) { if (after == null) out.put("_after", "12"); return preset(out, type, said, angle) }
        if (end) return null
        out.put("_open", "distance")
        val half = Math.toRadians((angle["angle"] ?: if (type == "saddle_3") 45.0 else 30.0) / if (type == "saddle_3") 2 else 1)
        return preset(out, type, said, angle) { l ->
            val along = inches(l[0]) / tan(half.coerceIn(0.05, 1.4)) + if (width != null) inches(l[1]) / 2 else 0.0
            mapOf("distance" to Measures.plain(along + 40) + " in")
        }
    }

    private fun offset(t: Rest, out: Args, end: Boolean, about: Boolean): Args? {
        val angled = t.has("${Measures.N}deg")
        if (!about && !angled) return null
        val height = Regex("(?<= )(?:desvio|offset|bayoneta)(?: (?:a|de|con) ${Measures.N}deg)?(?: (?:de|a))? $L").find(t.text)?.groupValues?.get(1) ?: return null
        val a = placedHeight(t, height)
        t.take("desvio|offset|bayoneta")
        return if (a) placed("offset", t, out, end, height) else null
    }
    private fun placedHeight(t: Rest, height: String) = t.take("(?:de |a )?${Regex.escape(height)}(?: de alto| de altura)?") != null

    private fun saddle(t: Rest, out: Args, end: Boolean): Args? {
        val points = t.take("(?:silla|montura|saddle) (?:de )?(3|4)(?: (?:puntos|curvas|dobleces))?")?.get(1) ?: return null
        val width = t.take("(?:y |con |por )?$L de ancho")?.get(1) ?: t.take("(?:y |con |por )?(?:un )?ancho de $L")?.get(1)
        val angleFree = Regex("(?<= )(?:(?:para|sobre) (?:un |el )?obstaculo )?(?:de|con) $L(?: de alto| de altura)?(?= )").find(t.text) ?: return null
        t.take(Regex.escape(angleFree.value))
        if ((points == "4") != (width != null)) return null
        return placed("saddle_$points", t, out, end, angleFree.groupValues[1], width)
    }

    private fun backToBack(t: Rest, out: Args): Args? {
        val between = t.take("(?:espalda con espalda|back to back) (?:de|a) $L(?: de separacion)?")?.get(1) ?: return null
        val m = t.take("(?:con )?(?:subidas|stubs|lados) de $L(?: y (?:de )?$L)?") ?: return null
        return preset(out, "back_to_back", mapOf("height" to m[1], "distance" to between, "width" to m[2].ifEmpty { m[1] }))
    }
}
