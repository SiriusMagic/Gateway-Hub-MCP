package com.zirakusa.gatewayhub.assistant

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.assistant.local.CohereStore
import com.zirakusa.gatewayhub.assistant.local.FolderVoice
import com.zirakusa.gatewayhub.assistant.local.ModelDownloadError
import com.zirakusa.gatewayhub.assistant.local.ModelFolderAccess
import com.zirakusa.gatewayhub.data.FakeHttps
import com.zirakusa.gatewayhub.data.FakeNet
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.ui.HubTheme
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowBuild

/** Cohere Transcribe nano: two files downloaded as one, checked, never offered half; and leaving Whisper Small Q8. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h1100dp-xxhdpi")
class CohereDownloadTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    private val folder get() = File(context.filesDir, "cohere-test")
    private val decoder = "d".repeat(1000)
    private val encoder = "e".repeat(3000)

    private fun part(name: String, body: String, sha: String = sha(body)) = CohereFiles.Part(name, body.length.toLong(), sha)
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun store(second: CohereFiles.Part = part("enc.gguf", encoder), free: Long = Long.MAX_VALUE) =
        CohereStore(folder, listOf(part("dec.gguf", decoder), second)) { free }
    private fun left() = folder.list().orEmpty().sorted()
    private fun whole(url: java.net.URL) = FakeHttps(url, body = if (url.path.endsWith("dec.gguf")) decoder else encoder)

    @Test fun theTwoFilesArePinned() {
        assertEquals(listOf(89_564_544L, 383_457_888L), CohereFiles.DOWNLOAD.map { it.bytes })
        assertEquals(473_022_432L, CohereFiles.BYTES)
        assertEquals("https://huggingface.co/ggml-org/cohere-transcribe-2.0-nano-GGUF/resolve/b136349f147af4160b079e667e00601eda37a4a8/" +
            "mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", CohereFiles.DOWNLOAD[1].url.toString())
        assertTrue(CohereFiles.DOWNLOAD.all { it.sha256.matches(Regex("[0-9a-f]{64}")) })
        // In the shared folder too: one cut short is not a model.
        assertTrue(CohereFiles.accepts("cohere-transcribe-2.0-nano-Q8_0.gguf", 89_564_544))
        assertFalse(CohereFiles.accepts("cohere-transcribe-2.0-nano-Q8_0.gguf", 60_000_000))
    }

    @Test fun oneDownloadOneProgressAndReadyOnlyWithBoth() = runBlocking {
        val s = store()
        val seen = mutableListOf<Float>()
        var halfReady = false
        FakeNet { url -> if (url.path.endsWith("enc.gguf")) halfReady = s.files() != null; whole(url) }.use { net ->
            s.download { seen += it }
            assertEquals(listOf("dec.gguf", "enc.gguf"), net.asked.map { it.url.path.substringAfterLast('/') })
            assertFalse(halfReady)                                       // with only the first one it is not ready
            assertEquals(listOf("dec.gguf", "enc.gguf"), s.files()?.map { it.name }); assertEquals(left(), listOf("dec.gguf", "enc.gguf"))
            assertEquals(seen.sorted(), seen); assertTrue(0.25f in seen); assertEquals(1f, seen.last())
            s.download {}
            assertEquals(2, net.asked.size)                              // nothing left to ask for
        }
        assertTrue(s.delete()); assertNull(s.files()); assertTrue(left().isEmpty())
    }

    @Test fun aCutOrACancelGoesOnWhereItWasLeft() = runBlocking {
        val s = store()
        FakeNet { url -> if (url.path.endsWith("dec.gguf")) whole(url) else FakeHttps(url, body = encoder.take(1200)) }.use {
            assertTrue(runCatching { s.download {} }.exceptionOrNull() is IOException)
        }
        assertNull(s.files()); assertEquals(listOf("dec.gguf", "enc.gguf.part"), left()); assertEquals(2200L, s.downloaded())
        FakeNet { url -> FakeHttps(url, 206, encoder.drop(1200), mapOf("Content-Range" to "bytes 1200-2999/3000")) }.use { net ->
            val seen = mutableListOf<Float>()
            s.download { seen += it }
            assertEquals("bytes=1200-", net.asked.single().getRequestProperty("Range"))
            assertEquals(0.55f, seen.first(), 0.001f)
        }
        assertEquals(encoder, s.files()!![1].readText())
        // Cancelled: what arrived stays.
        s.delete()
        FakeNet(::whole).use { runCatching { s.download { p -> if (p >= 1f) throw CancellationException() } }.exceptionOrNull().let { e -> assertTrue(e is CancellationException) } }
        assertNull(s.files()); assertEquals(listOf("dec.gguf", "enc.gguf.part"), left())
        // A server that ignores «Range» sends it whole; the file is not glued twice.
        RandomAccessFile(File(folder, "enc.gguf.part"), "rw").use { it.setLength(500) }
        FakeNet(::whole).use { s.download {} }
        assertEquals(encoder, s.files()!![1].readText())
    }

    @Test fun aFileThatDoesNotMatchIsDeletedAndNeverUsed() = runBlocking {
        val wrong = store(part("enc.gguf", encoder, sha("another")))
        FakeNet(::whole).use { assertTrue(runCatching { wrong.download {} }.exceptionOrNull() is ModelDownloadError.Integrity) }
        assertNull(wrong.files()); assertEquals(listOf("dec.gguf"), left())
        // Longer than it should be: refused.
        FakeNet { FakeHttps(it, body = encoder + "x") }.use { assertTrue(runCatching { store().download {} }.exceptionOrNull() is ModelDownloadError.Integrity) }
        // No room: not even asked.
        store().delete()
        FakeNet(::whole).use { net ->
            assertTrue(runCatching { store(free = 3999).download {} }.exceptionOrNull() is ModelDownloadError.Storage); assertTrue(net.asked.isEmpty())
        }
    }

    @Test fun redirectsOnlyInsideHuggingFaceAndTheExitStaysOff() = runBlocking {
        fun jump(to: String): (java.net.URL) -> FakeHttps = { u -> if (u.host == "huggingface.co") FakeHttps(u, 302, headers = mapOf("Location" to "$to/${u.path.substringAfterLast('/')}")) else whole(u) }
        FakeNet(jump("https://us.aws.cdn.hf.co/x")).use { store().download {}; assertNotNull(store().files()) }
        store().delete()
        for (bad in listOf("http://us.aws.cdn.hf.co/x", "https://malo.example/x", "https://hf.co.malo.example/x")) FakeNet(jump(bad)).use { net ->
            assertTrue(bad, runCatching { store().download {} }.exceptionOrNull() is IOException)
            assertTrue(bad, net.asked.all { it.url.host == "huggingface.co" }); assertNull(store().files())
        }
        assertFalse(InternetExit.on(context))
    }

    // ---- Small Q8 and the screen

    private fun phone64() { ShadowBuild.setSupported64BitAbis(arrayOf("arm64-v8a")) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private fun models(): SpeechModels = SpeechModels(context, scope, ModelFolderAccess(context, prefs, scope, { true }) { _, _ -> })
    private fun file(path: String, bytes: Long) = File(File(context.filesDir, "lucia-models/voice"), path).apply {
        parentFile!!.mkdirs(); RandomAccessFile(this, "rw").use { it.setLength(bytes) }
    }
    private fun cohere() = CohereFiles.DOWNLOAD.forEach { file("cohere/${it.name}", it.bytes) }

    @Test fun whoHadSmallQ8KeepsDictatingAndIsToldOnce() {
        phone64()
        val old = file("ggml-small-q8_0.bin", 264_464_607)
        prefs.edit().putString("dictation_mode", "SMALL_Q8").putString("asr_live_key", "SMALL_Q8").putString("asr_live_label", "Whisper Small Q8")
            .putString("asr_live_path", old.path).putString("asr_file_key", "SMALL_Q8").putString("asr_file_path", old.path).commit()
        val models = models()
        assertTrue(models.supported); assertTrue(models.smallQ8Notice)
        assertEquals(DictationMode.IMPORTED, models.selected); assertEquals("ggml-small-q8_0", models.selectedChoice?.label)
        // The bubble and Grabadora's requests read it from here without this screen: the file exists.
        for (forFile in listOf(false, true)) savedVoice(context, forFile)!!.let { assertTrue(File(it.path!!).isFile); assertEquals("legacy_ggml-small-q8_0.bin", it.key) }
        assertEquals("ggml-small-q8_0", models.engines().single().label)
        models.smallQ8Seen()
        val again = models()
        assertFalse(again.smallQ8Notice); assertEquals(DictationMode.IMPORTED, again.selected)
        // Deleted only when asked; then nothing points to it.
        again.delete(again.selectedChoice!!)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(DictationMode.NONE, again.selected); assertNull(savedVoice(context, file = false))
    }

    @Test fun whoDidNotUseItHearsNothing() {
        phone64()
        file("ggml-small-q8_0.bin", 264_464_607)
        prefs.edit().putString("dictation_mode", "TURBO_Q5").putString("asr_live_key", "TURBO_Q5").commit()
        val models = models()
        assertFalse(models.smallQ8Notice); assertEquals(listOf("ggml-small-q8_0"), models.custom.map { it.label })
    }

    @Test fun cohereIsOfferedOnlyWithBothFiles() {
        phone64()
        file("cohere/${CohereFiles.DOWNLOAD[0].name}", CohereFiles.DOWNLOAD[0].bytes)
        file("cohere/${CohereFiles.DOWNLOAD[1].name}.part", CohereFiles.DOWNLOAD[1].bytes)
        models().let { m -> assertFalse(m.cohereReady); m.select(DictationMode.COHERE); assertEquals(DictationMode.NONE, m.selected); assertTrue(m.cohereHalf() > 0) }
        cohere()
        val m = models()
        m.select(DictationMode.COHERE)
        assertEquals(DictationMode.COHERE, m.selected); assertEquals("Cohere Transcribe nano (beta)", m.engines().single().label)
        val saved = savedVoice(context, file = false)!!
        assertNotNull(CohereFiles.files(saved.path))
        assertNull(savedVoice(context, file = true))                      // recordings still need Whisper
        m.deleteCohere()
        assertFalse(m.cohereReady); assertNull(CohereFiles.files(saved.path)); assertNull(savedVoice(context, file = false))
    }

    @Test fun eachModelInItsBoxWithTheChosenOneMarked() {
        phone64()
        file("ggml-small-q8_0.bin", 264_464_607)
        prefs.edit().putString("dictation_mode", "SMALL_Q8").commit()
        val models = models()
        compose.setContent { HubTheme { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            DictationSettings(models, listening = false, showFolder = false)
        } } }
        fun box(name: String) = compose.onNode(isSelectable() and hasText(name))
        compose.onNodeWithText("Whisper Small Q8 ya no está en la lista", substring = true).assertExists()
        box("Cohere Transcribe nano").assertIsNotSelected(); box("ggml-small-q8_0").assertIsSelected()
        compose.onNodeWithText("cohere-transcribe-2.0-nano Q8 · 473 MB · beta, ligero").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/voice-models.png")
        FakeNet().use { net ->
            compose.onNodeWithText("Ver Cohere nano").performClick()
            compose.onNodeWithText("¿Descargar Cohere Transcribe nano?").assertExists()
            compose.onNodeWithText("Son 473 MB en dos archivos", substring = true).assertExists()
            compose.onNodeWithText("Cancelar").performClick()
            assertTrue(net.asked.isEmpty())                               // nothing is downloaded without «Descargar»
        }
        compose.onNodeWithText("Whisper Small Q8 ya no está en la lista", substring = true).assertDoesNotExist()
        assertTrue(File(context.filesDir, "lucia-models/voice/imported/legacy_ggml-small-q8_0.bin").isFile)
    }

    @Test fun thePairInTheSharedFolderStillCounts() {
        val nano = CohereFiles.DOWNLOAD.map { FolderVoice("u/${it.name}", it.name, it.bytes) }
        assertTrue(CohereFiles.pick(nano)!!.nano)
        assertNull(CohereFiles.pick(nano.take(1)))
    }
}
