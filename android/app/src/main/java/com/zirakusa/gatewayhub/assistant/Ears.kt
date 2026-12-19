package com.zirakusa.gatewayhub.assistant

import android.content.Context
import android.os.SystemClock
import com.zirakusa.gatewayhub.assistant.asr.LiveChunker
import com.zirakusa.gatewayhub.assistant.asr.Stitch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Hears one order with the Whisper model chosen in Ajustes › Modelos (the only recognizer: there is no small built-in one).
 * The microphone runs only from the tap until a pause. [heard] gets the partial text and then the final one (on the
 * thread of the caller's choosing); without a model [failed] gets [NO_MODEL] and Lucía asks to download one.
 */
internal class Ears(private val context: Context, private val heard: (String, Boolean) -> Unit, private val level: (Float) -> Unit,
    private val failed: (Int) -> Unit, private val decoding: () -> Unit = {}, private val compared: (DictationComparison) -> Unit = {}) {
    // Each recording owns its callbacks, even when a new recording starts as the old one is closing.
    private class Recording(val shape: (String) -> String) {
        val cancelled = AtomicBoolean(false)   // stop(): the words are dropped
        val finishing = AtomicBoolean(false)   // finish(): the words heard so far are sent
    }
    private val current = AtomicReference<Recording?>(null)

    /**
     * Live mode: AudioRecord at 16 kHz mono 16-bit, turned into floats in [-1, 1]; the [EnergyGate] decides what is voice;
     * [LiveChunker] asks for a partial about every second, commits 4 s windows (0.8 s overlap, joined by [Stitch]) and
     * ends after the pause chosen in Ajustes ([ListenPace]: 0.7, 1.2 or 2 s of quiet). The last pass is the precise one
     * unless the pace is «Rápida». Whisper runs on its own thread, so the microphone never waits for it.
     */
    private fun listen(recording: Recording, engine: DictationEngine) {
        val mic = Mic.microphone() ?: run {
            if (current.compareAndSet(recording, null)) failed(NO_MIC)
            return
        }
        val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "lucia-whisper") }
        val busy = AtomicBoolean(false)
        worker.execute { engine.transcriber.warm() }       // loads the model while the person talks
        val pace = Prefs(context).listenPace
        val chunker = LiveChunker(silence = Mic.RATE * pace.pauseMs / 1000)
        val pcm = FloatArray(chunker.longest + Mic.RATE)
        val buffer = ShortArray(Mic.RATE / 10)
        val gate = EnergyGate()
        var total = 0
        var lastVoice = -1
        val committed = AtomicReference("")
        var plan: LiveChunker.Plan = LiveChunker.Plan.Wait
        fun pass(from: Int, to: Int, precise: Boolean = false) =
            engine.transcriber.transcribe(pcm.copyOfRange(from, to), to - from, recording.cancelled, precise)
        try {
            mic.startRecording()
            while (current.get() === recording && !recording.finishing.get()) {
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
        val ended = if (recording.finishing.get()) chunker.finish(total, lastVoice) else plan
        if (ended !is LiveChunker.Plan.Final || current.get() !== recording) {
            worker.shutdown()
            if (current.compareAndSet(recording, null)) heard("", true)
            return
        }
        decoding()
        val endedAt = SystemClock.elapsedRealtime()
        val result = java.util.concurrent.FutureTask {
            val tail = pass(ended.from, ended.to, pace.precise)
            if (tail == null && committed.get().isBlank()) null else Stitch.join(committed.get(), tail.orEmpty())
        }
        worker.execute(result)
        worker.shutdown()
        val text = runCatching { result.get() }.getOrNull()
        if (current.compareAndSet(recording, null)) {
            compared(DictationComparison(listOf(VoiceSample(engine.label, text, SystemClock.elapsedRealtime() - endedAt))))
            if (text == null && !engine.transcriber.warm()) failed(NO_MODEL) else heard(recording.shape(text.orEmpty()), true)
        }
    }

    /**
     * Starts listening with [engines] (the first one hears). [confirmCall]: the answer to «¿la llamo?» becomes «sí», «no»
     * or nothing; [contactName]: only a name is kept.
     */
    fun start(confirmCall: Boolean = false, contactName: Boolean = false, engines: List<DictationEngine> = emptyList()) {
        val engine = engines.firstOrNull() ?: return failed(NO_MODEL)
        val shape: (String) -> String = when {
            confirmCall -> Hearing::callConfirmation
            contactName -> { said -> PhoneSpeech.contactName(said, Mic.people(context)) }
            else -> { said -> said }
        }
        val recording = Recording(shape)
        if (!current.compareAndSet(null, recording)) return
        Thread({ listen(recording, engine) }, "lucia-ears").start()
    }

    /** Ends the order now and sends what was heard so far (a tap or the release of a press). */
    fun finish() { current.get()?.finishing?.set(true) }

    /** Drops the order: nothing is sent. */
    fun stop() { current.getAndSet(null)?.cancelled?.set(true) }

    companion object { const val NO_MODEL = 1001; const val NO_MIC = 1002 }
}

/**
 * Listens without stopping while a count is open (the screen stays on, nothing runs once it closes). Each phrase, cut at
 * a pause by the [EnergyGate], is written by the chosen Whisper model and given to [heard]. [muted] while Lucía speaks, so
 * her own voice is not counted. Gives up after 10 minutes with nothing said ([ended]).
 */
class CountEars internal constructor(private val engine: () -> DictationEngine?, private val heard: (String) -> Unit,
    private val partial: (String) -> Unit, private val level: (Float) -> Unit, private val failed: (Int) -> Unit, private val ended: () -> Unit) {
    private val running = AtomicBoolean(false)
    @Volatile var muted = false

    val active get() = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val e = engine() ?: run { running.set(false); return failed(Ears.NO_MODEL) }
        Thread({ listen(e) }, "lucia-count").start()
    }

    private fun listen(engine: DictationEngine) {
        val mic = Mic.microphone() ?: run { running.set(false); return failed(Ears.NO_MIC) }
        val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "lucia-count-whisper") }
        worker.execute { engine.transcriber.warm() }
        val chunk = Mic.RATE / 10
        val buffer = ShortArray(chunk)
        val phrase = FloatArray(Mic.RATE * MAX_PHRASE_S)
        val gate = EnergyGate()
        var length = 0
        var quiet = 0
        var lastSpeech = System.currentTimeMillis()
        var timedOut = false
        fun send() {
            val pcm = phrase.copyOf(length)
            length = 0; quiet = 0
            partial("…")
            worker.execute {
                val said = engine.transcriber.transcribe(pcm, pcm.size, AtomicBoolean(!running.get())).orEmpty()
                partial("")
                if (said.isNotBlank() && running.get()) heard(said)
            }
        }
        try {
            mic.startRecording()
            while (running.get()) {
                val n = mic.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                if (muted) { level(0f); length = 0; quiet = 0; continue }
                val rms = gate.rms(buffer, n)
                level((rms / 3000).toFloat().coerceIn(0f, 1f))
                val voice = gate.open(rms)
                if (voice || length > 0) {
                    val room = n.coerceAtMost(phrase.size - length)
                    for (i in 0 until room) phrase[length + i] = buffer[i] / 32768f
                    length += room
                }
                if (voice) { quiet = 0; lastSpeech = System.currentTimeMillis() } else if (length > 0) quiet += n
                if (length > 0 && (quiet >= Mic.RATE * PAUSE_MS / 1000 || length >= phrase.size)) send()
                if (System.currentTimeMillis() - lastSpeech > 10 * 60_000) { timedOut = true; break }
            }
        } catch (_: RuntimeException) {
            failed(Ears.NO_MIC)
        } finally {
            runCatching { mic.stop() }; mic.release(); worker.shutdown(); running.set(false); level(0f)
        }
        if (timedOut) ended()
    }

    fun stop() { running.set(false) }

    private companion object { const val MAX_PHRASE_S = 8; const val PAUSE_MS = 700 }
}
