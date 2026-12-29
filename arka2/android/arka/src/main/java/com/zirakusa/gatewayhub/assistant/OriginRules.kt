package com.zirakusa.gatewayhub.assistant

/**
 * What a model may not do alone ([Origin.MODEL]): it is shown to the person, word for word, and runs only after «sí».
 * Fails closed: an action or a family tool runs without asking only when it is listed here as harmless (it only reads,
 * or it is undone at once). Every skill must be in [SkillEffects.READS] or [SkillEffects.WRITES] (`OriginTest` goes
 * over all of them). Pure.
 */
internal object OriginRules {
    fun question(c: Command): String? {
        if (c.origin != Origin.MODEL) return null
        return when (c.action) {
            Action.REMEMBER -> "El modelo quiere guardar en tu memoria: «${c["fact"].orEmpty()}». ¿Lo guardo?"
            Action.ANSWER -> "El modelo quiere contestar la llamada. ¿La contesto?"
            Action.HANG_UP -> "El modelo quiere colgar la llamada. ¿La cuelgo?"
            Action.NOTE -> "El modelo quiere guardar una nota: «${c["text"].orEmpty()}». ¿La guardo?"
            Action.ALARM -> "El modelo quiere poner una alarma" + time(c) + ". ¿La pongo?"
            Action.CALL, Action.CALL_SPEAKER -> "El modelo quiere llamar a ${c["who"].orEmpty()}. ¿Llamo?"
            Action.MESSAGE -> "El modelo quiere mandar a ${c["who"].orEmpty()}: «${c["text"].orEmpty()}». ¿Lo mando?"
            Action.VOLUME -> "El modelo quiere poner el volumen" + volume(c) + ". ¿Lo cambio?"
            Action.SCREENSHOT -> "El modelo quiere hacer una captura de pantalla. ¿La hago?"
            Action.UNDO -> "El modelo quiere deshacer el último cambio. ¿Lo deshago?"
            Action.CLOSE -> "El modelo quiere cerrar ${c["app"].orEmpty()}. ¿La cierro?"
            Action.WEB_SEARCH -> "El modelo quiere buscar en internet: «${c["query"].orEmpty()}». ¿Lo busco?"
            Action.PHOTO, Action.SPEED, Action.PHONE_MCP -> "El modelo propone: ${c.action.name.lowercase()}" + args(c) + ". ¿Lo hago?"
            // Music carrying a volume asks for the volume, already worked out.
            Action.PLAY_MUSIC, Action.PLAY_RECOMMENDED, Action.MEDIA ->
                if (c["volume"] != null || c["volume_step"] != null) "El modelo quiere poner música" + volume(c) + ". ¿La pongo?" else null
            Action.TOOL -> {
                val tool = c["tool"] ?: return "El modelo propone una herramienta sin nombre. ¿La uso?"
                val skill = Skills.byTool(tool)
                when {
                    tool in SkillEffects.READS -> null
                    // A skill with its own question asks anyway, with its own words.
                    skill?.confirm != null -> null
                    else -> "El modelo propone: ${skill?.label ?: tool}" + args(c) + ". ¿Lo hago?"
                }
            }
            // Harmless, read-only or undone at once (each with its reason in [HARMLESS]).
            Action.TIMER, Action.TORCH, Action.BRIGHTNESS, Action.SCREEN_OFF, Action.OPEN, Action.SCAN, Action.ARKA_PAGE,
            Action.WEATHER, Action.AGENDA, Action.TODAY, Action.TIME, Action.DATE, Action.COUNT, Action.SECURITY,
            Action.CHAT, Action.CALCULATE, Action.UNKNOWN -> null
        }
    }

    /** Why each action a model may run alone is harmless. */
    val HARMLESS = mapOf(
        Action.TIMER to "un temporizador se ve y se cancela al momento", Action.TORCH to "se apaga con un toque (y «deshaz»)",
        Action.BRIGHTNESS to "se vuelve atrás con «deshaz»", Action.SCREEN_OFF to "la pantalla se enciende con el botón",
        Action.OPEN to "abrir una app no cambia nada", Action.SCAN to "solo abre el escáner", Action.ARKA_PAGE to "solo abre una página de Arka",
        Action.PLAY_MUSIC to "la música se para con un toque", Action.PLAY_RECOMMENDED to "la música se para con un toque",
        Action.MEDIA to "pausa/siguiente se deshacen con un toque",
        Action.WEATHER to "solo lee", Action.AGENDA to "solo lee", Action.TODAY to "solo lee", Action.TIME to "solo lee",
        Action.DATE to "solo lee", Action.COUNT to "solo cuenta en pantalla", Action.SECURITY to "solo abre la página",
        Action.CHAT to "solo contesta", Action.CALCULATE to "solo calcula", Action.UNKNOWN to "no hace nada",
    )

    private fun time(c: Command) = c.int("hour")?.let { h -> " a las %d:%02d".format(h, c.int("minute") ?: 0) }.orEmpty()

    private fun volume(c: Command): String {
        val where = c["target"]?.let { " en $it" }.orEmpty()
        return c.int("volume")?.let { " al $it %$where" }
            ?: c["volume_step"]?.let { (if (it == "up") " un paso más alto" else " un paso más bajo") + where } ?: where
    }

    private fun args(c: Command): String = c.slots.filterKeys { it.substringBefore(':') in setOf("arg", "num", "bool", "dbl", "json") }
        .entries.joinToString(", ") { "${it.key.substringAfter(':')}: ${it.value}" }.let { if (it.isEmpty()) "" else " ($it)" }
}

/**
 * Every family tool Lucía knows, by what it does to the phone. [READS] only read (a model may run them alone); [WRITES]
 * change, create, delete, play, send, measure the network or open something outside: a model's order asks first. A
 * tool in neither list is a writer (and `OriginTest` fails until it is listed).
 */
internal object SkillEffects {
    val READS = setOf(
        "bench_checks", "bench_device", "bench_status",
        "calc_cable_history", "calc_cable_meters", "calc_cable_profiles", "calc_convert_currency", "calc_convert_units", "calc_currencies",
        "calc_evaluate", "calc_history", "calc_led_resistor", "calc_percent", "calc_power", "calc_sqrt", "calc_units", "calc_voltage_drop",
        "calendar_day", "calendar_events", "calendar_holidays", "camera_recent", "camera_settings", "clock_alarms", "clock_next_alarm",
        "clock_world_time", "compass_heading", "compass_level", "compass_location", "compass_points", "compass_rock", "compass_rocks", "compass_turn", "contacts_birthdays", "contacts_favorites",
        "contacts_search", "files_list", "files_recent", "files_search", "files_storage", "focus_now", "focus_progress", "focus_routines", "gallery_albums", "gallery_by_date",
        "gallery_recent", "gallery_search", "gallery_stats", "gigas_balance", "ventas_code", "ventas_today", "ventas_debts", "ventas_report", "ventas_online", "launcher_apps", "launcher_cards", "launcher_dock", "launcher_today",
        "level_area", "level_build_calc", "level_distance", "level_emt_bend", "level_emt_route", "level_emt_routes", "level_lab_events", "level_lab_status", "level_machine_check", "level_materials",
        "level_measurements", "level_physics", "level_plan", "level_project", "level_projects", "level_reading", "level_room", "library_browse", "library_favorites",
        "library_formats", "library_hidden_list", "library_stats", "stone_troubleshoot", "together_status", "network_channel_health", "network_latency", "network_motion",
        "network_signal", "network_speed_history", "network_status", "network_wifi_nearby", "notes_folders", "notes_get", "notes_list",
        "notes_search", "phone_calls", "phone_missed", "player_queue", "player_state", "playlist_list", "playlist_songs", "qr_history",
        "rec_get", "rec_list", "rec_transcript", "sms_messages", "sms_search", "sms_threads", "sms_unread", "tasks_list",
        "video_library_stats", "video_search", "video_state", "video_together_status", "walkie_history", "walkie_messages", "walkie_status",
        "weather_forecast", "weather_now", "weather_places", "weather_search",
    )
    val WRITES = setOf(
        "appearance_set_accent", "appearance_set_theme", "backup_import_lite", "calc_cable_profile_save", "calc_history_clear", "calendar_event_create",
        "calendar_event_delete", "calendar_event_move", "camera_capture", "camera_flash", "camera_settings_set", "camera_timer", "clock_alarm_delete",
        "clock_alarm_enable", "compass_route", "compass_route_between", "compass_route_to", "contacts_create", "contacts_favorite",
        "equalizer_set_enabled", "equalizer_set_preset", "files_create_folder", "files_rename", "files_trash", "focus_control", "folders_create",
        "launcher_card_set", "launcher_dock_add", "launcher_dock_remove", "level_ar_tape", "level_calibration", "library_hide",
        "library_lyrics", "library_rescan", "library_show_hidden", "library_sort", "metadata_fetch_lyrics", "metadata_undo",
        "metadata_update", "network_latency_test", "network_speed_test", "notes_delete", "notes_move", "notes_pin", "notes_update",
        "player_play_song", "player_queue_clear", "player_queue_next", "player_seek", "player_set_favorite", "player_set_repeat",
        "player_set_shuffle", "player_set_shuffle_off", "player_set_speed", "player_sleep_timer", "player_sleep_timer_extend",
        "player_sleep_timer_off", "player_unfavorite", "playlist_add_songs", "playlist_create", "playlist_delete", "playlist_play",
        "playlist_remove_songs", "playlist_rename", "qr_create", "rec_rename", "rec_transcribe", "settings_set_audio_mode",
        "settings_set_transitions", "settings_set_volume_leveling", "tasks_complete", "tasks_create", "tasks_delete", "together_everyone_adds",
        "together_leave", "together_sound", "together_start", "video_play", "video_set_brightness",
        "video_set_orientation", "video_set_scale", "video_shuffle", "video_together_leave", "video_together_start", "walkie_call", "walkie_calls_from", "walkie_channel",
        "walkie_contact", "walkie_forget", "walkie_hangup", "walkie_link", "walkie_send", "weather_place_remove",
    )
}
