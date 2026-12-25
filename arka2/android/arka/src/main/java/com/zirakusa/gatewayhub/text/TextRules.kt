package com.zirakusa.gatewayhub.text

import java.math.BigDecimal

/**
 * The first engine: plain rules for what they can do without a model, today lists of amounts («3 Papas», «1 libra de
 * pavo más»). Lines of the same thing in the same unit are added up («3 Papas» + «1 papa más» = «4 unidades de papa»);
 * a different unit is never mixed in («1 pavo» and «1 libra de pavo» stay apart). Nothing is added that wasn't written,
 * apart from the sums and a heading. Spanish only. Pure.
 */
object TextRules {
    data class Result(val text: String, val sums: Set<String>)

    internal data class Line(val amount: BigDecimal, val decimal: Char?, val unit: TextUnits.Unit?, val noun: String, val extra: Boolean)

    private val listMark = Regex("^\\s*(?:[-*•☐☑]|\\d{1,3}[.)])\\s+")
    private val amountFirst = Regex("^(\\d{1,5}(?:[.,]\\d{1,3})?)\\s+(.+)$")
    private val word = Regex("[\\p{L}]+")
    private val extras = setOf("más", "mas", "adicional", "adicionales", "extra")

    fun applies(r: TextRequest) = r.language == "es" && when (r.operation) {
        TextOperation.ORGANIZE, TextOperation.IMPROVE -> true
        TextOperation.REWRITE -> r.style != TextStyle.NEUTRAL
        else -> false
    }

    /** The new text, or null when the rules don't cover this text (a model will). */
    fun transform(r: TextRequest): Result? {
        if (!applies(r)) return null
        val lines = r.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val parsed = lines.map(::line)
        val title = lines.firstOrNull()?.takeIf { parsed.first() == null }?.trimEnd(':', ' ')
        val items = (if (title != null) parsed.drop(1) else parsed)
        if (items.size < 2 || items.any { it == null }) return null
        return render(items.filterNotNull(), title, r.style, r.listMarker)
    }

    internal fun line(text: String): Line? {
        val m = amountFirst.matchEntire(text.replace(listMark, "").trim()) ?: return null
        val (number, rest) = m.destructured
        var words = rest.trim().trimEnd('.', ',', ';').split(Regex("\\s+"))
        val named = TextUnits.of(words.first())
        if (named != null) words = words.drop(1).let { if (it.firstOrNull()?.lowercase() == "de") it.drop(1) else it }
        val extra = words.isNotEmpty() && words.last().lowercase() in extras
        if (extra) words = words.dropLast(1)
        if (words.isEmpty() || words.size > 4 || words.any { !word.matches(it) } || words.any { it.lowercase() in extras }) return null
        val unit = named?.takeIf { it.singular != "unidad" }                 // «3 unidades de papa» = «3 papas»
        val decimal = number.firstOrNull { it == '.' || it == ',' }
        return Line(BigDecimal(number.replace(',', '.')), decimal, unit, words.joinToString(" "), extra)
    }

    private fun render(items: List<Line>, title: String?, style: TextStyle, marker: String): Result {
        val lowered = items.map { it.noun }.filter { it == it.lowercase() }.map(TextUnits::key).toSet()
        val keys = items.map { TextUnits.key(it.noun) }.distinct()
        val sums = mutableSetOf<String>()
        val out = mutableListOf<String>()
        when (style) {
            TextStyle.TECHNICAL -> out += title ?: "Lista de compras"
            TextStyle.COLLOQUIAL -> out += "${title ?: "Lo que hay que comprar"}:"
            TextStyle.NEUTRAL -> title?.let { out += "$it:" }
        }
        for (key in keys) {
            val same = items.filter { TextUnits.key(it.noun) == key }
            val groups = same.groupBy { it.unit?.singular }.values
            val written = same.map { it.noun }.let { nouns -> nouns.firstOrNull { it == it.lowercase() } ?: nouns.first() }
            val noun = if (key in lowered) written.lowercase() else written
            for (group in groups) {
                val amount = group.fold(BigDecimal.ZERO) { a, l -> a + l.amount }.stripTrailingZeros()
                val shown = amount.toPlainString().replace('.', group.firstNotNullOfOrNull { it.decimal } ?: ',')
                if (group.size > 1) sums += shown
                // «más» on a line of its own: more of something already listed in another unit.
                val extra = group.size == 1 && group.single().extra
                out += marker + phrase(shown, amount, group.first().unit, noun, extra, style)
            }
        }
        return Result(out.joinToString("\n"), sums)
    }

    private fun phrase(shown: String, amount: BigDecimal, unit: TextUnits.Unit?, noun: String, extra: Boolean, style: TextStyle): String {
        val one = amount.compareTo(BigDecimal.ONE) == 0
        // A name with capitals («Coca Cola») is written as it is, never put in the singular or plural.
        val proper = noun != noun.lowercase()
        val singular = if (proper) noun else TextUnits.singular(noun)
        val plural = if (proper || noun != singular) noun else TextUnits.plural(singular)
        if (style == TextStyle.TECHNICAL) {
            val more = if (extra) (if (one) " adicional" else " adicionales") else ""
            return when {
                unit != null -> "$shown ${if (one) unit.singular else unit.plural}$more de $singular."
                one -> "$shown $singular$more."
                else -> "$shown unidades$more de $singular."
            }
        }
        val more = if (extra) " más" else ""
        return when {
            unit != null -> "$shown ${if (one) unit.singular else unit.plural}$more de $noun"
            else -> "$shown ${if (one) singular else plural}$more"
        }
    }
}
