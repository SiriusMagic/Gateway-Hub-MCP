package com.zirakusa.gatewayhub.assistant

/**
 * Music and video apps outside the family, named at the end of an order: «reproduce música en Spotify», «pon Bad Bunny en
 * Spotify», «pon un video de gatos en YouTube», «música en YouTube Music». They are reached with Android's own orders (the
 * same ones Google's assistant uses), no account and no internet of Arka's: «reproducir desde búsqueda»
 * (MEDIA_PLAY_FROM_SEARCH) for Spotify and YouTube Music, and «buscar» (ACTION_SEARCH) for YouTube, which shows the results.
 * Pure: normalized text in, a [Command] out.
 */
object OutsidePlayers {
    /** [plays]: it starts playing by itself; otherwise the search is shown and the person picks. */
    enum class Player(val label: String, val pkg: String, val plays: Boolean) {
        SPOTIFY("Spotify", "com.spotify.music", true),
        YOUTUBE_MUSIC("YouTube Music", "com.google.android.apps.youtube.music", true),
        YOUTUBE("YouTube", "com.google.android.youtube", false);
    }

    private const val NAMES = "(spotify|espotifai|spoti|youtube music|youtube musica|yutub music|yt music|youtube|yutub|yutu)"
    private val where = Regex("^(.+?) (?:en|por|con|desde|de)(?: el| la)?(?: app| aplicacion)?(?: de)? $NAMES$")
    private val verb = Regex("^(?:reproduce|reproducir|reproduceme|pon|ponme|poner|ponte|coloca|colocame|toca|tocame|escuchar|escucha|" +
        "quiero escuchar|quiero oir|play|dale play a|busca|buscar|buscame|ver|mira|mirar|quiero ver|muestrame)(?: (.+))?$")
    /** «música», «un video de», «la canción»: what the order is, not what to look for. */
    private val filler = Regex("^(?:(?:algo de|un poco de|la|el|las|los|una|un|mi|mis) )?(?:musica|canciones|cancion|algo|videos|video|tema|temas|playlist|lista)(?: (?:de|del))?(?: |$)")

    fun player(name: String): Player? = when (name) {
        "spotify", "espotifai", "spoti" -> Player.SPOTIFY
        "youtube music", "youtube musica", "yutub music", "yt music" -> Player.YOUTUBE_MUSIC
        "youtube", "yutub", "yutu" -> Player.YOUTUBE
        else -> null
    }

    /** [t] is already normalized ([Words.normalize]). Null when no outside player is named. */
    fun parse(t: String): Command? {
        val m = where.matchEntire(t) ?: return null
        val p = player(m.groupValues[2]) ?: return null
        val v = verb.matchEntire(m.groupValues[1].trim()) ?: return null
        var query = v.groupValues[1].trim()
        repeat(2) { query = query.replace(filler, "").trim() }
        return Command(Action.PLAY_MUSIC, buildMap {
            put("player", p.name)
            if (query.isNotEmpty()) put("query", query)
        }, origin = Origin.PERSON)
    }
}
