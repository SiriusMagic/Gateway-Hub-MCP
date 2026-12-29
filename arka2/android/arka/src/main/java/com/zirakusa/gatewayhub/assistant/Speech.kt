package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.Idioma.t
import java.time.LocalDate
import java.time.OffsetDateTime
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Lucía says after a family app's tool answered: short Spanish, the first few items, never codes or ids. A few
 * tools have their own words (the next alarm, the time in a city, the free space…); lists are read the same way for
 * every app («Tienes 3 tareas: comprar pan, …»). Pure.
 */
object Speech {
    private const val READ = 3

    /** The noun of each list the apps return. */
    private val RESULTADOS = Dos("resultados", "results")
    private val CODIGOS = Dos("códigos", "codes")
    private val FOTOS = Dos("fotos", "photos")
    private val nouns = mapOf("alarms" to Dos("alarmas", "alarms"), "tasks" to Dos("tareas", "tasks"), "notes" to Dos("notas", "notes"), "events" to Dos("eventos", "events"),
        "holidays" to Dos("feriados", "holidays"), "messages" to Dos("mensajes", "messages"), "calls" to Dos("llamadas", "calls"), "birthdays" to Dos("cumpleaños", "birthdays"),
        "contacts" to Dos("contactos", "contacts"), "files" to Dos("archivos", "files"), "items" to CODIGOS, "history" to CODIGOS, "codes" to CODIGOS, "days" to Dos("días", "days"),
        "results" to RESULTADOS, "playlists" to Dos("listas", "playlists"), "threads" to Dos("conversaciones", "conversations"), "photos" to FOTOS, "media" to FOTOS,
        "recordings" to Dos("grabaciones", "recordings"))
    private val singular = listOf(Dos("alarma", "alarm"), Dos("tarea", "task"), Dos("nota", "note"), Dos("evento", "event"), Dos("feriado", "holiday"), Dos("mensaje", "message"),
        Dos("llamada", "call"), Dos("cumpleaños", "birthday"), Dos("contacto", "contact"), Dos("archivo", "file"), Dos("código", "code"), Dos("día", "day"), Dos("resultado", "result"),
        Dos("lista", "playlist"), Dos("conversación", "conversation"), Dos("foto", "photo"), Dos("grabación", "recording")).associateBy { una -> nouns.values.first { it.en == una.en + "s" } }
    private val names = listOf("title", "text", "name", "label", "holiday", "who", "from", "display_name", "city", "number", "path", "preview")
    private val months = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")

    private val presets = mapOf("bass" to Dos("más graves", "more bass"), "treble" to Dos("más agudos", "more treble"), "voice" to Dos("la voz resaltada", "voice boosted"), "normal" to Dos("sonido normal", "normal sound"))

    /** [args]: what was asked (the answer of some tools is only «ok»). */
    fun say(tool: String, r: JSONObject, today: LocalDate, args: JSONObject = JSONObject()): String =
        // Still waiting for the person on the app: say so, never «Listo» ([ToolStatus]).
        if (ToolStatus.isWaiting(r)) ToolStatus.waitingText(null, tool, r)
        else said(tool, r, today, args)

    private fun said(tool: String, r: JSONObject, today: LocalDate, args: JSONObject): String = when (tool) {
        "player_set_shuffle", "player_set_shuffle_off" -> if (args.optBoolean("enabled")) t("Modo aleatorio activado.", "Shuffle on.") else t("Aleatorio desactivado: en orden.", "Shuffle off: in order.")
        "player_set_repeat" -> when (args.optString("mode")) { "one" -> t("Repetiré esta canción.", "I will repeat this song."); "all" -> t("Repetiré toda la lista.", "I will repeat the whole list."); else -> t("Sin repetir.", "Repeat off.") }
        "player_state" -> if (!r.optBoolean("playing") && r.optString("title").isBlank()) t("No está sonando nada.", "Nothing is playing.") else
            (if (r.optBoolean("playing")) t("Suena ", "Playing ") else t("En pausa: ", "Paused: ")) + t("«${r.optString("title")}»", "“${r.optString("title")}”") + r.optString("artist").takeIf { it.isNotBlank() && it != "null" }?.let { t(" de $it", " by $it") }.orEmpty() + "."
        "player_set_favorite" -> t("Añadida a tus favoritos.", "Added to your favorites.")
        "library_lyrics" -> r.optString("lyrics").trim().takeIf { it.isNotBlank() }?.let { t("«${r.optString("title")}»:\n", "“${r.optString("title")}”:\n") + it.lines().take(8).joinToString("\n") }
            ?: t("Esta canción no tiene letra guardada. Di «busca la letra».", "This song has no saved lyrics. Say “busca la letra”.")
        "together_status", "video_together_status" -> together(r)
        "library_formats" -> formats(r, args.optString("_format"))
        "stone_troubleshoot" -> t("Si Stone dice que no puede con ella, este teléfono no trae el decodificador de ese formato, o el archivo está dañado. Convertirla en Stone no ayuda, porque usa los mismos decodificadores: hay que convertirla fuera del teléfono.",
            "If Stone says it can’t play it, this phone doesn’t have the decoder for that format, or the file is damaged. Converting it in Stone doesn’t help, because it uses the same decoders: it has to be converted outside the phone.")
        "notes_get" -> (r.optJSONObject("note") ?: r).let { n -> listOf(n.optString("title"), n.optString("body").ifBlank { n.optString("text") }.take(400)).filter { it.isNotBlank() }.joinToString(":\n") }
        "weather_now" -> listOf("temperature", "temp", "temperature_c").firstNotNullOfOrNull { k -> r.opt(k)?.takeIf { it != JSONObject.NULL } }
            ?.let { t -> t("Ahora hay $t grados", "It is $t degrees now") + r.optString("sky").ifBlank { r.optString("condition") }.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty() + "." } ?: list(r, today)
        "calc_convert_units", "calc_convert_currency" -> listOf("result", "value", "text", "display").firstNotNullOfOrNull { k -> r.opt(k)?.takeIf { it != JSONObject.NULL }?.toString() }
            ?.let { t("Son $it.", "It is $it.") } ?: list(r, today)
        "player_sleep_timer" -> args.optInt("minutes").let { if (it == 0) t("Temporizador de música cancelado.", "Music timer cancelled.") else t("La música se detendrá en $it minutos.", "The music will stop in $it minutes.") }
        "equalizer_set_preset" -> (presets[args.optString("preset")]?.toString() ?: args.optString("preset")).let { t("Ecualizador: $it.", "Equalizer: $it.") }
        "clock_alarm_enable" -> (args.optString("time") to args.optBoolean("enabled")).let { (h, on) -> t("Alarma de las $h ${if (on) "encendida" else "apagada"}.", "The $h alarm is ${if (on) "on" else "off"}.") }
        "camera_settings_set" -> (if (args.has("watermark")) t("Marca de agua", "Watermark") else t("Cuadrícula", "Grid")) + if (args.optBoolean(if (args.has("watermark")) "watermark" else "grid")) t(" activada.", " on.") else t(" desactivada.", " off.")
        "clock_next_alarm" -> r.optJSONObject("alarm")?.let { a ->
            t("Tu próxima alarma es a las ", "Your next alarm is at ") + a.optString("time") + label(a) + r.optString("in_text").takeIf { it.isNotBlank() }?.let { t(", en ${it.replace(" d", " días")}", ", in ${it.replace(" d", " days")}") }.orEmpty() + "."
        } ?: t("No tienes ninguna alarma activa.", "You have no alarm on.")
        "clock_alarms" -> r.optJSONArray("alarms").objects().let { list ->
            if (list.isEmpty()) t("No tienes alarmas.", "You have no alarms.") else plural(list.size, t("alarma", "alarm"), t("alarmas", "alarms")).let { t("Tienes ${list.size} $it: ", "You have ${list.size} $it: ") } +
                list.take(READ + 2).joinToString(", ") { it.optString("time") + if (it.optBoolean("enabled", true)) "" else t(" (apagada)", " (off)") } + "."
        }
        "clock_world_time" -> t("En ${r.optString("city")} son las ${r.optString("time")}.", "It is ${r.optString("time")} in ${r.optString("city")}.")
        "level_area" -> t("Son ${r.optString("text")}.", "It is ${r.optString("text")}.")
        "level_plan" -> t("${r.optString("text")}. El dibujo está en Herramientas › Área › Plano.", "${r.optString("text")}. The drawing is in Herramientas › Área › Plano.")
        "level_ar_tape" -> buildString {
            append(t("Del teléfono a la mira hay ${r.optString("text")}.", "From the phone to the target: ${r.optString("text")}."))
            r.optJSONObject("tape")?.let { t ->
                append(t(" Desde la marca: ${t.optDouble("straight_m")} metros, pendiente de ${t.optDouble("slope_degrees")} grados.", " From the mark: ${t.optDouble("straight_m")} meters, slope of ${t.optDouble("slope_degrees")} degrees."))
            }
        }
        "level_distance" -> t("Está a ${r.optString("text")}", "It is ${r.optString("text")} away") + (r.optDouble("uncertainty_m").takeIf { !it.isNaN() }
            ?.let { t(", más o menos ${Math.round(it * 100)} cm.", ", give or take ${Math.round(it * 100)} cm.") } ?: ".")
        "level_calibration" -> if (!r.optBoolean("calibrated")) t("El nivel no está calibrado: usa el cero de fábrica.", "The level is not calibrated: it uses the factory zero.") else
            t("El nivel está calibrado: ${r.optDouble("offset_x_degrees")}° de lado y ${r.optDouble("offset_y_degrees")}° de frente.", "The level is calibrated: ${r.optDouble("offset_x_degrees")}° sideways and ${r.optDouble("offset_y_degrees")}° front to back.")
        "camera_settings" -> t("Cámara: modo ${r.optString("mode")}, flash ${r.optString("flash")}, temporizador ${r.optString("timer")}, formato ${r.optString("ratio")}", "Camera: mode ${r.optString("mode")}, flash ${r.optString("flash")}, timer ${r.optString("timer")}, format ${r.optString("ratio")}") +
            (if (r.optBoolean("hdr")) ", HDR" else "") + (if (r.optBoolean("grid")) t(", cuadrícula", ", grid") else "") + "."
        "calc_evaluate", "calc_percent", "calc_power", "calc_sqrt" -> listOf("result", "value", "text", "display").firstNotNullOfOrNull { k -> r.opt(k)?.takeIf { it != JSONObject.NULL }?.toString() }
            ?.let { t("Son $it.", "It is $it.") } ?: list(r, today)
        "files_storage" -> if (r.has("freeBytes")) t("Te quedan ${gb(r.optLong("freeBytes"))} libres de ${gb(r.optLong("totalBytes"))}.", "You have ${gb(r.optLong("freeBytes"))} free of ${gb(r.optLong("totalBytes"))}.") else list(r, today)
        "gallery_stats" -> (plural(r.optInt("photos"), t("foto", "photo"), t("fotos", "photos")) to plural(r.optInt("videos"), t("video", "video"), t("videos", "videos"))).let { (f, v) -> t("Tienes ${r.optInt("photos")} $f y ${r.optInt("videos")} $v.", "You have ${r.optInt("photos")} $f and ${r.optInt("videos")} $v.") }
        "tasks_list" -> r.optJSONArray("tasks").objects().filter { !it.optBoolean("done") }.let { open ->
            if (open.isEmpty()) t("No tienes tareas pendientes.", "You have no pending tasks.") else plural(open.size, t("tarea pendiente", "pending task"), t("tareas pendientes", "pending tasks")).let { t("Tienes ${open.size} $it: ", "You have ${open.size} $it: ") } +
                open.take(READ).joinToString(", ") { it.optString("text") } + if (open.size > READ) t(" y más.", " and more.") else "."
        }
        "tasks_create" -> t("Tarea añadida: ${r.optString("text")}.", "Task added: ${r.optString("text")}.")
        "tasks_complete" -> t("Hecho: ${r.optString("text")}.", "Done: ${r.optString("text")}.")
        "calendar_event_create" -> r.optJSONObject("event")?.let { t("Evento creado: ${it.optString("title")}, ${when_(it, today)}.", "Event created: ${it.optString("title")}, ${when_(it, today)}.") } ?: t("Evento creado.", "Event created.")
        else -> BuildSpeech.say(tool, r, args) ?: LabSpeech.say(tool, r, args) ?: RockSpeech.say(tool, r) ?: BenchSpeech.say(tool, r, args) ?: FocusSpeech.say(tool, r, args, today) ?: GigasSpeech.say(tool, r) ?: list(r, today)
    }

    /** Any answer: the first list in it, read as «Tienes N …: a, b, c», or else its main fields. */
    /** Stone's formats with how many files each; only the [asked] one when it was named. */
    /** «Escuchar juntos»: con quién, qué suena y quién lo puso. */
    private fun together(r: JSONObject): String {
        val phones = r.optJSONArray("phones").let { a -> (0 until (a?.length() ?: 0)).map { a!!.optString(it) } }
        if (phones.isEmpty()) return t("Ahora no estás escuchando junto a nadie.", "You are not listening with anyone now.")
        val song = r.optString("song").takeIf { it.isNotBlank() && it != "null" }
        return t("Están: ", "Listening: ") + phones.joinToString(", ") + "." +
            (song?.let { t(" Suena «$it».", " Playing “$it”.") } ?: t(" No suena nada.", " Nothing is playing."))
    }

    private fun formats(r: JSONObject, asked: String): String {
        val all = r.optJSONArray("formats").objects().map { it.optString("format").uppercase(java.util.Locale.ROOT) to it.optInt("count") }
        val hidden = r.optInt("convertedOriginalsNotListed")
        val also = when {
            hidden <= 0 -> ""
            hidden == 1 -> t(" Aparte hay 1 original que Stone no cuenta porque ya está convertido.", " There is also 1 original Stone doesn’t count because it is already converted.")
            else -> t(" Aparte hay $hidden originales que Stone no cuenta porque ya están convertidos.", " There are also $hidden originals Stone doesn’t count because they are already converted.")
        }
        if (asked.isNotEmpty()) {
            val name = asked.uppercase(java.util.Locale.ROOT)
            val n = all.firstOrNull { it.first == name }?.second ?: 0
            return (if (n == 0) t("No tienes ningún $name en Stone.", "You have no $name files in Stone.") else t("Tienes $n $name en Stone.", "You have $n $name in Stone.")) + also
        }
        if (all.isEmpty()) return t("Stone no tiene música ni videos.", "Stone has no music or videos.") + also
        val parts = all.map { (name, n) -> "$n ${if (name == "UNKNOWN") t("sin formato conocido", "of unknown format") else name}" }
        val said = if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + t(" y ", " and ") + parts.last()
        return t("En Stone hay $said.", "In Stone there are $said.") + also
    }

    fun list(r: JSONObject, today: LocalDate): String {
        val key = r.keys().asSequence().firstOrNull { r.opt(it) is JSONArray } ?: return single(r, today)
        val items = r.optJSONArray(key).objects()
        val total = if (r.has("total")) r.optInt("total") else items.size
        val noun = nouns[key] ?: RESULTADOS
        if (total == 0) return t("No hay $noun.", "There are no $noun.")
        val read = items.take(READ).map { item(it, today) }.filter { it.isNotBlank() }
        return (if (total == 1) singular[noun] ?: noun else noun).let { t("Hay $total $it", if (total == 1) "There is 1 $it" else "There are $total $it") } + (if (read.isEmpty()) "." else ": " + read.joinToString("; ") + if (total > READ) t("; y más.", "; and more.") else ".")
    }

    private fun single(r: JSONObject, today: LocalDate): String {
        r.keys().asSequence().firstOrNull { r.opt(it) is JSONObject }?.let { return item(r.getJSONObject(it), today).ifBlank { t("Listo.", "Done.") } }
        return item(r, today).ifBlank { t("Listo.", "Done.") }
    }

    /** «Comprar pan», «Ana Pérez, en 2 días», «Reunión, el 25 de noviembre a las 15:00». */
    fun item(o: JSONObject, today: LocalDate): String {
        val name = names.firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() && it != "null" } }.orEmpty()
        val extra = when {
            o.has("days") && o.opt("days") is Int -> o.getInt("days").let { d -> if (d == 0) t("hoy", "today") else if (d == 1) t("mañana", "tomorrow") else t("en $d días", "in $d days") } +
                (o.optInt("turns", 0).takeIf { it > 0 }?.let { t(", cumple $it", ", turning $it") }.orEmpty())
            else -> when_(o, today)
        }
        return listOf(name, extra).filter { it.isNotBlank() }.joinToString(", ")
    }

    /** The when of an item: «hoy a las 07:30», «el 25 de noviembre», or nothing. */
    private fun when_(o: JSONObject, today: LocalDate): String {
        val raw = listOf("start", "next_ring", "at", "date", "time").firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() && it != "null" } } ?: return ""
        runCatching { OffsetDateTime.parse(raw) }.getOrNull()?.let { return day(it.toLocalDate(), today) + t(" a las %02d:%02d", " at %02d:%02d").format(it.hour, it.minute) }
        runCatching { LocalDate.parse(raw.take(10)) }.getOrNull()?.let { d ->
            val time = Regex("T(\\d{2}:\\d{2})").find(raw)?.groupValues?.get(1)
            return day(d, today) + (time?.let { t(" a las $it", " at $it") }.orEmpty())
        }
        return if (Regex("^\\d{1,2}:\\d{2}$").matches(raw)) t("a las $raw", "at $raw") else ""
    }

    private fun day(d: LocalDate, today: LocalDate) = when (d) {
        today -> t("hoy", "today"); today.plusDays(1) -> t("mañana", "tomorrow"); else -> t("el ${d.dayOfMonth} de ${months[d.monthValue - 1]}", "${d.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)} ${d.dayOfMonth}")
    }

    private fun label(a: JSONObject) = a.optString("label").takeIf { it.isNotBlank() && it != "null" }?.let { " ($it)" }.orEmpty()
    private fun plural(n: Int, one: String, many: String) = if (n == 1) one else many
    private fun gb(bytes: Long) = "%.1f GB".format(Idioma.locale, bytes / 1_000_000_000.0)
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
