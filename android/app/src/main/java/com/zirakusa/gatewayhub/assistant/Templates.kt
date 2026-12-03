package com.zirakusa.gatewayhub.assistant

import java.text.Normalizer

/**
 * Rule templates with variables: «llama a {contacto}» matches «llama a Kuri» and «Llama a José» alike and gives
 * contacto = «Kuri» / «José», taken from what was said (its accents and capitals kept), so the order the rules run is
 * «llama a José» and the contact is looked up as usual, never a fixed name. Only [NAMES] exist; each at most once. Pure.
 */
internal object Templates {
    const val CONTACT = "contacto"
    const val BODY = "cuerpo"
    val NAMES = setOf(CONTACT, BODY)
    private val SLOT = Regex("\\{([a-z]+)\\}")
    /** What a variable stands for when the rules check a template («llama a {contacto}» is read as «llama a Luis»). */
    private val SAMPLE = mapOf(CONTACT to "Luis", BODY to "llego tarde")

    /** The variables in [text], in order (unknown ones too, so they can be refused). */
    fun slots(text: String): List<String> = SLOT.findAll(text).map { it.groupValues[1] }.toList()

    fun has(text: String) = SLOT.containsMatchIn(text)

    /** Only known variables, each once. */
    fun wellFormed(text: String): Boolean = slots(text).let { s -> s.all { it in NAMES } && s.size == s.toSet().size }

    /** [text] with each variable replaced by a sample value, for the rules to read. */
    fun sample(text: String) = fill(text, SAMPLE)

    /** [text] without its variables, to check the rest (letters, no markup). */
    fun literal(text: String) = SLOT.replace(text, " ")

    fun fill(template: String, values: Map<String, String>) = SLOT.replace(template) { m -> values[m.groupValues[1]] ?: m.value }

    /** Lowercase, without accents, punctuation as spaces: the same length as [text], so positions carry over. */
    private fun fold(text: String) = buildString(text.length) {
        for (c in text) {
            val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
            append(if (c == 'ñ' || c == 'Ñ') 'ñ' else if (base.isLetterOrDigit()) base.lowercaseChar() else ' ')
        }
    }

    /** The values of [template]'s variables in [said], or null when it doesn't say it. */
    fun match(template: String, said: String): Map<String, String>? {
        if (!has(template)) return null
        val names = mutableListOf<String>()
        val pattern = buildString {
            append("^\\s*")
            var last = 0
            val pieces = mutableListOf<String>()
            for (m in SLOT.findAll(template)) {
                pieces += words(template.substring(last, m.range.first))
                pieces += "(.+?)"
                names += m.groupValues[1]
                last = m.range.last + 1
            }
            pieces += words(template.substring(last))
            append(pieces.filter { it.isNotEmpty() }.joinToString("\\s+"))
            append("\\s*$")
        }
        val found = Regex(pattern).find(fold(said)) ?: return null
        val values = names.mapIndexed { i, name ->
            val range = found.groups[i + 1]?.range ?: return null
            name to said.substring(range).trim().trim('.', '!', '?', '¡', '¿', ',', ';', ':').trim()
        }
        return if (values.any { it.second.isEmpty() || it.second.none(Char::isLetterOrDigit) }) null else values.toMap()
    }

    private fun words(literal: String) = fold(literal).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        .joinToString("\\s+") { Regex.escape(it) }

    /**
     * [said] with each value of [values] put back as its variable («échale un timbrazo a Kuri», contacto = Kuri →
     * «échale un timbrazo a {contacto}»), only for [allowed] variables and only where the value is said as such.
     */
    fun templatize(said: String, values: Map<String, String>, allowed: Set<String>): String {
        var out = said
        for ((name, value) in values) {
            if (name !in allowed || value.isBlank()) continue
            val folded = fold(out)
            val wanted = fold(value).trim()
            if (wanted.isEmpty()) continue
            val at = Regex("(^|\\s)" + Regex.escape(wanted) + "(\\s|$)").find(folded) ?: continue
            val start = at.range.first + at.groupValues[1].length
            out = out.substring(0, start) + "{$name}" + out.substring(start + wanted.length)
        }
        return out
    }
}
