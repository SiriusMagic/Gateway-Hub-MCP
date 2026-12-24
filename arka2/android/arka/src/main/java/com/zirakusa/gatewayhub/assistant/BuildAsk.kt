package com.zirakusa.gatewayhub.assistant

/** The calculator's inputs as they are found in the phrase. */
internal class BuildAsk(val t: Rest) {
    /** Whole-metre lengths, and small sizes (read in cm or inches when no unit is said), as Herramientas reads them. */
    enum class Kind { LONG, SMALL }

    val inputs = LinkedHashMap<String, Any>()
    private val lengths = mutableListOf<Triple<String, String, Kind>>()
    fun length(key: String, kind: Kind, p: String): Boolean = t.take(p)?.drop(1)?.firstOrNull { it.isNotEmpty() }?.let { lengths += Triple(key, it, kind) } != null
    /** «4 por 3 por 10 cm»: as many as [keys]. */
    fun dims(keys: List<String>, kinds: List<Kind>): Boolean {
        val m = t.take("(?:de |a )?" + List(keys.size) { Measures.LEN }.joinToString(" (?:por|x) ")) ?: return false
        keys.forEachIndexed { i, k -> lengths += Triple(k, m[i + 1], kinds[i]) }
        return true
    }
    fun small(key: String, l: String) { lengths += Triple(key, l, Kind.SMALL) }
    fun put(key: String, value: String?) = (value != null).also { if (it) inputs[key] = value!!.let { v -> if (v == "un" || v == "una") "1" else v } }
    fun number(key: String, p: String) = put(key, t.take(p)?.drop(1)?.firstOrNull { it.isNotEmpty() })
    fun waste() = number("waste", "(?:(?:con|y|mas) )?(?:(?:un|el) )?(${Measures.N})pct (?:de |para )?(?:desperdicio|merma|sobrante)")

    /** The lengths with their units; null when one could be read two ways. The unit system goes to [out] once any unit was said. */
    fun done(out: Args): Boolean {
        val read = lengths.map { (k, l, kind) -> Measures.length(l)!!.let { (v, u) -> Quad(k, v, u, kind) } }
        val said = read.map { it.unit }.filter { it.isNotEmpty() }
        val inMetres = said.any { it in METRIC }; val inFeet = said.any { it !in METRIC }
        read.forEachIndexed { i, q ->
            if (q.unit.isEmpty()) {
                if (inMetres && inFeet) return false
                val before = read.take(i).filter { it.kind == q.kind && it.unit.isNotEmpty() }
                val next = read.drop(i + 1).firstOrNull { it.kind == q.kind && it.unit.isNotEmpty() }
                when {
                    // «4 por 3 metros»: the unit said last is for all of them.
                    before.isEmpty() && next != null -> q.unit = next.unit
                    // «5 metros por 90»: centimetres surely, but not said.
                    q.kind == Kind.LONG && inMetres && before.isNotEmpty() && q.value >= 30 -> return false
                    // «2 metros por 90»: only when the plain unit of the rest is the one that was said, or cannot be.
                    before.any { it.unit != (if (inMetres) if (q.kind == Kind.LONG) "m" else "cm" else if (q.kind == Kind.LONG) "ft" else "in") } &&
                        !(q.kind == Kind.SMALL && q.value >= 10) -> return false
                }
            }
            inputs[q.key] = if (q.unit.isEmpty()) q.value else "${Measures.plain(q.value)} ${q.unit}"
        }
        if (said.isNotEmpty() && !(inMetres && inFeet)) out.put("unit", if (inMetres) "m" else "ft")
        return true
    }
    private class Quad(val key: String, val value: Double, var unit: String, val kind: Kind)

    companion object { val METRIC = setOf("m", "cm", "mm") }
}
