package com.zirakusa.gatewayhub.assistant.asr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.LinkedModelFiles
import com.zirakusa.gatewayhub.assistant.refill.FailureKind
import com.zirakusa.gatewayhub.assistant.refill.RefillStore
import com.zirakusa.gatewayhub.assistant.resolve
import com.zirakusa.gatewayhub.assistant.savedVoice
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Writes the family's audio down with Whisper's file mode, on the phone. The queue survives Arka closing; each job ends
 * with `transcript_done` on the asking app's own provider (`<package>.transcripts`), only when that provider belongs to
 * the same package and is signed with Arka's key.
 */
internal object Transcriber {
    const val NO_MODEL = "NO_MODEL"
    const val FAILED = "FAILED"
    /** The first word to the asking app: working, nothing written yet (Grabadora shows 0 %, Arka is on it). */
    private const val START = 0f
    private val running = AtomicBoolean(false)

    fun queue(context: Context) = QueueFile(File(context.filesDir, "transcribe/queue.json"))

    fun hasModel(context: Context) = savedVoice(context, file = true) != null

    fun enqueue(context: Context, job: TranscribeJob) { queue(context).change { TranscribeQueue.add(it, job) } }

    fun cancel(context: Context, caller: String, id: String) { queue(context).change { TranscribeQueue.remove(it, "$caller/$id") } }

    /** Works through the queue until it is empty (true) or [cancelled] (false: what is left waits for the next run). */
    fun drain(context: Context, cancelled: AtomicBoolean): Boolean {
        if (!running.compareAndSet(false, true)) return false
        val documents = LinkedModelFiles(context)
        try {
            val queue = queue(context)
            while (!cancelled.get()) {
                val job = queue.read().firstOrNull() ?: return true
                val source = savedVoice(context, file = true)
                val model = source?.let { resolve(it, documents) }
                if (source == null || model == null) {
                    queue.read().forEach { deliver(context, it, null, NO_MODEL) }
                    queue.change { emptyList() }
                    return true
                }
                val segments = job.segments.toMutableList()
                // Grabadora hears from Arka at once («Arka está escribiendo… 0 %»), not only after the model has loaded
                // and the first 30 s block is written: with a big model that took minutes and looked like no answer.
                report(context, job, START)
                var lastReport = 0
                val transcriber = FileTranscriber(source.key, model)
                val transcript = transcriber.run(AudioDecoder(context), job.uri.toUri(), cancelled,
                    segment = { synchronized(segments) { segments += it } },
                    progress = { p -> val pct = (p * 100).toInt(); if (pct > lastReport) { lastReport = pct; report(context, job, p) } },
                    opened = { report(context, job, START) },
                    from = job.doneMs,
                    saved = { end -> queue.change { TranscribeQueue.progressed(it, job.key, end, synchronized(segments) { segments.toList() }) } })
                when {
                    transcript != null -> { deliver(context, job, Transcript(synchronized(segments) { segments.toList() }), null); queue.change { TranscribeQueue.remove(it, job.key) } }
                    cancelled.get() -> return false
                    job.attempts + 1 >= TranscribeQueue.MAX_ATTEMPTS -> {
                        // The step that failed travels back (the app shows it) and stays in «Rellenado».
                        val why = transcriber.failure ?: FAILED
                        deliver(context, job, null, why); queue.change { TranscribeQueue.remove(it, job.key) }
                        RefillStore.fail(context, FailureKind.REFILL, "${job.caller.substringAfterLast('.')}/${job.name.ifBlank { job.id }}",
                            job.caller.substringAfterLast('.'), "TRANSCRIBE_$why")
                    }
                    else -> queue.change { TranscribeQueue.failed(it, job.key) }
                }
            }
            return false
        } finally {
            documents.closeAll()
            running.set(false)
        }
    }

    /** The app's own provider, if it really is that app's and signed like Arka. */
    private fun provider(context: Context, caller: String): Uri? {
        val authority = "$caller.transcripts"
        val info = context.packageManager.resolveContentProvider(authority, 0) ?: return null
        if (info.packageName != caller || context.packageManager.checkSignatures(context.packageName, caller) != PackageManager.SIGNATURE_MATCH) return null
        return "content://$authority".toUri()
    }

    private fun report(context: Context, job: TranscribeJob, progress: Float) {
        val uri = provider(context, job.caller) ?: return
        runCatching { context.contentResolver.call(uri, "transcript_progress", null, Bundle().apply { putString("id", job.id); putFloat("progress", progress) }) }
    }

    fun deliver(context: Context, job: TranscribeJob, transcript: Transcript?, error: String?) {
        val uri = provider(context, job.caller) ?: return
        val extras = Bundle().apply {
            putString("id", job.id)
            if (transcript != null) { putString("text", transcript.text); putString("srt", transcript.srt()) }
            error?.let { putString("error", it) }
        }
        runCatching { context.contentResolver.call(uri, "transcript_done", null, extras) }
    }
}

/**
 * Where the family asks for a transcription: an app signed like Arka binds (Messenger) and sends [TRANSCRIBE] with `id`,
 * `uri` (a content Uri it granted to Arka) and `name`. While that app is on screen Arka may run in the foreground, so
 * the work goes on with a notification even if the person leaves. The reply says [ACCEPTED], [NO_MODEL] or [REFUSED].
 */
class TranscribeService : Service() {
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { m -> received(m); true })
    private val cancelled = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun received(m: Message) {
        val caller = packageManager.getPackagesForUid(m.sendingUid)?.firstOrNull {
            packageManager.checkSignatures(packageName, it) == PackageManager.SIGNATURE_MATCH
        }
        val data = m.data
        val id = data?.getString("id")?.takeIf { it.isNotBlank() && it.length <= 100 }
        val code = when {
            caller == null || id == null -> REFUSED
            m.what == CANCEL -> { Transcriber.cancel(this, caller, id); ACCEPTED }
            m.what != TRANSCRIBE -> REFUSED
            !Transcriber.hasModel(this) -> NO_MODEL
            else -> {
                val uri = data.getString("uri")?.takeIf { it.startsWith("content://") }
                if (uri == null) REFUSED else {
                    Transcriber.enqueue(this, TranscribeJob(id, caller, uri, data.getString("name").orEmpty().take(120)))
                    work()
                    ACCEPTED
                }
            }
        }
        m.replyTo?.let { runCatching { it.send(Message.obtain(null, REPLY, code, 0).apply { this.data = Bundle().apply { putString("id", id) } }) } }
    }

    /** In the foreground when Android allows it (the asking app is on screen), otherwise while that app stays bound. */
    private fun work() {
        if (worker != null) return
        runCatching { ContextCompat.startForegroundService(this, Intent(this, TranscribeService::class.java)) }.onFailure { run() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = when {
            Build.VERSION.SDK_INT >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            Build.VERSION.SDK_INT >= 29 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }
        runCatching { ServiceCompat.startForeground(this, ID, notification(), type) }
        run()
        return START_NOT_STICKY
    }

    private fun run() {
        if (worker != null) return
        cancelled.set(false)
        worker = Thread({
            Transcriber.drain(this, cancelled)
            worker = null
            Handler(Looper.getMainLooper()).post { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
        }, "arka-transcribe").apply { start() }
    }

    override fun onTimeout(startId: Int, fgsType: Int) { cancelled.set(true) }   // Android 15: the time limit of the type
    override fun onDestroy() { cancelled.set(true); super.onDestroy() }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.transcribe_channel), NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_lucia)
            .setContentTitle(getString(R.string.transcribe_working)).setContentText(getString(R.string.transcribe_working_text))
            .setOngoing(true).setSilent(true).build()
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
    }
}
