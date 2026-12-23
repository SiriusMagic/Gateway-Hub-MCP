package com.zirakusa.gatewayhub.data

import android.content.Context
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.ApiChat
import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.ExitTest
import com.zirakusa.gatewayhub.assistant.IntentRecovery
import com.zirakusa.gatewayhub.assistant.MissReason
import com.zirakusa.gatewayhub.assistant.MissedIntents
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import com.zirakusa.gatewayhub.assistant.agent.RemoteMcp
import com.zirakusa.gatewayhub.assistant.agent.RemoteMcpRules
import com.zirakusa.gatewayhub.assistant.agent.RemoteServer
import com.zirakusa.gatewayhub.assistant.agent.RemoteToolbox
import com.zirakusa.gatewayhub.assistant.agent.ScheduledTask
import com.zirakusa.gatewayhub.assistant.agent.TaskJob
import com.zirakusa.gatewayhub.assistant.local.DatasetStore
import com.zirakusa.gatewayhub.assistant.local.ModelFolderAccess
import com.zirakusa.gatewayhub.assistant.refill.RefillMode
import com.zirakusa.gatewayhub.assistant.refill.RefillStore
import com.zirakusa.gatewayhub.assistant.refill.Refiller
import com.zirakusa.gatewayhub.text.ApiEngine
import com.zirakusa.gatewayhub.text.TextOperation
import com.zirakusa.gatewayhub.text.TextRequest
import com.zirakusa.gatewayhub.text.TextStyle
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** «Salida a internet»: off nothing leaves, whoever asks; on, only to the person's address, with its key only there. */
@RunWith(RobolectricTestRunner::class)
class InternetExitTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val request = JSONObject(IntentRecovery.request("hola")).toString()

    @Before fun fresh() { FakeKeystore.install(); newProcess() }
    @After fun done() { FakeKeystore.remove(); newProcess() }

    private fun failure(net: Boolean = true, block: () -> Unit) = assertThrows(InternetExit.Failed::class.java) { block() }.failure.also { check(net) }

    @Test fun itStartsOffAndNeedsAnAddressAndAModel() {
        assertFalse(InternetExit.on(context)); assertFalse(InternetExit.ready(context))
        assertFalse(InternetExit.set(context, true)); assertFalse(InternetExit.on(context))
        assertEquals(ExitRules.Problem.ADDRESS, InternetExit.save(context, "http://192.168.1.10:11434/v1", "m", ""))
        assertEquals(ExitRules.Problem.MODEL, InternetExit.save(context, "https://mio.example.dev", "dos palabras", ""))
        assertEquals(ExitRules.Problem.KEY, InternetExit.save(context, "https://mio.example.dev", "m", "con espacio y\nsalto"))
        assertNull(InternetExit.save(context, "https://mio.example.dev", "m", ""))
        assertFalse(InternetExit.on(context))                                        // saving does not turn it on
    }

    @Test fun theAddress() {
        assertEquals("https://mio.example.dev/v1/chat/completions", ExitRules.endpoint(" https://Mio.Example.dev/ "))
        assertEquals("https://ia.example.com/v1/chat/completions", ExitRules.endpoint("https://ia.example.com/v1/"))
        assertEquals("https://ia.example.com:8443/api/chat/completions", ExitRules.endpoint("https://ia.example.com:8443/api/chat/completions"))
        for (bad in listOf("http://ia.example.com", "https://user:pw@ia.example.com/v1", "https://ia.example.com/v1?x=1", "https://ia.example.com/#a",
            "https://..example.com", "ftp://ia.example.com", "https://ia.example.com:99999", "https://" + "a".repeat(300) + ".com", "javascript:alert(1)", "",
            "https://-a.com", "https://a-.com", "https://a.-b.com", "https://a.com.", "https://" + "a".repeat(64) + ".com", "https://a.com//evil.com", "https://a.com//", "https://a.com/v1//x",
            "https://a.com/../x", "https://a.com/./x", "https://1.2.3", "https://1.2.3.256", "https://1.2.3.4.5", "https://a.com:0"))
            assertNull(bad, ExitRules.endpoint(bad))
        // The person's own server may be in their network.
        for (own in listOf("192.168.1.10:8443", "10.0.0.2", "localhost", "mi-pc.local", "a--b.example.com", "xn--bcher-kva.example"))
            assertEquals("https://$own/v1/chat/completions", ExitRules.endpoint("https://$own"))
        assertTrue(ExitRules.validModel("meta-llama/Llama-3.3-70B")); assertFalse(ExitRules.validModel(""))
    }

    /** Every part of Arka that can use the exit, with everything else set up: with the switch off, not one connection. */
    @Test fun offNotOneRequestLeavesWhoeverAsks() = runBlocking {
        openExit(context, key = "clave-de-prueba-1234")
        val server = RemoteServer(0, "Mío", "https://mcp.example.dev/mcp", "Authorization")
        val store = AgentStore.get(context)
        assertTrue(store.saveServer(server, "valor").isEmpty())
        store.saveTask(ScheduledTask(0, "Prueba", "hola", 9, 0, days = java.time.DayOfWeek.entries.toSet()))
        InternetExit.set(context, false)
        FakeNet().use { net ->
            val scope = CoroutineScope(Dispatchers.Unconfined)
            assertEquals(InternetExit.Failure.OFF, failure { InternetExit.chat(context, request) })
            var why = 0
            ApiChat(context, scope).ask("hola") { _, w -> why = w }
            assertEquals(R.string.chat_api_needed, why)
            assertNull(ApiEngine(context).run(TextRequest("r", "notes", TextOperation.IMPROVE, TextStyle.NEUTRAL, "es", "hola", "")))
            assertEquals("EXIT_OFF", assertThrows(RemoteMcpRules.Failed::class.java) { RemoteMcp(context, store.servers.single()) { "valor" }.tools() }.code)
            assertTrue(RemoteToolbox(context, store).list().isEmpty())
            DatasetStore(context, ModelFolderAccess(context, context.getSharedPreferences("t", 0), scope, { true }, { _, _ -> }), scope).expand("x", listOf(DatasetAsk("lucia.time_now", "qué hora es", "Hora")))
            // «Rellenado», in the background, with orders waiting and the API mode chosen.
            File(context.filesDir, MissedIntents.FILE).writeText(MissedIntents().apply { add("tralalá", 1, MissReason.NO_MATCH) }.toJson())
            RefillStore.set(context, on = true, mode = RefillMode.UNLIMITED_API)
            Refiller(context, AtomicBoolean(false), scope).run()
            assertEquals("NO_API", RefillStore.failures(context).items.first { it.subject == "arka/api" }.code)
            // A scheduled task that is due.
            File(context.filesDir, AgentStore.TASKS).let { f -> f.writeText(f.readText().replace(Regex("\"created\":\\d+"), "\"created\":1000000000000")) }
            TaskJob.runDue(context, scope)
            assertEquals(context.getString(R.string.tasks_no_api), store.tasks.single().lastAnswer)
            Thread.sleep(200)
            assertTrue(net.asked.map { it.url.toString() }.toString(), net.asked.isEmpty())
        }
    }

    @Test fun onItAsksOnlyThePersonsAddressWithTheirModelAndKey() {
        openExit(context, key = "clave-de-prueba-1234")
        FakeNet { FakeHttps(it, body = chatAnswer("ok")) }.use { net ->
            ExitTest.run { InternetExit.chat(context, it) }
            val c = net.asked.single()
            assertEquals("https://mio.example.dev/v1/chat/completions", c.url.toString())
            assertFalse(c.instanceFollowRedirects)
            assertEquals("Bearer clave-de-prueba-1234", c.getRequestProperty("Authorization"))
            assertEquals("mi-modelo", JSONObject(c.sent.toString()).getString("model"))
            assertFalse("clave-de-prueba" in c.sent.toString())
        }
        assertFalse(File(context.applicationInfo.dataDir, "shared_prefs").walk().filter { it.isFile }.any { "clave-de-prueba" in it.readText() })
    }

    @Test fun aRedirectIsAnErrorAndIsNotFollowed() {
        openExit(context, key = "clave-de-prueba-1234")
        FakeNet { FakeHttps(it, 302, headers = mapOf("Location" to "https://otro.example.com/")) }.use { net ->
            assertEquals(InternetExit.Failure.NETWORK, failure { InternetExit.chat(context, request) })
            assertEquals(listOf("mio.example.dev"), net.asked.map { it.url.host })
        }
    }

    /** The key belongs to the server it was typed for: another address starts without it. */
    @Test fun theKeyNeverGoesToAnotherServer() {
        openExit(context, key = "clave-de-prueba-1234")
        assertNull(InternetExit.save(context, "https://mio.example.dev/v1", "otro", "")); assertTrue(InternetExit.hasKey(context))
        assertNull(InternetExit.save(context, "https://otro.example.com", "otro", "")); assertFalse(InternetExit.hasKey(context))
        FakeNet { FakeHttps(it, body = chatAnswer("ok")) }.use { net ->
            InternetExit.chat(context, request)
            assertNull(net.asked.single().getRequestProperty("Authorization"))
        }
    }

    /** Turned off while it connects: nothing is written. */
    @Test fun turnedOffHalfwayNothingIsSent() {
        openExit(context, key = "clave-de-prueba-1234")
        FakeNet { FakeHttps(it, body = chatAnswer("ok"), onConnect = { InternetExit.set(context, false) }) }.use { net ->
            assertEquals(InternetExit.Failure.OFF, failure { InternetExit.chat(context, request) })
            assertFalse(net.asked.single().written)
        }
    }

    @Test fun whatTheServerSaysIsExplained() {
        openExit(context)
        for ((status, why) in listOf(401 to InternetExit.Failure.KEY, 402 to InternetExit.Failure.BALANCE, 429 to InternetExit.Failure.BUSY, 404 to InternetExit.Failure.FORMAT))
            FakeNet { FakeHttps(it, status) }.use { assertEquals(why, failure { InternetExit.chat(context, request) }) }
        FakeNet { throw IOException("x") }.use { assertEquals(InternetExit.Failure.NETWORK, failure { InternetExit.chat(context, request) }) }
        FakeNet { FakeHttps(it, body = "x".repeat(600 * 1024)) }.use { assertEquals(InternetExit.Failure.FORMAT, failure { InternetExit.chat(context, request) }) }
    }

    /** Codes and cards are hidden on the way out, also inside what a tool answered. */
    @Test fun codesAreHiddenBeforeSending() {
        openExit(context)
        val body = JSONObject().put("messages", org.json.JSONArray()
            .put(JSONObject().put("role", "user").put("content", "Tu código de verificación es 482913"))
            .put(JSONObject().put("role", "tool").put("tool_call_id", "c1").put("content", "{\"text\":\"Banco: tarjeta 4539 1488 0343 6467, clave 7741\"}"))).toString()
        FakeNet { FakeHttps(it, body = chatAnswer("ok")) }.use { net ->
            InternetExit.chat(context, body)
            val sent = net.asked.single().sent.toString()
            for (secret in listOf("482913", "4539", "6467", "7741")) assertFalse(secret, secret in sent)
        }
    }

    /** Downloads: only Hugging Face over https, its own redirects included, never with a key. */
    @Test fun downloadsOnlyTalkToHuggingFace() {
        val cdn = "https://us.aws.cdn.hf.co/file?sig=1"
        FakeNet { if (it.host == "huggingface.co") FakeHttps(it, 302, headers = mapOf("Location" to cdn)) else FakeHttps(it, body = "gguf") }.use { net ->
            assertEquals("gguf", NetGate.models(URL("https://huggingface.co/a/b/resolve/main/c.gguf")).inputStream.reader().readText())
            assertEquals(listOf("huggingface.co", "us.aws.cdn.hf.co"), net.asked.map { it.url.host })
            assertTrue(net.asked.all { it.getRequestProperty("Authorization") == null })
        }
        for (to in listOf("https://malo.example.com/x", "http://huggingface.co/x", "https://huggingface.co.malo.com/x", "https://u:p@hf.co/x", "file:///data"))
            FakeNet { FakeHttps(it, 302, headers = mapOf("Location" to to)) }.use { net ->
                assertThrows(to, IOException::class.java) { NetGate.models(URL("https://huggingface.co/x")) }
                assertEquals(1, net.asked.size)
            }
        FakeNet { FakeHttps(it, 302, headers = mapOf("Location" to "https://hf.co/x")) }.use { net ->
            assertThrows(IOException::class.java) { NetGate.models(URL("https://hf.co/x")) }                    // no endless loop
            assertEquals(6, net.asked.size)
        }
        FakeNet().use { net -> assertThrows(IOException::class.java) { NetGate.models(URL("https://example.com/x")) }; assertTrue(net.asked.isEmpty()) }
    }
}

/** What is hidden before anything leaves, and what is left as it is. */
@RunWith(RobolectricTestRunner::class)
class ExitFilterTest {
    @Test fun codesPasswordsAndCards() {
        assertEquals("Tu código es ••••", ExitFilter.clean("Tu código es 123456"))
        assertEquals("••• ••• es tu código", ExitFilter.clean("482 913 es tu código"))
        assertEquals("G-•••••• is your verification code", ExitFilter.clean("G-482913 is your verification code"))
        assertEquals("mi clave es ••••", ExitFilter.clean("mi clave es Azul-22"))
        assertEquals("password: ••••", ExitFilter.clean("password: hunter2"))
        assertEquals("compra con •••• •••• •••• ••••", ExitFilter.clean("compra con 4539 1488 0343 6467"))
        assertEquals("••••••••••••••••", ExitFilter.clean("4539148803436467"))
        assertEquals("Cuenta de ahorros ••••••••••", ExitFilter.clean("Cuenta de ahorros 2200123456"))
        assertEquals("transferencia, código ••••••", ExitFilter.clean("transferencia, código 991122"))
    }

    @Test fun theRestIsLeftAlone() {
        for (t in listOf("pon una alarma a las 7 y 30", "llama al 0991234567", "nota 1764000000000", "2 libras de pavo por 13.50", "nací en 1990", "id 123456789"))
            assertEquals(t, ExitFilter.clean(t))
    }

    @Test fun theCatalogKeepsItsShape() {
        // The classifier's prompt goes through the filter too and must still be the same instructions.
        val system = IntentRecovery.system()
        val clean = ExitFilter.clean(system)
        assertEquals(system.replace(Regex("\\d"), "#"), clean.replace(Regex("[\\d•]"), "#"))
    }

    @Test fun messagesAndNotificationsArePrivate() {
        assertTrue(ExitFilter.privateSource("sms", "anything")); assertTrue(ExitFilter.privateSource("x", "sms_unread"))
        assertTrue(ExitFilter.privateSource("x", "list_Notifications")); assertTrue(ExitFilter.privateSource("telefono", "call_message_last"))
        assertFalse(ExitFilter.privateSource("notas", "notes_search"))
        // The call log, contacts and Walkie-Talkie: the whole app, under either name of «Teléfono», and by the tool's name too.
        for ((app, tool) in listOf("telefono" to "phone_calls", "contactos" to "phone_missed", "contactos" to "contacts_search", "telefono" to "x", "walkie" to "walkie_history",
            "walkie" to "walkie_messages", "preview" to "phone_call_stats", "x" to "contacts_get", "x" to "walkie_status", "inicio" to "missed_calls")) assertTrue(tool, ExitFilter.privateSource(app, tool))
        for ((app, tool) in listOf("calendario" to "calendar_events", "filem" to "files_read", "calculadora" to "calc_eval", "nivel" to "level_emt_bend", "reloj" to "alarms_list", "stone" to "music_recall"))
            assertFalse(tool, ExitFilter.privateSource(app, tool))
        // The phone's own model still reads contacts as they are: only messages are hidden from it.
        assertFalse(ExitFilter.messageSource("contactos", "contacts_search")); assertTrue(ExitFilter.messageSource("sms", "x"))
    }
}
