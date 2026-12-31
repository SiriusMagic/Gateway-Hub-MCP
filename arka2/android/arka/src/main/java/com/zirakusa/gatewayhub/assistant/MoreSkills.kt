package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.Skills.r
import com.zirakusa.gatewayhub.assistant.Skills.whole

/**
 * More of the family's MCP tools as feelings rules (RS), so Lucía reaches most of what the apps can do: the calculator's
 * percent, power and square root; moving notes; folders and listings in Filem; the level's calibration; the dock; places
 * in Clima; the latency test; the camera's settings; contacts (create, favourite); recordings (details, rename).
 * What changes something asks first. Pure; every phrase is in the tests.
 */
object MoreSkills {
    private val NOTE = Lookup("notes_search", "notes", "title", "note", "id", "id", with = { mapOf("query" to (it["note"] ?: ""), "limit" to 10) }, first = true)
    private val FOLDER = Lookup("notes_folders", "folders", "name", "folder", "id", "folder_id")
    private val APP = Lookup("launcher_apps", "apps", "name", "app", "package", "package", with = { mapOf("query" to (it["app"] ?: "")) }, first = true)
    private val CONTACT = Lookup("contacts_search", "contacts", "name", "who", "id", "id", with = { mapOf("query" to (it["who"] ?: ""), "limit" to 10) }, first = true)
    private val RECORDING = Lookup("rec_list", "recordings", "name", "recording", "id", "id", with = { mapOf("query" to (it["recording"] ?: "")) }, first = true)
    private const val NUM = "(\\d+(?:[.,]\\d+)?)"
    /** Filem's folders by their everyday name. */
    internal val FOLDERS = mapOf("descargas" to "Download", "documentos" to "Documents", "musica" to "Music", "fotos" to "DCIM", "camara" to "DCIM/Camera",
        "imagenes" to "Pictures", "videos" to "Movies", "almacenamiento" to "", "telefono" to "")
    private fun num(text: String) = text.replace(',', '.').toDouble()
    /** LED colours as said, to Calculadora's presets. */
    private val LED = mapOf("rojo" to "red", "verde" to "green", "amarillo" to "yellow", "blanco" to "white", "azul" to "blue")
    /** Weights as said (Metros de cable por peso), to lb or kg. */
    private const val WEIGHT = "libras?|lb|kilos?|kilogramos?|kg"
    private fun unitOf(said: String) = if (said.startsWith("k")) "kg" else "lb"
    /** «Hoy» cards of Inicio by their everyday name. */
    private val CARDS = mapOf("reloj" to "clock", "alarma" to "clock", "calendario" to "calendar", "agenda" to "calendar", "notas" to "notes",
        "documentos" to "documents", "frecuentes" to "frequent", "apps frecuentes" to "frequent", "recientes" to "recent")

    val all = listOf(
        // Calculadora: through its engine, exact.
        Skill("calc_percent", "calculadora", "Porcentaje") { s, _ ->
            r("(?:saca |calcula )?(?:el )?$NUM (?:por ciento|porciento|%) de $NUM").find(s.t)?.let { m -> Args().put("percent", num(m.groupValues[1])).put("of", num(m.groupValues[2])) }
        },
        Skill("calc_power", "calculadora", "Potencia") { s, _ ->
            r("(?:calcula )?$NUM elevado a(?: la)? $NUM").find(s.t)?.let { m -> Args().put("base", num(m.groupValues[1])).put("exponent", num(m.groupValues[2])) }
        },
        Skill("calc_sqrt", "calculadora", "Raíz cuadrada") { s, _ ->
            r("(?:calcula |saca )?(?:la )?raiz(?: cuadrada)? de $NUM").find(s.t)?.let { m -> Args().put("x", num(m.groupValues[1])) }
        },
        // Notas: a note into a folder.
        Skill("notes_move", "notas", "Mover nota", confirm = "¿Muevo la nota {found} a la carpeta {found2}?", done = "Nota {found} movida a {found2}.",
            lookup = NOTE, also = FOLDER) { s, _ ->
            r("(?:mueve|pasa|guarda) (?:la |mi )?nota (.+?) a (?:la carpeta |mi carpeta )(.+)").find(s.t)?.let { m -> Args().put("note", s.group(m, 1)).put("folder", s.group(m, 2)) }
        },
        // Filem: what is in a folder, and a new folder.
        Skill("files_list", "filem", "Qué hay en…") { s, _ ->
            r("que (?:hay|archivos hay|tengo) en (?:la carpeta |mis )?(${FOLDERS.keys.joinToString("|")})").find(s.t)?.let { m ->
                Args().put("path", FOLDERS.getValue(m.groupValues[1])).put("sort", "date").put("descending", true).put("limit", 10)
            }
        },
        Skill("files_create_folder", "filem", "Nueva carpeta (archivos)", done = "Carpeta {name} creada en Filem.") { s, _ ->
            r("crea (?:una )?carpeta (?:llamada )?(.+?) en (?:filem|mis archivos|archivos|(${FOLDERS.keys.joinToString("|")}))").find(s.t)?.let { m ->
                Args().put("path", FOLDERS[m.groupValues[2]] ?: "").put("name", s.group(m, 1))
            }
        },
        // Nivel
        Skill("level_calibration", "nivel", "Calibración", read = whole("(?:como esta |esta )?calibrado el nivel", "calibracion del nivel")),
        // Inicio: the dock.
        Skill("launcher_dock_add", "inicio", "Añadir al dock", done = "{found} está en el dock.", lookup = APP) { s, _ ->
            r("(?:pon|anade|agrega) (.+?) (?:en el|al) dock").find(s.t)?.let { m -> Args().put("app", s.group(m, 1)) }
        },
        Skill("launcher_dock_remove", "inicio", "Quitar del dock", confirm = "¿Quito {found} del dock? La app sigue instalada.", done = "{found} ya no está en el dock.",
            lookup = APP) { s, _ ->
            r("(?:quita|saca) (.+?) del dock").find(s.t)?.let { m -> Args().put("app", s.group(m, 1)) }
        },
        // Clima: looking for a place (adding one needs its coordinates, so it is done in Clima).
        Skill("weather_search", "clima", "Buscar lugar") { s, _ ->
            r("busca (?:la ciudad |el lugar )?(.+?) en (?:el )?clima").find(s.t)?.let { m -> Args().put("query", s.group(m, 1)) }
        },
        // Redes: a few KB of data, so it asks first.
        Skill("network_latency_test", "redes", "Medir latencia", confirm = "¿Mido la latencia ahora? Usa unos pocos KB de datos.") { s, _ ->
            if (r("(?:mide|prueba|haz una prueba de) (?:la latencia|el ping)(?: ahora)?").matches(s.t)) Args().put("count", 10) else null
        },
        // Cámara
        Skill("camera_settings", "camara", "Ajustes de la cámara", read = whole("(?:como esta configurada|ajustes de|configuracion de) la camara")),
        // Teléfono › Contactos: create and favourite; never delete.
        Skill("contacts_create", "telefono", "Nuevo contacto", confirm = "¿Creo el contacto {name}{_with}?", done = "Contacto {name} creado.") { s, _ ->
            r("(?:crea|guarda|anade|agrega) (?:un |el )?(?:nuevo )?contacto (.+?)(?: con el (?:numero|telefono) ([\\d +]{6,}))?").find(s.t)?.let { m ->
                val phone = m.groupValues[2].replace(" ", "")
                Args().put("name", s.group(m, 1)).apply { if (phone.isNotEmpty()) put("phone", phone) }.put("_with", if (phone.isEmpty()) "" else " con el número $phone")
            }
        },
        Skill("contacts_favorite", "telefono", "Contacto favorito", confirm = "¿{_how} a {found}?", done = "Listo: {found}.", lookup = CONTACT) { s, _ ->
            r("(?:(marca|pon) a (.+?) (?:como|en) favorit[oa]s?|(quita) a (.+?) de (?:mis )?favoritos)").find(s.t)?.let { m ->
                val on = m.groupValues[3].isEmpty()
                Args().put("who", s.group(m, if (on) 2 else 4)).put("favorite", on).put("_how", if (on) "Marco como favorito" else "Quito de favoritos")
            }
        },
        // Calculadora: the rest of its tools (FAMILIA.md §13: every tool has its intention).
        Skill("calc_currencies", "calculadora", "Monedas", read = whole("(?:que|cuales) monedas (?:tiene la calculadora|puedo convertir)", "monedas de la calculadora")),
        Skill("calc_units", "calculadora", "Unidades", read = whole("(?:que|cuales) unidades (?:tiene la calculadora|puedo convertir)", "unidades de la calculadora")),
        Skill("calc_led_resistor", "calculadora", "Resistencia para LED") { s, _ ->
            r("(?:que|cual) resistencia (?:necesito|pongo|uso|va|lleva) (?:para|a|con) un led(?: (${LED.keys.joinToString("|")}))? (?:a|con|en|de) $NUM (?:voltios|volts|v)").find(s.t)?.let { m ->
                Args().put("supply_v", num(m.groupValues[2])).put("led_color", LED[m.groupValues[1]] ?: "red")
            }
        },
        Skill("calc_voltage_drop", "calculadora", "Caída de tensión") { s, _ ->
            r("caida de tension (?:de|para) $NUM (?:vatios|watts|w) (?:a|en) $NUM (?:voltios|volts|v) (?:en|a|con) $NUM metros (?:con |en )?(?:cable )?(?:calibre |awg |numero )?(\\d{1,2})").find(s.t)?.let { m ->
                Args().put("power_w", num(m.groupValues[1])).put("voltage_v", num(m.groupValues[2])).put("distance_m", num(m.groupValues[3])).put("gauge_awg", m.groupValues[4].toInt())
            }
        },
        // Calculadora › Metros de cable por peso: the saved cables, the metres on a roll, the measurements; saving a cable asks first.
        Skill("calc_cable_meters", "calculadora", "Metros de cable por peso") { s, _ ->
            r("cuantos metros (?:de cable )?(?:hay|tiene|quedan|salen|son) (?:en |con )?(?:un rollo de |el rollo de )?$NUM ($WEIGHT) de (?:cable )?(.+)").find(s.t)?.let { m ->
                Args().put("weight", num(m.groupValues[1])).put("unit", unitOf(m.groupValues[2])).put("brand", s.group(m, 3))
            }
        },
        Skill("calc_cable_profiles", "calculadora", "Cables guardados", read = whole("(?:que|cuales) cables (?:tengo|hay) guardados", "(?:mis )?cables guardados")),
        Skill("calc_cable_history", "calculadora", "Mediciones de cable", read = whole("(?:el )?historial de (?:mediciones de )?cables?", "(?:mis )?mediciones de cable")),
        Skill("calc_cable_profile_save", "calculadora", "Guardar cable", confirm = "¿Guardo el cable {brand} con {per_meter} {_unit} por metro?",
            done = "Cable {brand} guardado en la calculadora.") { s, _ ->
            r("guarda (?:el )?cable (.+?) (?:de|con) $NUM ($WEIGHT) por metro").find(s.t)?.let { m ->
                Args().put("brand", s.group(m, 1)).put("per_meter", num(m.groupValues[2])).put("unit", unitOf(m.groupValues[3]))
                    .put("_unit", if (unitOf(m.groupValues[3]) == "kg") "kg" else "libras")
            }
        },
        // Inicio: «Hoy» and its cards.
        Skill("launcher_today", "inicio", "Resumen de hoy", read = whole("(?:dame el |mi )?resumen de(?:l dia| hoy)", "como va mi dia")),
        Skill("launcher_cards", "inicio", "Tarjetas de Hoy", read = whole("(?:que |mis )?tarjetas (?:de hoy|del inicio|tiene inicio)")),
        Skill("launcher_card_set", "inicio", "Mostrar u ocultar tarjeta", done = "Tarjeta {_card}: {_how}.") { s, _ ->
            r("(muestra|oculta|quita|pon) la tarjeta de(?:l| la| las| los)? (${CARDS.keys.joinToString("|")})(?: en (?:hoy|inicio))?").find(s.t)?.let { m ->
                val on = m.groupValues[1] == "muestra" || m.groupValues[1] == "pon"
                Args().put("id", CARDS.getValue(m.groupValues[2])).put("visible", on).put("_card", m.groupValues[2]).put("_how", if (on) "visible" else "oculta")
            }
        },
        // QR: a code with a text or a link (kept in its history).
        Skill("qr_create", "qr", "Crear código QR", done = "Código QR creado; está en el historial de QR.") { s, _ ->
            r("(?:crea|haz|genera) (?:un )?(?:codigo )?qr (?:con|de|para) (?:el texto |el enlace |la pagina )?(.+)").find(s.t)?.let { m ->
                val what = s.group(m, 1).trim()
                // Said aloud, a link is «zirakusa punto com barra tienda».
                val link = what.replace(Regex("\\s+punto\\s+"), ".").replace(Regex("\\s+barra\\s+"), "/").replace(" ", "")
                if (what.contains(" punto ") && Regex("^(?:https?://)?[\\w-]+(?:\\.[\\w-]+)+(?:/\\S*)?$").matches(link)) Args().put("type", "link").put("url", link)
                else Args().put("type", "text").put("text", what)
            }
        },
        // Redes
        // Redes › Descubrir › Movimiento (beta): only reads it; the person starts it on the phone.
        Skill("network_motion", "redes", "Sensor de movimiento", read = whole("(?:hay |se detecta |detectas |se ve )?(?:algun )?movimiento(?: en (?:la )?casa| en el cuarto| en la sala)?",
            "(?:que dice |como va |como esta )?el sensor de movimiento(?: de redes| del wifi)?", "(?:hay )?alguien (?:se mueve|moviendose)(?: en (?:la )?casa)?")),
        Skill("network_channel_health", "redes", "Salud del canal", read = whole("(?:la )?salud del canal(?: del wifi)?", "(?:cual es el |que )?mejor canal (?:del wifi|para mi router)")),
        // Brújula: the saved points (a map of nodes) and the distance and direction between them or from here.
        Skill("compass_points", "brujula", "Mis puntos", read = whole("(?:que |mis )?(?:lugares|puntos) (?:guardados|tengo guardados|de la brujula)(?: en la brujula)?",
            "(?:el |mi )?mapa de nodos")),
        Skill("compass_route", "brujula", "Ruta de mis puntos", read = whole("(?:la |mi )?ruta (?:de|entre) (?:mis |los )?(?:lugares|puntos)(?: guardados)?",
            "distancia total de (?:la ruta|mis lugares|mis puntos)")),
        Skill("compass_route_between", "brujula", "Distancia entre puntos", "compass_route") { s, _ ->
            r("(?:que |cual es la )?distancia (?:hay )?(?:de|desde|entre) (?:el |la |mi )?(.+?) (?:a|al|hasta|y) (?:el |la |mi )?(.+?)(?: en la brujula)?").find(s.t)
                ?.let { m -> Args().put("from", s.group(m, 1)).put("to", s.group(m, 2)) }
        },
        Skill("compass_route_to", "brujula", "Distancia a un punto", "compass_route") { s, _ ->
            r("(?:a que distancia (?:esta|queda)|cuanto falta para llegar a|cuanto me falta para) (?!(?:el |ese punto del )?techo$)(?:el |la |mi |al )?(.+?)(?: en la brujula)?").find(s.t)
                ?.let { m -> Args().put("to", s.group(m, 1)) }   // «el techo» is Nivel's metro (level_distance)
        },
        // Grabadora: details and a new name (recording and deleting stay on the phone).
        Skill("rec_get", "grabadora", "Detalles de grabación", lookup = RECORDING) { s, _ ->
            r("(?:detalles|cuanto dura|informacion) de la grabacion (.+)").find(s.t)?.let { m -> Args().put("recording", s.group(m, 1)) }
        },
        Skill("rec_rename", "grabadora", "Renombrar grabación", confirm = "¿Cambio el nombre de «{found}» a «{name}»?", done = "Ahora se llama «{name}».",
            lookup = RECORDING) { s, _ ->
            r("(?:cambia el nombre de la|renombra la) grabacion (.+?) (?:a|por|como) (.+)").find(s.t)?.let { m -> Args().put("recording", s.group(m, 1)).put("name", s.group(m, 2)) }
        },
        // The text Arka wrote for a recording (Whisper, on the phone), and asking for it.
        Skill("rec_transcript", "grabadora", "Texto de grabación", lookup = RECORDING) { s, _ ->
            r("(?:que dice|lee|el texto de|la transcripcion de) la grabacion (.+)").find(s.t)?.let { m -> Args().put("recording", s.group(m, 1)) }
        },
        Skill("rec_transcribe", "grabadora", "Transcribir grabación", confirm = "¿Escribo en texto «{found}»? Lo hago en el teléfono y tarda un rato.",
            done = "Lo estoy escribiendo; te aviso en Grabadora.", lookup = RECORDING) { s, _ ->
            r("(?:transcribe|pasa a texto|escribe en texto) la grabacion (.+)").find(s.t)?.let { m -> Args().put("recording", s.group(m, 1)) }
        },
    )
}
