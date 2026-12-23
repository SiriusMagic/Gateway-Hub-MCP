package com.zirakusa.gatewayhub.assistant

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer

/** A list or an object of a tool's arguments, already written as JSON (plain text, so the rules stay without Android). */
class Json private constructor(val text: String) {
    override fun toString() = text
    companion object {
        fun of(value: Any): Json = Json(write(value))
        private fun write(v: Any?): String = when (v) {
            is Map<*, *> -> v.entries.joinToString(",", "{", "}") { "${write(it.key.toString())}:${write(it.value)}" }
            is List<*> -> v.joinToString(",", "[", "]") { write(it) }
            is Double -> Measures.plain(v)
            is Number, is Boolean -> v.toString()
            else -> "\"" + v.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
    }
}

/**
 * Measures as people say them on a job, turned into one token each: «12 y 3/8 pulgadas», «doce pulgadas y media», «12½"» →
 * «12.375in», «12.5in»; «30 grados» → «30deg»; «10 %» → «10pct»; «15 amperios» → «15amp»; a plain number stays as it is.
 * The rest is [Words.normalize]d; a comma, colon or full stop that is not a decimal is « ; ». Pure.
 */
object Measures {
    const val N = "\\d+(?:\\.\\d+)?"
    /** One length token, with or without its unit (group 1). */
    const val LEN = "($N(?:in|ft|yd|mm|cm|m)?)(?![\\w./])"
    private val token = Regex("^($N)(in|ft|yd|mm|cm|m)?$")
    private fun r(p: String) = Regex(p)

    /** A length token as number and unit («» when none was said). */
    fun length(t: String): Pair<Double, String>? = token.find(t)?.let { it.groupValues[1].toDouble() to it.groupValues[2] }
    fun plain(v: Double): String = BigDecimal(v).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    private val glyphs = mapOf("½" to "1/2", "¼" to "1/4", "¾" to "3/4", "⅛" to "1/8", "⅜" to "3/8", "⅝" to "5/8", "⅞" to "7/8")
    private val ones = listOf("un[oa]?", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve")
    private val tens = listOf("treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa")
    private val twenties = listOf("veintiun[oa]?", "veintidos", "veintitres", "veinticuatro", "veinticinco", "veintiseis", "veintisiete", "veintiocho", "veintinueve")
    private val hundreds = listOf("(?:cien|ciento)", "doscient[oa]s", "trescient[oa]s", "cuatrocient[oa]s", "quinient[oa]s", "seiscient[oa]s", "setecient[oa]s", "ochocient[oa]s", "novecient[oa]s")
    private val tensAndOnes = r("\\b(${tens.joinToString("|")}) y (${ones.joinToString("|")})\\b(?! (?:cuartos?|octavos?|dieciseisavos?)\\b)")

    private const val FRACTION = "(?:\\d{1,2}/\\d{1,2}|[13] cuartos?|cuarto|media|medio|(?:un|[1357]) octavos?|(?:un|\\d{1,2}) dieciseisavos?)"
    private const val INCH = "pulgadas?|pulgs?|inch(?:es)?|in"
    private val units = listOf("(?:$INCH)" to "in", "(?:centimetros?|cms?)" to "cm", "(?:milimetros?|mms?)" to "mm", "(?:metros?|mts?|m)" to "m",
        "(?:pies?|ft)" to "ft", "(?:yardas?|yd)" to "yd")
    private val others = listOf("(?:metros? cuadrados?|m2|m²)" to "m2", "(?:pies? cuadrados?|ft2|ft²)" to "ft2", "grados?" to "deg", "(?:por ciento|porciento)" to "pct",
        "(?:amperios?|amperes?|amps?)" to "amp", "(?:voltios?|volts?|v)" to "volt", "(?:vatios?|watts?|w)" to "watt", "(?:ohmios?|ohms?)" to "ohm")
    private val asUnit = others.map { (w, u) -> r("(?<![\\w./])($N) ?$w(?= |$)") to u } + units.map { (w, u) -> r("(?<![\\w./])($N) ?$w(?= |$)") to u }
    private val anyUnit = units.joinToString("|", "(?:", ")") { it.first }

    /** «3/8», «1 cuarto», «media», «5 octavos» → its value; null when it is not a proper fraction of a tape («1/0» is a wire). */
    private fun fraction(f: String): Double? {
        Regex("^(\\d+)/(\\d+)$").find(f)?.let { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            return if (b in setOf(2, 3, 4, 8, 16, 32, 64) && a in 1 until b) a.toDouble() / b else null
        }
        val n = f.substringBefore(' ').let { if (it == "un") 1 else it.toIntOrNull() ?: 1 }
        return when { f.startsWith("medi") -> 0.5; f.contains("cuarto") -> n / 4.0; f.contains("octavo") -> n / 8.0; else -> n / 16.0 }.takeIf { it < 1 }
    }
    private fun plus(m: MatchResult, whole: Double, f: String, after: String) = fraction(f)?.let { plain(whole + it) + after } ?: m.value

    private val halves = listOf<Pair<Regex, (MatchResult) -> String>>(
        // «12 pulgadas y media», «5 pies y medio», «pulgada y cuarto».
        r("(?<![\\d./])($N) ($anyUnit) y ($FRACTION)(?= |$)") to { m -> plus(m, m.groupValues[1].toDouble(), m.groupValues[3], " " + m.groupValues[2]) },
        r("(?<![\\d./])(?:\\buna? )?\\b(pulgada|pie|metro) y ($FRACTION)(?= |$)") to { m -> plus(m, 1.0, m.groupValues[2], " " + m.groupValues[1]) },
        // «12 y 3/8», «12 3/8», «doce y media».
        r("(?<![\\d./])(\\d+) (?:y|con) ($FRACTION)(?= |$)") to { m -> plus(m, m.groupValues[1].toDouble(), m.groupValues[2], "") },
        r("(?<![\\d./])(\\d+) (\\d{1,2}/\\d{1,2})(?= |$)") to { m -> plus(m, m.groupValues[1].toDouble(), m.groupValues[2], "") },
        // «media pulgada», «3/4 de pulgada», «un cuarto de pulgada».
        r("(?<![\\d./])(?<!\\w)($FRACTION) (?:de )?(pulgadas?|pie|metro)(?= |$)") to { m -> plus(m, 0.0, m.groupValues[1], " " + m.groupValues[2]) },
        r("(?<![\\d./])(\\d{1,2}/\\d{1,2}|3 cuartos|(?:un|[1357]) octavos?)(?= |$)") to { m -> plus(m, 0.0, m.groupValues[1], "") },
        r("\\buna? (pulgada|pie|metro|yarda)(?= |$)") to { m -> "1 " + m.groupValues[1] },
        // «un cuarto» left over is a room.
        r("(?<![\\d./])1 cuarto(?= |$)") to { "un cuarto" },
    )

    /** [join]: «5 pies 7 pulgadas» and «1 metro 20 centímetros» are one length (not in a slab: «3 metros y 10 centímetros» are two). */
    fun read(raw: String, join: Boolean = false): String {
        var t = Normalizer.normalize(raw.lowercase().replace('×', 'x').let { s -> glyphs.entries.fold(s) { a, (k, v) -> a.replace(k, " $v ") } }
            .replace(r("[°º]"), " grados "), Normalizer.Form.NFD).replace(r("\\p{M}+"), "")
        t = t.replace(r("(?<=\\d) ?(?:''|[\"″”])"), " pulgadas ").replace(r("(?<=\\d) ?['′’]"), " pies ").replace("%", " porciento ").replace(r("\\bpor ciento\\b"), "porciento")
            .replace(r("(?<=\\d) ?x ?(?=\\d)|(?<=\\w) x (?=\\d)"), " por ")
            .replace(r("(?<=\\d)[.,](?=\\d)"), "§").replace(r("[.,;:\\n]"), " ¶ ").replace(r("[«»“”‘’\"'¿?¡!()]"), " ").replace(r("\\s+"), " ")
        t = t.replace(tensAndOnes) { m -> "${30 + 10 * tens.indexOf(m.groupValues[1]) + 1 + ones.indexOfFirst { Regex(it).matches(m.groupValues[2]) }}" }
        twenties.forEachIndexed { i, w -> t = t.replace(r("\\b$w\\b"), "${21 + i}") }
        t = Words.normalize(t).replace('§', '.')
        hundreds.forEachIndexed { i, w -> t = t.replace(r("\\b$w(?: (\\d{1,2})(?![\\d./]))?(?= |$)")) { m -> "${100 * (i + 1) + (m.groupValues[1].toIntOrNull() ?: 0)}" } }
        t = t.replace(r("(?<![\\d./])(\\d+) (?:coma|punto) (\\d+)(?= |$)"), "$1.$2")
        halves.forEach { (p, to) -> t = t.replace(p, to) }
        asUnit.forEach { (p, u) -> t = t.replace(p, "$1$u") }
        if (join) {
            t = t.replace(r("($N)ft (?:y |con )?($N)in(?= |$)")) { m -> plain(m.groupValues[1].toDouble() * 12 + m.groupValues[2].toDouble()) + "in" }
                .replace(r("($N)m (?:y |con )?($N)cm(?= |$)")) { m -> plain(m.groupValues[1].toDouble() + m.groupValues[2].toDouble() / 100) + "m" }
        }
        return t.replace("¶", ";").replace(r("\\s+"), " ").trim()
    }
}

/** What is left of a phrase as its pieces are recognized: at the end only words that add nothing may remain, never a number. */
internal class Rest(text: String) {
    var text = " $text "; private set
    fun has(p: String) = Regex("(?<=[ ])(?:$p)(?=[ ])").containsMatchIn(text)
    /** Takes the first [p] (whole words) out; its groups, or null. */
    fun take(p: String): List<String>? {
        val m = Regex("(?<=[ ])(?:$p)(?=[ ])").find(text) ?: return null
        text = text.replaceRange(m.range, ";"); return m.groupValues
    }
    fun words() = text.split(' ').filter { it.isNotEmpty() }
    fun only(noise: Set<String>) = words().all { it in noise }
    companion object {
        /** Courtesy, questions and joints. */
        val NOISE = (";|y|e|o|a|al|de|del|la|el|las|los|en|con|para|por|un|una|que|cual|es|son|me|mi|se|si|lo|como|donde|cuanto|cuanta|cuantos|cuantas|quiero|quisiera|" +
            "saber|dime|decir|dar|dame|da|calcula|calculame|calcular|necesito|necesita|hace|hacen|falta|faltan|haria|haz|hazme|hacer|hago|voy|tengo|hay|sale|salen|" +
            "lleva|llevan|debo|debe|usar|comprar|pedir|poner|entonces|bien|va|van|tiene|mide|este|esta|ese|esa|mocos|lucia|arka|oye").split('|').toSet()
    }
}
