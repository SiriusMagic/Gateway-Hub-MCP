package com.zirakusa.gatewayhub.text

import java.text.Normalizer

/** Units of measure and simple Spanish singular/plural, for [TextRules] and [TextIntegrity]. Pure. */
object TextUnits {
    data class Unit(val singular: String, val plural: String)

    private val units = listOf(
        Unit("unidad", "unidades"), Unit("libra", "libras"), Unit("kilo", "kilos"), Unit("kilogramo", "kilogramos"),
        Unit("gramo", "gramos"), Unit("litro", "litros"), Unit("mililitro", "mililitros"), Unit("onza", "onzas"),
        Unit("docena", "docenas"), Unit("paquete", "paquetes"), Unit("caja", "cajas"), Unit("botella", "botellas"),
        Unit("lata", "latas"), Unit("funda", "fundas"), Unit("bolsa", "bolsas"), Unit("taza", "tazas"),
        Unit("cucharada", "cucharadas"), Unit("cucharadita", "cucharaditas"), Unit("metro", "metros"),
        Unit("centímetro", "centímetros"), Unit("galón", "galones"), Unit("cartón", "cartones"), Unit("atado", "atados"),
        Unit("racimo", "racimos"), Unit("mano", "manos"), Unit("tarro", "tarros"), Unit("frasco", "frascos"),
    )
    private val short = mapOf(
        "lb" to "libra", "lbs" to "libra", "kg" to "kilo", "kgs" to "kilo", "g" to "gramo", "gr" to "gramo", "l" to "litro",
        "lt" to "litro", "ml" to "mililitro", "oz" to "onza", "m" to "metro", "cm" to "centímetro", "gal" to "galón",
        "u" to "unidad", "und" to "unidad", "uds" to "unidad",
    )

    /** The unit a word names («Libras», «lb.»), or null. */
    fun of(word: String): Unit? {
        val w = word.lowercase().trimEnd('.')
        val name = short[w] ?: w
        return units.firstOrNull { plain(it.singular) == plain(name) || plain(it.plural) == plain(name) }
    }

    /** Every unit named in [text], by its singular, so a model's answer can be checked to keep them. */
    fun named(text: String): Set<String> =
        Regex("\\d\\s*([\\p{L}.]+)").findAll(text).mapNotNull { of(it.groupValues[1])?.singular }.toSet()

    /** Words compared without case or accents, last word in the singular: «Papas» and «papa» are the same thing. */
    fun key(noun: String): String = plain(singular(noun.lowercase()))

    fun singular(noun: String): String {
        val words = noun.split(' ')
        val last = words.last()
        val lower = last.lowercase()
        val one = when {
            lower.length <= 3 -> last
            lower.endsWith("ones") -> last.dropLast(4) + "ón"
            lower.endsWith("ces") -> last.dropLast(3) + "z"
            lower.endsWith("es") && lower[lower.length - 3] in "lnrdj" -> last.dropLast(2)
            lower.endsWith("s") && !lower.endsWith("ss") -> last.dropLast(1)
            else -> last
        }
        return (words.dropLast(1) + one).joinToString(" ")
    }

    fun plural(noun: String): String {
        val words = noun.split(' ')
        val last = words.last()
        val lower = last.lowercase()
        val many = when {
            lower.endsWith("s") -> last
            lower.endsWith("ón") -> last.dropLast(2) + "ones"
            lower.endsWith("z") -> last.dropLast(1) + "ces"
            lower.last() in "aeiouáéó" -> last + "s"
            else -> last + "es"
        }
        return (words.dropLast(1) + many).joinToString(" ")
    }

    fun plain(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
}
