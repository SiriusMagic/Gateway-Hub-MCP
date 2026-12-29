package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.Skills.fixed
import com.zirakusa.gatewayhub.assistant.Skills.one
import com.zirakusa.gatewayhub.assistant.Skills.r
import com.zirakusa.gatewayhub.assistant.Skills.whole

/**
 * Stone's MCP tools as things to say (Música): songs, lists, the queue, speed, equalizer, lyrics, tags, look and sound.
 * What deletes or edits asks first. «Esta canción» is the one playing (looked up with player_state). Pure.
 */
object StoneSkills {
    /** The formats Stone lists by name (LibraryFormats), as said. */
    private const val FORMATS = "mp3|flac|m4a|aac|ogg|opus|wav|wma|alac|aiff|amr|mmpt2|mmpt5|mp4|mkv|webm|avi|mov|3gp"
    private const val SONG = "(?:la )?cancion"
    /** The song playing, for «esta canción». */
    private val CURRENT = Lookup("player_state", "", "title", "_now", "songId", "songId")
    /** A song by what was said (title, artist…): Stone's own search, its best result. */
    private val SEARCH = Lookup("library_search", "results", "title", "song", "id", "songId", with = { mapOf("query" to (it["song"] ?: ""), "limit" to 10) }, first = true)
    /** An item of Ajustes › Archivos ocultos by its title. */
    private val HIDDEN = Lookup("library_hidden_list", "items", "title", "song", "id", "songIds")
    private val LIST = Lookup("playlist_list", "playlists", "name", "list", "id", "playlistId")
    private val fields = mapOf("titulo" to "title", "nombre" to "title", "artista" to "artist", "cantante" to "artist", "album" to "album", "genero" to "genre", "idioma" to "language")
    private val themes = mapOf("oscuro" to "dark", "gris" to "gray", "medianoche" to "midnight", "negro" to "amoled", "cafe" to "coffee", "dorado" to "golden",
        "oceano" to "ocean", "azul" to "ocean", "bosque" to "forest", "verde" to "forest", "vino" to "wine", "violeta" to "violet", "pizarra" to "slate")
    private val accents = mapOf("dorado" to "gold", "amarillo" to "gold", "naranja" to "orange", "azul" to "blue", "turquesa" to "teal", "blanco" to "white",
        "cafe" to "coffee", "verde" to "green", "rojo" to "red", "morado" to "purple", "violeta" to "purple", "rosa" to "pink", "rosado" to "pink")
    private val modes = mapOf("ahorro" to "battery", "bateria" to "battery", "equilibrado" to "balanced", "normal" to "balanced", "cine" to "hifi",
        "alta fidelidad" to "hifi", "dormilon" to "sleepy", "dormir" to "sleepy")
    private val sorts = mapOf("titulo" to "title", "nombre" to "title", "artista" to "artist", "album" to "album", "duracion" to "duration",
        "tamano" to "size", "mas escuchadas" to "mostplayed", "mas escuchada" to "mostplayed", "letra" to "lyrics", "idioma" to "language")
    private val browse = mapOf("artistas" to "artists", "albumes" to "albums", "carpetas" to "folders", "generos" to "genres")
    private fun keyOf(map: Map<String, String>) = map.keys.joinToString("|")

    val all = listOf(
        // Songs and the queue.
        Skill("player_play_song", "stone", "Poner canción", done = "Poniendo «{found}».", lookup = SEARCH,
            read = one("(?:pon|ponme|reproduce|toca|quiero escuchar) $SONG (.+)", "song")),
        Skill("player_queue_next", "stone", "A continuación", done = "«{found}» sonará a continuación.", lookup = SEARCH,
            read = one("(?:pon|agrega|anade|mete) (?:la cancion )?(.+?) (?:despues|a continuacion|luego|en la cola|a la cola|como siguiente)", "song")),
        Skill("player_queue", "stone", "Qué sigue", read = whole("que (?:sigue|viene despues|canciones siguen)", "que hay en la cola", "(?:mi )?cola de reproduccion")),
        Skill("player_queue_clear", "stone", "Vaciar cola", confirm = "¿Vacío la cola? La música se detiene.", done = "Cola vacía.",
            read = whole("(?:vacia|borra|limpia) la cola")),
        Skill("player_seek", "stone", "Ir a un minuto", done = "Listo.") { s, _ ->
            r("(?:ve|ir|salta|pasa|adelanta) (?:al|hasta el) minuto (\\d+)(?: y (\\d+) segundos?)?|(?:ve|salta) a los (\\d+) segundos").find(s.t)?.let { m ->
                val sec = (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0) + (m.groupValues[3].toIntOrNull() ?: 0)
                Args().put("positionSeconds", sec)
            }
        },
        Skill("player_set_speed", "stone", "Velocidad", done = "Velocidad: {_how}.") { s, _ ->
            when {
                r("(?:velocidad|reproduce a velocidad|ponla a velocidad) normal|quita la velocidad").matches(s.t) -> Args().put("speed", 1.0).put("_how", "normal")
                r("(?:mas rapido|acelera|aumenta la velocidad|velocidad rapida)").matches(s.t) -> Args().put("speed", 1.25).put("_how", "más rápida")
                r("(?:mas lento|mas despacio|baja la velocidad|velocidad lenta)").matches(s.t) -> Args().put("speed", 0.75).put("_how", "más lenta")
                r("(?:al doble|a doble velocidad|velocidad doble)").matches(s.t) -> Args().put("speed", 2.0).put("_how", "doble")
                r("(?:a la mitad|a media velocidad)").matches(s.t) -> Args().put("speed", 0.5).put("_how", "la mitad")
                else -> null
            }
        },
        Skill("player_sleep_timer_extend", "stone", "Más minutos", done = "{minutes} minutos más de música.") { s, _ ->
            r("(?:dame|agrega|anade|suma|pon) (\\d+) minutos? mas(?: de musica| al temporizador)?").find(s.t)?.let { Args().put("minutes", it.groupValues[1].toInt()) }
        },
        Skill("player_sleep_timer_off", "stone", "Sin temporizador", "player_sleep_timer", done = "Temporizador de música cancelado.",
            read = fixed({ Args().put("minutes", 0) }, "(?:cancela|quita|apaga) el temporizador de (?:musica|sueno|stone)")),
        Skill("player_unfavorite", "stone", "Ya no me gusta", "player_set_favorite", done = "Quitada de tus favoritos.",
            read = fixed({ Args().put("favorite", false) }, "(?:quita|saca) esta cancion de (?:mis )?favoritos", "ya no me gusta esta cancion")),
        // The library.
        Skill("library_favorites", "stone", "Mis favoritas", read = whole("(?:mis|cuales son mis) (?:canciones )?favoritas")),
        Skill("library_browse", "stone", "Artistas, álbumes…") { s, _ ->
            r("(?:mis|que|cuales son mis) (${keyOf(browse)})(?: tengo)?").find(s.t)?.let { Args().put("kind", browse.getValue(it.groupValues[1])) }
        },
        // Stone 2.0. «¿Cuántos MP3 tengo?» asks the same tool; the format is only for the answer.
        Skill("library_formats", "stone", "Formatos de mi música") { s, _ ->
            if (r("(?:que|cuales son los|cuales) formatos (?:de (?:musica|archivos?|canciones|audio) )?(?:hay|tengo|tiene|son)(?: en)?(?: (?:mi musica|mi biblioteca|stone|mis canciones))?" +
                    "|(?:en )?que formatos? (?:esta|estan) (?:mi musica|mis canciones)").matches(s.t)) Args()
            else r("cuant[oa]s (?:canciones |archivos |pistas )?(?:en |de )?($FORMATS)s? (?:tengo|hay)(?: en (?:mi musica|mi biblioteca|stone))?").find(s.t)?.let { Args().put("_format", it.groupValues[1]) }
        },
        Skill("stone_troubleshoot", "stone", "Por qué no suena", needs = "cause",
            read = fixed({ Args().put("code", "NOT_PLAYABLE") }, "por que no (?:suena|se oye|se escucha|se reproduce) (?:esta|la) cancion", "por que (?:esta|la) cancion no (?:suena|se oye|se escucha|se reproduce)")),
        // Stone asks on its own screen, then for the file, and again before adding: none of that can be done from here.
        Skill("backup_import_lite", "stone", "Traer de Stone Lite",
            confirm = "¿Traigo tus listas de Stone Lite? Abre Stone: ahí te pide permiso y la copia que guardaste en Stone Lite. Solo añade, no quita nada.",
            done = "En Stone se abrió el selector de archivos: elige la copia de Stone Lite y confirma. Todavía no se ha añadido nada.",
            read = whole("(?:trae|traeme|importa|pasa|recupera) (?:todas )?(?:mis listas|mis favoritas|mi musica|mis cosas|todo|lo que tenia)(?: que tenia)? (?:de|desde|en) (?:la app )?stone lite(?: a stone)?")),
        Skill("library_rescan", "stone", "Buscar música nueva", done = "Buscando música nueva en el teléfono.",
            read = whole("busca (?:musica|canciones) nuevas?", "actualiza (?:la biblioteca|mi musica|la musica)")),
        Skill("library_sort", "stone", "Ordenar", done = "Canciones ordenadas por {_by}.") { s, _ ->
            r("ordena (?:mis canciones|la musica|las canciones|la lista) por (${keyOf(sorts)})").find(s.t)?.let { Args().put("by", sorts.getValue(it.groupValues[1])).put("_by", it.groupValues[1]) }
        },
        // Ajustes › Archivos ocultos: voice and call recordings Stone hides on its own, plus «Ocultar». The file stays.
        Skill("library_hide", "stone", "Ocultar canción", done = "«{found}» oculta. Está en Ajustes › Archivos ocultos.",
            lookup = CURRENT.copy(arg = "songIds"), read = whole("(?:oculta|esconde) (?:esta|la) (?:cancion|grabacion|pista)(?: que suena)?",
                "no quiero ver esta (?:cancion|grabacion)")),
        Skill("library_hidden_list", "stone", "Archivos ocultos",
            read = whole("(?:que|cuales son los|cuales son mis|muestrame los|mis) archivos ocultos(?: tengo| hay)?(?: en stone)?",
                "que (?:canciones|grabaciones) (?:tengo|estan) ocultas(?: en stone)?")),
        Skill("library_show_hidden", "stone", "Mostrar oculta", done = "«{found}» vuelve a tu biblioteca.", lookup = HIDDEN,
            read = { s, d -> one("(?:vuelve a mostrar|deja de ocultar|ya no ocultes|desoculta) (?:la cancion |la grabacion )?(.+)", "song")(s, d)
                ?: one("muestra (?:otra vez|de nuevo) (?:la cancion |la grabacion )?(.+)", "song")(s, d) }),
        Skill("library_lyrics", "stone", "Letra", lookup = CURRENT, read = whole("(?:muestrame|dime|lee|cual es) la letra(?: de esta cancion)?", "letra de esta cancion")),
        Skill("metadata_fetch_lyrics", "stone", "Buscar letra", "metadata_fetch_lyrics", done = "Buscando la letra de «{found}».", lookup = CURRENT,
            read = whole("busca la letra(?: de esta cancion)?", "descarga la letra(?: de esta cancion)?")),
        // Lists.
        Skill("playlist_create", "stone", "Crear lista", done = "Lista «{name}» creada.",
            read = one("crea (?:una )?(?:nueva )?(?:lista|playlist)(?: llamada| que se llame| de nombre)? (.+)", "name")),
        Skill("playlist_add_songs", "stone", "Añadir a lista", "playlist_add_songs", done = "«{found}» añadida a la lista {found2}.",
            lookup = CURRENT.copy(arg = "songIds"), also = LIST,
            read = one("(?:agrega|anade|pon|guarda|mete) esta cancion (?:a|en) (?:la |mi )?(?:lista|playlist) (.+)", "list")),
        Skill("playlist_remove_songs", "stone", "Quitar de lista", confirm = "¿Quito «{found}» de la lista {found2}? La canción no se borra.",
            done = "Quitada de la lista {found2}.", lookup = CURRENT.copy(arg = "songIds"), also = LIST,
            read = one("(?:quita|saca|elimina) esta cancion de (?:la |mi )?(?:lista|playlist) (.+)", "list")),
        Skill("playlist_songs", "stone", "Canciones de la lista", lookup = LIST,
            read = one("que canciones (?:tiene|hay en) (?:la |mi )?(?:lista|playlist) (.+)", "list")),
        Skill("playlist_rename", "stone", "Renombrar lista", confirm = "¿Cambio el nombre de la lista {found} a «{name}»?", done = "Ahora se llama «{name}».",
            lookup = LIST) { s, _ ->
            r("(?:cambia el nombre de|renombra) (?:la |mi )?(?:lista|playlist) (.+?) (?:a|por|como) (.+)").find(s.t)?.let { m -> Args().put("list", s.group(m, 1)).put("name", s.group(m, 2)) }
        },
        Skill("playlist_delete", "stone", "Borrar lista", confirm = "¿Borro la lista {found}? Las canciones no se borran.", done = "Lista {found} borrada.",
            lookup = LIST, read = one("(?:borra|elimina) (?:la |mi )?(?:lista|playlist) (.+)", "list")),
        // Tags: always asked first; Stone keeps a backup and «deshaz el último cambio» reverts it.
        Skill("metadata_update", "stone", "Editar etiquetas", confirm = "¿Cambio el {_field} de «{found}» a «{_value}»?", done = "Listo: {_field} cambiado.",
            lookup = CURRENT) { s, _ ->
            r("(?:cambia|pon|corrige) el (${keyOf(fields)}) de esta cancion (?:a|por|como) (.+)").find(s.t)?.let { m ->
                Args().put(fields.getValue(m.groupValues[1]), s.group(m, 2)).put("_field", m.groupValues[1]).put("_value", s.group(m, 2))
            }
        },
        Skill("metadata_undo", "stone", "Deshacer edición", confirm = "¿Deshago el último cambio de etiquetas?", done = "Cambio deshecho.",
            read = whole("deshaz (?:el ultimo cambio|la ultima edicion|lo que cambiaste)(?: de (?:la cancion|(?:las )?etiquetas))?")),
        // Sound, picture and look.
        Skill("equalizer_set_enabled", "stone", "Ecualizador sí/no", done = "Ecualizador {_how}.") { s, _ ->
            when {
                r("(?:activa|enciende|pon) el ecualizador").matches(s.t) -> Args().put("enabled", true).put("_how", "activado")
                r("(?:apaga|desactiva|quita) el ecualizador").matches(s.t) -> Args().put("enabled", false).put("_how", "apagado")
                else -> null
            }
        },
        Skill("settings_set_audio_mode", "stone", "Modo de audio", done = "Modo {_how}.") { s, _ ->
            r("(?:pon el |activa el |cambia al )?modo (${keyOf(modes)})").find(s.t)?.let { Args().put("mode", modes.getValue(it.groupValues[1])).put("_how", it.groupValues[1]) }
        },
        Skill("settings_set_transitions", "stone", "Fundido", done = "Fundido entre canciones {_how}.") { s, _ ->
            when {
                r("(?:activa|pon) (?:el )?(?:fundido|crossfade|transicion)(?: entre canciones)?").matches(s.t) -> Args().put("crossfade", true).put("_how", "activado")
                r("(?:quita|desactiva) (?:el )?(?:fundido|crossfade|transicion)(?: entre canciones)?").matches(s.t) -> Args().put("crossfade", false).put("_how", "desactivado")
                else -> null
            }
        },
        Skill("settings_set_volume_leveling", "stone", "Igualar volumen", done = "Igualar el volumen: {_how}.") { s, _ ->
            when {
                r("(?:deja de|no) iguala(?:r|es)? el volumen(?: de (?:la musica|(?:mis |las )?canciones))?|(?:quita|desactiva|apaga) (?:el )?(?:igualar el volumen|volumen igualado)").matches(s.t) ->
                    Args().put("enabled", false).put("_how", "desactivado")
                r("(?:iguala|activa igualar|pon igualar) el volumen(?: de (?:la musica|(?:todas )?(?:mis |las )?canciones))?|que (?:todas las canciones|toda la musica) suenen? igual(?: de fuerte)?").matches(s.t) ->
                    Args().put("enabled", true).put("_how", "activado")
                else -> null
            }
        },
        // «Escuchar juntos» (Stone 2.2.0). Dejar entrar a alguien no se pide por voz: se compara el código en la pantalla.
        Skill("together_status", "stone", "Quién escucha conmigo",
            read = whole("(?:quien(?:es)? (?:esta|estan) (?:escuchando|oyendo) conmigo|cuantos (?:telefonos )?(?:estamos|estan) (?:escuchando|oyendo) juntos)")),
        Skill("together_start", "stone", "Escuchar juntos", done = "Abrí «Escuchar juntos» en Stone. Sigue en la pantalla.") { s, _ ->
            when {
                r("(?:unete|unirme|quiero unirme|conectate|me uno) (?:al jam|a (?:escuchar juntos|la musica de otro telefono|lo que (?:suena|pone) (?:en )?(?:el )?otro telefono))").matches(s.t) ->
                    Args().put("mode", "join")
                r("(?:(?:quiero|vamos a|abre|activa|pon) )?(?:escuchar|oir) (?:musica )?juntos|escuchemos (?:musica )?juntos|(?:haz|crea|empieza|inicia|abre) un jam|(?:comparte|pon) (?:mi|la) musica (?:con|en) (?:los )?(?:otros|demas) telefonos").matches(s.t) ->
                    Args().put("mode", "host")
                else -> null
            }
        },
        Skill("together_leave", "stone", "Salir de escuchar juntos", done = "Saliste de «Escuchar juntos».",
            read = whole("(?:sal(?:ir|te)?|salgo|termina|cierra|deja) (?:de |del )?(?:escuchar juntos|jam|el jam)")),
        Skill("together_everyone_adds", "stone", "Canciones de todos", done = "Que todos añadan canciones: {_how}.") { s, _ ->
            when {
                r("que (?:nadie mas|solo yo) (?:pueda )?(?:pon(?:ga|er)|anad(?:a|ir)|agreg(?:ue|ar)) canciones").matches(s.t) -> Args().put("enabled", false).put("_how", "desactivado")
                r("que todos (?:puedan )?(?:pon(?:gan|er)|anad(?:an|ir)|agreg(?:uen|ar)) canciones").matches(s.t) -> Args().put("enabled", true).put("_how", "activado")
                else -> null
            }
        },
        Skill("together_sound", "stone", "Lado del estéreo", done = "Este teléfono suena como {_how}.") { s, _ ->
            r("(?:este telefono|que este telefono) (?:es|sea|suena como|suene como) (?:el )?(?:altavoz|lado|parlante) (izquierdo|derecho)").find(s.t)?.takeIf { it.value == s.t }
                ?.let { Args().put("side", if (it.groupValues[1] == "izquierdo") "left" else "right").put("_how", "lado ${it.groupValues[1]}") }
                ?: if (r("(?:que )?este telefono (?:suene|suena) completo").matches(s.t)) Args().put("side", "both").put("_how", "completo") else null
        },
        Skill("video_set_orientation", "video", "Girar pantalla", done = "Pantalla {_how}.") { s, _ ->
            r("(?:pon|gira) (?:la pantalla|el video)(?: en)? (horizontal|vertical|automatica|automatico)").find(s.t)?.let { m ->
                val o = when (m.groupValues[1]) { "horizontal" -> "landscape"; "vertical" -> "portrait"; else -> "auto" }
                Args().put("orientation", o).put("_how", m.groupValues[1])
            }
        },
        Skill("video_set_scale", "video", "Tamaño del video", done = "Video: {_how}.") { s, _ ->
            when {
                r("(?:pon el video en )?pantalla completa|llena la pantalla").matches(s.t) -> Args().put("scale", "fill").put("_how", "pantalla completa")
                r("(?:haz )?zoom al video|acerca el video").matches(s.t) -> Args().put("scale", "zoom").put("_how", "con zoom")
                r("(?:ajusta el video|video completo|que se vea todo el video)").matches(s.t) -> Args().put("scale", "fit").put("_how", "completo")
                else -> null
            }
        },
        Skill("video_set_brightness", "video", "Brillo", done = "Brillo {_how}.") { s, _ ->
            r("brillo (?:al |a )?(\\d{1,3})(?: por ciento)?").find(s.t)?.let { Args().put("percent", it.groupValues[1].toInt().coerceIn(2, 100)).put("_how", "al ${it.groupValues[1]} %") }
                ?: if (r("brillo automatico").matches(s.t)) Args().put("auto", true).put("_how", "automático") else null
        },
        // Stone Video: the same tools as Stone (it is a copy dedicated to video), asked to Stone Video. The keys differ
        // (video_…) so each has its own node on the map; [Skill.call] is the real tool.
        Skill("video_play", "video", "Poner video", call = "player_play_song", done = "Poniendo «{found}».",
            lookup = SEARCH.copy(said = "video", with = { mapOf("query" to (it["video"] ?: ""), "limit" to 10) }),
            read = one("(?:pon|ponme|reproduce|quiero ver|muestrame) (?:el |un )?(?:video|clip|mv) (?:de )?(.+)", "video")),
        Skill("video_search", "video", "Buscar videos", call = "library_search",
            read = { s, d -> one("busca (?:el |un )?(?:video|clip|mv) (?:de |del |sobre )?(.+)", "query")(s, d)
                ?: one("busca (.+) en stone video", "query")(s, d) }),
        Skill("video_state", "video", "¿Qué video es?", call = "player_state",
            read = whole("que video (?:es este|estoy viendo|esta sonando|suena|es)", "como se llama este video")),
        Skill("video_library_stats", "video", "Mis videos", call = "library_stats",
            read = whole("cuantos videos (?:tengo|hay) en stone video", "(?:mis videos|estadisticas) de stone video")),
        Skill("video_shuffle", "video", "Videos al azar", call = "player_set_shuffle", done = "Videos en modo aleatorio.",
            read = fixed({ Args().put("enabled", true) }, "(?:pon|activa) (?:los )?videos (?:en )?(?:aleatorio|al azar)", "mezcla los videos")),
        // «Escuchar juntos» de Stone Video (1.2.0): el sonido del video en varios teléfonos. Hay que nombrar el video: sin él, es la música.
        Skill("video_together_status", "video", "Quién oye mi video", call = "together_status",
            read = whole("(?:quien(?:es)? (?:esta|estan) (?:oyendo|escuchando) (?:el|mi) video(?: conmigo)?|cuantos (?:telefonos )?(?:oyen|escuchan) (?:el|mi) video)")),
        Skill("video_together_start", "video", "Oír el video juntos", call = "together_start", done = "Abrí «Escuchar juntos» en Stone Video. Sigue en la pantalla.") { s, _ ->
            when {
                r("(?:unete|unirme|quiero unirme|conectate|me uno) (?:al (?:sonido del )?video de otro telefono|a escuchar juntos en stone video)").matches(s.t) -> Args().put("mode", "join")
                r("(?:(?:quiero|vamos a|abre|activa|pon) )?(?:escuchar|oir) (?:juntos (?:el video|en stone video)|(?:el|este) video juntos)|(?:comparte|pon) el (?:sonido|audio) del video (?:con|en) (?:los )?(?:otros|demas) telefonos").matches(s.t) -> Args().put("mode", "host")
                else -> null
            }
        },
        Skill("video_together_leave", "video", "Salir de oír el video juntos", call = "together_leave", done = "Saliste de «Escuchar juntos» en Stone Video.",
            read = whole("(?:sal(?:ir|te)?|salgo|termina|cierra|deja) (?:de )?escuchar juntos (?:en stone video|el video)|deja de compartir el (?:sonido|audio) del video")),
        Skill("appearance_set_theme", "stone", "Tema de Stone", done = "Tema {_how} en Stone.") { s, _ ->
            r("(?:pon|cambia) (?:el )?(?:tema|fondo) (?:de stone )?(?:a |en )?(${keyOf(themes)})").find(s.t)?.let { Args().put("theme", themes.getValue(it.groupValues[1])).put("_how", it.groupValues[1]) }
        },
        Skill("appearance_set_accent", "stone", "Color de Stone", done = "Color {_how} en Stone.") { s, _ ->
            r("(?:pon|cambia) (?:el )?color(?: de acento| de stone)? (?:a |en )?(${keyOf(accents)})").find(s.t)?.let { Args().put("accent", accents.getValue(it.groupValues[1])).put("_how", it.groupValues[1]) }
        },
    )
}
