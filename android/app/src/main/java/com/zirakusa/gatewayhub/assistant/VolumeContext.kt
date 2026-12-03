package com.zirakusa.gatewayhub.assistant

/**
 * Who a volume order is for. Stone and Stone Video both play through the phone's media volume, so what changes is the
 * target that is named, shown and kept on the map:
 * a) music with a volume («pon música al 50 %», «pon despacito al 50 %») is Música (Stone);
 * b) a volume alone («volumen al 50 %», «50 % de volumen») goes to the player sounding now, Stone or Stone Video;
 * c) with nothing playing it is the phone's, Sistema. Pure.
 */
internal object VolumeContext {
    private val music = setOf(Action.PLAY_MUSIC, Action.PLAY_RECOMMENDED, Action.MEDIA)

    /** The category of [c]'s volume ([playing]: «stone», «video» or null), or null when it carries none. */
    fun target(c: Command, playing: String?): String? = when {
        c.action == Action.VOLUME -> when (playing) {
            "stone" -> Categories.MUSICA
            "video" -> Categories.VIDEO
            else -> Categories.SISTEMA
        }
        c["volume"] == null && c["volume_step"] == null -> null
        c.action in music -> Categories.MUSICA
        else -> Categories.SISTEMA
    }

    /** Whether to ask which player sounds (only a volume alone needs it). */
    fun needsPlayer(c: Command) = c.action == Action.VOLUME
}
