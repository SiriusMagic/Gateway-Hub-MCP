package com.zirakusa.gatewayhub.assistant

import androidx.compose.runtime.getValue
import com.zirakusa.gatewayhub.assistant.local.LocalAssistant
import com.zirakusa.gatewayhub.assistant.local.LocalTurns
import com.zirakusa.gatewayhub.assistant.local.StoneRequests
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The only owner of the assistant's screen: the conversation, what is being heard, the last order (it lights the graph). */
class AssistantState(private val brain: Brain, private val speak: (Reply) -> Unit = {},
    /** Several answers said as one (several orders in one sentence); by default one after another. */
    private val speakAll: (List<Reply>) -> Unit = { it.lastOrNull()?.let(speak) }) {
    /** Who understands what is said: the rules, the model or both (rules first). */
    var mode by mutableStateOf(AnswerMode.BOTH)
    /** With the screen off or locked, only the rules (fast, light, and nothing personal goes to a long answer). */
    var rulesWhenLocked by mutableStateOf(true)
    /** How the model acts: through Lucía's orders («sentimientos»), straight through MCP, or the orders first. */
    var interpreter by mutableStateOf(Interpreter.FEELINGS)
    /** The phone is off or locked right now (the activity knows). */
    internal var locked: () -> Boolean = { false }

    /**
     * Arka's screen has two chats, each with its own history: «Asistente» (only Lucía's rules answer) and «Modelo» (only
     * the model). Null where there is no such choice: [mode] decides.
     */
    var chat by mutableStateOf<ChatKind?>(null)
        private set
    private val otherChats = mutableMapOf<ChatKind, List<Turn>>()
    private val otherIds = mutableMapOf<ChatKind, Long?>()

    /**
     * The side menu's «Recientes»: every conversation of the three chats, newest first, the open one included (it is
     * kept as it grows). Read from and written to `chats.json` by the activity ([onHistory]).
     */
    internal var history by mutableStateOf(emptyList<SavedChat>())
        internal set
    internal var onHistory: (List<SavedChat>) -> Unit = {}
    /** The open conversation's place in [history] (null until something is said in it). */
    var currentId by mutableStateOf<Long?>(null)
        private set

    /** The open conversation, as it is now, at the top of [history]. */
    private fun keep() {
        val kind = chat ?: return
        if (turns.isEmpty()) return
        val id = currentId ?: (System.currentTimeMillis().coerceAtLeast((history.maxOfOrNull { it.id } ?: 0L) + 1)).also { currentId = it }
        history = ChatHistory.put(history, SavedChat(id, kind, ChatHistory.title(turns), System.currentTimeMillis(), turns,
            tainted = kind == ChatKind.API && api?.tainted == true))
        onHistory(history)
    }

    /** A conversation of «Recientes» opens again in its own chat, where it can go on. */
    fun openSaved(id: Long) {
        val saved = history.firstOrNull { it.id == id } ?: return
        if (executingStone || local?.busy == true || api?.busy == true || id == currentId) return
        chat?.let { otherChats.remove(it); otherIds.remove(it) }
        otherChats.remove(saved.kind); otherIds.remove(saved.kind)
        deepSeekTurns = emptyList(); waiting = emptyList(); callNameUntil = 0L; typed = ""
        brain.cancelOutgoingCall()
        local?.forgetConversation(); api?.forget()
        // A server's answer stays in that chat: its taint comes back with it.
        if (saved.kind == ChatKind.API) api?.restoreTaint(saved.tainted)
        chat = saved.kind
        turns = saved.turns
        currentId = saved.id
        pulse++
    }

    /** «Eliminar» on a conversation of «Recientes» (the open one becomes a new, empty chat). */
    fun deleteSaved(id: Long) {
        if (id == currentId) { currentId = null; newChat() }
        history = ChatHistory.remove(history, id)
        onHistory(history)
    }

    /** Opens the other chat: this one's conversation is kept for when it comes back. */
    fun openChat(kind: ChatKind) {
        if (kind == chat || executingStone || local?.busy == true || api?.busy == true) return
        // With no chat yet, the conversation so far becomes this chat's.
        if (chat != null) {
            otherChats[chat!!] = turns; otherIds[chat!!] = currentId
            turns = otherChats.remove(kind).orEmpty(); currentId = otherIds.remove(kind)
        }
        deepSeekTurns = emptyList(); waiting = emptyList(); callNameUntil = 0L; typed = ""
        brain.cancelOutgoingCall()
        chat = kind
    }

    /**
     * «Compartir con» Arka: the shared text goes into the box and the files to the tray, in the chat that can take them
     * (the current one if it is «Modelo» or «API», else «API» when set up, else «Modelo»). Nothing is sent until «Enviar».
     */
    fun shared(text: String, add: (com.zirakusa.gatewayhub.assistant.attach.AttachTray) -> Unit) {
        page = AssistantPage.CHAT
        val target = chat?.takeIf { it == ChatKind.MODEL || it == ChatKind.API } ?: if (chatApiReady) ChatKind.API else ChatKind.MODEL
        openChat(target)
        if (text.isNotEmpty()) typed = (if (typed.isBlank()) text else typed + "\n" + text).take(2000)
        add(tray)
    }

    /** A model is chosen and this phone can run it. */
    val chatModelReady get() = local?.models?.let { it.supported && it.hasModel } == true

    /** «API» chat: DeepSeek or the person's own server (the activity sets it; tests give a fake). */
    internal var api: ApiTalk? = null
    val chatApiReady get() = api?.ready == true

    /** ⋮ › «Pausar modelo»: the phone's model answers nothing (and leaves memory) until «Reanudar modelo». */
    var modelPaused by mutableStateOf(false)
        private set
    internal var onPause: (Boolean) -> Unit = {}

    fun pauseModel(paused: Boolean) {
        if (paused == modelPaused) return
        if (paused) local?.pause()
        modelPaused = paused
        onPause(paused)
    }

    /**
     * Who answers this order. Each chat is only itself, whatever «Quién entiende lo que dices» says: «Asistente» the
     * rules, «Modelo» the phone's model, «API» the API ([send] sends those two straight to them). Without a chat (the
     * bubble) the setting decides: the model only when one is chosen and not paused, and not with the screen locked if so set.
     */
    internal fun modeNow(): AnswerMode = when (chat) {
        ChatKind.ASSISTANT -> AnswerMode.RULES
        ChatKind.MODEL, ChatKind.API -> AnswerMode.MODEL
        ChatKind.CONTRACTS -> AnswerMode.RULES
        null -> when {
            !chatModelReady || modelPaused -> AnswerMode.RULES
            rulesWhenLocked && locked() -> AnswerMode.RULES
            else -> mode
        }
    }

    /** Orders said after one that asks «¿…?»: they run after the «sí». */
    private var waiting = emptyList<String>()
    /** Who wrote [waiting]: a model's orders keep [Origin.MODEL] after the «sí» to the first one. */
    private var waitingSource = TurnSource.RULE
    private var callNameUntil = 0L
    internal var local: LocalAssistant? = null
    /** «Benchmark» (local only). */
    internal var bench: com.zirakusa.gatewayhub.assistant.bench.BenchRunner? = null
    internal var message: (Int) -> String = { "" }
    private val localTurns = LocalTurns({ message(it) }, { t -> complete(t.copy(model = local?.models?.currentName)) },
        { said, why -> missed?.add(said, why) })
    /** Sentences the model taught the rules (saved in the shared folder or inside Arka). */
    internal var memory: IntentMemory? = null
    /**
     * «Aprender intenciones nuevas» (Reconocimiento de intenciones): a sentence the rules did not know, once the model
     * turns it into their orders, is kept as a rule. On by default; the activity saves it ([onLearn]).
     */
    var learnIntents by mutableStateOf(true)
        private set
    internal var onLearn: (Boolean) -> Unit = {}
    fun setLearn(on: Boolean) { learnIntents = on; onLearn(on) }

    /** Harness › MCP: whether «Modelo» and «API» may use the family's tools (each [onMcp] saves it). */
    var modelMcp by mutableStateOf(true); private set
    var apiMcp by mutableStateOf(false); private set
    internal var onMcp: (model: Boolean, api: Boolean) -> Unit = { _, _ -> }
    fun setMcp(model: Boolean = modelMcp, api: Boolean = apiMcp) { modelMcp = model; apiMcp = api; onMcp(model, api) }

    /** Lucía's phrase dataset (`intents_dataset.lucia`): other words, idioms and languages for the same orders. */
    internal var dataset: DatasetControls? = null
    /** The rules kept from DeepSeek or the local model, and the category changes (`learned_intents.lucia`). */
    internal var learned: LearnedControls? = null
    /** «No reconocidas»: what her rules and the model did not understand (inside Arka only). */
    internal var missed: MissedLog? = null
    /** «Regenerar con DeepSeek» and «Guardar en reglas». */
    internal var recovery: RecoveryControls? = null
    /** The turns whose DeepSeek result is shown in the chat, under their answer. */
    internal var deepSeekTurns by mutableStateOf(emptyList<Turn>())
        private set
    /** Reads one answer aloud, even with spoken answers off («Leer en voz alta»). */
    internal var readAloud: (Reply) -> Unit = {}
    var turns by mutableStateOf(emptyList<Turn>()); private set
    var typed by mutableStateOf("")
    var listening by mutableStateOf(false)
    internal var speechModels: SpeechModels? = null
    internal var dictationComparison by mutableStateOf<DictationComparison?>(null)
    internal var lastTranscript by mutableStateOf<String?>(null)
       private set
    internal var diagnostics: McpDiagnostics? = null
    internal var executingStone by mutableStateOf(false)
        private set
    internal var runStone: (() -> Turn, (Turn) -> Unit) -> Unit = { work, done -> done(work()) }
    var partial by mutableStateOf("")
    var level by mutableFloatStateOf(0f)
    var voiceAnswers by mutableStateOf(true)
    /** Lucía's settings page and what the phone allows (the activity keeps these up to date). */
    internal var page by mutableStateOf(AssistantPage.CHAT)
    /** The page open inside «Configuración» (null: its main list). */
    internal var settingsSection by mutableStateOf<SettingsSection?>(null)
    /** The category open inside «Reconocimiento de intenciones» (null: its main list; [RS_PENDING]: «No reconocidas»). */
    internal val rsNav = RsNav()
    internal var rsCategory: String?
        get() = rsNav.category
        set(v) { rsNav.category = v }

    /** Opens «Configuración», on one of its pages when [section] is given. */
    internal fun openSettings(section: SettingsSection? = null) { settingsSection = section; page = AssistantPage.SETTINGS }
    /** «Elegir modelo» from the chat: Configuración › Modelos y Voz (the shared folder is in Almacenamiento). */
    internal fun openModels() = openSettings(SettingsSection.MODELS)
    /** A page Lucía was asked to open ([ArkaOrders]). */
    internal fun openArkaPage(name: String?) = when (ArkaOrders.Page.entries.firstOrNull { it.name == name }) {
        ArkaOrders.Page.BENCH -> page = AssistantPage.BENCH
        ArkaOrders.Page.MODEL_SETTINGS -> openModels()
        ArkaOrders.Page.MEMORY -> page = AssistantPage.MEMORY
        ArkaOrders.Page.TASKS -> page = AssistantPage.TASKS
        ArkaOrders.Page.SKILLS -> page = AssistantPage.SKILLS
        ArkaOrders.Page.SERVERS -> page = AssistantPage.SERVERS
        null -> Unit
    }
    /** The tab open in MCP (General, Analítica, Diagnóstico). */
    internal var mcpTab by mutableIntStateOf(0)
    /** «Node» (it was «Mapa de Lucía»), opened from her settings. */
    var brainOpen by mutableStateOf(false)
    var name by mutableStateOf(WakeName.MOCOS)
    var isDefault by mutableStateOf(false)
    var offlineVoiceReady by mutableStateOf(false)
    /** The count open on screen (null: talking), its lines, what was just heard, and the note it was saved as. */
    var tally by mutableStateOf<Tally?>(null); private set
    var tallyLines by mutableStateOf(emptyList<Tallied>()); private set
    var tallyHeard by mutableStateOf("")
    var tallyListening by mutableStateOf(false)
    var tallySavedId by mutableStateOf<Long?>(null)
    var tallyFailed by mutableStateOf(false)
    /** Each new order restarts the light running through the graph. */
    var pulse by mutableIntStateOf(0); private set
    val last get() = turns.lastOrNull()
    internal val askingToCall get() = brain.askingToCall
    internal val askingCallName get() = last?.reply?.asksCallName == true && System.currentTimeMillis() <= callNameUntil
    val health get() = Graph.health(turns)
    val heat get() = Graph.heat(turns)

    fun send(text: String, byVoice: Boolean) {
        // «… no, perdón, mejor en vez de 7, 78»: the order as the person meant it, in the same sentence or the one before.
        val heard = WakeName.strip(text.trim()).let { said -> Conversation.correct(said, last?.said) ?: said }
        val assistant = local
        if (heard.isBlank() || executingStone || assistant?.busy == true || assistant?.pending != null || api?.busy == true) return
        // «Modelo» and «API» only talk with their model: no rules, no orders, whatever the settings say.
        when (chat) {
            ChatKind.MODEL -> return talkToModel(assistant, heard, byVoice)
            ChatKind.API -> return talkToApi(heard, byVoice)
            else -> Unit
        }
        StoneOrder.choose(last, heard)?.let { choice ->
            executingStone = true
            runStone({ brain.handle(heard, byVoice, choice) }) { turn ->
                executingStone = false
                complete(turn)
            }
            return
        }
        val nameReply = last?.takeIf { askingCallName }
        callNameUntil = 0L
        if (nameReply != null && brain.commandFor(heard).action == Action.UNKNOWN) {
            PhoneSpeech.answerName(heard)?.let { name ->
                val command = nameReply.command.copy(slots = nameReply.command.slots + ("who" to name))
                complete(brain.handle(heard, byVoice, command))
                return
            }
        }
        // The orders left after a question: they go on only after «sí».
        val afterSource = waitingSource.also { waitingSource = TurnSource.RULE }
        val after = waiting.also { waiting = emptyList() }.takeIf {
            if (brain.askingToCall) Confirmation.callAnswer(heard) == true else brain.asking && Intents.yes(heard)
        }.orEmpty()
        // «Mejor no», «el anterior»: the change just made is undone, whatever the mode (it is not a question for the model).
        if (brain.canUndo && brain.commandFor(heard).action == Action.UNDO) {
            complete(brain.handle(heard, byVoice, Command(Action.UNDO, origin = Origin.PERSON)))
            return
        }
        // «Colócalas en una sola», «la primera»: about the list Lucía just read, not a question for the model.
        if (brain.commandFor(heard)["follow"] != null) {
            complete(brain.handle(heard, byVoice))
            return
        }
        val plan = Intents.split(heard, brain::commandFor)
        if (plan.any { StoneOrder.matches(brain.commandFor(it)) }) {
            return runAll(plan, byVoice)
        }
        // What the person taught with a tap («refuerzo humano») comes first: they verified it, even over the model.
        if (!brain.asking && after.isEmpty()) learned?.learned?.verified?.match(heard)?.takeIf(::knows)?.let { order ->
            return runAll(listOf(order), byVoice, source = TurnSource.HUMAN, asked = heard)
        }
        val mode = modeNow()
        if (mode != AnswerMode.RULES && assistant != null && localTurns.route(assistant, heard, byVoice)) {
            brain.cancelOutgoingCall()
            return
        }
        // A sentence the model already taught, or one of the dataset's phrases: answered at once, offline, without the model.
        if (!brain.asking && after.isEmpty() && !knows(heard)) {
            learned?.learned?.phrases?.match(heard)?.takeIf(::knows)?.let { order ->
                return runAll(listOf(order), byVoice, source = TurnSource.SAVED, asked = heard)
            }
            dataset?.dataset?.match(heard)?.takeIf(::knows)?.let { order ->
                return runAll(listOf(order), byVoice, source = TurnSource.DATASET, asked = heard)
            }
            memory?.recall(heard)?.takeIf { it.all(::knows) }?.let { orders ->
                return runAll(orders, byVoice, source = TurnSource.LEARNED, asked = heard)
            }
        }
        // Only the model: it understands everything; the rules only carry out its orders (and still ask «¿…?»).
        if (mode == AnswerMode.MODEL && assistant != null && !brain.asking) return askModel(assistant, heard, byVoice)
        // «Llama a Luis y dime la hora»: each order in turn.
        if (plan.size > 1) return runAll(plan, byVoice)
        val command = brain.commandFor(plan[0]).takeIf { it.action != Action.UNKNOWN } ?: brain.commandFor(heard)
        if (mode == AnswerMode.BOTH && assistant != null && StoneRequests.matches(heard, command)) {
            brain.cancelOutgoingCall()
            localTurns.stone(assistant, heard, heard, byVoice)
            return
        }
        val turn = brain.handle(heard, byVoice, command)
        if (turn.reply.say == Say.NEED_CALL_PERMISSION) {
            waiting = after; waitingSource = afterSource
            complete(turn)
        } else if (turn.reply.say == Say.NOT_UNDERSTOOD && mode == AnswerMode.BOTH && assistant != null) {
            // The model says it in Lucía's own orders; only when there are none, it talks.
            askModel(assistant, heard, byVoice)
        } else if (after.isNotEmpty()) {
            runAll(after, byVoice, first = turn, source = afterSource)
        } else {
            complete(turn)
        }
    }

    private fun note(heard: String, byVoice: Boolean, text: String, source: TurnSource) =
        complete(Turn(heard, byVoice, Command(Action.CHAT, origin = Origin.PERSON), null, Reply(Say.GENERATED, listOf(text)), false, 0, source = source))

    /** «Modelo»: the phone's model answers in its own words, like a chat, and may use Arka's own hands ([ApiHands]). */
    private fun talkToModel(assistant: LocalAssistant?, heard: String, byVoice: Boolean) = when {
        modelPaused -> note(heard, byVoice, message(com.zirakusa.gatewayhub.R.string.chat_model_paused), TurnSource.LOCAL_MODEL)
        assistant == null || !chatModelReady -> note(heard, byVoice, message(com.zirakusa.gatewayhub.R.string.chat_model_needed), TurnSource.LOCAL_MODEL)
        else -> {
            brain.cancelOutgoingCall()
            // Arka's own hands (open any app, music, torch) always; the family's tools with «MCP para el modelo local».
            localTurns.chatOrTools(assistant, heard, byVoice, family = modelMcp)
        }
    }

    /** «API»: DeepSeek (or the person's own server) answers; nothing runs on the phone. */
    private fun talkToApi(heard: String, byVoice: Boolean, question: String = heard, names: List<String> = emptyList()) {
        val talk = api
        if (talk == null || !talk.ready) return note(heard, byVoice, message(com.zirakusa.gatewayhub.R.string.chat_api_needed), TurnSource.API)
        val start = System.currentTimeMillis()
        val name = talk.name
        fun turn(text: String, ok: Boolean, action: Action = Action.CHAT) = Turn(heard, byVoice, Command(action, origin = Origin.PERSON), null,
            Reply(Say.GENERATED, listOf(text)), ok, System.currentTimeMillis() - start, source = TurnSource.API, model = name,
            attachments = names)
        talk.ask(question, review = { change ->
            // A family tool that changes something: the same card as the model's, and nothing runs without «Confirmar».
            val assistant = local
            if (assistant == null) complete(turn(message(com.zirakusa.gatewayhub.R.string.chat_api_failed), false))
            // Another card still waits: say so (BUSY), never drop this one silently.
            else if (!localTurns.review(assistant, turn(message(com.zirakusa.gatewayhub.R.string.local_hub_review), false, Action.PHONE_MCP),
                    change.title, change.arguments, change.run)) complete(turn(message(com.zirakusa.gatewayhub.R.string.review_busy), false))
        }) { answer, why -> complete(turn(answer ?: message(why), answer != null)) }
    }

    /** The model turns [heard] into Lucía's orders; those it found for a sentence the rules didn't know are learned. */
    private fun askModel(assistant: LocalAssistant, heard: String, byVoice: Boolean) =
        localTurns.interpret(assistant, heard, byVoice, interpreter, ::knows) { orders ->
            if (!knows(heard) && learnIntents) memory?.learn(heard, orders)
            runAll(orders, byVoice, source = TurnSource.LOCAL_MODEL, asked = heard)
        }

    private val idle get() = !executingStone && local?.busy != true && local?.pending == null && !listening

    /** «Reenviar / Reintentar»: the same words through the rules again (a learned rule or the model if they miss). */
    fun retry(turn: Turn) { if (idle) send(turn.said, byVoice = false) }

    /** «Editar»: the person's words back in the box, to change and send. */
    fun edit(turn: Turn) { typed = turn.said.take(200) }

    /** «Leer en voz alta». */
    fun read(turn: Turn) = readAloud(turn.reply)

    /**
     * «Regenerar»: the saved rule for these words is forgotten and the model is asked again (what it finds is learned
     * again). Without a model, the rules try once more.
     */
    fun regenerate(turn: Turn) {
        if (!idle) return
        val said = turn.said
        memory?.forget(said)
        val assistant = local
        if (assistant != null && assistant.models.supported && assistant.models.hasModel) askModel(assistant, said, byVoice = false)
        else send(said, byVoice = false)
    }

    fun regenerateLast() { last?.let(::regenerate) }

    /**
     * «Regenerar con DeepSeek»: the person's words and the catalog of allowed intents go to DeepSeek; its result shows
     * under this answer with «Guardar en reglas». Nothing is run.
     */
    internal fun deepSeek(turn: Turn) {
        val recovery = recovery ?: return
        if (deepSeekTurns.none { it === turn }) deepSeekTurns = (deepSeekTurns + turn).takeLast(MAX)
        recovery.recover(listOf(turn.said))
    }

    /** «Nuevo chat»: an empty conversation; the model forgets the previous one too. */
    fun newChat() {
        if (executingStone || local?.busy == true) return
        local?.pending?.let { confirmHub(false) }
        turns = emptyList()
        currentId = null
        deepSeekTurns = emptyList()
        waiting = emptyList()
        callNameUntil = 0L
        typed = ""
        local?.forgetConversation()
        api?.forget()
        brain.cancelOutgoingCall()
        pulse++
    }

    /** Whether the rules know [text] as an order. */
    private fun knows(text: String) = brain.commandFor(text).action != Action.UNKNOWN

    /**
     * Several orders, one after another, answered together. One that asks first («¿Borro la lista?») stops there: the
     * rest waits for the «sí».
     */
    private fun runAll(orders: List<String>, byVoice: Boolean, first: Turn? = null, source: TurnSource = TurnSource.RULE,
        asked: String? = null) {
        val replies = mutableListOf<Reply>()
        first?.let { complete(it, speakIt = false); replies += it.reply }
        fun speakResults() {
            if (byVoice && voiceAnswers) speakAll(replies.filter { it.say != Say.COUNTING })
        }
        fun next(index: Int) {
            val order = orders.getOrNull(index) ?: return speakResults()
            // What a model or a rule it taught produced is the model's, not the person's: Brain asks before what a
            // model may not do alone (memory, answering or hanging up, a family tool that changes something).
            val command = brain.commandFor(order).let { if (Origin.of(source) == Origin.MODEL) it.copy(origin = Origin.MODEL) else it }
            val done: (Turn) -> Unit = { handled ->
                executingStone = false
                val turn = if (source == TurnSource.RULE) handled
                    else handled.copy(source = source, asked = asked, model = local?.models?.currentName?.takeIf { source == TurnSource.LOCAL_MODEL })
                complete(turn, speakIt = false)
                replies += turn.reply
                when {
                    turn.reply.asksCallName -> speakResults()
                    turn.reply.asksToCall || turn.reply.say in setOf(Say.CONFIRM, Say.NEED_CALL_PERMISSION) -> {
                        waiting = orders.drop(index + 1); waitingSource = source
                        speakResults()
                    }
                    else -> next(index + 1)
                }
            }
            if (StoneOrder.matches(command)) {
                executingStone = true
                runStone({ brain.handle(order, byVoice, command) }, done)
            } else done(brain.handle(order, byVoice, command))
        }
        next(0)
    }

    internal fun retryContactPermission() {
        val request = last?.takeIf { it.reply.say == Say.NEED_CONTACTS } ?: return
        complete(brain.handle(request.heard, request.byVoice, request.command))
    }

    internal fun finishCallPermission(granted: Boolean) {
        val turn = last?.takeIf { it.reply.say == Say.NEED_CALL_PERMISSION } ?: return
        val rest = waiting.also { waiting = emptyList() }
        val restSource = waitingSource.also { waitingSource = TurnSource.RULE }
        val (reply, ok) = brain.finishCallPermission(granted) ?: return
        turns = turns.dropLast(1) + turn.copy(reply = reply, ok = ok)
        keep()
        if (turn.byVoice && voiceAnswers) speak(reply)
        if (reply.say == Say.CALL_STARTED && rest.isNotEmpty()) runAll(rest, turn.byVoice, source = restSource)
    }

    fun confirmHub(confirmed: Boolean) { local?.let { localTurns.confirm(it, confirmed) } }

    private fun complete(turn: Turn) = complete(turn, speakIt = true)

    private fun complete(turn: Turn, speakIt: Boolean) {
        turns = (turns + turn).takeLast(MAX)
        keep()
        when (turn.reply.say) {
            Say.NOT_UNDERSTOOD -> missed?.add(turn.said, MissReason.NO_MATCH)
            Say.UNKNOWN_APP -> missed?.add(turn.said, MissReason.UNKNOWN_APP)
            else -> Unit
        }
        turn.mcp?.let { diagnostics?.record(it) }
        if (turn.reply.asksCallName) callNameUntil = System.currentTimeMillis() + Brain.CONFIRM_MS
        pulse++
        if (speakIt && turn.byVoice && voiceAnswers) speak(turn.reply)
        if (turn.command.action == Action.COUNT) startTally(turn.command["title"].orEmpty())
        onTurn(turn)
    }

    /** The activity follows each order (a count opens its screen). */
    var onTurn: (Turn) -> Unit = {}

    fun startTally(title: String) { tally = Tally(title); tallyLines = emptyList(); tallyHeard = ""; tallySavedId = null; tallyFailed = false }
    fun endTally() { tally = null; tallyLines = emptyList(); tallyListening = false; tallyHeard = "" }

    /** A phrase heard while counting; [Tally.Outcome] tells the screen how to answer (beep, read, save). */
    fun hearTally(text: String): Tally.Outcome? {
        val t = tally ?: return null
        val o = t.hear(text)
        if (o.kind != Tally.Kind.NOTHING) tallyHeard = text
        tallyLines = t.lines
        return o
    }

    fun bumpTally(key: String, delta: Int) { tally?.let { it.bump(key, delta); tallyLines = it.lines } }

    /**
     * The last order turned out not to work after all (the music never started): its answer is corrected, it is marked
     * failed on the map, and the correction is said.
     */
    fun late(reply: Reply) {
        val t = turns.lastOrNull() ?: return
        if (t.command.action !in setOf(Action.PLAY_MUSIC, Action.PLAY_RECOMMENDED, Action.MEDIA)) return
        turns = turns.dropLast(1) + t.copy(reply = reply.copy(volume = t.reply.volume), ok = false)
        keep()
        pulse++
        if (t.byVoice && voiceAnswers) speak(reply)
    }

    /** Files waiting under the chat box (chat «+» › Adjuntar, or «Compartir con Arka»). */
    internal val tray = com.zirakusa.gatewayhub.assistant.attach.AttachTray()
    val attachments get() = tray.items

    fun sendTyped() {
        if (tray.items.isNotEmpty()) sendAttached(typed) else send(typed, byVoice = false)
        typed = ""
    }

    /**
     * What was written plus the attached files: «Modelo» gets the text files inside the question and one image for a
     * model that sees; «API» gets the text files (images only go to the phone's model). Other chats don't take files.
     */
    private fun sendAttached(text: String) {
        val files = tray.take()
        val names = files.map { it.name }
        val said = text.trim().ifBlank { message(com.zirakusa.gatewayhub.R.string.attach_default_question) }
        val prompt = com.zirakusa.gatewayhub.assistant.attach.AttachRules.prompt(said, files)
        val image = files.firstOrNull { it.kind == com.zirakusa.gatewayhub.assistant.attach.AttachKind.IMAGE }?.bytes
        fun refuse(id: Int) = complete(Turn(said, false, Command(Action.CHAT, origin = Origin.PERSON), null, Reply(Say.GENERATED, listOf(message(id))), false, 0,
            source = TurnSource.LOCAL_MODEL, attachments = names))
        val assistant = local
        when (chat) {
            ChatKind.MODEL -> when {
                modelPaused -> refuse(com.zirakusa.gatewayhub.R.string.chat_model_paused)
                assistant == null || !chatModelReady -> refuse(com.zirakusa.gatewayhub.R.string.chat_model_needed)
                image != null && !assistant.models.canSee -> refuse(com.zirakusa.gatewayhub.R.string.vision_missing)
                else -> localTurns.chatWith(assistant, said, prompt, image, names)
            }
            ChatKind.API -> if (image != null) refuse(com.zirakusa.gatewayhub.R.string.attach_api_no_images)
                else talkToApi(said, false, prompt, names)
            else -> refuse(com.zirakusa.gatewayhub.R.string.attach_other_chats)
        }
    }
    fun heard(text: String, final: Boolean) {
        partial = text
        if (final) {
            listening = false
            partial = ""
            lastTranscript = text
            send(text, byVoice = true)
        }
    }

    companion object { const val MAX = 40 }
}

/** Who understands what is said. RULES: Lucía's own rules (instant, offline, no model). MODEL: the local model reads
 * everything and turns it into her orders or talks. BOTH: the rules first, the model for what they miss. */
/** Arka's two chats: only Lucía's rules answer, or only the model. */
enum class ChatKind { ASSISTANT, MODEL, API, CONTRACTS; companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } ?: ASSISTANT } }

enum class AnswerMode { RULES, MODEL, BOTH; companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } ?: BOTH } }

/** How the model carries out what it understood. FEELINGS: as Lucía's own orders (her rules do them and ask «¿…?»).
 * MCP: it picks a family app's tool itself (what changes something shows a card first). AUTO: orders first, MCP if none. */
enum class Interpreter { FEELINGS, MCP, AUTO; companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } ?: FEELINGS } }
