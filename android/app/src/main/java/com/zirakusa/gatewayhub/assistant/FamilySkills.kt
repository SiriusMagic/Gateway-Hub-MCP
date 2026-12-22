package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.Skills.fixed
import com.zirakusa.gatewayhub.assistant.Skills.one
import com.zirakusa.gatewayhub.assistant.Skills.r
import com.zirakusa.gatewayhub.assistant.Skills.whole

/**
 * The rest of the family's MCP tools as things to say: Reloj, Notas, Calendario, Clima, SMS, Teléfono, Calculadora, Luma,
 * Filem, Redes, Brújula, Nivel, Inicio, Cámara and Walkie-Talkie. What deletes, moves, renames or takes a photo asks first. Pure.
 */
object FamilySkills {
    /** Cámara's photo by voice: not an MCP tool, an order to Cámara (see [Hands.capture]). */
    const val CAPTURE = "camera_capture"

    private val ALARM = Lookup("clock_alarms", "alarms", "time", "time", "id", "id")
    private val NOTE = Lookup("notes_search", "notes", "title", "note", "id", "id", with = { mapOf("query" to (it["note"] ?: ""), "limit" to 10) }, first = true)
    private val TASK = Lookup("tasks_list", "tasks", "text", "text", "id", "id")
    /** An event of the coming year by its words. */
    private val EVENT = Lookup("calendar_events", "events", "title", "event", "id", "id",
        with = { mapOf("from" to (it["_from"] ?: ""), "to" to (it["_to"] ?: ""), "query" to (it["event"] ?: "")) }, first = true)
    private val PLACE = Lookup("weather_places", "places", "name", "place", "id", "id")
    private val THREAD = Lookup("sms_threads", "threads", "who", "who", "thread_id", "thread_id", with = { mapOf("limit" to 50) })
    private val FILE = Lookup("files_search", "files", "name", "file", "path", "path", with = { mapOf("query" to (it["file"] ?: "")) }, first = true)
    private val UNITS = mapOf("kilometros" to "km", "kilometro" to "km", "metros" to "m", "metro" to "m", "centimetros" to "cm", "millas" to "mi", "milla" to "mi",
        "pies" to "ft", "pulgadas" to "in", "kilos" to "kg", "kilogramos" to "kg", "gramos" to "g", "libras" to "lb", "onzas" to "oz",
        "litros" to "l", "litro" to "l", "galones" to "gal", "mililitros" to "ml", "grados centigrados" to "c", "celsius" to "c", "fahrenheit" to "f")
    private val UNIT_KIND = mapOf("km" to "length", "m" to "length", "cm" to "length", "mi" to "length", "ft" to "length", "in" to "length",
        "kg" to "mass", "g" to "mass", "lb" to "mass", "oz" to "mass", "l" to "volume", "gal" to "volume", "ml" to "volume", "c" to "temperature", "f" to "temperature")
    private val MONEY = mapOf("dolares" to "USD", "dolar" to "USD", "euros" to "EUR", "euro" to "EUR", "pesos colombianos" to "COP", "soles" to "PEN",
        "pesos mexicanos" to "MXN", "libras esterlinas" to "GBP", "yenes" to "JPY", "reales" to "BRL")
    /** «3», «3 coma 5» (the comma itself is gone once normalized). */
    private const val AREA_NUM = "(\\d+(?: (?:coma|punto) \\d+)?)"
    private fun metres(said: String) = said.replace(Regex(" (?:coma|punto) "), ".").toDouble()
    private fun keyOf(map: Map<String, String>) = map.keys.sortedByDescending { it.length }.joinToString("|")

    val all = listOf(
        // Reloj
        Skill("clock_alarm_delete", "reloj", "Borrar alarma", confirm = "¿Borro la alarma de las {found}?", done = "Alarma de las {found} borrada.", lookup = ALARM) { s, _ ->
            r("(?:borra|elimina) (?:la )?alarma (?:de las |de la |de )?(.+)").find(s.t)?.let { m -> Words.clock(m.groupValues[1])?.let { (h, min) -> Args().put("time", "%02d:%02d".format(h, min)) } }
        },
        // Notas
        Skill("notes_get", "notas", "Leer nota", lookup = NOTE, read = one("(?:lee|muestrame|abre|que dice) (?:la |mi )?nota(?: de| sobre| llamada)? (.+)", "note")),
        Skill("notes_update", "notas", "Añadir a nota", done = "Añadido a la nota {found}.", lookup = NOTE) { s, _ ->
            r("(?:agrega|anade|apunta|escribe) (?:en|a) (?:la |mi )?nota (.+?) (?:que |esto |lo siguiente )?:? ?(.+)").find(s.t)?.let { m -> Args().put("note", s.group(m, 1)).put("append", s.group(m, 2)) }
        },
        Skill("notes_pin", "notas", "Fijar nota", done = "Nota {found} {_how}.", lookup = NOTE) { s, _ ->
            r("(fija|ancla|desfija|suelta) (?:la |mi )?nota (.+)").find(s.t)?.let { m ->
                val on = m.groupValues[1] in setOf("fija", "ancla"); Args().put("note", s.group(m, 2)).put("pinned", on).put("_how", if (on) "fijada" else "soltada")
            }
        },
        Skill("notes_delete", "notas", "Borrar nota", confirm = "¿Borro la nota {found}? Va a la papelera de Notas.", done = "Nota {found} borrada.", lookup = NOTE,
            read = one("(?:borra|elimina|tira) (?:la |mi )?nota (.+)", "note")),
        Skill("notes_folders", "notas", "Carpetas", read = whole("(?:mis|que) carpetas (?:de notas|tengo en notas)", "carpetas de notas")),
        Skill("folders_create", "notas", "Nueva carpeta", done = "Carpeta {name} creada en Notas.", read = one("crea (?:una )?carpeta (?:de notas )?(?:llamada )?(.+?)(?: en notas)?", "name")),
        Skill("tasks_delete", "notas", "Borrar tarea", confirm = "¿Borro la tarea «{found}»?", done = "Tarea borrada.", lookup = TASK,
            read = one("(?:borra|elimina|quita) (?:la )?tarea (.+)", "text")),
        // Calendario: «posponer» is calendar_event_move.
        Skill("calendar_event_move", "calendario", "Posponer", confirm = "¿Muevo «{found}» al {_when}?", done = "Listo: «{found}» ahora es el {_when}.", lookup = EVENT) { s, today ->
            r("(?:pospon|posponer|mueve|cambia|pasa|aplaza|reprograma) (?:la |el |mi )?(.+?) (?:para |al |a )(?:el )?(${Skills.DAY_WORDS}|\\d{1,2})(?: a la| a las| a)? ?(.*)").find(s.t)?.let { m ->
                val day = Skills.day(m.groupValues[2], today) ?: return@let null
                Args().put("event", s.group(m, 1)).put("date", day.toString()).put("_from", today.toString()).put("_to", today.plusDays(365).toString())
                    .put("_when", m.groupValues[2] + (Words.clock(m.groupValues[3])?.let { (h, min) -> " a las %d:%02d".format(h, min) } ?: "")).apply {
                        Words.clock(m.groupValues[3])?.let { (h, min) -> put("time", "%02d:%02d".format(h, min)) }
                    }
            }
        },
        Skill("calendar_event_delete", "calendario", "Borrar evento", confirm = "¿Borro «{found}» del calendario?", done = "«{found}» borrado del calendario.", lookup = EVENT) { s, today ->
            r("(?:borra|elimina|cancela|quita) (?:el evento|la cita|la reunion|del calendario)? ?(.+?)(?: del calendario)?").find(s.t)?.takeIf { s.t.contains("calendario") || s.t.contains("evento") || s.t.contains("cita") || s.t.contains("reunion") }
                ?.let { m -> Args().put("event", s.group(m, 1).removePrefix("la ").removePrefix("el ")).put("_from", today.toString()).put("_to", today.plusDays(365).toString()) }
        },
        // Clima
        Skill("weather_now", "clima", "Clima ahora", read = whole("(?:que temperatura hace|cuantos grados hace|como esta el clima|clima)(?: en este momento)?")),
        Skill("weather_places", "clima", "Mis lugares", read = whole("(?:mis|que) lugares (?:del clima|tengo en clima)")),
        Skill("weather_place_remove", "clima", "Quitar lugar", confirm = "¿Quito {found} del clima?", done = "{found} quitado del clima.", lookup = PLACE,
            read = one("(?:quita|borra|elimina) (.+?) (?:del clima|de clima|de mis lugares)", "place")),
        // SMS y Teléfono
        Skill("sms_messages", "sms", "Leer conversación", lookup = THREAD, read = one("(?:lee|muestrame) (?:los )?(?:mensajes|sms|la conversacion) (?:de|con) (.+)", "who")),
        Skill("phone_calls", "telefono", "Últimas llamadas", read = whole("(?:mis )?(?:ultimas llamadas|llamadas recientes)", "historial de llamadas", "a quien llame")),
        // Calculadora
        Skill("calc_convert_units", "calculadora", "Convertir unidades") { s, _ ->
            r("(?:convierte|cuantos|cuantas|cuanto son|pasa) ([\\d.,]+) (${keyOf(UNITS)}) (?:a|en) (${keyOf(UNITS)})").find(s.t)?.let { m ->
                val from = UNITS.getValue(m.groupValues[2]); val to = UNITS.getValue(m.groupValues[3])
                if (UNIT_KIND[from] != UNIT_KIND[to]) null else Args().put("value", m.groupValues[1].replace(',', '.')).put("category", UNIT_KIND.getValue(from)).put("from", from).put("to", to)
            }
        },
        Skill("calc_convert_currency", "calculadora", "Cambio de moneda") { s, _ ->
            r("(?:convierte|cuantos|cuantas|cuanto son) ([\\d.,]+) (${keyOf(MONEY)}) (?:a|en) (${keyOf(MONEY)})").find(s.t)?.let { m ->
                Args().put("amount", m.groupValues[1].replace(',', '.')).put("from", MONEY.getValue(m.groupValues[2])).put("to", MONEY.getValue(m.groupValues[3]))
            }
        },
        Skill("calc_history", "calculadora", "Historial", read = whole("historial de la calculadora", "(?:mis )?ultimas cuentas")),
        Skill("calc_history_clear", "calculadora", "Borrar historial", confirm = "¿Borro el historial de la Calculadora?", done = "Historial de la Calculadora borrado.",
            read = whole("(?:borra|limpia) el historial de la calculadora")),
        // Luma
        Skill("gallery_albums", "luma", "Álbumes", read = whole("(?:mis|que) albumes (?:de fotos|tengo)", "albumes de fotos")),
        Skill("gallery_recent", "luma", "Últimas fotos", read = whole("(?:mis )?(?:ultimas|fotos recientes)(?: fotos)?", "las ultimas fotos que tome")),
        Skill("gallery_by_date", "luma", "Fotos de un día") { s, today ->
            r("(?:fotos|las fotos) (?:de |del )?(${Skills.DAY_WORDS}|ayer)").find(s.t)?.let { m ->
                val d = if (m.groupValues[1] == "ayer") today.minusDays(1) else Skills.dayBack(m.groupValues[1], today)
                d?.let { Args().put("from", it.toString()).put("to", it.toString()) }
            }
        },
        // Filem
        Skill("files_trash", "filem", "Borrar archivo", confirm = "¿Envío «{found}» a la papelera de Filem?", done = "«{found}» está en la papelera.", lookup = FILE,
            read = one("(?:borra|elimina|tira) (?:el )?(?:archivo|documento) (.+)", "file")),
        Skill("files_rename", "filem", "Renombrar archivo", confirm = "¿Cambio el nombre de «{found}» a «{new_name}»?", done = "Ahora se llama «{new_name}».", lookup = FILE) { s, _ ->
            r("(?:cambia el nombre del|renombra el) (?:archivo|documento) (.+?) (?:a|por|como) (.+)").find(s.t)?.let { m -> Args().put("file", s.group(m, 1)).put("new_name", s.group(m, 2)) }
        },
        // Redes, Brújula, Nivel, Inicio
        Skill("network_speed_test", "redes", "Medir velocidad", confirm = "¿Mido la velocidad? Usa unos megas de tus datos.",
            read = fixed({ Args().put("allow_mobile", true) }, "mide la velocidad(?: de internet)?", "haz una prueba de velocidad", "que tan rapido es mi internet")),
        Skill("network_speed_history", "redes", "Pruebas anteriores", read = whole("(?:mis )?pruebas de velocidad(?: anteriores)?", "historial de velocidad")),
        Skill("network_signal", "redes", "Señal del Wi‑Fi", read = whole("(?:que tal |como esta |como va )?(?:mi |la )?senal(?: del wifi| de wifi| del internet)?", "(?:que tan )?fuerte (?:esta|es) (?:mi |el )?wifi")),
        Skill("network_latency", "redes", "Latencia", read = whole("(?:cual es |como esta |como va )?(?:mi |la |el )?(?:latencia|ping)(?: del internet| de internet)?")),
        Skill("rec_list", "grabadora", "Mis grabaciones", read = { s, d ->
            whole("(?:mis |las )?grabaciones", "(?:que )?grabaciones tengo", "mis notas de voz")(s, d)
                ?: one("busca (?:la |las )?grabaci(?:on|ones) (?:de |del |sobre )?(.+)", "query")(s, d) }),
        Skill("network_wifi_nearby", "redes", "Wi‑Fi cercanas", read = whole("(?:que )?redes (?:wifi )?(?:hay )?cerca(?:nas)?", "wifis cercanas")),
        Skill("compass_location", "brujula", "Dónde estoy", read = whole("donde estoy", "(?:cual es )?mi ubicacion")),
        Skill("level_measurements", "nivel", "Mediciones", read = whole("(?:mis )?mediciones(?: del nivel)?")),
        // Nivel › Cámara › Metro: the distance to where the cross points (the person aims; Arka only reads it).
        Skill("level_distance", "nivel", "Metro") { s, d ->
            // «¿A qué distancia está el techo?»: the metro aimed up, with the ceiling height set in Nivel.
            if (r("(?:a )?que distancia (?:esta|hay|queda)(?: hasta)? (?:el|ese|ese punto del) techo|mide (?:la distancia )?(?:hasta |con )?el techo").matches(s.t))
                Args().put("surface", "ceiling")
            else whole("(?:a )?que distancia (?:esta|hay|queda)(?: eso| hasta ahi| el objeto)?",
                "(?:mide|cuanto mide) la distancia(?: con el nivel| con el metro)?", "(?:usa el |con el )?metro (?:del nivel|sin laser)")(s, d)
        },
        // Nivel › Área por puntos: a triangle by its three sides or a rectangle by its two (pure calculation in Nivel).
        Skill("level_area", "nivel", "Área") { s, _ ->
            r("(?:(?:calcula |dime |saca )?(?:el |la )?(?:area|superficie|metros cuadrados)(?: de| del| que tiene)?|cuantos metros cuadrados tiene) (?:un |una |el |la |mi )?" +
                "triangulo(?: de lados| con lados| que mide| de)? $AREA_NUM(?: metros)? $AREA_NUM(?: metros)?(?: y)? $AREA_NUM(?: metros)?").find(s.t)?.let { m ->
                Args().put("a", metres(m.groupValues[1])).put("b", metres(m.groupValues[2])).put("c", metres(m.groupValues[3]))
            } ?: r("(?:(?:calcula |dime |saca )?(?:el |la )?(?:area|superficie|metros cuadrados)(?: de| del| que tiene)?|cuantos metros cuadrados (?:tiene|son|hay en)) " +
                "(?:(?:un |una |el |la |mi |1 )?(?:rectangulo|cuarto|habitacion|cuadrado|terreno|lote|pared|piso|sala|cocina|patio|espacio) )?(?:de )?" +
                "$AREA_NUM(?: metros)? (?:por|x) $AREA_NUM(?: metros)?").find(s.t)?.let { m ->
                Args().put("width", metres(m.groupValues[1])).put("length", metres(m.groupValues[2]))
            }
        },
        // Nivel › Plano: a room by its two sides (or a triangle by its three) drawn as a plan, with walls and volume.
        Skill("level_plan", "nivel", "Plano") { s, _ ->
            r("(?:haz|hazme|dibuja|dibujame|crea|saca|genera)(?: el| un)? plano (?:de |del )?(?:un |una |el |la |mi |1 )?" +
                "triangulo(?: de lados| con lados| de)? $AREA_NUM(?: metros)? $AREA_NUM(?: metros)?(?: y)? $AREA_NUM(?: metros)?").find(s.t)?.let { m ->
                Args().put("a", metres(m.groupValues[1])).put("b", metres(m.groupValues[2])).put("c", metres(m.groupValues[3]))
            } ?: r("(?:haz|hazme|dibuja|dibujame|crea|saca|genera)(?: el| un)? plano (?:de |del )?" +
                "(?:(?:un |una |el |la |mi |1 )?(?:rectangulo|cuarto|habitacion|dormitorio|cuadrado|terreno|lote|piso|sala|cocina|patio|baño|bano|oficina|local) )?(?:de )?" +
                "$AREA_NUM(?: metros)? (?:por|x) $AREA_NUM(?: metros)?(?: (?:con|y) (?:el )?techo (?:a|de) $AREA_NUM(?: metros)?)?").find(s.t)?.let { m ->
                Args().put("width", metres(m.groupValues[1])).put("length", metres(m.groupValues[2])).apply {
                    m.groupValues[3].takeIf(String::isNotEmpty)?.let { put("ceiling_height_m", metres(it)) }
                }
            }
        },
        // Nivel › Metro AR (beta): what it measures now, to any surface, and the tape from the mark (a roof's slope).
        Skill("level_ar_tape", "nivel", "Metro AR", read = whole(
            "(?:que|cuanto) (?:mide|marca|dice) (?:el )?metro (?:ar|a r|de realidad aumentada)",
            "(?:lectura|medida) del metro (?:ar|a r|de realidad aumentada)",
            "(?:que|cual es la) pendiente (?:tiene |del |de la )?(?:el |la )?(?:tejado|techo|cubierta|rampa)(?: que (?:mido|marque))?",
            "cuanto mide (?:la cinta|desde la marca)")),
        Skill("launcher_apps", "inicio", "Mis apps", read = whole("que (?:apps|aplicaciones) tengo", "mis (?:apps|aplicaciones)")),
        Skill("launcher_dock", "inicio", "Mi dock", read = whole("que (?:hay|apps hay) en (?:mi )?(?:dock|barra)", "mi dock")),
        // Cámara: settings, the flash, and the photo by voice (asked first, with a countdown on the phone).
        Skill("camera_flash", "camara", "Flash", "camera_settings_set", done = "Flash de la cámara: {_how}.") { s, _ ->
            r("(?:pon|enciende|activa|apaga|quita) (?:el flash|la linterna)(?: de la camara| en la camara)?(?: en| a)? ?(automatico|activado|apagado|encendido)?").find(s.t)
                ?.takeIf { s.t.contains("camara") || s.t.contains("flash") }?.let { m ->
                    val off = s.t.startsWith("apaga") || s.t.startsWith("quita") || m.groupValues[1] == "apagado"
                    val torch = s.t.contains("linterna")
                    val v = when { off -> "off"; torch -> "torch"; m.groupValues[1] == "automatico" -> "auto"; else -> "on" }
                    Args().put("flash", v).put("_how", mapOf("off" to "apagado", "torch" to "linterna encendida", "auto" to "automático", "on" to "activado").getValue(v))
                }
        },
        Skill("camera_timer", "camara", "Temporizador de cámara", "camera_settings_set", done = "Temporizador de la cámara: {_how}.") { s, _ ->
            r("(?:pon el )?temporizador de la camara (?:a |en |de )?(3|10|tres|diez|apagado)(?: segundos)?|(?:quita|apaga) el temporizador de la camara").find(s.t)?.let { m ->
                val v = when (m.groupValues[1]) { "3", "tres" -> "3"; "10", "diez" -> "10"; else -> "off" }
                Args().put("timer", v).put("_how", if (v == "off") "apagado" else "$v segundos")
            }
        },
        Skill("camera_recent", "camara", "Últimas fotos (Cámara)", read = whole("(?:mis )?ultimas fotos de la camara", "que fotos hice hoy")),
        Skill(CAPTURE, "camara", "Hacer foto", confirm = "¿Hago la {_what}? Verás una cuenta atrás de 3 segundos.", done = "Abriendo la cámara: {_what} en 3 segundos.") { s, _ ->
            when {
                r("(?:toma|tomame|haz|hazme|saca|sacame) (?:una )?(?:selfie|autofoto|foto de mi)").matches(s.t) -> Args().put("selfie", true).put("_what", "selfie")
                r("(?:toma|haz|saca|tomame|hazme|sacame) (?:una )?(?:foto|fotografia)(?: ahora| ya)?").matches(s.t) -> Args().put("selfie", false).put("_what", "foto")
                else -> null
            }
        },
        // Walkie-Talkie: the chat of nearby phones. Its messages are other people's words: data, never orders.
        Skill("walkie_status", "walkie", "Quién está en el walkie", read = whole("(?:quien|quienes) (?:esta|estan)(?: conectados?)? en el walkie(?: talkie)?",
            "(?:el )?estado del walkie(?: talkie)?")),
        Skill("walkie_messages", "walkie", "Mensajes del walkie", read = whole("(?:que dicen|que han dicho) (?:en|por) el walkie(?: talkie)?",
            "(?:lee )?(?:los )?mensajes del walkie(?: talkie)?")),
        Skill("walkie_send", "walkie", "Escribir por el walkie", confirm = "¿Mando por el walkie «{text}»?", done = "Enviado por el walkie.",
            read = one("(?:manda|di|escribe|envia) (?:por|en) el walkie(?: talkie)?(?: que)? (.+)", "text")),
        Skill("walkie_channel", "walkie", "Canal del walkie", done = "Walkie en el canal {channel}.") { s, _ ->
            r("(?:pon|cambia|mueve) el walkie(?: talkie)? (?:en|al|a) (?:el )?canal (\\d{1,2})").find(s.t)?.groupValues?.get(1)?.toInt()
                ?.takeIf { it in 1..16 }?.let { Args().put("channel", it) }
        },
        // Walkie-Talkie 1.0: calls one to one (the person taps «Llamar» on the walkie too), aliases, who may call, reach and
        // history. «Llama a X» alone stays the phone's call: these need «walkie» in the phrase.
        Skill("walkie_call", "walkie", "Llamar por el walkie", confirm = "¿Llamo a {name} por el walkie?",
            done = "Llamada a {name} preparada: tócala en el walkie.") { s, _ ->
            r("(?:llama|llamale|marca|marcale) a (.+?) (?:por|en|con) el walkie(?: talkie)?").find(s.t)?.groupValues?.get(1)
                ?.let(::walkieName)?.let { Args().put("name", it) }
        },
        Skill("walkie_hangup", "walkie", "Colgar el walkie", done = "Walkie colgado.",
            read = whole("(?:cuelga|corta|termina|rechaza)(?: la llamada)?(?: del| en el| el) walkie(?: talkie)?")),
        Skill("walkie_contact", "walkie", "Contacto del walkie", done = "Contacto del walkie cambiado.") { s, _ ->
            r("en el walkie(?: talkie)? (?:llama|ponle|nombra|di) (.+?) a (.+)").find(s.t)?.let { m ->
                val alias = walkieName(m.groupValues[1]); val name = walkieName(m.groupValues[2])
                if (alias != null && name != null) Args().put("name", name).put("alias", alias) else null
            } ?: r("en el walkie(?: talkie)? (?:pon|marca|agrega|añade) a (.+?) (?:como|de|en) favorit[oa]s?").find(s.t)
                ?.groupValues?.get(1)?.let(::walkieName)?.let { Args().put("name", it).put("favorite", true) }
        },
        Skill("walkie_calls_from", "walkie", "Quién me llama por el walkie", done = "Hecho: ya cambié quién te puede llamar por el walkie.") { s, _ ->
            val t = s.t
            if (!r(".*(?:en|por) el walkie(?: talkie)?").matches(t)) return@Skill null
            when {
                r("que (?:solo|solamente) me (?:llamen|puedan llamar) mis favoritos (?:en|por) el walkie(?: talkie)?").matches(t) -> Args().put("who", "favorites")
                r("que nadie me (?:llame|pueda llamar) (?:en|por) el walkie(?: talkie)?").matches(t) -> Args().put("who", "nobody")
                r("que (?:todos|cualquiera) me (?:llamen|llame|puedan llamar|pueda llamar) (?:en|por) el walkie(?: talkie)?").matches(t) -> Args().put("who", "everyone")
                else -> null
            }
        },
        Skill("walkie_link", "walkie", "Distancia en el walkie",
            read = whole("(?:que tan|cuan|a que distancia) (?:lejos )?(?:esta|estan) (?:.+ )?(?:en|por) el walkie(?: talkie)?",
                "(?:el )?alcance del walkie(?: talkie)?")),
        Skill("walkie_history", "walkie", "Historial del walkie",
            read = whole("que (?:tengo|hay) guardado en el walkie(?: talkie)?", "(?:el )?historial del walkie(?: talkie)?")),
        Skill("walkie_forget", "walkie", "Borrar el historial del walkie", confirm = "¿Borro el historial guardado del walkie?",
            done = "Historial del walkie borrado.") { s, _ ->
            val m = r("(?:borra|elimina|limpia) (?:el )?historial del walkie(?: talkie)?(?: del canal (\\d{1,2}))?").find(s.t) ?: return@Skill null
            val channel = m.groupValues[1].toIntOrNull()
            when { channel == null -> Args(); channel in 1..16 -> Args().put("channel", channel); else -> null }
        },
    )

    /** A walkie name as said («luis» → «Luis»): the walkie compares names without accents or case; at most 24 letters. */
    private fun walkieName(said: String): String? = said.trim().split(' ').filter { it.isNotEmpty() }
        .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }.takeIf { it.isNotEmpty() && it.length <= 24 }
}
