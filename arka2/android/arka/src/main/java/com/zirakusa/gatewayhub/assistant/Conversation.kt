package com.zirakusa.gatewayhub.assistant

/**
 * What Lucía remembers of the conversation, so a person can change their mind as they would with anyone:
 * - «mejor no», «el anterior», «déjalo como estaba», «deshaz eso»: the last change she made (volume, brightness, torch)
 *   is undone, only right after it ([WINDOW_MS]); otherwise those words keep their own meaning («anterior»: the
 *   previous song, «deshaz el último cambio»: Stone's tags).
 * - «cuánto es 8 por 7, no perdón, mejor en vez de 7, 78»: the order is corrected in the same sentence.
 * - «en vez de 7, 78» or «no, perdón, en lugar de Ana, Luis» just after an order: that order again, corrected.
 * Pure.
 */
internal object Conversation {
    /** How long after a change «mejor no» still undoes it. */
    const val WINDOW_MS = 120_000L
    /** Changes remembered, newest last: «mejor no» twice goes back twice. */
    const val MAX_CHANGES = 5

    private val undo = Regex(
        "^(?:no )?(?:no )?(?:perdon |perdona )?(?:" +
            "mejor no(?: (?:el |la |al |lo )?anterior| como estaba| lo hagas)?|mejor (?:el |la |al |lo )?anterior|mejor como estaba|" +
            "(?:el |la |al |lo )?anterior|como estaba|como antes|" +
            "(?:vuelve|regresa|devuelve|vuelvelo|regresalo|devuelvelo|dejalo|deja|ponlo|pon) (?:(?:a |al |a la |a lo |lo )?(?:anterior|como estaba|como antes)|(?:el|la) anterior)|" +
            "deshaz(?:lo| eso| lo ultimo| el ultimo cambio| ese cambio)?|deshacer|cancela eso|anula eso|no me gusta|no asi no" +
            ")$")

    /** Whether [t] (normalized) undoes the last change; only asked while one can be undone. */
    fun undoes(t: String): Boolean = undo.matches(t)

    /** «[…] no, perdón, mejor en vez de X, Y» / «en lugar de X pon Y»: the words before it, and X and Y. */
    private val marker = Regex(
        "(?i)(^|[\\s,.;]+)(?:no[\\s,.;]+)?(?:perd[oó]n(?:a)?[\\s,.;]+|digo[\\s,.;]+|me equivoqu[eé][\\s,.;]+)?(?:mejor[\\s,.;]+)?" +
            "en (?:vez|lugar) de\\s+(?:(?:el|la|los|las)\\s+)?([^,;]+?)(?:\\s*[,;]\\s*|\\s+(?:pon|ponle|di|por|que sea|sea)\\s+|\\s+)(.+?)[\\s.!?¡¿]*$")

    /**
     * [said] corrected, or null when it corrects nothing: within the sentence, or else [previous] (the order just before)
     * with X replaced by Y. X must be in what is corrected (a whole word or number), or nothing changes.
     */
    fun correct(said: String, previous: String?): String? {
        val m = marker.find(said) ?: return null
        val before = said.substring(0, m.range.first).trim().trimEnd(',', ';', '.').trim()
        val (wrong, right) = m.groupValues[2].trim() to m.groupValues[3].trim()
        if (wrong.isEmpty() || right.isEmpty()) return null
        val target = before.ifEmpty { previous?.trim().orEmpty() }
        return replaceLast(target, wrong, right)
    }

    /** [text] with the last [wrong] (a whole word or number, any case and accents) as [right]; null when it isn't there. */
    private fun replaceLast(text: String, wrong: String, right: String): String? {
        if (text.isBlank()) return null
        val word = Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(plain(wrong)) + "(?![\\p{L}\\p{N}])")
        val hit = word.findAll(plain(text)).lastOrNull() ?: return null
        return text.replaceRange(hit.range, right)
    }

    /** Without accents, same length, so a match maps back onto the original. */
    private fun plain(text: String) = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").takeIf { it.length == text.length } ?: text
}
