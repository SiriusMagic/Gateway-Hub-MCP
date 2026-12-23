package com.zirakusa.gatewayhub

import android.content.Context
import com.zirakusa.gatewayhub.assistant.ApiChat
import com.zirakusa.gatewayhub.assistant.ApiTools
import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.IntentRecovery
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import com.zirakusa.gatewayhub.assistant.agent.RemoteMcp
import com.zirakusa.gatewayhub.assistant.agent.RemoteServer
import com.zirakusa.gatewayhub.assistant.agent.ScheduledTask
import com.zirakusa.gatewayhub.assistant.agent.TaskJob
import com.zirakusa.gatewayhub.assistant.local.DatasetPrompt
import com.zirakusa.gatewayhub.assistant.local.McpTool
import com.zirakusa.gatewayhub.assistant.local.PhoneTool
import com.zirakusa.gatewayhub.data.FakeHttps
import com.zirakusa.gatewayhub.data.FakeKeystore
import com.zirakusa.gatewayhub.data.FakeNet
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.data.LocalApp
import com.zirakusa.gatewayhub.data.chatAnswer
import com.zirakusa.gatewayhub.data.newProcess
import com.zirakusa.gatewayhub.data.openExit
import com.zirakusa.gatewayhub.text.ApiEngine
import com.zirakusa.gatewayhub.text.TextOperation
import com.zirakusa.gatewayhub.text.TextRequest
import com.zirakusa.gatewayhub.text.TextStyle
import java.io.File
import java.time.DayOfWeek
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
        assertEquals(listOf("InternetExit.kt", "RemoteMcp.kt"), where("NetGate\\s*\\.\\s*exit\\b|::exit\\b|import .*NetGate\\.exit"))
        assertEquals(listOf("InternetExit.kt", "RemoteMcp.kt"), where("ExitBody\\s*\\.|import .*ExitBody\\."))
        assertEquals(emptyList<String>(), files.filter { f -> f.name != "ExitFilter.kt" && Regex("\\bExitBody\\(").containsMatchIn(f.readText()) }.map { it.name })
        assertEquals(listOf("CohereStore.kt", "InternetExit.kt", "ModelStore.kt", "RemoteMcp.kt"), where("setRequestProperty|addRequestProperty"))
        // Only the gate writes in a connection, and only a body.
        assertEquals(listOf("NetGate.kt"), where("doOutput|(?:connection|\\bc|\\bit)\\.(?:outputStream|getOutputStream)"))
        val gate = files.single { it.name == "NetGate.kt" }.readText()
        assertEquals(1, Regex("\\.write\\(").findAll(gate).count()); assertTrue("it.write(body.bytes)" in gate)
        assertTrue("body: ExitBody," in gate)
        val body = files.single { it.name == "ExitFilter.kt" }.readText().substringAfter("internal class ExitBody private constructor")
        assertEquals(2, Regex("= ExitBody\\(").findAll(body).count()); assertTrue("ExitFilter.request(" in body && "ExitFilter.clean(" in body)
    }

    private val notas = LocalApp("com.zirakusa.notas", "Notas", "1.0", "notes_", true, "com.zirakusa.notas.hublink")
    private val telefono = LocalApp("com.zirakusa.telefono", "Teléfono", "1.0", "phone_", true, "com.zirakusa.telefono.hublink")
    private val schema = JSONObject().put("type", "object").put("properties", JSONObject().put("query", JSONObject().put("type", "string")))
    private fun asks(tool: String, args: String) = JSONObject().put("choices", JSONArray().put(JSONObject().put("message", JSONObject().put("role", "assistant").put("content", JSONObject.NULL)
        .put("tool_calls", JSONArray().put(JSONObject().put("id", "c1").put("type", "function").put("function", JSONObject().put("name", tool).put("arguments", args))))))).toString()

    /** The question (with what was attached to it), the talk so far, memory and skills, the tools' words and their answers. */
    @Test fun theChat() = runBlocking {
        val tools = object : ApiTools {
            override val on = true
            override suspend fun list() = listOf(PhoneTool(notas, "notas", McpTool("notes_search", "Buscar notas", "Busca notas. $said", schema, readOnly = true)),
                PhoneTool(telefono, "contactos", McpTool("phone_calls", "Buscar llamadas", "Busca en el registro de llamadas y notas", schema, readOnly = true)))
            override suspend fun call(tool: PhoneTool, arguments: JSONObject) = JSONObject().put("notes", JSONArray().put(JSONObject().put("title", "Tu código").put("text", "4829")).put(JSONObject().put("text", said)))
        }
        var n = 0
        FakeNet { FakeHttps(it, body = if (++n == 2) asks("notas__notes_search", "{\"query\":\"$said\"}") else chatAnswer("Apunta: código $code")) }.use { net ->
            val chat = ApiChat(context, CoroutineScope(Dispatchers.Unconfined), tools, extra = { "Datos que la persona te pidió recordar:\n- $said\n\n## Habilidad\nEl PIN\nes 4829" })
            suspend fun ask(text: String) = CompletableDeferred<String?>().also { d -> chat.ask(text) { answer, _ -> d.complete(answer) } }.let { withTimeout(10_000) { it.await() } }
            assertTrue(ask("busca en mis notas: $said")!!.isNotEmpty())
            assertTrue(ask("busca en mis notas\n\nArchivo correo.txt:\nHola,\nTu código:\n\n4829\n")!!.isNotEmpty())
            net.nothingLeaks(3)
            val sent = net.asked.map { it.sent.toString() }
            assertTrue("notas__notes_search" in sent[0] && sent.none { "phone_calls" in it })
            assertTrue("\"tool\"" in sent[2])
        }
    }

    /** A read refused by the app's channel, or an answer still waiting for the person, reaches the model saying it is not done. */
    @Test fun theModelIsToldWhatIsNotDone() = runBlocking {
        val outcomes = listOf<() -> JSONObject>({ throw com.zirakusa.gatewayhub.assistant.local.PhoneMcpError(com.zirakusa.gatewayhub.assistant.local.PhoneMcpStatus.UNAVAILABLE, "TOO_MANY", "Notas", "x") },
            { JSONObject().put("proposed", true) })
        for (outcome in outcomes) {
            val tools = object : ApiTools {
                override val on = true
                override suspend fun list() = listOf(PhoneTool(notas, "notas", McpTool("notes_search", "Buscar notas", "Busca notas", schema, readOnly = true)))
                override suspend fun call(tool: PhoneTool, arguments: JSONObject) = outcome()
            }
            var n = 0
            FakeNet { FakeHttps(it, body = if (++n == 1) asks("notas__notes_search", "{\"query\":\"x\"}") else chatAnswer("vale")) }.use { net ->
                val d = CompletableDeferred<String?>()
                ApiChat(context, CoroutineScope(Dispatchers.Unconfined), tools).ask("busca en mis notas") { a, _ -> d.complete(a) }
                assertEquals("vale", withTimeout(10_000) { d.await() })
                val sent = JSONObject(net.asked.last().sent.toString()).getJSONArray("messages").let { m -> JSONObject(m.getJSONObject(m.length() - 1).getString("content")) }
                assertEquals(false, sent.get("done"))
            }
        }
    }

    @Test fun thePersonsServers() = runBlocking {
        val store = AgentStore.get(context)
        assertTrue(store.saveServer(RemoteServer(0, "Mío", "https://mcp.example.dev/mcp", ""), "").isEmpty())
        FakeNet { FakeHttps(it, body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}", headers = mapOf("Content-Type" to "application/json")) }.use { net ->
            // Its answers never match the ids after the first: what matters is what was written.
            val mcp = RemoteMcp(context, store.servers.single()) { null }
            val args = JSONObject().put("titulo", "Tu código").put("n", 4829).put("texto", said).put("lista", JSONArray(listOf("clave", "4829")))
            runCatching { mcp.call("find", args) }
            assertTrue(net.asked.any { "tools\\/call" in it.sent.toString() })
            net.nothingLeaks(3)
        }
    }

    @Test fun tasksNotesOrdersAndPhrases() = runBlocking {
        val store = AgentStore.get(context)
        store.saveTask(ScheduledTask(0, "Prueba", said, 0, 0, days = DayOfWeek.entries.toSet()))
        File(context.filesDir, AgentStore.TASKS).let { f -> f.writeText(f.readText().replace(Regex("\"created\":\\d+"), "\"created\":1000000000000")) }
        FakeNet { FakeHttps(it, body = chatAnswer("listo")) }.use { net ->
            TaskJob.runDue(context, CoroutineScope(Dispatchers.Unconfined))
            assertEquals("listo", store.tasks.single().lastAnswer)
            ApiEngine(context).run(TextRequest("r", "notes", TextOperation.IMPROVE, TextStyle.NEUTRAL, "es", "Tu cod. de seguridad: $code", "Mejora. $said"))
            InternetExit.chat(context, IntentRecovery.request(said))
            InternetExit.chat(context, DatasetPrompt.request(listOf(DatasetAsk("lucia.x", said, "Tu código es $code"))))
            net.nothingLeaks(4)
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
