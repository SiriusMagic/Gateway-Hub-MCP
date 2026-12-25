package com.zirakusa.gatewayhub.assistant.asr

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.gatewayhub.data.Familia
import com.zirakusa.gatewayhub.motor.MotorDeArka
import com.zirakusa.gatewayhub.motor.MotorDeArka.Motivo
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBinder

/** Transcripciones para Grabadora: la cola, los ficheros, y todo lo que puede ir mal sin dejar a nadie esperando. */
@RunWith(RobolectricTestRunner::class)
class TranscribeTest {
    /** The asking app's side: what Arka told it. */
    class Answers : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle { synchronized(got) { got += method to Bundle(extras) }; return Bundle() }
        override fun getType(uri: Uri): String? = null
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun insert(u: Uri, v: ContentValues?): Uri? = null
        override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        companion object { val got = mutableListOf<Pair<String, Bundle>>() }
    }

    private val rec = "com.zirakusa.grabadora"
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val granted = mutableSetOf<String>()
    private val context = object : ContextWrapper(app) {
        override fun getApplicationContext() = this
        override fun checkUriPermission(uri: Uri, pid: Int, uid: Int, mode: Int): Int {
            assertEquals(Process.myUid(), uid)
            return if (uri.toString() in granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        }
    }
    private val dones get() = synchronized(Answers.got) { Answers.got.filter { it.first == "transcript_done" }.map { it.second } }
    private val file get() = File(app.filesDir, "transcribe/queue.json")
    private var screen: MotorDeArka.Interfaz? = null

    private fun install(pkg: String, uid: Int, sign: String) {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg; this.uid = uid }
            @Suppress("DEPRECATION") signatures = arrayOf(Signature(sign))
        })
        shadowOf(app.packageManager).setPackagesForUid(uid, pkg)
    }
    private fun provider(owner: String, authority: String) {
        val info = ProviderInfo().apply { this.authority = authority; packageName = owner; name = "P.$authority" }
        shadowOf(app.packageManager).addOrUpdateProvider(info)
        Robolectric.buildContentProvider(Answers::class.java).create(info)
    }

    @Before fun prepare() {
        Answers.got.clear(); file.delete()
        install(app.packageName, Process.myUid(), "aa"); install(rec, 20_001, "aa"); install("com.malo", 20_002, "bb")
        provider(rec, "$rec.transcripts"); provider(rec, "$rec.files"); provider("com.zirakusa.notas", "com.zirakusa.notas.files")
    }
    @After fun close() { screen?.let(MotorDeArka::cierra) }

    /** Arka's screen, open: [write] gives the text of each block, or why not. */
    private fun open(write: (String) -> Any = { "Hola." }) {
        screen = object : MotorDeArka.Interfaz {
            override fun pide(p: MotorDeArka.Pedido) {
                val audio = (p as MotorDeArka.Pedido.Dictado).audio
                when (val r = if (audio.isEmpty()) "" else write(audio)) {
                    is Motivo -> MotorDeArka.rechaza(p.id, r)
                    is String -> { MotorDeArka.acepta(p.id); MotorDeArka.contesta(p.id, MotorDeArka.Contestado("", if (r.startsWith("!")) r else "[[0,900,\"$r\"]]")) }
                }
            }
            override fun para(id: String) = Unit
        }.also(MotorDeArka::abre)
    }
    private fun job(id: String = "7", uri: String = "content://$rec.files/$id", from: String = rec) = TranscribeJob(id, from, uri, "Reunión").also { granted += uri }
    /** [seconds] of sound in blocks of 30 s. */
    private fun sound(seconds: Int) = AudioSource { _, cancelled, length, block ->
        length(seconds * 1000L)
        var at = 0
        while (at < seconds && !cancelled()) { val n = minOf(30, seconds - at); if (!block(FloatArray(n * Pcm.RATE), at * 1000L)) break; at += n }
    }
    private fun writer(audio: AudioSource = sound(65), busy: Long = 300) = Transcriber(context, audio, busy, 20)

    // --- The rules and the file (as in 1.1.2) ---

    @Test fun theQueueKeepsOneJobPerFileAndGoesOnWhereItStopped() {
        val a = job("1"); val b = job("2")
        var q = TranscribeQueue.add(TranscribeQueue.add(TranscribeQueue.add(emptyList(), a), b), a)
        assertEquals(listOf("1", "2"), q.map { it.id })
        q = TranscribeQueue.started(q, a.key); assertEquals(1, q[0].attempts)
        q = TranscribeQueue.progressed(q, a.key, 30_000, listOf(Transcript.Segment(0, 900, "Hola")))
        assertEquals(q, TranscribeQueue.fromJson(TranscribeQueue.toJson(q))); assertEquals(0, q[0].attempts)
        assertEquals(listOf("2"), TranscribeQueue.remove(q, a.key).map { it.id })
        for (bad in listOf(null, "", "{", "7", "[1,{}]", """[{"id":"1","caller":"x y","uri":"content://a"}]""", """[{"id":"1","caller":"a.b","uri":"file:///x"}]""")) {
            assertEquals(emptyList<TranscribeJob>(), TranscribeQueue.fromJson(bad))
        }
    }

    @Test fun audioBecomesMono16kHz() {
        assertEquals(listOf(0.5f, -0.25f), Pcm.mono(shortArrayOf(16384, 16384, -8192, -8192), 4, 2).toList())
        val down = Resampler(48_000).push(floatArrayOf(0.3f, 0.3f, 0.3f, -0.6f, -0.6f, -0.6f))
        assertEquals(2, down.size); assertEquals(0.3f, down[0], 1e-5f); assertEquals(-0.6f, down[1], 1e-5f)
        assertEquals(listOf(0f, 0.5f, 1f, 0.5f), Resampler(8_000).push(floatArrayOf(0f, 1f, 0f)).toList())
        val r = Resampler(44_100)
        assertTrue((0 until 10).sumOf { r.push(FloatArray(4_410)).size } in 15_999..16_001)
    }

    @Test fun blocksAreCutWhereItIsQuiet() {
        val pcm = FloatArray(16_000 * 3) { 0.5f }
        for (i in 24_000 until 25_600) pcm[i] = 0f
        assertTrue(Pcm.quietest(pcm, 16_000, 32_000) in 24_000..25_600); assertEquals(100, Pcm.quietest(pcm, 0, 100))
    }

    @Test fun subtitlesAndText() {
        val t = Transcript(listOf(Transcript.Segment(0, 2_500, " Hola a todos."), Transcript.Segment(3_723_004, 3_723_100, "Adiós ")))
        assertEquals("Hola a todos. Adiós", t.text)
        assertEquals("1\n00:00:00,000 --> 00:00:02,500\nHola a todos.\n\n2\n01:02:03,004 --> 01:02:03,504\nAdiós\n\n", t.srt())
    }

    // --- The work ---

    @Test fun theTextGoesBackToWhoAskedWithItsTimes() {
        open()
        val w = writer(); assertTrue(w.enqueue(job())); w.drain()
        val done = dones.single()
        assertEquals("7", done.getString("id")); assertEquals("Hola. Hola. Hola.", done.getString("text")); assertNull(done.getString("error"))
        assertTrue("00:01:00,000 --> 00:01:00,900" in done.getString("srt")!!)
        assertEquals(0, w.waiting())
        assertEquals(0f, Answers.got.first().second.getFloat("progress"))
    }

    @Test fun everyWayItCanFailIsToldAtOnce() {
        fun why(audio: AudioSource = sound(30), write: (String) -> Any = { "x" }): String? {
            open(write); val w = writer(audio); w.enqueue(job()); w.drain(); assertEquals(0, w.waiting())
            return dones.last().getString("error")
        }
        assertEquals("NO_MODEL", why { Motivo.SIN_MODELO }); assertEquals("WHISPER", why { Motivo.FALLO }); assertEquals("ARKA_STOPPED", why { Motivo.CERRADA })
        assertEquals("NO_ANSWER", why { Motivo.OCUPADO }); assertEquals("WHISPER", why { "!no es json" })
        assertEquals("AUDIO_DENIED", why({ _, _, _, _ -> throw SecurityException() })); assertEquals("AUDIO_UNREADABLE", why({ _, _, _, _ -> error("roto") }))
        assertEquals("AUDIO_UNSUPPORTED", why({ _, _, _, _ -> throw AudioDecoder.Unsupported() }))
    }

    @Test fun ifThePersonUsesTheModelItWaitsALittleAndGoesOn() {
        var n = 0
        open { if (++n in 2..4) Motivo.OCUPADO else "Hola." }
        val w = writer(busy = 5_000); w.enqueue(job()); w.drain()
        assertEquals("Hola. Hola. Hola.", dones.single().getString("text"))
    }

    @Test fun closedHalfwayItGoesOnFromThereNextTime() {
        lateinit var w: Transcriber
        var n = 0
        open { if (++n == 2) w.stopped = true; "Hola $n." }
        w = writer(); w.enqueue(job()); w.drain()
        assertEquals(0, dones.size); assertEquals(30_000L, QueueFile(file).read().single().doneMs)
        n = 10; writer().drain()
        assertEquals("Hola 1. Hola 11. Hola 12.", dones.single().getString("text"))
    }

    @Test fun cancelledHalfwayNothingComesBack() {
        lateinit var w: Transcriber
        open { w.cancel("com.malo", "7"); w.cancel(rec, "7"); "x" }
        w = writer(); w.enqueue(job()); w.drain()
        assertEquals(0, dones.size); assertEquals(0, w.waiting())
    }

    // --- Attacks ---

    @Test fun onlyAFileThatAppMayLend() {
        val w = writer()
        val bad = listOf("content://com.zirakusa.notas.files/1", "content://${app.packageName}.provider/memoria", "content://0@$rec.files/1", "content://nadie/1",
            "file:///data/data/${app.packageName}/files/memory.json", "content:nada")
        for (u in bad) assertFalse(u, w.enqueue(job(uri = u)))
        assertFalse(w.enqueue(TranscribeJob("9", rec, "content://$rec.files/sin-permiso")))
        assertFalse(w.enqueue(TranscribeJob("9", rec, "content://media/external/audio/9")))
        assertTrue(w.enqueue(job("8", "content://media/external/audio/8")))
        assertEquals(1, w.waiting())
        assertNull(TranscribeJob.of("1", rec, "file:///x", "")); assertNull(TranscribeJob.of("x".repeat(101), rec, "content://a/1", "")); assertNull(TranscribeJob.of("1", rec, "content://a/" + "x".repeat(3_000), ""))
    }

    @Test fun theTextNeverGoesToAnImpostor() {
        open()
        provider("com.malo", "com.malo.transcripts")                                        // its own provider, another signature
        provider("com.malo", "com.zirakusa.falsa.transcripts"); install("com.zirakusa.falsa", 20_005, "aa")   // someone else holds the name
        for (from in listOf("com.malo", "com.zirakusa.falsa", "com.zirakusa.noesta")) writer().deliver(job(from = from), Transcript(emptyList()), null)
        assertEquals(0, Answers.got.size)
    }

    @Test fun aHugeAudioEndsAndItsAnswerFits() {
        var blocks = 0
        open { blocks++; "palabra ".repeat(500) }                                            // 4 000 letters each 30 s, with no end
        val endless = AudioSource { _, _, _, block -> var at = 0L; val pcm = FloatArray(Pcm.RATE); while (block(pcm, at)) at += 30_000 }
        val w = writer(endless); w.enqueue(job()); w.drain()
        val done = dones.single()
        assertEquals(Transcriber.MAX_TEXT, done.getString("text")!!.length); assertNull(done.getString("srt")); assertTrue(blocks < 50)
        // Silence with no end does not write for ever either.
        blocks = 0; open { blocks++; "" }
        writer(endless).also { it.enqueue(job()); it.drain() }
        assertTrue(blocks <= Transcriber.MAX_MS / 30_000 + 1)
    }

    @Test fun aFileThatTakesArkaDownIsNotTriedForEver() {
        open()
        QueueFile(file).change { listOf(job().copy(attempts = TranscribeQueue.MAX_ATTEMPTS)) }
        writer(AudioSource { _, _, _, _ -> error("no se abre") }).drain()
        assertEquals("WHISPER", dones.single().getString("error"))
    }

    @Test fun aFullQueueSaysNoAndLosesNobody() {
        val w = writer()
        assertEquals(TranscribeQueue.MAX, (1..200).count { w.enqueue(job("$it")) })
        assertEquals("1", QueueFile(file).read().first().id)
    }

    @Test fun aSourceThatNeverAnswersOrNeverEndsIsLeft() {
        val pipe = ParcelFileDescriptor.createPipe()
        val uri = Uri.parse("content://$rec.files/tubo")
        val from = object : ContentProvider() {
            override fun onCreate() = true
            override fun openFile(uri: Uri, mode: String) = pipe[0]
            override fun getType(uri: Uri): String? = null
            override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
            override fun insert(u: Uri, v: ContentValues?): Uri? = null
            override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
            override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("$rec.files", from)
        val worker = thread { runCatching { AudioDecoder(app).decode(uri, { false }, {}) { _, _ -> true } } }
        worker.join(15_000); assertFalse(worker.isAlive)
    }

    // --- The service ---

    private fun from(uid: Int, send: () -> Unit) { ShadowBinder.setCallingUid(uid); try { send() } finally { ShadowBinder.reset() } }
    private fun send(what: Int, uid: Int, data: Bundle, service: TranscribeService): Message? {
        var reply: Message? = null
        val back = Messenger(Handler(Looper.getMainLooper()) { reply = Message.obtain(it); true })
        val m = Message.obtain(null, what).apply { this.data = data; replyTo = back; sendingUid = 20_001 }   // what the sender writes there is not believed
        from(uid) { Messenger(service.onBind(null)).send(m) }
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (reply == null && System.nanoTime() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        return reply
    }

    @Test fun theServiceAnswersAtOnceAndOnlyToTheFamily() {
        val controller = Robolectric.buildService(TranscribeService::class.java).create()
        val service = controller.get()
        val data = Bundle().apply { putString("id", "7"); putString("uri", "content://$rec.files/7") }
        val t = System.nanoTime()
        assertEquals(TranscribeService.REFUSED, send(TranscribeService.TRANSCRIBE, 20_002, data, service)?.arg1)       // another signature
        assertEquals(TranscribeService.REFUSED, send(TranscribeService.TRANSCRIBE, 20_001, data, service)?.arg1)       // without the permission
        assertEquals(TranscribeService.REFUSED, send(TranscribeService.TRANSCRIBE, Process.myUid(), data, service)?.arg1)
        assertEquals(TranscribeService.REFUSED, send(99, 20_001, Bundle(), service)?.arg1)
        assertTrue((System.nanoTime() - t) / 1_000_000_000 < 3)
        assertEquals(0, QueueFile(file).read().size); assertEquals(0, Answers.got.size)
        shadowOf(app as Application).grantPermissions(-1, 20_001, Familia.ACT); shadowOf(app).grantPermissions(-1, 20_002, Familia.ACT)
        assertEquals(TranscribeService.REFUSED, send(TranscribeService.TRANSCRIBE, 20_002, data, service)?.arg1)       // the permission alone is not enough
        assertEquals(TranscribeService.REFUSED, send(99, 20_001, data, service)?.arg1)
        // Arka closed: a clear answer, and right after why.
        val closed = send(TranscribeService.TRANSCRIBE, 20_001, data, service)!!
        assertEquals(TranscribeService.ACCEPTED, closed.arg1); assertEquals("open_arka", closed.data.getString("reason"))
        while (dones.isEmpty() && (System.nanoTime() - t) / 1_000_000_000 < 10) Thread.sleep(5)
        assertEquals("ARKA_STOPPED", dones.single().getString("error"))
        open { Motivo.OCUPADO }
        val notHis = Bundle(data).apply { putString("uri", "content://com.zirakusa.notas.files/1") }
        assertEquals(TranscribeService.REFUSED, send(TranscribeService.TRANSCRIBE, 20_001, notHis, service)?.arg1)
        MotorDeArka.cierra(screen!!)
        // No voice model: said at once.
        screen = object : MotorDeArka.Interfaz { override fun pide(p: MotorDeArka.Pedido) = MotorDeArka.rechaza(p.id, Motivo.SIN_MODELO); override fun para(id: String) = Unit }.also(MotorDeArka::abre)
        assertEquals(TranscribeService.NO_MODEL, send(TranscribeService.TRANSCRIBE, 20_001, data, service)?.arg1)
        assertEquals(0, QueueFile(file).read().size)
        controller.destroy()
    }

    @Test fun aFloodOfMessagesIsRefusedNotKept() {
        shadowOf(app as Application).grantPermissions(-1, 20_001, Familia.ACT)
        // Arka's screen is frozen: it never says it will do it.
        screen = object : MotorDeArka.Interfaz { override fun pide(p: MotorDeArka.Pedido) = Unit; override fun para(id: String) = Unit }.also(MotorDeArka::abre)
        val controller = Robolectric.buildService(TranscribeService::class.java).create()
        var refused = 0
        val back = Messenger(Handler(Looper.getMainLooper()) { if (it.arg1 == TranscribeService.REFUSED) refused++; true })
        val to = Messenger(controller.get().onBind(null))
        from(20_001) { repeat(500) { n -> to.send(Message.obtain(null, TranscribeService.TRANSCRIBE).apply { data = Bundle().apply { putString("id", "$n"); putString("uri", "content://$rec.files/$n") }; replyTo = back }) } }
        shadowOf(Looper.getMainLooper()).idle(); shadowOf(Looper.getMainLooper()).idle()
        assertTrue("$refused", refused in 470..480)
        controller.destroy()
        assertEquals(0, QueueFile(file).read().size)
    }
}
