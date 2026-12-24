package com.zirakusa.gatewayhub.assistant

/**
 * La conversación de órdenes de un chat: lo dicho, lo contestado y lo que espera un «sí». Es el `AssistantState` de
 * Arka 1.1.2 sin pantalla (Compose), modelo, API, frases aprendidas ni conteo: en Arka 2 eso lo lleva el chat. Las
 * reglas de [send], [runAll] y los permisos son las mismas, y sus pruebas entran sin editar.
 */
class AssistantState(private val brain: Brain, private val speak: (Reply) -> Unit = {},
    /** Several answers said as one (several orders in one sentence); by default one after another. */
    private val speakAll: (List<Reply>) -> Unit = { it.lastOrNull()?.let(speak) }) {
    /** Orders said after one that asks «¿…?»: they run after the «sí». */
    private var waiting = emptyList<String>()
    private var callNameUntil = 0L
    var turns = emptyList<Turn>(); private set
    var typed = ""
    var listening = false
    internal var lastTranscript: String? = null
        private set
    internal var executingStone = false
        private set
    internal var runStone: (() -> Turn, (Turn) -> Unit) -> Unit = { work, done -> done(work()) }
    var partial = ""
    var voiceAnswers = true
    /** Each new order restarts the light running through the graph. */
    var pulse = 0; private set
    val last get() = turns.lastOrNull()
    internal val askingToCall get() = brain.askingToCall
    internal val askingCallName get() = last?.reply?.asksCallName == true && System.currentTimeMillis() <= callNameUntil
    val health get() = Graph.health(turns)
    val heat get() = Graph.heat(turns)

    fun send(text: String, byVoice: Boolean) {
        // «… no, perdón, mejor en vez de 7, 78»: the order as the person meant it, in the same sentence or the one before.
        val heard = WakeName.strip(text.trim()).let { said -> Conversation.correct(said, last?.said) ?: said }
        if (heard.isBlank() || executingStone) return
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
        val after = waiting.also { waiting = emptyList() }.takeIf {
            if (brain.askingToCall) Confirmation.callAnswer(heard) == true else brain.asking && Intents.yes(heard)
        }.orEmpty()
        // «Mejor no», «el anterior»: the change just made is undone.
        if (brain.canUndo && brain.commandFor(heard).action == Action.UNDO) {
            complete(brain.handle(heard, byVoice, Command(Action.UNDO, origin = Origin.PERSON)))
            return
        }
        // «Colócalas en una sola», «la primera»: about the list Lucía just read.
        if (brain.commandFor(heard)["follow"] != null) {
            complete(brain.handle(heard, byVoice))
            return
        }
        val plan = Intents.split(heard, brain::commandFor)
        if (plan.any { StoneOrder.matches(brain.commandFor(it)) }) {
            return runAll(plan, byVoice)
        }
        // «Llama a Luis y dime la hora»: each order in turn.
        if (plan.size > 1) return runAll(plan, byVoice)
        val command = brain.commandFor(plan[0]).takeIf { it.action != Action.UNKNOWN } ?: brain.commandFor(heard)
        val turn = brain.handle(heard, byVoice, command)
        if (turn.reply.say == Say.NEED_CALL_PERMISSION) {
            waiting = after
            complete(turn)
        } else if (after.isNotEmpty()) {
            runAll(after, byVoice, first = turn)
        } else {
            complete(turn)
        }
    }

    /** «Nuevo chat»: an empty conversation, with nothing left to confirm. */
    fun newChat() {
        if (executingStone) return
        turns = emptyList()
        waiting = emptyList()
        callNameUntil = 0L
        typed = ""
        brain.cancelOutgoingCall()
        pulse++
    }

    /**
     * Several orders, one after another, answered together. One that asks first («¿Borro la lista?») stops there: the
     * rest waits for the «sí».
     */
    private fun runAll(orders: List<String>, byVoice: Boolean, first: Turn? = null) {
        val replies = mutableListOf<Reply>()
        first?.let { complete(it, speakIt = false); replies += it.reply }
        fun speakResults() {
            if (byVoice && voiceAnswers) speakAll(replies.filter { it.say != Say.COUNTING })
        }
        fun next(index: Int) {
            val order = orders.getOrNull(index) ?: return speakResults()
            val command = brain.commandFor(order)
            val done: (Turn) -> Unit = { turn ->
                executingStone = false
                complete(turn, speakIt = false)
                replies += turn.reply
                when {
                    turn.reply.asksCallName -> speakResults()
                    turn.reply.asksToCall || turn.reply.say in setOf(Say.CONFIRM, Say.NEED_CALL_PERMISSION) -> {
                        waiting = orders.drop(index + 1)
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

    /** [corrected] gets the answer that takes the place of the last one, before the orders that were waiting. */
    internal fun finishCallPermission(granted: Boolean, corrected: (Turn) -> Unit = {}) {
        val turn = last?.takeIf { it.reply.say == Say.NEED_CALL_PERMISSION } ?: return
        val rest = waiting.also { waiting = emptyList() }
        val (reply, ok) = brain.finishCallPermission(granted) ?: return
        turns = turns.dropLast(1) + turn.copy(reply = reply, ok = ok)
        corrected(turns.last())
        if (turn.byVoice && voiceAnswers) speak(reply)
        if (reply.say == Say.CALL_STARTED && rest.isNotEmpty()) runAll(rest, turn.byVoice)
    }

    private fun complete(turn: Turn) = complete(turn, speakIt = true)

    private fun complete(turn: Turn, speakIt: Boolean) {
        turns = (turns + turn).takeLast(MAX)
        if (turn.reply.asksCallName) callNameUntil = System.currentTimeMillis() + Brain.CONFIRM_MS
        pulse++
        if (speakIt && turn.byVoice && voiceAnswers) speak(turn.reply)
        onTurn(turn)
    }

    /** The chat follows each order. */
    var onTurn: (Turn) -> Unit = {}

    /** The last order turned out not to work after all (the music never started): its answer is corrected and marked failed. */
    fun late(reply: Reply) {
        val t = turns.lastOrNull() ?: return
        if (t.command.action !in setOf(Action.PLAY_MUSIC, Action.PLAY_RECOMMENDED, Action.MEDIA)) return
        turns = turns.dropLast(1) + t.copy(reply = reply.copy(volume = t.reply.volume), ok = false)
        pulse++
        if (t.byVoice && voiceAnswers) speak(reply)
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
