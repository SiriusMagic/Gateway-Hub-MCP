package com.zirakusa.gatewayhub.asistente

import com.zirakusa.gatewayhub.Idioma.t
import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.Command
import com.zirakusa.gatewayhub.assistant.SkillEffects
import com.zirakusa.gatewayhub.assistant.SkillWords
import com.zirakusa.gatewayhub.assistant.Skills

/**
 * Qué se puede hacer solo con lo que oye el micrófono y qué pide además un toque en el panel. Lo oído puede no ser la
 * persona: una web o un vídeo también hablan. Falla cerrado: lo que no está aquí como inofensivo, pregunta. Puro.
 */
internal object ReglaDelPanel {
    /** Null: se hace ya, o la orden trae su propia pregunta (que en el panel también se contesta tocando). */
    fun pregunta(c: Command): String? = when (c.action) {
        in LIBRES -> null
        // Con el nombre dicho pregunta ella misma «¿Llamo a Ana?»; «marca el…» abre el marcador sin preguntar.
        Action.CALL -> if (c["dial_only"] == "1") t("¿Abro el teléfono con ${c["who"].orEmpty()} marcado?", "Open the phone with ${c["who"].orEmpty()} dialled?") else null
        Action.MESSAGE -> c["text"]?.let { t("¿Escribo a ${c["who"].orEmpty()}: «$it»?", "Write to ${c["who"].orEmpty()}: “$it”?") }
            ?: t("¿Escribo a ${c["who"].orEmpty()}?", "Write to ${c["who"].orEmpty()}?")
        Action.ANSWER -> t("¿Contesto la llamada?", "Answer the call?")
        Action.HANG_UP -> t("¿Cuelgo la llamada?", "Hang up the call?")
        Action.WEB_SEARCH -> c["query"]?.takeIf { it.isNotBlank() }?.let { t("¿Busco «$it» en el navegador? Sale a internet.", "Search “$it” in the browser? It goes to the internet.") }
        Action.REMEMBER -> t("¿Guardo en la memoria: «${c["fact"].orEmpty()}»?", "Save to memory: “${c["fact"].orEmpty()}”?")
        Action.TOOL -> herramienta(c)
        else -> t("¿Lo hago?", "Do it?")
    }

    private fun herramienta(c: Command): String? {
        if (c["follow"] != null) return null
        val tool = c["tool"].orEmpty()
        val skill = Skills.byTool(tool)
        if (tool in SkillEffects.READS || tool in ESCRIBEN_SIN_PELIGRO || skill?.confirm != null) return null
        aMano(tool, c)?.let { return it }
        val datos = c.slots.filterKeys { it.substringBefore(':') in setOf("arg", "num", "bool", "dbl") && !it.substringAfter(':').startsWith("_") }.values.joinToString(", ")
        val que = skill?.let { if (com.zirakusa.gatewayhub.Idioma.ingles) SkillWords.nombre(tool) ?: it.label else it.label } ?: tool
        return "¿".takeIf { !com.zirakusa.gatewayhub.Idioma.ingles }.orEmpty() + que + (if (datos.isEmpty()) "" else ": $datos") + "?"
    }

    /** Las que con «nombre: datos» no se entenderían. */
    private fun aMano(tool: String, c: Command): String? {
        val quien = c["arg:name"].orEmpty()
        return when (tool) {
            "clock_alarm_enable" -> c["arg:time"].orEmpty().let { if (c["bool:enabled"] == "true") t("¿Enciendo la alarma de las $it?", "Turn on the $it alarm?") else t("¿Apago la alarma de las $it?", "Turn off the $it alarm?") }
            "walkie_calls_from" -> when (c["arg:who"]) {
                "favorites" -> t("¿Dejo que en el walkie solo te llamen tus favoritos?", "Let only your favourites call you over the walkie?")
                "nobody" -> t("¿Hago que nadie te pueda llamar por el walkie?", "Stop everyone from calling you over the walkie?")
                "everyone" -> t("¿Dejo que cualquiera te llame por el walkie?", "Let anyone call you over the walkie?")
                else -> null
            }
            "walkie_contact" -> c["arg:alias"]?.let { t("¿Llamo «$it» a $quien en el walkie?", "Name $quien “$it” in the walkie?") }
                ?: t("¿Pongo a $quien como favorito en el walkie?", "Make $quien a favourite in the walkie?")
            "walkie_hangup" -> t("¿Cuelgo el walkie?", "End the walkie call?")
            "walkie_link" -> t("¿Miro a qué distancia está en el walkie?", "Check the distance in the walkie?")
            else -> null
        }
    }

    /** Leen, abren algo que se ve, o se deshacen al momento. */
    val LIBRES = setOf(
        Action.PLAY_MUSIC, Action.PLAY_RECOMMENDED, Action.MEDIA, Action.ALARM, Action.TIMER, Action.CALL_SPEAKER, Action.WEATHER, Action.AGENDA,
        Action.TODAY, Action.TIME, Action.DATE, Action.PHOTO, Action.SCAN, Action.SPEED, Action.COUNT, Action.VOLUME, Action.NOTE, Action.TORCH,
        Action.SCREEN_OFF, Action.SCREENSHOT, Action.BRIGHTNESS, Action.SECURITY, Action.ARKA_PAGE, Action.UNDO, Action.OPEN, Action.CLOSE,
        Action.CHAT, Action.CALCULATE, Action.PHONE_MCP, Action.UNKNOWN,
    )

    /**
     * Herramientas que cambian algo sin consecuencias: ni borran, ni salen del teléfono, ni avisan a nadie. No están a
     * propósito: apagar una alarma, el walkie-talkie, traer la copia de Stone Lite y buscar letras en internet.
     */
    val ESCRIBEN_SIN_PELIGRO = setOf(
        "appearance_set_accent", "appearance_set_theme", "calendar_event_create", "camera_flash", "camera_settings_set", "camera_timer",
        "compass_route", "compass_route_between", "compass_route_to", "equalizer_set_enabled", "equalizer_set_preset", "files_create_folder",
        "folders_create", "launcher_card_set", "launcher_dock_add", "level_ar_tape", "level_calibration", "library_hide", "library_lyrics",
        "library_rescan", "library_show_hidden", "library_sort", "notes_pin", "notes_update", "player_play_song", "player_queue_next",
        "player_seek", "player_set_favorite", "player_set_repeat", "player_set_shuffle", "player_set_shuffle_off", "player_set_speed",
        "player_sleep_timer", "player_sleep_timer_extend", "player_sleep_timer_off", "player_unfavorite", "playlist_add_songs",
        "playlist_create", "playlist_play", "qr_create", "settings_set_audio_mode", "settings_set_transitions", "settings_set_volume_leveling", "tasks_complete",
        "tasks_create", "together_sound", "video_play", "video_set_brightness", "video_set_orientation", "video_set_scale", "video_shuffle",
    )
}
