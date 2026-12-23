package com.zirakusa.gatewayhub

import android.content.ClipData
import android.content.Intent
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.net.Uri
import com.zirakusa.gatewayhub.assistant.AssistantActivity
import com.zirakusa.gatewayhub.assistant.agent.TaskAlarm
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** What other apps and the network can reach of Arka: the exported pieces, the ports and the one door to the network. */
@RunWith(RobolectricTestRunner::class)
class SurfaceTest {
    private val main = File("src/main")
    private val code by lazy { main.walk().filter { it.extension in setOf("kt", "java", "cpp", "c", "h", "hpp") }.toList() }
    private fun where(pattern: String) = Regex(pattern).let { r -> code.filter { f -> f.readLines().any { l -> r.containsMatchIn(l.substringBefore("//")) } }.map { it.name } }

    @Test fun onlyTheseCanBeStartedFromOutsideAndEachWithItsPermission() {
        val context = RuntimeEnvironment.getApplication()
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS or PackageManager.GET_RECEIVERS or PackageManager.MATCH_DISABLED_COMPONENTS
        val info = context.packageManager.getPackageInfo(context.packageName, flags)
        fun out(list: Array<out ComponentInfo>?) = list.orEmpty().filter { it.exported && it.name.startsWith("com.zirakusa") }.map { it.name.removePrefix("com.zirakusa.gatewayhub") }.toSet()
        assertEquals(setOf(".Home", ".HomeOrbitas", ".ShareActivity"), out(info.activities))
        assertEquals(setOf(".assistant.asr.TranscribeService", ".assistant.TalkTile", ".assistant.ArkaTile"), out(info.services))
        assertEquals(setOf(".text.TextProvider"), out(info.providers)); assertEquals(emptySet<String>(), out(info.receivers))
        val act = "com.zirakusa.family.permission.ACT"; val tile = "android.permission.BIND_QUICK_SETTINGS_TILE"
        assertEquals(mapOf("TranscribeService" to act, "TalkTile" to tile, "ArkaTile" to tile),
            info.services!!.filter { it.exported && it.name.startsWith("com.zirakusa") }.associate { it.name.substringAfterLast('.') to it.permission })
        info.providers!!.single { it.name.endsWith("TextProvider") }.let { assertEquals(act, it.readPermission); assertEquals(act, it.writePermission) }
        // The family's permissions are only for apps with Arka's signature.
        val manifest = File(main, "AndroidManifest.xml").readText()
        val declared = Regex("<permission android:name=\"([^\"]+)\" android:protectionLevel=\"([^\"]+)\"").findAll(manifest).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(mapOf("com.zirakusa.gatewayhub.permission.LINK" to "signature", "com.zirakusa.family.permission.SUMMARY" to "signature", act to "signature"), declared)
        for (gone in listOf("AccessibilityService", "BIND_ACCESSIBILITY", "RecognitionService\"><", "MANAGE_HUB", "BIND_VOICE_INTERACTION")) assertFalse(gone, gone in manifest)
        assertTrue("android:allowBackup=\"false\"" in manifest)
    }

    private fun shared(intent: Intent) = Robolectric.buildActivity(ShareActivity::class.java, intent).create().use { c ->
        assertTrue(c.get().isFinishing); shadowOf(c.get()).nextStartedActivity
    }

    /** Another app can only leave text and files in the box: no listening, no page, no order, whatever it adds. */
    @Test fun sharingOnlyFillsTheBox() {
        val uri = Uri.parse("content://com.example/1")
        val sent = shared(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "pon música").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(TaskAlarm.EXTRA_PAGE, "EXIT").putExtra("otro", "x"))
        assertEquals(AssistantActivity::class.java.name, sent.component?.className); assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals(setOf(Intent.EXTRA_TEXT, Intent.EXTRA_STREAM), sent.extras!!.keySet())
        assertTrue(sent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(uri, sent.clipData!!.getItemAt(0).uri)
        val many = shared(Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,
            arrayListOf(uri, Uri.parse("file:///data/data/com.zirakusa.gatewayhub/files/memory.json"), Uri.parse("content://com.example/2"))))
        assertEquals(2, many.clipData!!.itemCount)
        for (forged in listOf(AssistantActivity.LISTEN, ArkaLaunch.OPEN_ASSISTANT, Intent.ACTION_MAIN, Intent.ACTION_VIEW, null))
            assertNull(forged, shared(Intent(forged).apply { clipData = ClipData.newRawUri(null, uri) }))
    }

    /** Arka opens no port, in Kotlin or in C++. */
    @Test fun noPortIsEverOpened() {
        assertTrue(code.any { it.extension == "cpp" } && code.size > 50)
        assertEquals(emptyList<String>(), where("ServerSocket|DatagramSocket|MulticastSocket|AsynchronousServer|Os\\.(?:bind|listen|socket)|SelectorProvider|listenUsing\\w+|NanoHTTPD|HttpServer|embeddedServer|LocalServerSocket|\\blisten\\s*\\(\\s*\\w*(?:sock|fd)|::?bind\\s*\\(\\s*\\w*(?:sock|fd)|sys/socket\\.h|java\\.nio\\.channels\\.Server"))
    }

    /** One door: only NetGate opens web connections, and no fixed address of a big model is left. */
    @Test fun onlyTheGateOpensConnections() {
        assertEquals(listOf("NetGate.kt"), where("openConnection|openStream\\(\\)|OkHttp|HttpClient|WebView|DownloadManager|WebSocket"))
        assertEquals(listOf("PortScanner.kt"), where("\\bSocket\\(|SocketChannel|SSLSocketFactory"))          // only 127.0.0.1, for «Puertos»
        val all = main.walk().filter { it.isFile && it.extension in setOf("kt", "xml", "cpp", "json", "lucia") }
        for (f in all) for (host in listOf("deepseek", "anthropic", "openai.com", "workers.dev", "generativelanguage", "openrouter", "mistral.ai", "groq", "sk-ant"))
            assertFalse("$host in ${f.name}", host in f.readText().lowercase())
    }
}
