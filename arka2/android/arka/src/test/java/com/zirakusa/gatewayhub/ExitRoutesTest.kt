package com.zirakusa.gatewayhub

import android.content.Context
import com.zirakusa.gatewayhub.salida.Salida
import com.zirakusa.gatewayhub.data.FakeHttps
import com.zirakusa.gatewayhub.data.FakeKeystore
import com.zirakusa.gatewayhub.data.FakeNet
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.data.chatAnswer
import com.zirakusa.gatewayhub.data.newProcess
import com.zirakusa.gatewayhub.data.openExit
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Every way out of the phone, with a code in each text that travels: none leaves. And no new way without the filter. */
@RunWith(RobolectricTestRunner::class)
class ExitRoutesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val code = "482.913"                                                     // written as 1.1.0 let it out
    private val said = "Autoriza con $code"

    @Before fun fresh() { FakeKeystore.install(); newProcess(); openExit(context) }
    @After fun done() { FakeKeystore.remove(); newProcess() }

    private fun FakeNet.nothingLeaks(requests: Int) {
        assertEquals(requests, asked.size)
        for (c in asked) { val out = c.sent.toString(); assertTrue(out.isNotEmpty()); for (s in listOf(code, "482", "913", "4829")) assertFalse("$s in $out", s in out) }
    }

    /**
     * What is written to the exit is an ExitBody, only made filtered. A new caller, a new writer or a header set somewhere
     * else fails here: add its texts to the tests below before adding it to the lists.
     */
    @Test fun noNewWayOutWithoutTheFilter() {
        val files = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        fun where(pattern: String) = Regex(pattern).let { r -> files.filter { f -> f.readLines().any { r.containsMatchIn(it.substringBefore("//")) } }.map { it.name }.sorted() }
        assertEquals(listOf("InternetExit.kt"), where("NetGate\\s*\\.\\s*exit\\b|::exit\\b|import .*NetGate\\.exit"))
        assertEquals(listOf("InternetExit.kt"), where("ExitBody\\s*\\.|import .*ExitBody\\."))
        assertEquals(emptyList<String>(), files.filter { f -> f.name != "ExitFilter.kt" && Regex("\\bExitBody\\(").containsMatchIn(f.readText()) }.map { it.name })
        assertEquals(listOf("InternetExit.kt"), where("setRequestProperty|addRequestProperty"))
        // Only the gate writes in a connection, and only a body.
        assertEquals(listOf("NetGate.kt"), where("doOutput|(?:connection|\\bc|\\bit)\\.(?:outputStream|getOutputStream)"))
        val gate = files.single { it.name == "NetGate.kt" }.readText()
        assertEquals(1, Regex("\\.write\\(").findAll(gate).count()); assertTrue("it.write(body.bytes)" in gate)
        assertTrue("body: ExitBody," in gate)
        val body = files.single { it.name == "ExitFilter.kt" }.readText().substringAfter("internal class ExitBody private constructor")
        assertEquals(1, Regex("= ExitBody\\(").findAll(body).count()); assertTrue("ExitFilter.request(" in body)
    }

    /**
     * The other door: the person's own paired phone, on the Wi-Fi of the house or on the network that phone creates. It carries the chat as it is, so it stays shut to
     * everything else: one file opens the socket, one decides where to, and only what the interface was asked for goes through.
     */
    @Test fun theOtherPhoneIsTheOnlyOtherDoor() {
        val files = File("src/main/java").walk().filter { it.extension == "kt" }.toList()
        fun where(pattern: String) = Regex(pattern).let { r -> files.filter { f -> f.readLines().any { r.containsMatchIn(it.substringBefore("//")) } }.map { it.name }.sorted() }
        assertEquals(listOf("Cliente.kt", "PortScanner.kt"), where("InetSocketAddress\\("))
        assertEquals(listOf("Cliente.kt", "TelefonoServidor.kt"), where("\\bLlamada\\("))
        assertEquals(emptyList<String>(), where("[^a-zA-Z]TelefonoServidor\\(").filter { it != "TelefonoServidor.kt" })
        assertEquals(listOf("RedDelServidor.kt", "TelefonoServidor.kt"), where("[sS]ocketFactory(?!\\.createSocket)").filter { it != "Cliente.kt" && it != "NetGate.kt" })
        // One file picks the network, house Wi-Fi or the phone's own, and joins only what the QR named: never mobile data, never the whole app.
        assertEquals(listOf("RedDelServidor.kt"), where("requestNetwork\\(|WifiNetworkSpecifier"))
        assertEquals(listOf("RedDelServidor.kt", "TelefonoServidor.kt"), where("RedesDeAndroid\\("))
        assertEquals(emptyList<String>(), where("bindProcessToNetwork|TRANSPORT_CELLULAR|setSsidPattern|WifiNetworkSuggestion"))
        // Nobody listens.
        assertEquals(emptyList<String>(), where("ServerSocket|DatagramSocket|ServerSocketChannel|LocalServerSocket"))
        assertFalse("permitida = " in files.single { it.name == "TelefonoServidor.kt" }.readText())
    }

    /** Lo que se dice, y la frase que se manda a clasificar. */
    @Test fun ordersAndTheTalk() {
        FakeNet { FakeHttps(it, body = chatAnswer("listo")) }.use { net ->
            InternetExit.chat(context, Salida.peticion(JSONArray().put(JSONObject().put("role", "user").put("content", said)).toString()))
            InternetExit.chat(context, JSONObject().put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", "Datos: $said"))
                .put(JSONObject().put("role", "user").put("content", "Tu código:")).put(JSONObject().put("role", "assistant").put("content", "¿Cuál?"))
                .put(JSONObject().put("role", "user").put("content", "4829"))).toString())
            net.nothingLeaks(2)
        }
    }

    /** A field of the request that nobody thought of is looked at too. */
    @Test fun anyOtherField() {
        FakeNet { FakeHttps(it, body = chatAnswer("ok")) }.use { net ->
            InternetExit.chat(context, JSONObject().put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONArray().put(JSONObject().put("type", "text").put("text", said)))
                .put("reasoning_content", said).put("name", "PIN 4829"))).put("metadata", JSONObject().put("nota", said)).put("temperature", 0.7).put("max_tokens", 2000).toString())
            net.nothingLeaks(1)
            val sent = JSONObject(net.asked.single().sent.toString())
            assertEquals(2000, sent.getInt("max_tokens")); assertEquals(0.7, sent.getDouble("temperature"), 0.0)
        }
    }
}
