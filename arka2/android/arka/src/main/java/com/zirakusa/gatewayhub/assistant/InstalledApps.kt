package com.zirakusa.gatewayhub.assistant

/**
 * Any app on the phone's home screen, found by the name a person says («abre Spotify», «abre tik tok», «abre el
 * guasap»): the family apps are in [Catalog]; this is for the rest (YouTube, TikTok, WhatsApp…). Pure: the phone gives
 * the list of launcher icons (label and package), this picks one. Spaces, accents and case don't matter.
 */
object InstalledApps {
    data class Entry(val label: String, val pkg: String)

    /** What people say for a few common apps, as their spoken name sounds. */
    private val spoken = mapOf(
        "guasap" to "whatsapp", "wasap" to "whatsapp", "wasa" to "whatsapp", "whats" to "whatsapp", "wsp" to "whatsapp",
        "yutub" to "youtube", "yutu" to "youtube", "yt" to "youtube", "tictoc" to "tiktok", "tiktoc" to "tiktok",
        "feisbuk" to "facebook", "face" to "facebook", "fb" to "facebook", "ig" to "instagram", "insta" to "instagram",
        "espotifai" to "spotify", "spoti" to "spotify", "mapas" to "maps", "netflis" to "netflix", "telegran" to "telegram",
    )

    /** A name an API or a person may give: letters, digits and a few signs, never a package or a path. */
    private val allowed = Regex("^[\\p{L}\\p{N} &'+!-]{1,60}$")

    fun valid(name: String) = allowed.matches(name.trim())

    /** The name as compared: lowercase, no accents, only letters and digits. */
    fun key(text: String): String = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").filter { it.isLetterOrDigit() }

    /** The app the person means, or null when none fits. An exact name first, then the shortest that starts with it. */
    fun best(name: String, apps: List<Entry>): Entry? {
        if (!valid(name)) return null
        val said = key(name.trim().lowercase().replace(Regex("^(?:(?:la|el) )?(?:app|aplicacion|aplicación)(?: de| del)? "), ""))
            .let { spoken[it] ?: it }
        if (said.isEmpty()) return null
        val keyed = apps.map { key(it.label) to it }.filter { it.first.isNotEmpty() }
        return keyed.firstOrNull { it.first == said }?.second
            ?: keyed.filter { it.first.startsWith(said) && said.length >= 3 }.minByOrNull { it.first.length }?.second
            ?: keyed.filter { said.length >= 4 && it.first.contains(said) }.minByOrNull { it.first.length }?.second
    }
}
