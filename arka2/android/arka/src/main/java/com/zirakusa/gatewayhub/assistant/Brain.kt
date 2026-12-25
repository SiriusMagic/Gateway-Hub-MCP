package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma.t
import java.time.LocalDateTime

/** A person found in the phone's contacts. */
data class Person(val name: String, val number: String)

/** A family app's «Hoy» summary (see Inicio's FAMILIA.md §7). */
data class Summary(val title: String, val lines: List<String>, val empty: String)

/**
 * What the assistant does on the phone; the app gives Android, tests a fake. Each returns false when it couldn't. Calls
 * can open the dialer or start a confirmed call. Messages open the compose screen.
 */
interface Hands {
    fun installed(app: FamilyApp): Boolean
    fun open(app: FamilyApp): Boolean
    /** Opens any app on the home screen by the name said («Spotify», «tik tok»): its name as the phone shows it, or null. */
    fun openInstalled(name: String): String? = null
    /** Keeps [fact] in Arka's Memoria (true when it is there now, also if it already was). */
    fun remember(fact: String): Boolean = false
    /**
     * «Cierra Stone»: what [app] (a family app) or [name] (any other icon) plays stops, and Android closes it once it is not
     * on screen. Its name as the phone shows it, or null when no such app is installed.
     */
    fun close(app: FamilyApp?, name: String?): String? = null
    /** Music or videos in an app outside the family ([OutsidePlayers]); null when that app is not installed. */
    fun playIn(player: OutsidePlayers.Player, query: String?): Boolean? = null
    fun playMusic(query: String?): Boolean
    fun playRecommended(): Boolean
    fun media(key: MediaKey): Boolean
    fun alarm(hour: Int, minute: Int): Boolean
    fun timer(seconds: Int): Boolean
    fun dial(number: String): Boolean
    fun placeCall(number: String, speaker: Boolean): Boolean = false
    fun inCall(): Boolean = false
    fun searchWeb(query: String): Boolean = false
    fun message(number: String, text: String?): Boolean
    /** Null: not found; throws [NoContacts] without the permission. */
    fun person(name: String): Person?
    fun summary(app: FamilyApp): Summary?
    /** Leaves a new note in Notas (a finished count); its id, or null when Notas is missing or too old. */
    fun saveNote(title: String, body: String, folder: String): Long?
    /** Answers or ends the call ringing now; throws [NoPhone] without the permission. False: no call. */
    fun answerCall(): Boolean
    fun endCall(): Boolean
    /** The phone's torch. */
    fun torch(on: Boolean): Boolean
    /** The screen's brightness as the phone's slider shows it, 0–100. */
    fun brightness(): Int = 50
    /** Throws [NeedWriteSettings] while Arka may not change system settings. */
    fun setBrightness(percent: Int): Boolean = false
    /**
     * Runs one MCP tool of a family app on the phone (no internet), through its own Modo MCP: its answer
     * (structuredContent), or null when the app is too old to be asked. Throws [ToolOff] when Arka's «Permitir MCP local»
     * is off (or the app is too old), [ToolError] when the tool refused.
     */
    fun tool(app: FamilyApp, name: String, args: org.json.JSONObject): org.json.JSONObject? = null
    /** Cámara opens with a 3 s countdown (after the user's «sí»); false when Cámara is missing or too old. */
    fun tracedTool(app: FamilyApp, name: String, args: org.json.JSONObject, id: String) = tool(app, name, args)

    fun mcpPing(app: FamilyApp, id: String): Boolean = false

    fun capture(selfie: Boolean): Boolean = false
    /** «… en segundo plano»: once the other app has started its work, Lucía comes back to the front. */
    fun comeBack() {}
    /** The phone's media volume, 0–100. */
    fun volume(): Int
    fun setVolume(percent: Int): Boolean
    /** The family player sounding right now: «stone», «video», or null (nothing, or another app). */
    fun activePlayer(): String? = null
    fun now(): LocalDateTime = LocalDateTime.now()
    class NoCallPermission : Exception()
    class NoContacts : Exception()
    class NoPhone : Exception()
    class ToolOff : Exception()
    class NeedWriteSettings : Exception()
    class ToolError(val code: String, message: String) : Exception(message)
}

/** What the assistant answers, written and spoken by the screen in the user's language. */
enum class Say {
    OPENING, NOT_INSTALLED, PLAYING, PLAYING_QUERY, RECOMMENDED, MEDIA_DONE, ALARM_SET, TIMER_SET, CALLING, MESSAGING,
    NO_CONTACT, ASK_CALL_CONTACT, NEED_CONTACTS, TIME, DATE, SUMMARY, NOTHING_TODAY, NOT_UNDERSTOOD, UNKNOWN_APP, FAILED, COUNTING, VOLUME_SET,
    ANSWERED, HUNG_UP, NO_CALL, NEED_PHONE, NOTED, TORCH_ON, TORCH_OFF,
    TOOL_RESULT, TOOL_OFF, TOOL_OLD, TOOL_ERROR, NOT_PLAYING, CONFIRM, CANCELLED, GENERATED, QUICK, CALCULATED, MATH_ERROR,
    WEB_OPENED, WEB_QUERY, WEB_UNAVAILABLE, CONFIRM_CALL, CONFIRM_SPEAKER_CALL, CALL_SPEAKER_MANUAL, CALL_STARTED, NEED_CALL_PERMISSION,
    BRIGHTNESS_SET, CLOSING, PLAYING_IN, PLAYING_QUERY_IN, SEARCHING_IN, SECURITY, OPEN_PAGE, REMEMBERED, MEMORY_FULL, SCREEN_BUTTONS, NEED_WRITE_SETTINGS, UNDONE, NOTHING_TO_UNDO
}

/** [volume]: the volume set along with the order («pon música al 30 %»), said after the answer. */
data class Reply(val say: Say, val args: List<String> = emptyList(), val lines: List<String> = emptyList(), val volume: Int? = null) {
    val asksCallName get() = say == Say.ASK_CALL_CONTACT
    val asksToCall get() = say == Say.CONFIRM_CALL || say == Say.CONFIRM_SPEAKER_CALL
}

/** One exchange: what was heard, how it was understood, the app that did it, the answer, if it worked and how long it took. */
/**
 * Who resolved a turn, shown by «Ver origen / regla»: Lucía's rules, a rule the model taught her (saved in the shared
 * folder or inside Arka), the local model, or the remote Gateway Hub chosen by the local model.
 */
/** [SAVED]: a rule kept with «Guardar en reglas» (`learned_intents.lucia`); [LEARNED]: one the local model taught. */
enum class TurnSource { RULE, DATASET, LEARNED, LOCAL_MODEL, SAVED, API, HUMAN }

/**
 * One order and its answer. [asked] is what the person said when the model or a learned rule turned it into Lucía's own
 * order ([heard]); [model] the local model that answered.
 */
data class Turn(val heard: String, val byVoice: Boolean, val command: Command, val app: FamilyApp?, val reply: Reply, val ok: Boolean, val millis: Long,
    internal val mcp: McpOrder? = null, val source: TurnSource = TurnSource.RULE, val asked: String? = null, val model: String? = null,
    /** The phone's model: what it thought (folded block) and its numbers (tok/s, TTFT) under the answer. */
    val reasoning: String? = null, val metrics: com.zirakusa.gatewayhub.assistant.local.ReplyMetrics? = null,
    /** The names of what the person attached (images, files), shown on their bubble. */
    val attachments: List<String> = emptyList()) {
    /** What to retry, edit or regenerate: the person's own words. */
    val said get() = asked ?: heard

    /** The lit path of the graph: input → app → action. Whether it worked ([ok]) is marked apart, not as a node. */
    val path get() = Graph.path(byVoice, command, app, reply.volume != null)
}

/** Quien vigila las órdenes que llegan por el micrófono del panel del asistente. Con `null` (el chat) no cambia nada. */
interface Guardia {
    /** Se mira justo antes de cada orden y de cada «sí»: con el teléfono bloqueado, ninguna se hace. */
    fun puede(): Boolean
    /** Lo que hay que confirmar tocando antes de hacer [c], o null si se puede hacer ya. */
    fun pregunta(c: Command): String?
}

/** Understands and acts. Pure apart from its [Hands]. */
class Brain(private val hands: Hands, private val guardia: Guardia? = null, private val clock: () -> Long = System::currentTimeMillis) {
    companion object { const val CONFIRM_MS = 60_000L }
    /** The rules first; what they don't know, said again in Lucía's own words ([Meaning], layer 2), before any model. */
    internal fun commandFor(heard: String): Command {
        // «Mejor no», «el anterior»: right after a change Lucía made, it is undone ([Conversation]).
        if (canUndo && Conversation.undoes(Words.normalize(heard))) return Command(Action.UNDO, origin = Origin.PERSON)
        // «Colócalas en una sola», «la primera»: about the list just read out ([FollowUp]).
        followUp(heard)?.let { return it }
        val today = hands.now().toLocalDate()
        val c = Parser.parse(heard, today)
        return if (c.action != Action.UNKNOWN) c else Meaning.understand(heard) { Parser.parse(it, today) } ?: c
    }

    fun handle(heard: String, byVoice: Boolean = false, c: Command = commandFor(heard)): Turn {
        val start = clock()
        if (guardia?.puede() == false) {
            pending = null; outgoingCalls.cancel()
            return Turn(heard, byVoice, c, null, Reply(Say.CANCELLED), false, clock() - start)
        }
        outgoingCalls.answer(heard)?.let { (reply, ok) ->
            return Turn(heard, byVoice, Command(Action.CALL, origin = Origin.PERSON), Catalog.byId("telefono"), reply, ok, clock() - start)
        }
        // The answer to a question Lucía just asked («¿Borro la lista Rock?» → «sí»).
        pending?.let { p -> answer(Words.normalize(heard).replace('ñ', 'n'))?.let { (reply, ok) ->
            val asked = p.command ?: Command(Action.TOOL, mapOf("app" to p.app!!.id, "tool" to p.tool), origin = Origin.PERSON)
            return Turn(heard, byVoice, asked, p.app, reply, ok, clock() - start)
        } }
        // «Volumen al 50 %»: the player sounding now (Stone, Stone Video) before the phone's own (Sistema).
        if (VolumeContext.needsPlayer(c) && c["target"] == null) {
            return handle(heard, byVoice, c.copy(slots = c.slots + ("target" to VolumeContext.target(c, hands.activePlayer())!!)))
        }
        // A model's order that only the person may give: the exact thing first, then «sí» ([OriginRules]). The volume's
        // target is worked out above, so what runs after «sí» is exactly what was shown.
        // A step of the phone's own volume becomes the number it will be, so the question shows it.
        if (c.origin == Origin.MODEL && c["volume_step"] != null && c["volume"] == null &&
            (c.action != Action.VOLUME || c["target"] == Categories.SISTEMA)) {
            val to = Volume.apply(Volume.Change.Step(c["volume_step"] == "up"), hands.volume())
            return handle(heard, byVoice, c.copy(slots = c.slots - "volume_step" + ("volume" to to.toString())))
        }
        if (c.origin == Origin.MODEL) OriginRules.question(c)?.let { question ->
            val app = c["app"]?.let(Catalog::byId)
            pending = Pending(app, c["tool"] ?: c.action.name, clock() + CONFIRM_MS, c) {
                handle(heard, byVoice, c.copy(origin = Origin.PERSON)).let { it.reply to it.ok }
            }
            return Turn(heard, byVoice, c, app, Reply(Say.CONFIRM, listOf(question)), true, clock() - start)
        }
        // La orden exacta ya está decidida: se enseña y espera. Al decir que sí se hace esa misma, sin volver a preguntar.
        if (!aprobada) guardia?.pregunta(c)?.let { question ->
            val app = c["app"]?.let(Catalog::byId)
            pending = Pending(app, c["tool"] ?: c.action.name, clock() + CONFIRM_MS, c) {
                aprobada = true
                try { handle(heard, byVoice, c).let { it.reply to it.ok } } finally { aprobada = false }
            }
            return Turn(heard, byVoice, c, app, Reply(Say.CONFIRM, listOf(question)), true, clock() - start)
        }
        if (c.action == Action.CALL && (c["who"].isNullOrBlank() || byVoice && PhoneSpeech.missingName(c["who"].orEmpty()))) {
            return Turn(heard, byVoice, c, Catalog.byId("telefono"), Reply(Say.ASK_CALL_CONTACT), false, clock() - start)
        }
        val app = when (c.action) {
            Action.OPEN, Action.TOOL, Action.CLOSE -> c["app"]?.let(Catalog::byId)
            Action.PLAY_MUSIC -> if (c["player"] != null) null else Catalog.appFor(c.action)
            Action.VOLUME -> c["target"]?.let(Categories::app)
            else -> Catalog.appFor(c.action)
        }
        // «Brillo al 40 %» is Stone Video's while a video plays; otherwise the phone's screen.
        if (c.action == Action.TOOL && c["tool"] == "video_set_brightness" && hands.activePlayer() != "video") {
            val to = if (c["bool:auto"] == "true") null else c["num:percent"]
            if (to != null) return handle(heard, byVoice, Command(Action.BRIGHTNESS, mapOf("brightness" to to), origin = c.origin))
        }
        if (StoneOrder.matches(c)) {
            val before = c.int("volume")?.let { hands.volume() }
            return StoneOrder.execute(hands, heard, byVoice, c, clock).also { if (it.ok && before != null) remember(Action.VOLUME, before) }
        }
        // The volume first, so music never starts too loud; then the order.
        val before = if (c["volume"] != null || c["volume_step"] != null) hands.volume() else null
        val volume = if (c.action != Action.VOLUME) change(c)?.let { v -> v.takeIf { hands.setVolume(it) } } else null
        if (volume != null && before != null) remember(Action.VOLUME, before)
        val (reply, ok) = act(c, app)
        if (ok && c["background"] == "1") hands.comeBack()
        return Turn(heard, byVoice, c, app, if (volume != null) reply.copy(volume = volume) else reply, ok, clock() - start)
    }

    /** A change Lucía made (volume, brightness, torch) and what it was before, to undo it. */
    private class Change(val what: Action, val before: Int, val at: Long)
    private val changes = ArrayDeque<Change>()

    private fun remember(what: Action, before: Int) {
        changes.addLast(Change(what, before, clock()))
        while (changes.size > Conversation.MAX_CHANGES) changes.removeFirst()
    }

    /** Whether a change made a moment ago can be undone. */
    val canUndo get() = changes.lastOrNull()?.let { clock() - it.at <= Conversation.WINDOW_MS } == true

    /** The last change back as it was: «Volví el volumen al 5 %». */
    private fun undo(): Pair<Reply, Boolean> {
        val last = changes.removeLastOrNull()?.takeIf { clock() - it.at <= Conversation.WINDOW_MS } ?: return Reply(Say.NOTHING_TO_UNDO) to false
        val ok = when (last.what) {
            Action.VOLUME -> hands.setVolume(last.before)
            Action.BRIGHTNESS -> try { hands.setBrightness(last.before) } catch (_: Hands.NeedWriteSettings) { false }
            else -> hands.torch(last.before == 1)
        }
        return if (ok) Reply(Say.UNDONE, listOf(last.what.name, "${last.before}")) to true else Reply(Say.FAILED, listOf(when (last.what) { Action.VOLUME -> t("Volumen", "Volume"); Action.BRIGHTNESS -> t("Brillo", "Brightness"); else -> t("Linterna", "Flashlight") })) to false
    }

    private fun change(c: Command): Int? {
        val v = c["volume"]?.toIntOrNull()?.let { Volume.Change.To(it) } ?: c["volume_step"]?.let { Volume.Change.Step(it == "up") } ?: return null
        return Volume.apply(v, hands.volume())
    }

    private fun playByArtistSearch(app: FamilyApp, query: String): Pair<Reply, Boolean>? {
        val found = try { hands.tool(app, "library_search", org.json.JSONObject().put("query", query).put("kind", "audio").put("limit", MusicPick.MAX)) }
            catch (_: Exception) { return null } ?: return null
        val pick = MusicPick.pick(query, found.optJSONArray("results"))
            ?: return Reply(Say.TOOL_RESULT, listOf(t("No encontré «$query» en tu biblioteca de Stone.", "I didn’t find “$query” in your Stone library."))) to false
        val played = try { hands.tool(app, "player_play_songs", org.json.JSONObject().put("songIds", pick.ids.joinToString(","))) }
            catch (_: Exception) { return null } ?: return null
        return if (played.optJSONObject("error") != null) null else Reply(Say.TOOL_RESULT, listOf(MusicPick.say(pick, query))) to true
    }

    private fun act(c: Command, app: FamilyApp?): Pair<Reply, Boolean> {
        fun missing() = Reply(Say.NOT_INSTALLED, listOf(app!!.name)) to false
        fun done(ok: Boolean, r: Reply) = if (ok) r to true else Reply(Say.FAILED, listOf(app?.name.orEmpty())) to false
        if (app != null && c.action !in setOf(Action.WEATHER, Action.AGENDA, Action.COUNT, Action.ANSWER, Action.HANG_UP, Action.MEDIA, Action.CALL, Action.CALL_SPEAKER) && !hands.installed(app)) return missing()
        return when (c.action) {
            Action.OPEN -> if (app != null) done(hands.open(app), Reply(Say.OPENING, listOf(app.name))) else {
                val name = c["app_name"].orEmpty()
                hands.openInstalled(name)?.let { Reply(Say.OPENING, listOf(it)) to true } ?: (Reply(Say.UNKNOWN_APP, listOf(name)) to false)
            }
            Action.PHOTO, Action.SCAN, Action.SPEED -> done(hands.open(app!!), Reply(Say.OPENING, listOf(app.name)))
            Action.CLOSE -> hands.close(app, c["app_name"])?.let { Reply(Say.CLOSING, listOf(it)) to true }
                ?: (Reply(Say.UNKNOWN_APP, listOf(app?.name ?: c["app_name"].orEmpty())) to false)
            Action.PLAY_MUSIC -> c["player"]?.let { OutsidePlayers.Player.valueOf(it) }?.let { p ->
                when (hands.playIn(p, c["query"])) {
                    null -> Reply(Say.NOT_INSTALLED, listOf(p.label)) to false
                    false -> Reply(Say.FAILED, listOf(p.label)) to false
                    true -> Reply(if (c["query"] == null) Say.PLAYING_IN else if (p.plays) Say.PLAYING_QUERY_IN else Say.SEARCHING_IN,
                        listOfNotNull(p.label, c["query"])) to true
                }
            } ?: c["query"]?.let { artist ->
                playByArtistSearch(app!!, artist) ?: Reply(Say.TOOL_OLD, listOf(app.name)) to false
            } ?: done(hands.playMusic(null), Reply(Say.PLAYING))
            Action.PLAY_RECOMMENDED -> done(hands.playRecommended(), Reply(Say.RECOMMENDED))
            Action.MEDIA -> done(hands.media(MediaKey.valueOf(c["key"]!!)), Reply(Say.MEDIA_DONE, listOf(c["key"]!!)))
            Action.ALARM -> done(hands.alarm(c.int("hour")!!, c.int("minute")!!), Reply(Say.ALARM_SET, listOf(c["hour"]!!, c["minute"]!!)))
            Action.TIMER -> done(hands.timer(c.int("seconds")!!), Reply(Say.TIMER_SET, listOf(c["seconds"]!!)))
            Action.CALL_SPEAKER -> (if (hands.inCall()) Reply(Say.CALL_SPEAKER_MANUAL) else Reply(Say.NO_CALL)) to false
            Action.CALL, Action.MESSAGE -> reach(c, app!!)
            Action.WEATHER, Action.AGENDA -> {
                val s = if (hands.installed(app!!)) hands.summary(app) else null
                if (s == null) missing()
                else if (s.lines.isEmpty()) Reply(Say.NOTHING_TODAY, listOf(s.empty)) to true
                else Reply(Say.SUMMARY, listOf(s.title), s.lines) to true
            }
            Action.TODAY -> {
                val parts = listOf("clima", "calendario", "reloj", "notas").map(Catalog::byId).filter(hands::installed).mapNotNull(hands::summary)
                val lines = parts.flatMap { s -> s.lines.take(2) }
                if (lines.isEmpty()) Reply(Say.NOTHING_TODAY, listOf("")) to true else Reply(Say.SUMMARY, listOf(""), lines) to true
            }
            // The screen turns into the count; Notas only matters when it is saved.
            Action.COUNT -> Reply(Say.COUNTING, listOfNotNull(c["title"])) to true
            Action.VOLUME -> change(c)?.let { v ->
                val before = hands.volume()
                if (hands.setVolume(v)) { remember(Action.VOLUME, before); Reply(Say.VOLUME_SET, listOfNotNull("$v", c["target"])) to true } else null
            }
                ?: (Reply(Say.FAILED, listOf(t("Volumen", "Volume"))) to false)
            // Android's own call handling: works whatever the phone app is.
            Action.ANSWER, Action.HANG_UP -> try {
                val ok = if (c.action == Action.ANSWER) hands.answerCall() else hands.endCall()
                (if (ok) Reply(if (c.action == Action.ANSWER) Say.ANSWERED else Say.HUNG_UP) else Reply(Say.NO_CALL)) to ok
            } catch (_: Hands.NoPhone) { Reply(Say.NEED_PHONE) to false }
            Action.NOTE -> c["text"].orEmpty().let { text ->
                val title = text.replaceFirstChar { it.uppercase() }.take(60)
                if (hands.saveNote(title, text, "Mocos") != null) Reply(Say.NOTED, listOf(text)) to true else Reply(Say.FAILED, listOf(app!!.name)) to false
            }
            Action.TORCH -> (c["on"] == "1").let { on ->
                done(hands.torch(on).also { if (it) remember(Action.TORCH, if (on) 0 else 1) }, Reply(if (on) Say.TORCH_ON else Say.TORCH_OFF))
            }
            Action.UNDO -> undo()
            // Android only lets an accessibility service do them, and Arka no longer has one.
            Action.SCREEN_OFF, Action.SCREENSHOT -> Reply(Say.SCREEN_BUTTONS) to false
            Action.BRIGHTNESS -> try {
                val change = c["brightness"]?.toIntOrNull()?.let { Brightness.Change.To(it) }
                    ?: Brightness.Change.Step(c["brightness_step"] == "up")
                val before = hands.brightness()
                val v = Brightness.apply(change, before)
                if (hands.setBrightness(v).also { if (it) remember(Action.BRIGHTNESS, before) }) Reply(Say.BRIGHTNESS_SET, listOf("$v")) to true else Reply(Say.FAILED, listOf(t("Brillo", "Brightness"))) to false
            } catch (_: Hands.NeedWriteSettings) { Reply(Say.NEED_WRITE_SETTINGS) to false }
            // The screen opens «Puertos» (AssistantActivity): the scan runs there, off the main thread, and nothing leaves.
            Action.SECURITY -> Reply(Say.SECURITY) to true
            // The screen opens the page (AssistantActivity); nothing changes until the person does it there.
            Action.ARKA_PAGE -> Reply(Say.OPEN_PAGE, listOf(c["page"].orEmpty())) to true
            // Memoria: only the person adds facts (by voice here, or on its page); a model never does.
            Action.REMEMBER -> c["fact"].orEmpty().let { f -> if (hands.remember(f)) Reply(Say.REMEMBERED, listOf(f)) to true else Reply(Say.MEMORY_FULL) to false }
            Action.TOOL -> c["follow"]?.let { follow(it, app!!) } ?: tool(c, app!!)
            Action.TIME -> hands.now().let { Reply(Say.TIME, listOf("${it.hour}", "${it.minute}")) to true }
            Action.DATE -> Reply(Say.DATE, listOf(hands.now().toLocalDate().toString())) to true
            Action.CALCULATE -> c["calculation"]?.let { Reply(Say.CALCULATED, listOf(it)) to true }
                ?: (Reply(Say.MATH_ERROR) to false)
            Action.WEB_SEARCH -> c["query"].orEmpty().let { query ->
                when {
                    query.isBlank() -> Reply(Say.WEB_QUERY) to true
                    hands.searchWeb(query) -> Reply(Say.WEB_OPENED, listOf(query)) to true
                    else -> Reply(Say.WEB_UNAVAILABLE) to false
                }
            }
            Action.CHAT -> c["quick"]?.let { Reply(Say.QUICK, listOf(it)) to (it != "image_unavailable") }
                ?: (Reply(Say.NOT_UNDERSTOOD) to false)
            Action.UNKNOWN, Action.PHONE_MCP -> (c["app_name"]?.let { Reply(Say.UNKNOWN_APP, listOf(it)) } ?: Reply(Say.NOT_UNDERSTOOD)) to false
        }
    }

    /** A tool waiting for the user's «sí» (it deletes, edits or takes a photo), and until when it waits; [go] does it. */
    private class Pending(val app: FamilyApp?, val tool: String, val until: Long, val command: Command? = null, val go: () -> Pair<Reply, Boolean>)
    private var pending: Pending? = null
    /** Se está haciendo lo que la persona acaba de aprobar en [guardia]. */
    private var aprobada = false
    /** Lucía asked «¿…?» and waits for «sí» or «no». */
    val askingToCall get() = outgoingCalls.asking
    val asking get() = pending != null || askingToCall

    /**
     * A family app's tool: the item first when the skill needs one («la lista Rock», «la alarma de las 7»), then the question
     * when it deletes or edits, then the tool itself with only the arguments it knows.
     */
    private fun tool(c: Command, app: FamilyApp): Pair<Reply, Boolean> {
        val name = c["tool"]!!
        val skill = Skills.byTool(name)
        return try {
            val args = LinkedHashMap<String, Any?>()
            c.slots.forEach { (k, v) -> when { k.startsWith("arg:") -> args[k.removePrefix("arg:")] = v; k.startsWith("num:") -> args[k.removePrefix("num:")] = v.toInt()
                k.startsWith("bool:") -> args[k.removePrefix("bool:")] = v.toBoolean(); k.startsWith("dbl:") -> args[k.removePrefix("dbl:")] = v.toDouble()
                k.startsWith("json:") -> args[k.removePrefix("json:")] = org.json.JSONTokener(v).nextValue() } }
            val sent = org.json.JSONObject(args.filterValues { it != null })
            // The items first: «la lista Rock», «la alarma de las 7», «esta canción» (two when needed: a song and a list).
            listOfNotNull(skill?.lookup, skill?.also).forEachIndexed { i, l ->
                val answer = hands.tool(app, l.tool, org.json.JSONObject(l.with(args.filterValues { it != null }.mapValues { it.value!! })))
                    ?: return Reply(Say.TOOL_OLD, listOf(app.name)) to false
                val wanted = Words.normalize(args[l.said]?.toString().orEmpty())
                val items = if (l.list.isEmpty()) listOf(answer) else answer.optJSONArray(l.list)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
                val found = if (l.list.isEmpty()) items.firstOrNull() else
                    items.firstOrNull { Words.normalize(it.optString(l.field)) == wanted } ?: items.firstOrNull { wanted.isNotEmpty() && Words.normalize(it.optString(l.field)).contains(wanted) }
                        ?: items.firstOrNull().takeIf { l.first }
                if (found == null || !found.has(l.id) || found.isNull(l.id) || found.optString(l.id).isBlank())
                    return Reply(Say.TOOL_ERROR, listOf(app.name, if (l.list.isEmpty()) t("No está sonando nada.", "Nothing is playing.") else t("No encuentro «${args[l.said] ?: "eso"}».", "I can’t find “${args[l.said] ?: "that"}”."))) to false
                sent.remove(l.said); sent.put(l.arg, found.get(l.id).toString().let { v -> if (found.get(l.id) is Number) found.get(l.id) else v })
                args[if (i == 0) "found" else "found2"] = found.optString(l.field).ifBlank { args[l.said]?.toString().orEmpty() }
            }
            sent.keys().asSequence().toList().filter { it.startsWith("_") }.forEach(sent::remove)
            if (skill?.confirm != null) {
                pending = Pending(app, skill.tool, clock() + CONFIRM_MS) { run(app, skill.tool, skill, sent, args) }
                return Reply(Say.CONFIRM, listOf(SkillWords.fill(skill.confirm, args))) to true
            }
            run(app, name, skill, sent, args)
        } catch (_: Hands.ToolOff) { Reply(Say.TOOL_OFF, listOf(app.name)) to false
        } catch (e: Hands.ToolError) { refused(app, e) }
    }

    /** An app without the tool is an old one: it has to be updated; any other refusal is said with its reason. */
    private fun refused(app: FamilyApp, e: Hands.ToolError) = (if (ToolStatus.isMissing(e.code)) Reply(Say.TOOL_OLD, listOf(app.name))
        else Reply(Say.TOOL_ERROR, listOf(app.name, ToolStatus.errorText(app, e.code) ?: e.message.orEmpty()))) to false

    private fun run(app: FamilyApp, name: String, skill: Skill?, sent: org.json.JSONObject, said: Map<String, Any?>): Pair<Reply, Boolean> {
        // The photo by voice is an order to Cámara, not a tool: it opens with a countdown the user sees and can stop.
        if ((skill?.call ?: name) == FamilySkills.CAPTURE)
            return if (hands.capture(sent.optBoolean("selfie"))) Reply(Say.TOOL_RESULT, listOf(SkillWords.fill(skill?.done.orEmpty(), said))) to true
                else Reply(Say.TOOL_OLD, listOf(app.name)) to false
        val r = hands.tool(app, skill?.call ?: name, sent) ?: return Reply(Say.TOOL_OLD, listOf(app.name)) to false
        if (skill?.needs != null && !r.has(skill.needs)) return Reply(Say.TOOL_OLD, listOf(app.name)) to false
        // Not done yet: the person still has to confirm it on the app ([ToolStatus]); never its «hecho».
        if (ToolStatus.isWaiting(r)) return Reply(Say.TOOL_RESULT, listOf(ToolStatus.waitingText(app.name, name, r))) to true
        FollowUp.shown(app, skill?.call ?: name, r, clock())?.let { shown = it }
        val text = skill?.done?.let { SkillWords.fill(it, said) } ?: Speech.say(skill?.call ?: name, r, hands.now().toLocalDate(), org.json.JSONObject(said.filterValues { it != null }))
        return Reply(Say.TOOL_RESULT, listOf(text)) to true
    }

    /** «Sí» / «no» to the question asked; null when the phrase is not an answer (then it is a new order). */
    private fun answer(t: String): Pair<Reply, Boolean>? {
        val p = pending ?: return null
        if (clock() > p.until) { pending = null; return null }
        return when {
            Confirmation.yes.matches(t) -> {
                pending = null
                try { p.go() }
                catch (_: Hands.ToolOff) { Reply(Say.TOOL_OFF, listOf(p.app?.name.orEmpty())) to false }
                catch (e: Hands.ToolError) { p.app?.let { refused(it, e) } ?: (Reply(Say.TOOL_ERROR, listOf("", e.message.orEmpty())) to false) }
            }
            Confirmation.no.matches(t) -> { pending = null; Reply(Say.CANCELLED) to true }
            else -> { pending = null; null }
        }
    }

    /** The list read out last, for «colócalas en una sola» or «la primera». */
    private var shown: FollowUp.Shown? = null

    private fun followUp(heard: String): Command? {
        val s = shown?.takeIf { clock() - it.at <= FollowUp.WINDOW_MS } ?: return null
        return when (val ask = FollowUp.ask(Words.normalize(heard), s)) {
            null -> null
            FollowUp.Ask.Join -> Command(Action.TOOL, mapOf("app" to s.app.id, "tool" to s.kind.join!!, "follow" to "join"), origin = Origin.PERSON)
            is FollowUp.Ask.Read -> Command(Action.TOOL, mapOf("app" to s.app.id, "tool" to s.kind.read, "follow" to "${ask.index}"), origin = Origin.PERSON)
        }
    }

    /** Reads one item of the list, or asks before joining them all into a new one. */
    private fun follow(what: String, app: FamilyApp): Pair<Reply, Boolean> {
        val s = shown?.takeIf { it.app.id == app.id } ?: return Reply(Say.NOT_UNDERSTOOD) to false
        return try {
            if (what != "join") {
                val item = s.items[what.toInt().let { if (it < 0) s.items.size - 1 else it }]
                val r = hands.tool(app, s.kind.read, org.json.JSONObject().put(s.kind.id, item.get(s.kind.id))) ?: return Reply(Say.TOOL_OLD, listOf(app.name)) to false
                return Reply(Say.TOOL_RESULT, listOf(Speech.say(s.kind.read, r, hands.now().toLocalDate()))) to true
            }
            val items = s.items.take(FollowUp.MAX_JOIN)
            pending = Pending(app, s.kind.join!!, clock() + CONFIRM_MS) { join(app, s, items) }
            Reply(Say.CONFIRM, listOf(t("¿Junto las ${items.size} ${s.kind.noun} en una nueva? Las originales se quedan como están.", "Join the ${items.size} ${s.kind.noun} into a new one? The originals stay as they are."))) to true
        } catch (_: Hands.ToolOff) { Reply(Say.TOOL_OFF, listOf(app.name)) to false
        } catch (e: Hands.ToolError) { refused(app, e) }
    }

    /** Each one read whole, then one new note with all of them. */
    private fun join(app: FamilyApp, s: FollowUp.Shown, items: List<org.json.JSONObject>): Pair<Reply, Boolean> {
        val whole = items.mapNotNull { item ->
            try { hands.tool(app, s.kind.read, org.json.JSONObject().put(s.kind.id, item.get(s.kind.id)))?.let { it.optJSONObject("note") ?: it } }
            catch (_: Hands.ToolError) { null }                                                    // locked or gone: left out
        }
        if (whole.isEmpty()) return Reply(Say.TOOL_ERROR, listOf(app.name, t("No pude leer esas notas.", "I couldn’t read those notes."))) to false
        val made = hands.tool(app, s.kind.join!!, org.json.JSONObject().put("title", FollowUp.JOINED_TITLE).put("body", FollowUp.joined(whole)))
            ?: return Reply(Say.TOOL_OLD, listOf(app.name)) to false
        shown = null
        if (ToolStatus.isWaiting(made)) return Reply(Say.TOOL_RESULT, listOf(ToolStatus.waitingText(app.name, s.kind.join, made))) to true
        val title = made.optString("title").ifBlank { FollowUp.JOINED_TITLE }
        return Reply(Say.TOOL_RESULT, listOf(t("Listo: junté ${whole.size} notas en «$title». Las originales siguen ahí.", "Done: I joined ${whole.size} notes into “$title”. The originals are still there."))) to true
    }

    private val outgoingCalls = OutgoingCalls(hands, clock)
    internal fun finishCallPermission(granted: Boolean) = outgoingCalls.finishPermission(granted)
    internal fun cancelOutgoingCall() = outgoingCalls.cancel()

    /** «Llama a Ana» / «escríbele a Ana»: a number as said, or the contact's. */
    private fun reach(c: Command, app: FamilyApp): Pair<Reply, Boolean> {
        val who = c["who"].orEmpty()
        val digits = who.filter { it.isDigit() || it == '+' }
        val person = if (who.matches(Regex("[+0-9 .-]+")) && digits.count(Char::isDigit) >= 3) Person(who, digits)
            else try { hands.person(who) } catch (_: Hands.NoContacts) { return Reply(Say.NEED_CONTACTS) to false } ?: return Reply(Say.NO_CONTACT, listOf(who)) to false
        if (c.action == Action.CALL) {
            return if (c["dial_only"] == "1") outgoingCalls.dial(person) else outgoingCalls.request(person, speaker = c["speaker"] == "1")
        }
        return if (hands.message(person.number, c["text"])) Reply(Say.MESSAGING, listOf(person.name)) to true
            else Reply(Say.FAILED, listOf(app.name)) to false
    }
}
