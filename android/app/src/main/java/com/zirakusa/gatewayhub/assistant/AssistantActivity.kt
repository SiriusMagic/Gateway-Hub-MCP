package com.zirakusa.gatewayhub.assistant

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.zirakusa.gatewayhub.assistant.local.LocalAssistant
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Lucía: her own icon, what Android opens with its assistant gestures when she is the phone's assistant, and what
 * «Oye Lucía» opens. Opened by voice or gesture she starts listening at once. Voice is recognised on the phone (Vosk).
 */
class AssistantActivity : ComponentActivity() {
    /** One write of `chats.json` at a time, in the order they were asked. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val chatWriter = Dispatchers.IO.limitedParallelism(1)

    private lateinit var state: AssistantState
    private lateinit var local: LocalAssistant
    private lateinit var ears: VoskEars
    private lateinit var voice: Voice
    private lateinit var prefs: Prefs
    private lateinit var hands: AndroidHands
    private lateinit var count: CountEars
    private var beeper: ToneGenerator? = null
    private var resumeCount = false
    private var callPrompt: Reply? = null
    private val mic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) { if (state.tally != null) countOn(greet = true) else listen() } }
    private val contacts = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) state.retryContactPermission()
        // Said «no» for good: Android shows no dialog any more, so the app's page opens, where «Contactos» can be allowed.
        else if (!shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
            Toast.makeText(this, R.string.contacts_in_settings, Toast.LENGTH_LONG).show()
        }
    }
    private val outgoingCall = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (::state.isInitialized) state.finishCallPermission(granted)
    }
    private val phone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val forWake = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true) setWake(true) else Toast.makeText(this, R.string.wake_needs_mic, Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = Prefs(this)
        voice = Voice(this) { ready -> if (::state.isInitialized) state.offlineVoiceReady = ready }
        local = LocalAssistant(this, lifecycleScope)
        hands = AndroidHands(this)
        state = AssistantState(Brain(hands), { if (it.say != Say.COUNTING) speakReplies(listOf(it)) }, ::speakReplies)
        state.local = local
        state.memory = com.zirakusa.gatewayhub.assistant.local.IntentStore(this, local.models.directory, lifecycleScope)
        val dataset = com.zirakusa.gatewayhub.assistant.local.DatasetStore(this, local.models.directory, lifecycleScope,
            local = { local.fallback })
        state.dataset = dataset
        val learned = com.zirakusa.gatewayhub.assistant.local.LearnedStore(this, local.models.directory, lifecycleScope,
            { dataset.dataset })
        state.learned = learned
        state.missed = com.zirakusa.gatewayhub.assistant.local.MissedStore(this, lifecycleScope)
        val recovery = RecoveryStore(dataset::apiKey, { dataset.hasKey }, learned::verify, learned::keep, { state.missed },
            lifecycleScope, local = { local.fallback }, keepValid = learned::keepValid)
        state.recovery = recovery
        // «Rellenado»: the rules found while charging are checked again and saved, once the saved ones are in memory.
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { learned.ready && dataset.ready }.first { it }
            withContext(Dispatchers.IO) { com.zirakusa.gatewayhub.assistant.refill.RefillStore.takeRules(this@AssistantActivity) }
                .forEach { (said, content, model) -> recovery.adopt(said, content, model) }
        }
        com.zirakusa.gatewayhub.assistant.refill.RefillStore.schedule(this)
        state.readAloud = { reply -> voice.say(Talk.text(reply, resources)) }
        state.speechModels = SpeechModels(this, lifecycleScope, local.models.directory)
        state.diagnostics = McpDiagnostics(this, lifecycleScope, hands)
        state.runStone = { work, done -> lifecycleScope.launch { done(withContext(Dispatchers.IO) { work() }) } }
        state.message = { getString(it) }
        state.offlineVoiceReady = voice.available
        // Music asked for but silent: Lucía says so instead of «Reproduciendo».
        hands.onSilent = { runOnUiThread { state.late(Reply(Say.NOT_PLAYING, listOf("Stone"))) } }
        state.onTurn = { t ->
            if (t.command.action == Action.COUNT) { stop(); countOn(greet = true) }
            if (t.byVoice && !state.voiceAnswers && (t.reply.asksToCall || t.reply.asksCallName)) {
                callPrompt = t.reply
                listenForCall(t.reply)
            }
            when (t.reply.say) {
                // The screenshot is of what is behind Lucía: she steps aside before Android takes it.
                Say.SCREENSHOT -> moveTaskToBack(true)
                // «Revisa la seguridad»: MCP › Puertos, which scans at once.
                Say.SECURITY -> { state.mcpTab = SECURITY_TAB; state.page = AssistantPage.MCP }
                Say.NEED_ACCESSIBILITY -> SystemActions.openSettings(this)
                Say.NEED_WRITE_SETTINGS -> runCatching {
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:$packageName".toUri()))
                }
                else -> Unit
            }
            if (t.reply.say == Say.NEED_CALL_PERMISSION) outgoingCall.launch(Manifest.permission.CALL_PHONE)
            else if (t.byVoice || t.reply.say == Say.NEED_CONTACTS) afterTurn()
        }
        count = CountEars(this, grammar = { TallyWords.grammar(state.tallyLines) }, heard = { runOnUiThread { counted(it) } },
            partial = { runOnUiThread { state.partial = it } }, level = { runOnUiThread { state.level = it } },
            failed = { runOnUiThread { countOff(); failed(it) } }, ended = { runOnUiThread { countOff() } })
        state.voiceAnswers = prefs.voiceAnswers; state.wake = prefs.wake; state.name = prefs.name; state.onlyCharging = prefs.onlyCharging
        state.floating = prefs.floating
        state.api = ApiChat(this, lifecycleScope, object : ApiTools {
            override val on get() = prefs.apiMcp && prefs.localMcp
            override suspend fun list() = local.phoneMcp.allTools()
            override suspend fun call(tool: com.zirakusa.gatewayhub.assistant.local.PhoneTool, arguments: org.json.JSONObject) =
                local.phoneMcp.callFamily(tool, arguments)
        })
        state.onMcp = { model, api ->
            prefs.modelMcp = model; prefs.apiMcp = api
            // Using the tools needs «Permitir MCP local»: turning one on turns it on (turning off leaves it as it was).
            if (model || api) prefs.localMcp = true
        }
        state.setMcp(prefs.modelMcp, prefs.apiMcp)
        state.pauseModel(prefs.modelPaused); state.onPause = { prefs.modelPaused = it }
        state.setLearn(prefs.learnIntents); state.onLearn = { prefs.learnIntents = it }
        // «Recientes»: the conversations, only inside Arka; read once, written in the background in order.
        val chats = java.io.File(filesDir, ChatHistory.FILE)
        state.history = ChatHistory.fromJson(runCatching { chats.readText().take(4 * 1024 * 1024) }.getOrNull())
        state.onHistory = { list ->
            val json = ChatHistory.toJson(list)
            lifecycleScope.launch(chatWriter) {
                runCatching { java.io.File(filesDir, ChatHistory.FILE + ".part").apply { writeText(json) }.renameTo(chats) }
            }
        }
        state.mode = prefs.mode; state.openChat(prefs.chat); state.rulesWhenLocked = prefs.rulesWhenLocked; state.interpreter = prefs.interpreter
        state.locked = {
            !getSystemService(android.os.PowerManager::class.java).isInteractive ||
                getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        }
        ears = VoskEars(this, heard = { text, final -> runOnUiThread { if (state.listening) state.heard(text, final) } },
            level = { runOnUiThread { state.level = it } }, failed = { runOnUiThread { failed(it) } },
            conversational = { state.modeNow() != AnswerMode.RULES },
            compared = { result -> runOnUiThread { if (state.listening) state.dictationComparison = result } })
        Vosk.model(this) { m -> runOnUiThread { state.modelReady = m != null } }   // warm up while the screen opens
        setContent {
            HubTheme {
                AssistantScreen(state, AssistantActions(listen = ::listen, stop = ::stop, makeDefault = ::makeDefault, setWake = ::askWake,
                    setOnlyCharging = { prefs.onlyCharging = it; state.onlyCharging = it; restartWake() },
                    allowAppear = ::allowAppear, setVoice = { prefs.voiceAnswers = it; state.voiceAnswers = it },
                    installVoice = ::installVoice, setMode = { prefs.mode = it; state.mode = it }, chatChosen = { prefs.chat = it },
                    setRulesWhenLocked = { prefs.rulesWhenLocked = it; state.rulesWhenLocked = it },
                    setInterpreter = { prefs.interpreter = it; state.interpreter = it },
                    setFloating = { prefs.floating = it; state.floating = it; if (it && !Settings.canDrawOverlays(this)) allowAppear() }, manageHub = {
                        startActivity(com.zirakusa.gatewayhub.ArkaLaunch.hub(this))
                    }),
                    CountActions(pause = ::countOff, resume = { countOn(greet = false) }, save = ::saveCount, discard = { countOff(); state.endTally() },
                        openNote = { state.tallySavedId?.let(hands::openNote) }, share = ::shareCount, again = { state.startTally(""); countOn(greet = true) }))
            }
        }
        if (savedInstanceState == null && wantsListening(intent)) listen()
        if (savedInstanceState == null) said(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (wantsListening(intent)) listen(); said(intent) }

    /** The bubble handed over these words: they go in as if said now. */
    private fun said(i: Intent?) {
        if (i?.action != SAY) return
        val words = handOver.also { handOver = null }
        words?.trim()?.takeIf { it.isNotEmpty() }?.take(500)?.let { state.send(it, byVoice = true) }
        i.action = null
    }
    override fun onStart() {
        super.onStart(); WakeService.paused = true                                   // Lucía takes the microphone while open
        if (resumeCount && state.tally != null) countOn(greet = false)
        resumeCount = false
    }
    override fun onResume() { super.onResume(); voice.refresh(); state.isDefault = isDefault(); state.canAppear = Settings.canDrawOverlays(this) }
    override fun onStop() {
        resumeCount = state.tallyListening
        local.leave(); stop(); countOff(); voice.quiet(); WakeService.paused = false; super.onStop()
    }
    override fun onDestroy() { local.close(); ears.stop(); count.stop(); voice.close(); beeper?.release(); super.onDestroy() }

    private fun wantsListening(i: Intent?) = i?.action in setOf(LISTEN, Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND)

    private fun listen() {
        callPrompt = null
        if (local.busy || local.pending != null || state.listening || state.executingStone) return
        if (!Vosk.canListen(this)) return mic.launch(Manifest.permission.RECORD_AUDIO)
        voice.quiet()
        startRecording(confirmCall = state.askingToCall)
    }

    private fun speakReplies(replies: List<Reply>) {
        val prompt = replies.lastOrNull()?.takeIf { it.asksToCall || it.asksCallName }
        callPrompt = prompt
        voice.say(replies.joinToString(" ") { Talk.text(it, resources) }) {
            if (prompt != null) listenForCall(prompt)
        }
    }

    private fun listenForCall(prompt: Reply) {
        if (callPrompt !== prompt) return
        callPrompt = null
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) ||
            state.listening || state.last?.reply !== prompt || !(state.askingToCall || state.askingCallName) || !Vosk.canListen(this)) return
        startRecording(confirmCall = state.askingToCall)
    }

    private fun startRecording(confirmCall: Boolean) {
        state.partial = ""
        state.listening = true
        state.dictationComparison = null
        val models = state.speechModels
        ears.start(confirmCall, contactName = state.askingCallName, engines = models?.engines().orEmpty(),
            mode = models?.selected ?: DictationMode.BASIC)
    }

    private fun stop() {
        callPrompt = null
        ears.stop()
        state.listening = false
        state.level = 0f
    }

    // ---- «Modo conteo» ----

    /** Listens without stopping while the count is open; the screen stays on meanwhile. */
    private fun countOn(greet: Boolean) {
        if (!Vosk.canListen(this)) return mic.launch(Manifest.permission.RECORD_AUDIO)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        state.tallyListening = true
        count.start()
        if (greet) speak(getString(R.string.say_counting))
    }

    private fun countOff() {
        count.stop(); state.tallyListening = false; state.partial = ""; state.level = 0f
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Lucía's own voice must not be counted: the ears are muted until she finishes. */
    private fun speak(text: String) {
        count.muted = true
        voice.say(text) { count.muted = false }
    }

    private fun beep(tone: Int) {
        if (beeper == null) beeper = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()
        beeper?.startTone(tone, 90)
    }

    private fun counted(text: String) {
        val o = state.hearTally(text) ?: return
        when (o.kind) {
            Tally.Kind.ADDED -> { beep(ToneGenerator.TONE_PROP_BEEP); count.refresh() }
            Tally.Kind.REMOVED, Tally.Kind.UNDONE -> beep(ToneGenerator.TONE_PROP_NACK)
            Tally.Kind.READ -> speak(read(o.lines, all = o.lines == state.tallyLines))
            Tally.Kind.NOT_FOUND -> speak(getString(R.string.count_not_found))
            Tally.Kind.FINISH -> saveCount()
            Tally.Kind.CANCEL -> countOff()
            Tally.Kind.NOTHING -> Unit
        }
    }

    private fun read(lines: List<Tallied>, all: Boolean): String {
        if (lines.isEmpty()) return getString(R.string.count_nothing)
        val each = lines.joinToString(". ") { getString(R.string.count_line, it.label, it.n) }
        val total = lines.sumOf { it.n }
        return if (all && lines.size > 1) each + ". " + resources.getQuantityString(R.plurals.count_total_said, total, total) else each
    }

    private fun noteTitle(t: Tally): String = if (t.title.isBlank())
        getString(R.string.count_note_title, LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))
        else getString(R.string.count_note_title_named, t.title.replaceFirstChar(Char::uppercase))

    private fun noteBody(t: Tally) = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) + "\n\n" +
        t.table(getString(R.string.count_thing), getString(R.string.count_amount), getString(R.string.count_total))

    /** «Termina» or the button: a new note in Notas (folder «Conteos»); if Notas can't take it, the count stays to share. */
    private fun saveCount() {
        countOff()
        val t = state.tally ?: return
        if (t.lines.isEmpty()) return speak(getString(R.string.count_nothing))
        val id = hands.saveNote(noteTitle(t), noteBody(t), getString(R.string.count_folder))
        if (id != null) { state.tallySavedId = id; speak(resources.getQuantityString(R.plurals.count_saved_said, t.total, t.total)) }
        else { state.tallyFailed = true; speak(getString(R.string.count_no_notas)) }
    }

    private fun shareCount() {
        val t = state.tally ?: return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, noteTitle(t)).putExtra(Intent.EXTRA_TEXT, noteTitle(t) + "\n" + noteBody(t))
        try { startActivity(Intent.createChooser(send, getString(R.string.count_share))) } catch (_: ActivityNotFoundException) { }
    }

    private fun afterTurn() = when (state.last?.reply?.say) {
        Say.NEED_CONTACTS -> contacts.launch(Manifest.permission.READ_CONTACTS)
        Say.NEED_PHONE -> phone.launch(Manifest.permission.ANSWER_PHONE_CALLS)
        else -> Unit
    }

    private fun failed(error: Int) {
        state.listening = false
        Toast.makeText(this, if (error == VoskEars.NO_MODEL) R.string.no_model else R.string.no_mic, Toast.LENGTH_LONG).show()
    }

    /** «Oye Lucía» needs the microphone and, to tell the user it is listening, notifications. */
    private fun askWake(on: Boolean) {
        if (!on) return setWake(false)
        forWake.launch(buildList { add(Manifest.permission.RECORD_AUDIO); if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }.toTypedArray())
    }

    private fun setWake(on: Boolean) {
        prefs.wake = on; state.wake = on
        if (on) WakeService.start(this) else WakeService.stop(this)
    }

    private fun restartWake() { if (prefs.wake) { WakeService.stop(this); WakeService.start(this) } }

    private fun isDefault(): Boolean =
        if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        else Settings.Secure.getString(contentResolver, "assistant").orEmpty().startsWith(packageName)

    /** Android's own page to choose the phone's assistant (apps can't take that role by themselves). */
    private fun makeDefault() {
        for (action in listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)) {
            try { startActivity(Intent(action)); return } catch (_: ActivityNotFoundException) { }
        }
    }

    private fun installVoice() {
        try { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
        catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun allowAppear() {
        try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri())) }
        catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
    }

    companion object {
        const val LISTEN = "com.zirakusa.gatewayhub.assistant.LISTEN"
        /** From the floating bubble: its words ([handOver]) as if just said, for what needs the full screen. */
        const val SAY = "com.zirakusa.gatewayhub.assistant.SAY"
        /** MCP's «Puertos» tab. */
        const val SECURITY_TAB = 3
        /**
         * The words the bubble hands over, kept in memory inside Arka: this screen is open to other apps (the assistant
         * button), so words in an intent's extras would let any app give Lucía orders. Taken once.
         */
        @Volatile var handOver: String? = null
    }
}
