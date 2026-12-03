package com.zirakusa.gatewayhub.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.provider.ContactsContract
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import com.zirakusa.gatewayhub.assistant.asr.LiveChunker
import com.zirakusa.gatewayhub.assistant.asr.Stitch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Vosk, the offline Spanish recognizer, with its small model shipped inside the app (assets/model-es, Apache-2.0).
 * The model is copied out once and loaded once; everything runs on the phone, nothing is sent anywhere.
 */
object Vosk {
    const val RATE = 16_000
    @Volatile private var model: Model? = null
    private val waiting = mutableListOf<(Model?) -> Unit>()
    @Volatile private var loading = false

    /** Gives the model (null when it could not load), loading it the first time. */
    fun model(context: Context, ready: (Model?) -> Unit) {
        model?.let { return ready(it) }
        synchronized(waiting) { waiting += ready; if (loading) return; loading = true }
        val app = context.applicationContext
        val chosen = chosen(app)
        if (chosen == null) return unpack(app)
        Thread({ runCatching { Model(chosen.absolutePath) }.getOrNull()?.let(::done) ?: unpack(app) }, "lucia-vosk").start()
    }

    private fun unpack(context: Context) =
        StorageService.unpack(context, "model-es", "model", { m -> done(m) }, { _ -> done(null) })

    /** Where Vosk models brought from the shared folder live (Vosk needs real files, so they are copied once). */
    fun folder(context: Context) = java.io.File(context.filesDir, "vosk-models")

    /** The Vosk model chosen from the shared folder, or null for the one inside the app. */
    fun chosen(context: Context): java.io.File? = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
        .getString("vosk_model", null)?.let { java.io.File(folder(context), it) }?.takeIf { it.isDirectory }

    /**
     * Switches to [directory] (null: the model inside the app) from the next recording on. The old model is not closed:
     * the «Oye Lucía» listener may still be using it; it goes when the process does.
     */
    fun use(context: Context, directory: java.io.File?) {
        context.getSharedPreferences("assistant", Context.MODE_PRIVATE).edit {
            if (directory == null) remove("vosk_model") else putString("vosk_model", directory.name)
        }
        synchronized(waiting) { if (!loading) model = null }
    }

    private fun done(m: Model?) {
        model = m
        val all = synchronized(waiting) { loading = false; waiting.toList().also { waiting.clear() } }
        all.forEach { it(m) }
    }

    fun canListen(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked by canListen before every start
    fun microphone(): AudioRecord? = runCatching {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5 * 2)
        AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    }.getOrNull()

    fun text(json: String, key: String = "text") = runCatching { JSONObject(json).optString(key) }.getOrDefault("")

    /**
     * The names of the contacts, so «llama a Ana» is heard: from the phone with the permission, otherwise from Teléfono (it
     * already has it), by each first letter. Kept 10 minutes.
     */
    fun people(context: Context): List<String> {
        val permitted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        cached?.let { if (it.permitted == permitted && System.currentTimeMillis() - it.at < it.lifetime) return it.names }
        val names = if (permitted) runCatching {
            context.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { c ->
                buildList { while (c.moveToNext() && size < 500) add(c.getString(0).orEmpty()) }
            }.orEmpty()
        }.getOrDefault(emptyList()) else fromPhoneApp(context)
        cached = ContactCache(System.currentTimeMillis(), permitted, names)
        return names
    }

    private data class ContactCache(val at: Long, val permitted: Boolean, val names: List<String>) {
        val lifetime = if (names.isEmpty()) 30_000L else 600_000L
    }
    @Volatile private var cached: ContactCache? = null

    private fun fromPhoneApp(context: Context): List<String> {
        val hands = AndroidHands(context.applicationContext)
        val phone = Catalog.byId("telefono")
        val names = LinkedHashSet<String>()
        for (letter in "abcdefghijklmnñopqrstuvwxyz") {
            val list = runCatching { hands.tool(phone, "contacts_search", JSONObject().put("query", letter.toString()).put("limit", 50)) }
                .getOrNull()?.optJSONArray("contacts") ?: if (letter == 'a') return emptyList() else continue
            for (i in 0 until list.length()) list.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let(names::add)
            if (names.size >= 500) break
        }
        return names.toList()
    }
}

/**
 * Hears one order: the microphone runs only from the tap (or «Oye Lucía») until a pause or 8 s. Two recognizers listen
 * at once, one limited to the assistant's words and one free; [Hearing] picks. [heard] gets the partial text and then
 * the final one (on the main thread of the caller's choosing).
 */
internal class VoskEars(private val context: Context, private val heard: (String, Boolean) -> Unit, private val level: (Float) -> Unit,
    private val failed: (Int) -> Unit, private val conversational: () -> Boolean = { false },
    private val decoding: () -> Unit = {}, private val compared: (DictationComparison) -> Unit = {}) {
    // Each recording owns its callbacks, even when a new recording starts as the old one is closing.
    private class Recording(val engines: List<DictationEngine>, val mode: DictationMode) {
        val cancelled = AtomicBoolean(false)
    }
    private val current = AtomicReference<Recording?>(null)

    /**
     * Live mode: AudioRecord at 16 kHz mono 16-bit, turned into floats in [-1, 1]; the [EnergyGate] decides what is voice;
     * [LiveChunker] asks for a partial about every second, commits 4 s windows (0.8 s overlap, joined by [Stitch]) and
     * ends after 700 ms of quiet. Whisper runs on its own thread, so the microphone never waits for it.
     */
    private fun listenWhisper(recording: Recording, engine: DictationEngine) {
        val mic = Vosk.microphone() ?: run {
            if (current.compareAndSet(recording, null)) failed(NO_MIC)
            return
        }
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "lucia-whisper") }
        val busy = AtomicBoolean(false)
        worker.execute { engine.transcriber.warm() }       // loads the model while the person talks
        val chunker = LiveChunker()
        val pcm = FloatArray(chunker.longest + Vosk.RATE)
        val buffer = ShortArray(Vosk.RATE / 10)
        val gate = EnergyGate()
        var total = 0
        var lastVoice = -1
        val committed = AtomicReference("")
        var plan: LiveChunker.Plan = LiveChunker.Plan.Wait
        fun pass(from: Int, to: Int) = engine.transcriber.transcribe(pcm.copyOfRange(from, to), to - from, recording.cancelled)
        try {
            mic.startRecording()
            while (current.get() === recording) {
                val n = mic.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                val rms = gate.rms(buffer, n)
                level((rms / 3000).toFloat().coerceIn(0f, 1f))
                val room = n.coerceAtMost(pcm.size - total)
                for (i in 0 until room) pcm[total + i] = buffer[i] / 32768f
                total += room
                if (gate.open(rms)) lastVoice = total
                plan = chunker.next(total, lastVoice, busy.get())
                when (val p = plan) {
                    is LiveChunker.Plan.Partial -> { busy.set(true); worker.execute {
                        pass(p.from, p.to)?.let { if (current.get() === recording) heard(Stitch.join(committed.get(), it), false) }
                        busy.set(false)
                    } }
                    is LiveChunker.Plan.Commit -> { busy.set(true); chunker.committed(p.to); worker.execute {
                        pass(p.from, p.to)?.let { t -> committed.updateAndGet { Stitch.join(it, t) } }
                        if (current.get() === recording) heard(committed.get(), false)
                        busy.set(false)
                    } }
                    is LiveChunker.Plan.Final, LiveChunker.Plan.Nothing -> break
                    LiveChunker.Plan.Wait -> Unit
                }
            }
        } catch (_: RuntimeException) {
            worker.shutdownNow()
            if (current.compareAndSet(recording, null)) failed(NO_MIC)
            return
        } finally {
            runCatching { mic.stop() }; mic.release()
        }
        level(0f)
        val ended = plan
        if (ended !is LiveChunker.Plan.Final || current.get() !== recording) {
            worker.shutdown()
            if (current.compareAndSet(recording, null)) heard("", true)
            return
        }
        decoding()
        val endedAt = SystemClock.elapsedRealtime()
        val result = java.util.concurrent.FutureTask {
            val tail = pass(ended.from, ended.to)
            if (tail == null && committed.get().isBlank()) null else Stitch.join(committed.get(), tail.orEmpty())
        }
        worker.execute(result)
        worker.shutdown()
        val text = runCatching { result.get() }.getOrNull()
        if (current.compareAndSet(recording, null)) {
            compared(DictationComparison("", listOf(VoiceSample(engine.label, text, SystemClock.elapsedRealtime() - endedAt)), false))
            if (text == null && !engine.transcriber.warm()) failed(NO_MODEL) else heard(text.orEmpty(), true)
        }
    }

    fun start(confirmCall: Boolean = false, contactName: Boolean = false,
              engines: List<DictationEngine> = emptyList(), mode: DictationMode = DictationMode.BASIC) {
        val recording = Recording(if (confirmCall || contactName) emptyList() else engines, mode)
        if (!current.compareAndSet(null, recording)) return
        val freeConversation = conversational()
        // A Whisper model chosen: it hears the order alone, in live windows (the small recognizer is only for «Oye
        // Lucía», counting and the sí/no of a call).
        if (recording.engines.isNotEmpty()) {
            Thread({ listenWhisper(recording, recording.engines.first()) }, "lucia-ears").start()
            return
        }
        Vosk.model(context) { model ->
            if (model == null) {
                if (current.compareAndSet(recording, null)) failed(NO_MODEL)
            } else if (current.get() === recording) {
                Thread({ listen(model, recording, freeConversation, confirmCall, contactName) }, "lucia-ears").start()
            }
        }
    }

    private fun listen(model: Model, recording: Recording, freeConversation: Boolean, confirmCall: Boolean, contactName: Boolean) {
        val mic = Vosk.microphone() ?: run {
            if (current.compareAndSet(recording, null)) failed(NO_MIC)
            return
        }
        val names = if (confirmCall) emptyList() else Vosk.people(context)
        val grammar = if (confirmCall) Hearing.callGrammar() else Vocabulary.grammar(names)
        val limited = Recognizer(model, Vosk.RATE.toFloat(), grammar)
        val free = Recognizer(model, Vosk.RATE.toFloat())
        val buffer = ShortArray(Vosk.RATE / 10)
        val gate = EnergyGate()
        val start = System.currentTimeMillis()
        var spoke = false
        var said: String? = null
        val freeSegments = mutableListOf<String>()
        val vosk = try {
            mic.startRecording()
            while (current.get() === recording && System.currentTimeMillis() - start < 8_000) {
                val n = mic.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                val rms = gate.rms(buffer, n)
                level((rms / 3000).toFloat().coerceIn(0f, 1f))
                if (free.acceptWaveForm(buffer, n)) freeSegments += Vosk.text(free.result)
                val freePartial = if (freeConversation) Vosk.text(free.partialResult, "partial") else ""
                if (limited.acceptWaveForm(buffer, n)) {
                    Vosk.text(limited.result).takeIf { it.isNotBlank() }?.let { said = it; spoke = true }
                    if (spoke) break
                } else {
                    val partial = freePartial.ifBlank { Vosk.text(limited.partialResult, "partial") }
                    if (partial.isNotBlank()) { spoke = true; heard(partial, false) }
                }
                if (!spoke && System.currentTimeMillis() - start > 4_000) break
            }
            val a = said ?: Vosk.text(limited.finalResult)
            val b = (freeSegments + Vosk.text(free.finalResult)).filter(String::isNotBlank).joinToString(" ")
            when {
                confirmCall -> Hearing.callConfirmation(a, b)
                contactName -> PhoneSpeech.contactName(a, b, names)
                else -> Hearing.pick(a, b, freeConversation, names)
            }
        } catch (_: RuntimeException) {
            if (current.compareAndSet(recording, null)) failed(NO_MIC)
            return
        } finally {
            runCatching { mic.stop() }; mic.release(); limited.close(); free.close()
        }
        if (current.compareAndSet(recording, null)) {
            level(0f)
            heard(vosk, true)
        }
    }

    fun stop() { current.getAndSet(null)?.cancelled?.set(true) }

    companion object { const val NO_MODEL = 1001; const val NO_MIC = 1002 }
}

/**
 * Listens without stopping while a count is open (the screen stays on, nothing runs once it closes). Each phrase is
 * given to [heard] when the speaker pauses. [muted] while Lucía speaks, so her own voice is not counted. Gives up after
 * 10 minutes with nothing said ([ended]).
 */
class CountEars(private val context: Context, private val grammar: () -> String, private val heard: (String) -> Unit,
    private val partial: (String) -> Unit, private val level: (Float) -> Unit, private val failed: (Int) -> Unit, private val ended: () -> Unit) {
    private val running = AtomicBoolean(false)
    @Volatile var muted = false
    @Volatile private var newWords = false

    val active get() = running.get()

    /** The list grew: listen for its words from the next phrase on. */
    fun refresh() { newWords = true }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Vosk.model(context) { model ->
            if (model == null) { running.set(false); return@model failed(VoskEars.NO_MODEL) }
            Thread({ listen(model) }, "lucia-count").start()
        }
    }

    private fun listen(model: Model) {
        val mic = Vosk.microphone() ?: run { running.set(false); return failed(VoskEars.NO_MIC) }
        val limited = Recognizer(model, Vosk.RATE.toFloat(), grammar())
        val free = Recognizer(model, Vosk.RATE.toFloat())
        val buffer = ShortArray(Vosk.RATE / 10)
        val freeSaid = StringBuilder()
        var lastSpeech = System.currentTimeMillis()
        var timedOut = false
        try {
            mic.startRecording()
            while (running.get()) {
                val n = mic.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                if (muted) { level(0f); continue }
                level((EnergyGate().rms(buffer, n) / 3000).toFloat().coerceIn(0f, 1f))
                if (free.acceptWaveForm(buffer, n)) freeSaid.append(' ').append(Vosk.text(free.result))
                if (limited.acceptWaveForm(buffer, n)) {
                    val a = Vosk.text(limited.result)
                    val b = (freeSaid.toString() + " " + Vosk.text(free.finalResult)).trim()
                    freeSaid.setLength(0)
                    val said = TallyWords.pick(a, b)
                    partial("")
                    if (said.isNotBlank()) { lastSpeech = System.currentTimeMillis(); heard(said) }
                    if (newWords) { newWords = false; limited.setGrammar(grammar()) }
                } else Vosk.text(limited.partialResult, "partial").takeIf { it.isNotBlank() }?.let { lastSpeech = System.currentTimeMillis(); partial(it) }
                if (System.currentTimeMillis() - lastSpeech > 10 * 60_000) { timedOut = true; break }
            }
        } finally {
            runCatching { mic.stop() }; mic.release(); limited.close(); free.close(); running.set(false); level(0f)
        }
        if (timedOut) ended()
    }

    fun stop() { running.set(false) }
}
