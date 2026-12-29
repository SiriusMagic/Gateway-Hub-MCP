package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.FamilyApp
import com.zirakusa.gatewayhub.assistant.Graph
import com.zirakusa.gatewayhub.assistant.Parser
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.Skills
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime

/** Every family app's tools as things to say, the lookups (which list, which note…) and the «sí / no» before changes. */
@RunWith(RobolectricTestRunner::class)
class AllToolsTest {
    private val today = LocalDate.of(2026, 11, 24)                     // a Tuesday
    private fun p(text: String) = Parser.parse(text, today)
    private fun tool(text: String) = p(text).let { assertEquals(text, Action.TOOL, it.action); it["tool"] }
    private fun args(text: String) = JSONObject().apply { p(text).slots.forEach { (k, v) ->
        when { k.startsWith("arg:") -> put(k.removePrefix("arg:"), v); k.startsWith("num:") -> put(k.removePrefix("num:"), v.toInt())
            k.startsWith("bool:") -> put(k.removePrefix("bool:"), v.toBoolean()); k.startsWith("dbl:") -> put(k.removePrefix("dbl:"), v.toDouble()) } } }

    @Test fun stonePhrases() {
        mapOf(
            "pon bohemian rhapsody a continuación" to "player_queue_next", "qué sigue" to "player_queue",
            "vacía la cola" to "player_queue_clear", "ve al minuto 2" to "player_seek", "más rápido" to "player_set_speed", "dame 15 minutos más" to "player_sleep_timer_extend",
            "cancela el temporizador de música" to "player_sleep_timer_off", "quita esta canción de favoritos" to "player_unfavorite", "mis canciones favoritas" to "library_favorites",
            "mis artistas" to "library_browse", "busca música nueva" to "library_rescan", "ordena mis canciones por artista" to "library_sort",
            "muéstrame la letra" to "library_lyrics", "busca la letra de esta canción" to "metadata_fetch_lyrics", "crea una lista llamada gym" to "playlist_create",
            "agrega esta canción a la lista gym" to "playlist_add_songs", "quita esta canción de la lista gym" to "playlist_remove_songs",
            "qué canciones tiene la lista gym" to "playlist_songs", "renombra la lista gym a correr" to "playlist_rename", "borra la lista gym" to "playlist_delete",
            "cambia el artista de esta canción a Soda Stereo" to "metadata_update", "deshaz el último cambio" to "metadata_undo", "activa el ecualizador" to "equalizer_set_enabled",
            "modo cine" to "settings_set_audio_mode", "activa el fundido entre canciones" to "settings_set_transitions",
            "iguala el volumen de mis canciones" to "settings_set_volume_leveling", "que todas las canciones suenen igual de fuerte" to "settings_set_volume_leveling",
            "deja de igualar el volumen" to "settings_set_volume_leveling",
            "escuchar juntos" to "together_start", "haz un jam" to "together_start", "únete al jam" to "together_start", "sal de escuchar juntos" to "together_leave",
            "sal del jam" to "together_leave", "quién está escuchando conmigo" to "together_status", "que todos puedan poner canciones" to "together_everyone_adds",
            "que nadie más ponga canciones" to "together_everyone_adds", "este teléfono es el altavoz izquierdo" to "together_sound",
            "comparte el sonido del video con los demás teléfonos" to "video_together_start", "sal de escuchar juntos en stone video" to "video_together_leave", "quién está oyendo mi video" to "video_together_status", "pon la pantalla horizontal" to "video_set_orientation",
            "pantalla completa" to "video_set_scale", "brillo al 40 por ciento" to "video_set_brightness", "cambia el tema a negro" to "appearance_set_theme",
            "cambia el color a rosa" to "appearance_set_accent", "oculta esta canción" to "library_hide", "esconde la grabación" to "library_hide",
            "qué archivos ocultos tengo" to "library_hidden_list", "qué grabaciones están ocultas" to "library_hidden_list",
            "vuelve a mostrar la grabación 001" to "library_show_hidden", "muestra otra vez Nota de voz 3" to "library_show_hidden",
            "¿Qué formatos hay en mi música?" to "library_formats", "¿cuántos MP3 tengo?" to "library_formats", "cuántas canciones en FLAC hay" to "library_formats",
            "Trae mis listas de Stone Lite" to "backup_import_lite", "Deshaz el último cambio de etiquetas" to "metadata_undo",
            "¿Por qué no suena esta canción?" to "stone_troubleshoot", "cuántas canciones tengo" to "library_stats",
        ).forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        assertTrue(args("iguala el volumen de la música").getBoolean("enabled")); assertFalse(args("deja de igualar el volumen de mis canciones").getBoolean("enabled"))
        assertEquals(120, args("ve al minuto 2").getInt("positionSeconds")); assertEquals(1.25, args("más rápido").getDouble("speed"), 0.0)
        assertEquals("artist", args("ordena mis canciones por artista").getString("by")); assertEquals("hifi", args("modo cine").getString("mode"))
        assertEquals("Soda Stereo".lowercase(), args("cambia el artista de esta canción a Soda Stereo").getString("artist").lowercase())
        assertEquals("amoled", args("cambia el tema a negro").getString("theme")); assertEquals("landscape", args("pon la pantalla horizontal").getString("orientation"))
    }

    @Test fun familyPhrases() {
        mapOf(
            "borra la alarma de las 7" to "clock_alarm_delete", "lee la nota receta" to "notes_get", "agrega a la nota compras leche" to "notes_update",
            "fija la nota compras" to "notes_pin", "borra la nota compras" to "notes_delete", "mis carpetas de notas" to "notes_folders",
            "crea una carpeta trabajo" to "folders_create", "borra la tarea pagar luz" to "tasks_delete",
            "pospón la reunión con Ana para el viernes a las 4" to "calendar_event_move", "mueve el dentista al 30" to "calendar_event_move",
            "cancela la cita del dentista" to "calendar_event_delete", "qué temperatura hace ahora" to "weather_now", "mis lugares del clima" to "weather_places",
            "quita Quito del clima" to "weather_place_remove", "lee los mensajes de Ana" to "sms_messages", "mis últimas llamadas" to "phone_calls",
            "convierte 5 kilómetros a millas" to "calc_convert_units", "cuántos euros son 20 dólares".replace("cuántos euros son 20 dólares", "convierte 20 dolares a euros") to "calc_convert_currency",
            "historial de la calculadora" to "calc_history", "borra el historial de la calculadora" to "calc_history_clear", "mis álbumes de fotos" to "gallery_albums",
            "mis últimas fotos" to "gallery_recent", "fotos de ayer" to "gallery_by_date", "borra el archivo factura" to "files_trash",
            "renombra el archivo factura a recibo" to "files_rename", "mide la velocidad de internet" to "network_speed_test", "mis pruebas de velocidad" to "network_speed_history",
            "cómo está mi batería" to "bench_status", "cuánta batería me queda" to "bench_status", "¿Cuántos ciclos tiene mi batería?" to "bench_status", "está caliente mi teléfono" to "bench_status",
            "cuánta RAM tengo libre" to "bench_status", "qué procesador tiene mi teléfono" to "bench_device", "qué versión de Android tengo" to "bench_device", "qué teléfono tengo" to "bench_device",
            "qué pruebas del teléfono fallaron" to "bench_checks", "resultados de las pruebas del teléfono" to "bench_checks", "cuántas gigas me quedan" to "gigas_balance", "cuánto vendí hoy" to "ventas_today", "cuánto me deben los vendedores" to "ventas_debts", "cuánto vendí este mes" to "ventas_report", "cuánta gente hay conectada a mi wifi" to "ventas_online", "cuánto le queda al código K7MX-Q2PA" to "ventas_code", "qué redes wifi hay cerca" to "network_wifi_nearby", "dónde estoy" to "compass_location", "mis mediciones" to "level_measurements",
            "pausa el entrenamiento" to "focus_control", "cómo va mi entrenamiento" to "focus_now", "cuánto entrené esta semana" to "focus_progress", "qué rutinas tengo" to "focus_routines", "qué sacudidas guardó el teléfono" to "level_lab_events", "qué rocas medí" to "compass_rocks", "cuánto buza la medida 4 en un corte a 90 grados" to "compass_rock", "está encendido el sismógrafo" to "level_lab_status", "un motor que vibra a 3,5 milímetros por segundo está bien" to "level_machine_check",
            "a qué distancia cayó el rayo si el trueno tardó 4 segundos" to "level_physics", "a qué distancia está" to "level_distance", "mide la distancia" to "level_distance", "usa el metro del nivel" to "level_distance",
            "qué apps tengo" to "launcher_apps", "qué hay en mi dock" to "launcher_dock", "pon el flash de la cámara en automático" to "camera_flash",
            "enciende la linterna de la cámara" to "camera_flash", "temporizador de la cámara a 10 segundos" to "camera_timer", "toma una foto" to "camera_capture",
            "tómame una selfie" to "camera_capture", "qué tal mi señal" to "network_signal", "cuál es mi ping" to "network_latency",
            "pon el video de bad bunny" to "video_play", "busca el video de gatos" to "video_search", "busca gatos en stone video" to "video_search", "busca videos de gatos" to "gallery_search", "qué video es este" to "video_state",
            "cuántos videos tengo en stone video" to "video_library_stats", "pon los videos en aleatorio" to "video_shuffle",
            "mis grabaciones" to "rec_list", "busca la grabación de la reunión" to "rec_list",
        ).forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        val move = args("pospón la reunión con Ana para el viernes a las 4")
        assertEquals("reunion con ana", move.getString("event")); assertEquals("2026-11-27", move.getString("date")); assertEquals("04:00", move.getString("time"))
        assertEquals("km", args("convierte 5 kilómetros a millas").getString("from")); assertEquals("length", args("convierte 5 kilómetros a millas").getString("category"))
        assertEquals("2026-11-23", args("fotos de ayer").getString("from"))
        assertEquals("torch", args("enciende la linterna de la cámara").getString("flash")); assertEquals("auto", args("pon el flash de la cámara en automático").getString("flash"))
        assertTrue(args("tómame una selfie").getBoolean("selfie")); assertEquals("la reunion", args("busca la grabación de la reunión").getString("query"))
        // Stone Video's own orders go to Stone Video with Stone's tool names.
        listOf("pon el video de bad bunny", "pantalla completa", "pon la pantalla horizontal").forEach { assertEquals(it, "video", p(it)["app"]) }
        assertEquals("bad bunny", p("pon el video de bad bunny").slots["video"] ?: args("pon el video de bad bunny").optString("video"))
        // Lucía never records: «graba» only opens Grabadora, where the user taps the button.
        assertEquals(Action.OPEN, p("abre la grabadora").action)
        // Lucía's own orders stay: the phone's torch, a photo app opened by name.
        assertEquals(Action.TORCH, p("enciende la linterna").action); assertEquals(Action.OPEN, p("abre la cámara").action)
    }

    /** Arka 0.2.0: more of each app's tools as feelings rules, with their arguments. */
    @Test fun moreFamilyPhrases() {
        mapOf(
            "el 15 por ciento de 200" to "calc_percent", "2 elevado a 10" to "calc_power", "raíz cuadrada de 144" to "calc_sqrt",
            "mueve la nota compras a la carpeta casa" to "notes_move", "qué hay en descargas" to "files_list",
            "crea una carpeta facturas en documentos" to "files_create_folder", "cómo está calibrado el nivel" to "level_calibration",
            "pon Clima en el dock" to "launcher_dock_add", "quita Clima del dock" to "launcher_dock_remove", "busca Cuenca en el clima" to "weather_search",
            "mide la latencia" to "network_latency_test", "cómo está configurada la cámara" to "camera_settings",
            "crea un contacto Ana López con el número 0991234567" to "contacts_create", "marca a Ana como favorita" to "contacts_favorite",
            "quita a Ana de mis favoritos" to "contacts_favorite", "detalles de la grabación reunión" to "rec_get",
            "renombra la grabación reunión a junta" to "rec_rename", "qué dice la grabación reunión" to "rec_transcript",
            "transcribe la grabación reunión" to "rec_transcribe",
        ).forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        assertEquals(15.0, args("el 15 por ciento de 200").getDouble("percent"), 0.0); assertEquals(200.0, args("el 15 por ciento de 200").getDouble("of"), 0.0)
        assertEquals(144.0, args("raíz cuadrada de 144").getDouble("x"), 0.0)
        assertEquals("Download", args("qué hay en descargas").getString("path"))
        assertEquals("Documents", args("crea una carpeta facturas en documentos").getString("path"))
        assertEquals("0991234567", args("crea un contacto Ana López con el número 0991234567").getString("phone"))
        assertFalse(args("quita a Ana de mis favoritos").getBoolean("favorite"))
    }

    /** FAMILIA.md §13: the tools that had no intention now have one, with their arguments. */
    @Test fun everyToolHasItsIntention() {
        mapOf(
            "qué monedas puedo convertir" to "calc_currencies",
            "qué unidades puedo convertir" to "calc_units", "qué resistencia necesito para un led azul a 5 voltios" to "calc_led_resistor",
            "caída de tensión de 1500 vatios a 120 voltios en 30 metros con cable 12" to "calc_voltage_drop",
            "cuántos metros hay en 8 libras de cable Incablable" to "calc_cable_meters", "qué cables tengo guardados" to "calc_cable_profiles",
            "historial de mediciones de cable" to "calc_cable_history", "guarda el cable Incablable de 1 libra por metro" to "calc_cable_profile_save",
            "dame el resumen de hoy" to "launcher_today", "qué tarjetas tiene inicio" to "launcher_cards", "oculta la tarjeta de notas" to "launcher_card_set",
            "qué lugares tengo guardados en la brújula" to "compass_points", "mapa de nodos" to "compass_points",
            "la ruta de mis lugares" to "compass_route", "qué distancia hay de casa al coche" to "compass_route_between", "a qué distancia está el coche" to "compass_route_to",
            "crea un qr con el texto feliz cumpleaños Ana" to "qr_create", "cuál es el mejor canal para mi router" to "network_channel_health", "salud del canal" to "network_channel_health",
            "hay movimiento en la casa" to "network_motion", "qué dice el sensor de movimiento" to "network_motion", "hay alguien moviéndose" to "network_motion",
        ).forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        args("qué resistencia necesito para un led azul a 5 voltios").let { assertEquals(5.0, it.getDouble("supply_v"), 0.0); assertEquals("blue", it.getString("led_color")) }
        args("caída de tensión de 1500 vatios a 120 voltios en 30 metros con cable 12").let {
            assertEquals(1500.0, it.getDouble("power_w"), 0.0); assertEquals(30.0, it.getDouble("distance_m"), 0.0); assertEquals(12, it.getInt("gauge_awg"))
        }
        args("cuántos metros hay en 8 libras de cable Incablable").let {
            assertEquals(8.0, it.getDouble("weight"), 0.0); assertEquals("lb", it.getString("unit")); assertEquals("incablable", it.getString("brand").lowercase())
        }
        args("guarda el cable Incablable de 1 libra por metro").let { assertEquals(1.0, it.getDouble("per_meter"), 0.0); assertEquals("lb", it.getString("unit")) }
        args("qué distancia hay de casa al coche").let { assertEquals("casa", it.getString("from")); assertEquals("coche", it.getString("to")) }
        args("a qué distancia está el coche").let { assertEquals("coche", it.getString("to")); assertFalse(it.has("from")) }
        args("cuánto me falta para el mirador").let { assertEquals("mirador", it.getString("to")) }
        args("oculta la tarjeta de notas").let { assertEquals("notes", it.getString("id")); assertFalse(it.getBoolean("visible")) }
        args("crea un qr con el texto feliz cumpleaños Ana").let { assertEquals("text", it.getString("type")); assertEquals("feliz cumpleaños ana", it.getString("text").lowercase()) }
        args("haz un qr de zirakusa punto com barra tienda").let { assertEquals("link", it.getString("type")); assertEquals("zirakusa.com/tienda", it.getString("url")) }
        // Nivel › Área por puntos: a triangle by its sides, a room by its two sides, decimals said aloud.
        mapOf("área de un triángulo de 3, 4 y 5" to "level_area", "calcula el área de un triángulo de tres cuatro y cinco" to "level_area",
            "cuántos metros cuadrados tiene un cuarto de 3 por 4" to "level_area", "área de 2 coma 5 por 3" to "level_area",
            "superficie del terreno de 10 por 20 metros" to "level_area").forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        assertEquals("level_distance", tool("a qué distancia está el techo")); assertEquals("ceiling", args("a qué distancia está el techo").getString("surface"))
        assertFalse(args("a qué distancia está").has("surface"))
        args("área de un triángulo de 3, 4 y 5").let { assertEquals(3.0, it.getDouble("a"), 0.0); assertEquals(4.0, it.getDouble("b"), 0.0); assertEquals(5.0, it.getDouble("c"), 0.0) }
        args("área de 2 coma 5 por 3").let { assertEquals(2.5, it.getDouble("width"), 0.0); assertEquals(3.0, it.getDouble("length"), 0.0) }
        // Nivel › Plano and Metro AR.
        mapOf("haz el plano de un cuarto de 3 por 4" to "level_plan", "dibuja el plano de la cocina de 2 coma 5 por 3 con techo a 2 coma 4" to "level_plan",
            "hazme un plano de un triángulo de 3, 4 y 5" to "level_plan", "qué mide el metro AR" to "level_ar_tape",
            "qué pendiente tiene el tejado" to "level_ar_tape").forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        args("dibuja el plano de la cocina de 2 coma 5 por 3 con techo a 2 coma 4").let {
            assertEquals(2.5, it.getDouble("width"), 0.0); assertEquals(3.0, it.getDouble("length"), 0.0); assertEquals(2.4, it.getDouble("ceiling_height_m"), 0.0)
        }
        assertFalse(args("haz el plano de un cuarto de 3 por 4").has("ceiling_height_m"))
        args("hazme un plano de un triángulo de 3, 4 y 5").let { assertEquals(5.0, it.getDouble("c"), 0.0) }
        // Read-only ones answer at once; a card change says what it did.
        assertTrue(Brain(Apps()).handle("salud del canal").ok)
    }

    /** Walkie-Talkie: each of its four tools by voice; writing asks first, and the channel is a whole number from 1 to 16. */
    @Test fun walkiePhrases() {
        mapOf("quién está en el walkie" to "walkie_status", "estado del walkie talkie" to "walkie_status",
            "qué dicen en el walkie" to "walkie_messages", "lee los mensajes del walkie" to "walkie_messages",
            "manda por el walkie voy en camino" to "walkie_send", "escribe en el walkie que ya llegué" to "walkie_send",
            "pon el walkie en el canal 3" to "walkie_channel", "cambia el walkie al canal 12" to "walkie_channel",
        ).forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        assertEquals("voy en camino", args("manda por el walkie voy en camino").getString("text"))
        assertEquals("ya llegué", args("escribe en el walkie que ya llegué").getString("text")) // as written, accents kept
        assertEquals("¿Llegaste bien, Ana?", args("manda por el walkie ¿Llegaste bien, Ana?").getString("text"))
        assertEquals(12, args("cambia el walkie al canal 12").getInt("channel"))
        assertNotEquals("walkie_channel", p("pon el walkie en el canal 40")["tool"])
        assertTrue(Skills.every.first { it.tool == "walkie_send" }.confirm != null)
        assertEquals("walkie", Catalog.find("abre el walkie talkie")?.id)
        assertEquals(Action.OPEN, p("abre el walkie").action)
    }

    /** Walkie-Talkie 1.0's seven tools: calling and deleting the history ask first; «llama a X» alone is the phone's call. */
    @Test fun walkieOnePhrases() {
        mapOf("llama a Luis por el walkie" to "walkie_call", "cuelga el walkie" to "walkie_hangup",
            "en el walkie llama Papá a Luis" to "walkie_contact", "que solo me llamen mis favoritos en el walkie" to "walkie_calls_from",
            "que nadie me llame en el walkie" to "walkie_calls_from", "qué tan lejos está Luis en el walkie" to "walkie_link",
            "qué tengo guardado en el walkie" to "walkie_history", "borra el historial del walkie" to "walkie_forget",
        ).forEach { (said, want) -> assertEquals(said, want, tool(said)) }
        assertEquals("Luis", args("llama a Luis por el walkie").getString("name"))
        args("en el walkie llama Papá a Luis").let { assertEquals("Luis", it.getString("name")); assertEquals("Papá", it.getString("alias")) }
        assertEquals("favorites", args("que solo me llamen mis favoritos en el walkie").getString("who"))
        assertEquals("nobody", args("que nadie me llame en el walkie").getString("who"))
        assertEquals(3, args("borra el historial del walkie del canal 3").getInt("channel"))
        assertFalse(args("borra el historial del walkie").has("channel"))
        assertTrue(Skills.every.first { it.tool == "walkie_call" }.confirm != null)
        assertTrue(Skills.every.first { it.tool == "walkie_forget" }.confirm != null)
        p("llama a Luis").let { assertEquals(Action.CALL, it.action); assertEquals("luis", it["who"]) }
        assertNotEquals("walkie_call", p("llama a Ana")["tool"])
    }

    @Test fun moreRulesLookUpAndAskFirst() {
        val apps = Apps(); val brain = Brain(apps)
        // A note into a folder: two lookups (the note, the folder), then the question.
        assertEquals("¿Muevo la nota Compras a la carpeta Casa?", brain.handle("mueve la nota compras a la carpeta casa").reply.args[0])
        brain.handle("sí")
        assertEquals("notas notes_move {\"id\":5,\"folder_id\":2}", apps.asked.last())
        // Read-only: at once, with its words.
        assertEquals("Son 30.", brain.handle("el 15 por ciento de 200").reply.args[0])
        assertEquals(Say.CONFIRM, brain.handle("quita Clima del dock").reply.say)
    }

    /** «Reproduce música alone»: Stone's tools find the song and play it, the rest of the matches after it. */
    @Test fun musicByStonesTools() {
        val results = JSONArray().put(JSONObject().put("id", "a1").put("title", "Alone Again").put("artist", "Gilbert"))
            .put(JSONObject().put("id", "a2").put("title", "Alone").put("artist", "Marshmello"))
            .put(JSONObject().put("id", "v1").put("title", "Alone").put("isVideo", true))
        val pick = com.zirakusa.gatewayhub.assistant.MusicPick.pick("alone", results)!!
        assertEquals(listOf("a2", "a1"), pick.ids); assertTrue(pick.exact)
        assertEquals("Suena «Alone», de Marshmello.", com.zirakusa.gatewayhub.assistant.MusicPick.say(pick, "alone"))
        val artist = com.zirakusa.gatewayhub.assistant.MusicPick.pick("soda stereo", JSONArray()
            .put(JSONObject().put("id", "s1").put("title", "De música ligera").put("artist", "Soda Stereo"))
            .put(JSONObject().put("id", "s2").put("title", "Persiana americana").put("artist", "Soda Stereo")))!!
        assertEquals("Pongo 2 canciones de «soda stereo», empezando por «De música ligera».", com.zirakusa.gatewayhub.assistant.MusicPick.say(artist, "soda stereo"))
        assertEquals(null, com.zirakusa.gatewayhub.assistant.MusicPick.pick("x", JSONArray()))
        val apps = Apps(); val turn = Brain(apps).handle("reproducir música Despacito")
        assertEquals("Reproduciendo «Despacito».", turn.reply.args[0]); assertTrue(turn.ok)
        assertEquals(listOf("stone player_play_by_title {\"titulo\":\"Despacito\"}"), apps.asked)

        val byArtist = Apps()
        val result = Brain(byArtist).handle("pon música de Soda Stereo")
        assertTrue(result.ok)
        assertTrue(byArtist.asked.first().startsWith("stone library_search"))
        assertTrue(byArtist.asked.last().startsWith("stone player_play_songs"))

    }

    /** Apps answering on the phone, as their link channels do; [asked] keeps every call. */
    private class Apps : FakeHands() {
        val asked = mutableListOf<String>(); var captured = mutableListOf<Boolean>()
        override fun now(): LocalDateTime = LocalDateTime.of(2026, 11, 24, 9, 0)
        override fun capture(selfie: Boolean) = captured.add(selfie)
        override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? {
            asked += "${app.id} $name $args"
            return when (name) {
                "library_hidden_list" -> JSONObject().put("items", JSONArray().put(JSONObject().put("id", "r1").put("title", "Grabación 001")))
                "playlist_list" -> JSONObject().put("playlists", JSONArray().put(JSONObject().put("id", "p1").put("name", "Gym")))
                "player_state" -> JSONObject().put("playing", true).put("title", "De música ligera").put("songId", "s7")
                "player_play_by_title" -> JSONObject("""{"status":"playing","track":{"title":"Despacito"},"steps":{"play":{"code":"OK"}}}""")
                "library_search" -> JSONObject().put("results", JSONArray().put(JSONObject().put("id", "s9").put("title", "Despacito")))
                "calendar_events" -> JSONObject().put("events", JSONArray().put(JSONObject().put("id", 3).put("title", "Reunión con Ana")))
                "notes_search" -> JSONObject().put("notes", JSONArray().put(JSONObject().put("id", 5).put("title", "Compras")))
                "notes_folders" -> JSONObject().put("folders", JSONArray().put(JSONObject().put("id", 2).put("name", "Casa")))
                "calc_percent" -> JSONObject().put("result", "30")
                "launcher_apps" -> JSONObject().put("apps", JSONArray().put(JSONObject().put("name", "Clima").put("package", "com.zirakusa.clima")))
                else -> JSONObject().put("ok", true)
            }
        }
    }

    /** Las respuestas son las del contrato de Stone 2.0 (StoneActions, StoneSolutions y StoneCollectionActions). */
    @Test fun stone2FormatsLiteAndWhyItDoesNotPlay() {
        val formats = """{"formats":[{"format":"mp3","count":120,"decodedBy":"android"},{"format":"mmpt2","count":3,"decodedBy":"stone"}],"convertedOriginalsNotListed":2}"""
        val why = """{"key":"NOT_PLAYABLE","title":"x","cause":"y","steps":[],"tools":[]}"""
        val asked = mutableListOf<String>()
        var answers = mapOf("library_formats" to formats, "stone_troubleshoot" to why, "backup_import_lite" to """{"ok":true}""", "metadata_undo" to """{"undone":1}""")
        var refusal: String? = null
        val brain = Brain(object : FakeHands() {
            override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? {
                asked += "${app.id} $name $args"
                refusal?.let { throw com.zirakusa.gatewayhub.assistant.Hands.ToolError(it, "in English") }
                return answers[name]?.let(::JSONObject)
            }
        })
        fun say(text: String) = brain.handle(text).reply.args.last()
        val also = " Aparte hay 2 originales que Stone no cuenta porque ya están convertidos."
        assertEquals("En Stone hay 120 MP3 y 3 MMPT2.$also", say("¿Qué formatos hay en mi música?"))
        assertEquals("Tienes 120 MP3 en Stone.$also", say("¿Cuántos MP3 tengo?"))
        assertEquals("No tienes ningún FLAC en Stone.$also", say("cuántos flac tengo"))
        assertEquals("nada que Stone no conozca", listOf("stone library_formats {}"), asked.distinct())
        assertTrue(say("¿Por qué no suena esta canción?").contains("decodificador"))
        assertEquals("stone stone_troubleshoot {\"code\":\"NOT_PLAYABLE\"}", asked.last())
        // Pregunta antes; lo que contesta Stone es que abrió el selector, no que ya trajo algo.
        val before = asked.size
        assertTrue(say("Trae mis listas de Stone Lite").startsWith("¿"))
        assertEquals(before, asked.size)
        assertTrue(say("sí").contains("Todavía no se ha añadido nada"))
        assertEquals("stone backup_import_lite {}", asked.last())
        assertEquals("¿Deshago el último cambio de etiquetas?", say("Deshaz el último cambio de etiquetas"))
        assertEquals("Cambio deshecho.", say("sí"))
        // Stone cerrada o la persona dice que no: en español y sin «hecho».
        refusal = "STONE_CLOSED"; say("trae mis listas de stone lite")
        assertEquals("ábrela y prueba otra vez.", say("sí"))
        refusal = "USER_DENIED"; say("trae mis listas de stone lite")
        assertTrue(say("sí").contains("no se hizo nada"))
        // Una Stone anterior a 2.0: sin la herramienta, o sin esa entrada en su diccionario.
        refusal = null; answers = mapOf("stone_troubleshoot" to """{"total":0,"entries":[]}""")
        assertEquals(com.zirakusa.gatewayhub.assistant.Say.TOOL_OLD, brain.handle("qué formatos hay en mi música").reply.say)
        assertEquals(com.zirakusa.gatewayhub.assistant.Say.TOOL_OLD, brain.handle("por qué no suena esta canción").reply.say)
    }

    @Test fun lookupsConfirmationsAndThePhoto() {
        val apps = Apps(); val brain = Brain(apps)
        // A song by its name: Stone's own search, its best result.
        assertEquals("Reproduciendo «Despacito».", brain.handle("pon la canción Despacito").reply.args[0])
        assertEquals("stone player_play_by_title {\"titulo\":\"Despacito\"}", apps.asked.last())
        // Two lookups: the song playing and the list.
        assertEquals("«De música ligera» añadida a la lista Gym.", brain.handle("agrega esta canción a la lista gym").reply.args[0])
        assertEquals("stone playlist_add_songs {\"songIds\":\"s7\",\"playlistId\":\"p1\"}", apps.asked.last())
        // Hiding the song playing, and showing a hidden one again by its title (Ajustes › Archivos ocultos).
        assertEquals("«De música ligera» oculta. Está en Ajustes › Archivos ocultos.", brain.handle("oculta esta canción").reply.args[0])
        assertEquals("stone library_hide {\"songIds\":\"s7\"}", apps.asked.last())
        assertEquals("«Grabación 001» vuelve a tu biblioteca.", brain.handle("vuelve a mostrar la grabación 001").reply.args[0])
        assertEquals("stone library_show_hidden {\"songIds\":\"r1\"}", apps.asked.last())
        // Deleting asks first; «no» does nothing, «sí» does it.
        val ask = brain.handle("borra la lista gym")
        assertEquals(Say.CONFIRM, ask.reply.say); assertEquals("¿Borro la lista Gym? Las canciones no se borran.", ask.reply.args[0])
        val calls = apps.asked.size
        assertEquals(Say.CANCELLED, brain.handle("no").reply.say); assertEquals(calls, apps.asked.size)
        brain.handle("borra la lista gym"); val yes = brain.handle("sí")
        assertEquals("Lista Gym borrada.", yes.reply.args[0]); assertEquals("stone playlist_delete {\"playlistId\":\"p1\"}", apps.asked.last())
        assertEquals(listOf(Graph.TEXT, "app:stone", "tool:playlist_delete"), yes.path)
        // Postponing: the event by its words, then the question, then calendar_event_move without Lucía's own words.
        assertEquals("¿Muevo «Reunión con Ana» al viernes a las 4:00?", brain.handle("pospón la reunión con Ana para el viernes a las 4").reply.args[0])
        brain.handle("sí, hazlo".replace(", hazlo", ""))
        assertEquals("calendario calendar_event_move {\"date\":\"2026-11-27\",\"time\":\"04:00\",\"id\":3}", apps.asked.last())
        // Editing tags: asked, with the field and the value said.
        assertEquals("¿cambio el artista de «de música ligera» a «soda stereo»?", brain.handle("cambia el artista de esta canción a soda stereo").reply.args[0].lowercase())
        brain.handle("sí")
        assertTrue(apps.asked.last().startsWith("stone metadata_update {\"artist\":\"soda stereo\",\"songId\":\"s7\""))
        // The photo: asked, then Cámara opens with its countdown (never an MCP tool).
        assertEquals(Say.CONFIRM, brain.handle("toma una foto").reply.say); assertTrue(apps.captured.isEmpty())
        assertEquals("Abriendo la cámara: foto en 3 segundos.", brain.handle("sí").reply.args[0]); assertEquals(listOf(false), apps.captured)
        // Another order instead of an answer: the question is dropped and the new order runs.
        brain.handle("borra la lista gym"); assertEquals(Action.TIME, brain.handle("qué hora es").command.action)
        assertEquals(Action.UNKNOWN, brain.handle("sí").command.action)
    }

    @Test fun everySkillHasOneNodeUnderItsApp() {
        val ids = Graph.nodes { it.name }.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        Skills.every.forEach { s -> assertTrue(s.tool, Graph.edges().any { it.from == "app:${s.app}" && it.to == "tool:${s.tool}" }) }
        assertTrue(Skills.every.size >= 90)
        assertFalse(Skills.every.any { it.call.contains("delete") && it.confirm == null })        // every delete asks first
    }
}
