package com.zirakusa.gatewayhub.assistant

import java.text.Normalizer

/** Names in a call: words the recognizer can mistake for a contact, and the name said when Lucía asks for one. */
internal object PhoneSpeech {
    private val fragments = Regex("^(?:(?:a |al |y )?(?:qr|q r|hacia|cuelga|colgar|cuelgue|cuelgale|y|a|al))$")

    fun missingName(name: String): Boolean = name.isBlank() || fragments.matches(Words.normalize(name))

    fun answerName(text: String): String? {
        val candidate = text.trim().trimEnd('.', '!', '?', ',')
        if (missingName(candidate) || Confirmation.callAnswer(candidate) != null) return null
        return candidate.takeIf { it.length <= 60 && it.matches(Regex("""[\p{L}\d+ .'-]+""")) }
    }

    private val nameMarks = Regex("""[\p{M}]+""")
    private val nameSpaces = Regex("""\s+""")

    private fun nameKey(name: String) = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD)
        .replace(nameMarks, "").replace(nameSpaces, " ").trim()

    private fun knownName(names: List<String>, said: String): String? {
        val key = nameKey(said)
        if (key.isBlank()) return null
        return names.firstOrNull { it == key } ?: names.filter { it.startsWith("$key ") }.singleOrNull()
    }

    /** The name said when Lucía asked «¿a quién llamo?»: a contact, or a name that is not an order; else nothing. */
    fun contactName(said: String, contacts: List<String>): String {
        val name = answerName(said) ?: return ""
        val names = contacts.map(::nameKey).distinct()
        return when {
            knownName(names, name) != null -> name
            Parser.parse(name).action == Action.UNKNOWN -> name
            else -> ""
        }
    }
}
