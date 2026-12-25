package com.zirakusa.gatewayhub.assistant.asr

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.Familia
import com.zirakusa.gatewayhub.motor.MotorDeArka
import com.zirakusa.gatewayhub.motor.MotorDeArka.Motivo
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

/**
 * Writes the family's audio down with the phone's voice model, lent by [MotorDeArka]. The queue survives Arka closing;
 * each job ends with `transcript_done` on the asking app's own provider (`<package>.transcripts`), only when that
 * provider belongs to the same package and is signed with Arka's key. The text goes nowhere else: it is never an order.
 */
internal class Transcriber(
    private val context: Context,
    private val audio: AudioSource = AudioDecoder(context),
    private val busyMs: Long = BUSY_MS,
    private val retryMs: Long = RETRY_MS,
) {
    private val queue = QueueFile(File(context.filesDir, "transcribe/queue.json"))
    /** Told to stop: the service is going away (what is left waits for the next time). */
    @Volatile var stopped = false
    @Volatile private var current: String? = null
    @Volatile private var dropped = false

    fun waiting() = queue.read().size

    /** False: there is no room, or that app may not lend that file. */
    fun enqueue(job: TranscribeJob): Boolean =
        Familia.prestado(context, job.uri.toUri(), job.caller) && queue.change { TranscribeQueue.add(it, job) }.any { it.key == job.key }

    fun cancel(caller: String, id: String) {
        val key = "$caller/$id"
        queue.change { TranscribeQueue.remove(it, key) }
        if (current == key) dropped = true
    }

    /** Null when it could write now; if not, why. */
    fun problem(): Motivo? = try { ask(""); null } catch (e: MotorDeArka.NoDisponible) { e.motivo }

    /** Works through the queue until it is empty or it is told to stop. */
    fun drain(alive: () -> Unit = {}) {
        while (!stopped) {
            val job = queue.read().firstOrNull() ?: return
            dropped = false; current = job.key
            val (transcript, error) = if (job.attempts >= TranscribeQueue.MAX_ATTEMPTS) null to WHISPER else write(job, alive)
            current = null
            if (dropped) continue
            if (stopped) return
            queue.change { TranscribeQueue.remove(it, job.key) }
            deliver(job, transcript, error)
        }
    }

    private fun write(job: TranscribeJob, alive: () -> Unit): Pair<Transcript?, String?> {
        queue.change { TranscribeQueue.started(it, job.key) }
        report(job, 0f)
        val segments = job.segments.toMutableList()
        var chars = segments.sumOf { it.text.length }
        var length = 0L
        var error: String? = null
        val quit = { stopped || dropped }
        try {
            audio.decode(job.uri.toUri(), quit, { length = it }) { pcm, offset ->
                val end = offset + pcm.size * 1000L / Pcm.RATE
                if (end <= job.doneMs) return@decode true
                alive()
                error = try { segments += block(pcm, offset, quit).also { s -> chars += s.sumOf { it.text.length } }; null } catch (e: MotorDeArka.NoDisponible) {
                    when (e.motivo) { Motivo.CERRADA -> CLOSED; Motivo.OCUPADO -> SILENT; Motivo.SIN_MODELO -> NO_MODEL; Motivo.FALLO -> WHISPER }
                }
                if (error == null && !quit()) {
                    queue.change { TranscribeQueue.progressed(it, job.key, end, segments.toList()) }
                    if (length > 0) report(job, (end.toFloat() / length).coerceIn(0f, 1f))
                }
                // Longer than any app keeps, or than the time Android gives this work: what there is, is the text.
                error == null && !quit() && chars < MAX_TEXT && end < MAX_MS
            }
        } catch (_: SecurityException) { error = "AUDIO_DENIED"
        } catch (_: java.io.FileNotFoundException) { error = "AUDIO_DENIED"
        } catch (_: AudioDecoder.Unsupported) { error = "AUDIO_UNSUPPORTED"
        } catch (_: Exception) { error = "AUDIO_UNREADABLE" }
        return if (error == null) Transcript(segments.toList()) to null else null to error
    }

    /** The person comes first: while they use the model this waits a little, and then gives up. */
    private fun block(pcm: FloatArray, offset: Long, quit: () -> Boolean): List<Transcript.Segment> {
        val bytes = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            val s = (pcm[i] * 32767f).toInt().coerceIn(-32768, 32767)
            bytes[i * 2] = s.toByte(); bytes[i * 2 + 1] = (s shr 8).toByte()
        }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val until = System.nanoTime() + busyMs * 1_000_000
        while (true) {
            try {
                return segments(ask(encoded, quit), offset)
            } catch (e: MotorDeArka.NoDisponible) {
                if (e.motivo != Motivo.OCUPADO || quit() || System.nanoTime() > until) throw e
                Thread.sleep(retryMs)
            }
        }
    }

    /** One answer from the model, never waited for longer than [BLOCK_MS] nor once told to stop. */
    private fun ask(encoded: String, quit: () -> Boolean = { stopped }): String = runBlocking {
        val answer = async { runCatching { MotorDeArka.pide { MotorDeArka.Pedido.Dictado(it, encoded) } } }
        withTimeoutOrNull(BLOCK_MS) { while (!quit() && withTimeoutOrNull(200) { answer.join() } == null) Unit }
        if (!answer.isCompleted) { answer.cancel(); throw MotorDeArka.NoDisponible(if (quit()) Motivo.CERRADA else Motivo.FALLO) }
        answer.await().getOrThrow().detalle
    }

    private fun segments(json: String, offset: Long): List<Transcript.Segment> {
        val a = runCatching { JSONArray(json) }.getOrElse { throw MotorDeArka.NoDisponible(Motivo.FALLO) }
        return (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.takeIf { it.length() == 3 } }
            .map { Transcript.Segment(offset + it.optLong(0), offset + it.optLong(1), it.optString(2)) }
    }

    /** The app's own provider, if it really is that app's and signed like Arka. */
    private fun provider(caller: String): Uri? {
        val authority = "$caller.transcripts"
        val info = context.packageManager.resolveContentProvider(authority, 0) ?: return null
        if (info.packageName != caller || context.packageManager.checkSignatures(context.packageName, caller) != PackageManager.SIGNATURE_MATCH) return null
        return "content://$authority".toUri()
    }

    private fun report(job: TranscribeJob, progress: Float) {
        val uri = provider(job.caller) ?: return
        runCatching { context.contentResolver.call(uri, "transcript_progress", null, Bundle().apply { putString("id", job.id); putFloat("progress", progress) }) }
    }

    fun deliver(job: TranscribeJob, transcript: Transcript?, error: String?) {
        val uri = provider(job.caller) ?: return
        val text = transcript?.text?.take(MAX_TEXT)
        // Android carries 1 MB between apps for everything at once, two bytes a letter: without room, the text alone.
        val srt = transcript?.srt()?.takeIf { it.length + text.orEmpty().length <= MAX_PARCEL }
        val extras = Bundle().apply {
            putString("id", job.id)
            text?.let { putString("text", it) }
            srt?.let { putString("srt", it) }
            error?.let { putString("error", it) }
        }
        runCatching { context.contentResolver.call(uri, "transcript_done", null, extras) }
    }

    companion object {
        /** The codes Grabadora explains. */
        const val NO_MODEL = "NO_MODEL"
        const val WHISPER = "WHISPER"
        const val CLOSED = "ARKA_STOPPED"
        const val SILENT = "NO_ANSWER"
        const val MAX_TEXT = 150_000
        const val MAX_PARCEL = 300_000
        const val MAX_MS = 5 * 3_600_000L
        private const val BLOCK_MS = 5 * 60_000L
        private const val BUSY_MS = 60_000L
        private const val RETRY_MS = 2_000L
    }
}

/**
 * Where the family asks for a transcription: an app signed like Arka binds (Messenger) and sends [TRANSCRIBE] with `id`,
 * `uri` (a content Uri it granted to Arka) and `name`. It is answered at once: [ACCEPTED], [NO_MODEL] or [REFUSED]. With
 * Arka closed or in use the answer is [ACCEPTED] and right after, on the app's provider, why not: the apps already out
 * there have words for that, and none for a new code. `reason` carries `open_arka` or `busy` for the ones to come.
 */
class TranscribeService : Service() {
    private val messenger by lazy { Messenger(Handler(Looper.getMainLooper()) { m -> received(m); true }) }
    private val transcriber by lazy { Transcriber(applicationContext) }
    /** One at a time and a short line: a flood of messages is refused, not kept. */
    private val asks = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, ArrayBlockingQueue(20)) { Thread(it, "arka-transcribe-ask") }.apply { allowCoreThreadTimeOut(true) }
    @Volatile private var worker: Thread? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun received(m: Message) {
        CredentialWipe.ensure(this)
        val caller = packageManager.getPackagesForUid(m.sendingUid)?.firstOrNull { Familia.es(this, it, -1, m.sendingUid) }
        val what = m.what
        val replyTo = m.replyTo
        // A bundle made to break when read is a refusal, not a crash.
        val (id, uri, name) = runCatching { m.data.let { Triple(it.getString("id"), it.getString("uri"), it.getString("name")) } }.getOrDefault(Triple(null, null, null))
        fun reply(code: Int, reason: String? = null) {
            replyTo?.let { runCatching { it.send(Message.obtain(null, REPLY, code, 0).apply { data = Bundle().apply { putString("id", id?.take(100)); putString("reason", reason) } }) } }
        }
        val job = if (caller == null || id == null || uri == null) null else TranscribeJob.of(id, caller, uri, name.orEmpty())
        when {
            caller == null || id == null -> reply(REFUSED)
            what == CANCEL -> { transcriber.cancel(caller, id); reply(ACCEPTED) }
            what != TRANSCRIBE || job == null -> reply(REFUSED)
            else -> try { asks.execute { ask(job, ::reply) } } catch (_: RejectedExecutionException) { reply(REFUSED) }
        }
    }

    private fun ask(job: TranscribeJob, reply: (Int, String?) -> Unit) {
        // While it writes for the family the model is «in use» by this very queue: that is no reason to say no.
        val problem = if (worker != null && !transcriber.stopped) null else transcriber.problem()
        when (problem) {
            null -> if (transcriber.enqueue(job)) { reply(ACCEPTED, null); work() } else reply(REFUSED, null)
            Motivo.SIN_MODELO -> reply(NO_MODEL, null)
            Motivo.OCUPADO -> { reply(ACCEPTED, "busy"); transcriber.deliver(job, null, Transcriber.SILENT) }
            Motivo.CERRADA, Motivo.FALLO -> { reply(ACCEPTED, "open_arka"); transcriber.deliver(job, null, Transcriber.CLOSED) }
        }
    }

    /** In the foreground when Android allows it (the asking app is on screen), otherwise while that app stays bound. */
    private fun work() {
        if (worker != null) return
        runCatching { ContextCompat.startForegroundService(this, Intent(this, TranscribeService::class.java)) }.onFailure { run() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, ID, notification(), type) }
        run()
        return START_NOT_STICKY
    }

    @Synchronized private fun run() {
        if (worker != null || transcriber.stopped) return
        worker = Thread({
            val awake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "arka:transcribe")?.apply { setReferenceCounted(false) }
            try {
                do {
                    transcriber.drain { @SuppressLint("WakelockTimeout") awake?.acquire(WAKE_MS) }
                } while (!finished())
            } finally {
                if (awake?.isHeld == true) awake.release()
            }
        }, "arka-transcribe").apply { start() }
    }

    /** Nothing left: the next job starts another worker. A job that came in just now is still this one's. */
    @Synchronized private fun finished(): Boolean {
        if (!transcriber.stopped && transcriber.waiting() > 0) return false
        worker = null
        Handler(Looper.getMainLooper()).post { if (worker == null) leave() }
        return true
    }

    /** Not if it was asked to start again meanwhile: Android closes an app that drops a start it was promised. */
    private fun leave() { if (stopSelfResult(lastStart)) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }

    /** Android 15: the hours a day it gives this kind of work are over, and it wants it gone in seconds. */
    override fun onTimeout(startId: Int, fgsType: Int) { transcriber.stopped = true; stopSelf() }

    override fun onDestroy() { transcriber.stopped = true; asks.shutdownNow(); super.onDestroy() }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, Idioma.textos(this).getString(R.string.transcribe_channel), NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(Idioma.textos(this).getString(R.string.transcribe_working)).setContentIntent(open).setOngoing(true).setSilent(true).build()
    }

    companion object {
        const val TRANSCRIBE = 1
        const val CANCEL = 2
        const val REPLY = 100
        const val ACCEPTED = 0
        const val NO_MODEL = 1
        const val REFUSED = 2
        private const val ID = 7_301
        private const val CHANNEL = "transcribe"
        private const val WAKE_MS = 10 * 60_000L

        /** Arka is open again: what was left when it closed goes on. */
        fun resume(context: Context) {
            Thread({
                if (Transcriber(context).waiting() > 0) {
                    runCatching { ContextCompat.startForegroundService(context, Intent(context, TranscribeService::class.java)) }
                }
            }, "arka-transcribe-resume").start()
        }
    }
}
