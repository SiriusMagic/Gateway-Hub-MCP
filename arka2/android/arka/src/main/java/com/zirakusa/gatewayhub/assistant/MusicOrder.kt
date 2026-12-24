package com.zirakusa.gatewayhub.assistant

/** Pull modifiers out of an explicit music order without normalizing the title sent to Stone. */
internal object MusicOrder {
    private val prefix = Regex(
        """^(?:(?:reproduce|reproducir|pon|ponme|coloca|colócame|colocame|toca|escuchar|quiero escuchar|play)(?: algo de| un poco de)?(?: la)? (?:m[uú]sica|canciones|una canci[oó]n|algo)(?: de(?=\s))?|m[uú]sica)(?=\s|$)""",
        RegexOption.IGNORE_CASE
    )
    private val named = Regex(
        """^(?:pon|ponme|reproduce|reproducir|toca|quiero escuchar) (?:la |una |esta )?(?:canci[oó]n|pista|tema)(?=\s)""",
        RegexOption.IGNORE_CASE
    )
    private val background = Regex(
        """(?<!\S)(?:en segundo plano|de fondo|en el fondo|sin abrir(?: la app| la aplicaci[oó]n| stone)?|sin salir de aqu[ií])(?=\s|$)""",
        RegexOption.IGNORE_CASE
    )
    private val equalizer = Regex(
        """(?<!\S)(?:(?:y|con)\s+)?(?:el\s+)?ecualizador\s+(activo|activado|encendido|inactivo|desactivado|apagado)(?=\s|$)""",
        RegexOption.IGNORE_CASE
    )
    private const val NUMBER = """(?:\d{1,3}|[a-záéíóú]+(?: y [a-záéíóú]+)?)"""
    private const val PERCENT = """(?:%|por\s*ciento)"""
    private val volume = Regex(
        """(?<!\S)(?:(?:y |con )?(?:(?:sube|baja|ajusta|pon) )?(?:el )?volumen(?: (?:a|al|en|de|hasta))? (?:la |el )?$NUMBER(?: ?$PERCENT)?|(?:a|al|con|y) $NUMBER ?$PERCENT(?: (?:del?|el|de el) volumen)?|\d{1,3} ?$PERCENT(?: (?:del?|el|de el) volumen)?|a todo volumen)(?=\s|$)""",
        RegexOption.IGNORE_CASE
    )
    private val recommended = setOf("recomendada", "recomendado", "recomendaciones", "mix del dia", "mezcla del dia")

    private val bare = Regex("""^(?:pon|ponme|reproduce|reproducir)\s+(?!pausa\b|volumen\b|el volumen\b|una alarma\b|un temporizador\b|en marcha\b)""", RegexOption.IGNORE_CASE)
    private val finalPercent = Regex("""\s+(?:a|al|con)\s+$NUMBER\s*$PERCENT$""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): Command? {
        val explicit = parse(raw, prefix) ?: parse(raw, named)
        if (explicit?.get("query") != null) return explicit
        if (explicit != null) return null
        val clean = raw.trim().trimEnd('.', '!', '?')
        if (!finalPercent.containsMatchIn(clean)) return null
        return parse(clean, bare)?.takeIf { it["query"] != null && it["volume"] != null }
    }

    private fun parse(raw: String, openingPattern: Regex): Command? {
        val clean = raw.trim().trim('¿', '¡', '?', '!', '.')
        val text = clean
        val opening = openingPattern.find(text) ?: return null
        var rest = text.substring(opening.range.last + 1).trim()
        val slots = mutableMapOf<String, String>()
        background.find(rest)?.let {
            slots["background"] = "1"
            rest = rest.removeRange(it.range).trim()
        }
        equalizer.find(rest)?.let {
            slots["equalizer"] = if (it.groupValues[1].lowercase() in setOf("activo", "activado", "encendido")) "1" else "0"
            rest = rest.removeRange(it.range).trim()
        }
        volume.findAll(rest).firstOrNull { candidate ->
            val (change, remainder) = Volume.take(Words.normalize(candidate.value))
            if (change is Volume.Change.To && remainder.isEmpty()) {
                slots["volume"] = change.percent.toString()
                true
            } else false
        }?.let { rest = rest.removeRange(it.range).trim() }
        if (opening.value.equals("música", true) || opening.value.equals("musica", true)) {
            if ("background" !in slots) return null
        }
        rest = rest.trim(' ', ',')
        if (Words.normalize(rest) in recommended) return null
        if (rest.isNotBlank()) {
            slots["query"] = rest
            if (opening.value.endsWith(" de", ignoreCase = true)) slots["artist_search"] = "1"
        }
        return Command(Action.PLAY_MUSIC, slots, origin = Origin.PERSON)
    }
}
