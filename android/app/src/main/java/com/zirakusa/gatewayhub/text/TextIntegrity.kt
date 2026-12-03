package com.zirakusa.gatewayhub.text

/**
 * What every answer must keep before it reaches the app, whichever engine wrote it: no numbers that weren't there (a sum
 * the rules made is declared), every amount and unit still there (unless it's a summary), every `{marker}` intact, and
 * not empty or runaway. A failed check is the engine's failure, never shown to the person. Pure.
 */
object TextIntegrity {
    enum class Problem { EMPTY, TOO_LONG, NEW_NUMBER, LOST_NUMBER, LOST_UNIT, LOST_MARKER }

    private val number = Regex("\\d+(?:[.,]\\d+)?")
    private val marker = Regex("\\{[\\p{L}_]{1,30}\\}")
    /** «1. », «2) » at the start of a line are list numbers, not amounts. */
    private val listNumber = Regex("(?m)^\\s*\\d{1,3}[.)]\\s+")

    fun numbers(text: String): Set<String> =
        number.findAll(text.replace(listNumber, "")).map { normal(it.value) }.toSet()

    /** «1,50», «1.5» → «1.5»; «10» stays «10». */
    private fun normal(n: String): String {
        val dot = n.replace(',', '.')
        return if ('.' in dot) dot.trimEnd('0').trimEnd('.') else dot.trimStart('0').ifEmpty { "0" }
    }

    fun check(r: TextRequest, output: String, sums: Set<String> = emptySet()): Problem? {
        if (output.isBlank()) return Problem.EMPTY
        val limit = when (r.operation) {
            TextOperation.EXPAND, TextOperation.CUSTOM -> r.text.length * 4 + 1_500
            else -> r.text.length * 2 + 600
        }
        if (output.length > minOf(limit, TextRequest.MAX_TEXT * 2)) return Problem.TOO_LONG
        val before = numbers(r.text)
        val after = numbers(output)
        val made = sums.map(::normal).toSet()
        if (r.preserveQuantities && (after - before - made).isNotEmpty()) return Problem.NEW_NUMBER
        val keepsAll = r.operation != TextOperation.SUMMARIZE
        // An amount added into a sum («3» + «1» → «4») is still kept.
        if (keepsAll && r.preserveQuantities && made.isEmpty() && (before - after).isNotEmpty()) return Problem.LOST_NUMBER
        if (keepsAll && r.preserveUnits && (TextUnits.named(r.text) - TextUnits.named(output)).isNotEmpty()) return Problem.LOST_UNIT
        if (marker.findAll(r.text).map { it.value }.toSet().any { it !in output }) return Problem.LOST_MARKER
        return null
    }
}
