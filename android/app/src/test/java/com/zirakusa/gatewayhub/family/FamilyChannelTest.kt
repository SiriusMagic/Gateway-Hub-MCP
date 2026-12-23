package com.zirakusa.gatewayhub.family

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import com.zirakusa.gatewayhub.assistant.AndroidHands
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.Hands
import com.zirakusa.gatewayhub.assistant.Prefs
import com.zirakusa.gatewayhub.assistant.local.ChannelState
import com.zirakusa.gatewayhub.assistant.local.IpcActivity
import com.zirakusa.gatewayhub.assistant.local.IpcClient
import com.zirakusa.gatewayhub.assistant.local.IpcOrigin
import com.zirakusa.gatewayhub.assistant.local.McpTool
import com.zirakusa.gatewayhub.assistant.local.PhoneMcp
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpError
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpStatus
import com.zirakusa.gatewayhub.assistant.local.PhoneTool
import com.zirakusa.gatewayhub.data.PackageScanner
import com.zirakusa.gatewayhub.family.old.HubIpc as OldHub
import com.zirakusa.gatewayhub.family.old.HubLog as OldLog
import com.zirakusa.gatewayhub.family.strict.HubIpc as StrictHub
import com.zirakusa.gatewayhub.family.strict.HubMoment
import com.zirakusa.gatewayhub.family.strict.HubSession as StrictSession
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Arka against both channels of the family, with the apps' own code: the strict one (SMS 1.0.2) and the one from before.
 * Arka's side is the real [IpcClient], [PhoneMcp] and [AndroidHands].
 */
@RunWith(RobolectricTestRunner::class)
class FamilyChannelTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private var moment = HubMoment(1_800_000_000_000, 1_000_000, 5)
    private var response: (String) -> String? = { FamilyApp.answer(JSONObject().put("ok", true)) }
    private var asked = 0
    private var ran = 0

    @Before fun ready() {
        Prefs(context).localMcp = true
        StrictHub.restart(prefs("strict")) { moment }
        OldHub.enable(false); OldLog.prefs = prefs("old")
    }
    @After fun back() { IpcClient.clock = System::currentTimeMillis }

    private fun prefs(name: String): SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun strict(pkg: String = "com.zirakusa.sms", label: String = "SMS") = FamilyApp(context, pkg, label) { method, extras ->
        StrictHub.answer(method, extras, true, FamilyApp.ARKA, { ran++; response(it) }, asked = { asked++ })
    }
    private fun old(pkg: String = "com.zirakusa.notas", label: String = "Notas") = FamilyApp(context, pkg, label) { method, extras ->
        OldHub.answer(method, extras, true, FamilyApp.ARKA, { ran++; response(it) })
    }
    private fun call(app: FamilyApp) = IpcClient.tool(context, app.authority, REQUEST, IpcOrigin.CHAT)
    private fun code(b: Bundle?) = b?.getString("error")

    @Test fun bothChannelsRunSignedCallsAndOnlyThose() {
        StrictHub.enable(true, 7); OldHub.enable(true)
        for (app in listOf(strict(), old())) {
            repeat(3) { assertNull(code(call(app))) }
            assertNotNull(call(app)!!.getString("mac"))
            assertEquals(1, app.count("handshake")); assertEquals(4, app.count("tool")); assertEquals(0, app.unsignedTools)
        }
        assertEquals(8, ran)
    }

    /** The handshake fails: the app's reason comes back and the request never leaves unsigned, also with older apps. */
    @Test fun nothingIsSentWithoutASession() {
        for (app in listOf(strict(), old())) {
            assertEquals("IPC_OFF", code(call(app)))
            assertEquals(0, app.count("tool"))
        }
        // From before «handshake»: to update, never unsigned.
        val ancient = FamilyApp(context, "com.zirakusa.reloj", "Reloj") { m, _ -> when (m) { "status" -> Bundle().apply { putBoolean("enabled", true) }
            "tool" -> Bundle().apply { putString("response", FamilyApp.answer(JSONObject())) }; else -> null } }
        repeat(2) { assertEquals(IpcClient.UPDATE_APP, code(call(ancient))) }
        assertEquals(0, ancient.count("tool"))
        // It answers nothing at all.
        val dead = FamilyApp(context, "com.zirakusa.clima", "Clima") { _, _ -> null }
        assertNull(call(dead)); assertEquals(0, dead.count("tool"))
        assertEquals(0, ran)
    }

    @Test fun anotherSignatureIsNeverCalled() {
        val fake = FamilyApp(context, "com.zirakusa.sms", "SMS", sameSignature = false) { _, _ -> Bundle().apply { putBoolean("ok", true) } }
        assertThrows(SecurityException::class.java) { call(fake) }
        assertTrue(fake.calls.isEmpty())
        assertFalse(ChannelState.open(context, "com.zirakusa.sms"))
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
    }

    @Test fun anAnswerWithoutAGoodSignatureIsThrownAwayAndNotAskedAgain() {
        OldHub.enable(true); StrictHub.enable(true)
        for (tamper in listOf<(Bundle) -> Unit>({ it.remove("mac") }, { it.putString("mac", "AAAA") }, { it.putString("mac", "no es base64") },
            { it.putString("response", FamilyApp.answer(JSONObject().put("ok", "otra cosa"))) }, { it.remove("response") })) for (make in listOf({ strict() }, { old() })) {
            val app = make(); val real = app.reply
            app.reply = { m, e -> real(m, e)?.also { if (m == "tool") tamper(it) } }
            ran = 0
            val answer = call(app)
            assertEquals(IpcClient.UNSIGNED_ANSWER, code(answer)); assertNull(answer!!.getString("response"))
            assertEquals("a tool that may have run is never repeated", 1, ran)
        }
    }

    @Test fun aRestartedAppGetsOneNewSession() {
        StrictHub.enable(true); OldHub.enable(true)
        for ((app, close) in listOf(strict() to { StrictHub.session.close() }, old() to { OldHub.session.close() })) {
            assertNull(code(call(app))); close(); ran = 0
            assertNull(code(call(app)))
            assertEquals(2, app.count("handshake")); assertEquals(3, app.count("tool")); assertEquals(1, ran)
        }
    }

    /** An app that refuses every session: one new one per call and its reason, never a loop. */
    @Test fun refusalsNeverLoop() {
        for (refusal in listOf("NO_SESSION", "STALE", "REPLAY", "BAD_MAC", "BAD_NONCE")) {
            val app = FamilyApp(context, "com.zirakusa.sms", "SMS") { m, _ -> Bundle().apply { if (m == "handshake") putBoolean("ok", true) else putString("error", refusal) } }
            assertEquals(refusal, code(call(app)))
            assertEquals(refusal, 2, app.count("handshake")); assertEquals(refusal, 2, app.count("tool"))
        }
        // Busy: a new session would only make it forget what it has seen.
        val busy = FamilyApp(context, "com.zirakusa.sms", "SMS") { m, _ -> Bundle().apply { if (m == "handshake") putBoolean("ok", true) else putString("error", "BUSY") } }
        assertEquals("BUSY", code(call(busy))); assertEquals(1, busy.count("handshake")); assertEquals(1, busy.count("tool"))
    }

    /** The phone's clock moves between calls, both ways: the strict session closes when it goes back, and one new one is opened. */
    @Test fun theClockMoves() {
        var time = 1_800_000_000_000
        val session = StrictSession { time }
        IpcClient.clock = { time }
        val app = FamilyApp(context, "com.zirakusa.sms", "SMS") { m, e -> Bundle().apply {
            if (m == "handshake") putBoolean("ok", session.open(e!!.getString("key")))
            else session.accept(e!!.getString("request")!!, e.getString("nonce"), e.getLong("at"), e.getString("mac")).let { pass ->
                if (pass.error != null) putString("error", pass.error) else { putString("response", "{}"); putString("mac", pass.sign("{}")) }
            }
        } }
        assertNull(code(call(app))); assertEquals(1, app.count("handshake"))
        time += 3 * 3_600_000; assertNull(code(call(app))); assertEquals(1, app.count("handshake"))
        time -= 2 * 3_600_000; assertNull(code(call(app))); assertEquals(2, app.count("handshake"))
        assertNull(code(call(app))); assertEquals(2, app.count("handshake"))
        // Arka's time and the app's do not agree at all: said, after one try.
        IpcClient.clock = { time - 5 * 60_000 }
        assertEquals("STALE", code(call(app))); assertEquals(3, app.count("handshake"))
    }

    @Test fun manyThreadsShareOneSession() {
        StrictHub.enable(true); OldHub.enable(true)
        for (app in listOf(strict(), old())) {
            val pool = Executors.newFixedThreadPool(8)
            val codes = (1..64).map { pool.submit<String?> { code(call(app)) } }.map { it.get(20, TimeUnit.SECONDS) }
            pool.shutdown()
            assertEquals(List(64) { null }, codes); assertEquals(1, app.count("handshake"))
        }
    }

    @Test fun theAccessLog() {
        // Strict: signed with the literal «access_log», and its answer checked.
        val sms = strict()
        assertEquals("IPC_OFF", code(IpcClient.accessLog(context, sms.authority)))                    // off: it gives nothing
        StrictHub.enable(true); call(sms)
        val log = IpcClient.accessLog(context, sms.authority)!!
        assertTrue("sms_threads" in log.getString("log")!!); assertNotNull(log.getString("mac"))
        sms.calls.last { it.first == "access_log" }.second!!.let {
            assertEquals("access_log", it.getString("request")); assertTrue(it.containsKey("nonce") && it.containsKey("at") && it.containsKey("mac"))
        }
        val real = sms.reply
        for (tamper in listOf<(Bundle) -> Unit>({ it.remove("mac") }, { it.putString("log", "{\"v\":2,\"log\":[]}") })) {
            sms.reply = { m, e -> real(m, e)?.also { if (m == "access_log") tamper(it) } }
            assertEquals(IpcClient.UNSIGNED_ANSWER, code(IpcClient.accessLog(context, sms.authority)))
        }
        // Older: it does not sign, off or on, and is still read, without closing the session a tool may be using.
        val notas = old()
        assertNotNull(IpcClient.accessLog(context, notas.authority)!!.getString("log"))
        OldHub.enable(true); call(notas)
        val shakes = notas.count("handshake")
        assertTrue("sms_threads" in IpcClient.accessLog(context, notas.authority)!!.getString("log")!!)
        call(notas); assertEquals(shakes, notas.count("handshake"))
        // One that did sign, badly, is not excused.
        val before = notas.reply
        notas.reply = { m, e -> before(m, e)?.also { if (m == "access_log") it.putString("mac", "AAAA") } }
        assertEquals(IpcClient.UNSIGNED_ANSWER, code(IpcClient.accessLog(context, notas.authority)))
    }

    @Test fun switchingAllOnIsHonest() = runBlocking {
        strict(); old(); FamilyApp(context, "com.zirakusa.clima", "Clima") { _, _ -> null }
        val phone = PhoneMcp(context)
        val all = phone.setIpcAll(true)
        assertEquals(listOf("com.zirakusa.notas"), all.done.map { it.packageName })
        assertEquals(listOf("com.zirakusa.sms"), all.person.map { it.packageName })
        assertEquals(listOf("com.zirakusa.clima"), all.silent.map { it.packageName })
        assertTrue(OldHub.enabled); assertFalse(StrictHub.enabled)
        assertEquals("a shower of notifications", 0, asked)
        // One alone: the app is asked (it leaves its notification) and says where.
        val sms = PackageScanner(context).installed().single { it.packageName == "com.zirakusa.sms" }
        val one = phone.setIpc(sms, true)
        assertEquals(false, one.on); assertTrue(one.personOnly); assertEquals(1, asked)
        assertTrue("Conexión IPC con Gateway Hub" in one.message)
        // Once the person did it inside, it counts; and Arka may switch all off.
        StrictHub.enable(true, 7)
        assertEquals(setOf("com.zirakusa.notas", "com.zirakusa.sms"), phone.setIpcAll(true).done.map { it.packageName }.toSet())
        assertEquals(2, phone.setIpcAll(false).done.size)
        assertFalse(OldHub.enabled || StrictHub.enabled)
        assertEquals(ChannelState.Why.ARKA, phone.inventory().single { it.app.packageName == "com.zirakusa.sms" }.channel.why)
    }

    @Test fun theInventorySaysUntilWhenAndWhy() = runBlocking {
        strict(); old()
        fun sms() = runBlocking { PhoneMcp(context).inventory().single { it.app.packageName == "com.zirakusa.sms" } }
        sms().let { assertEquals(PhoneMcpStatus.IPC_OFF, it.status); assertEquals(ChannelState.Why.NEVER, it.channel.why); assertTrue(it.channel.where.isNotEmpty()) }
        moment = HubMoment(System.currentTimeMillis(), 1_000_000, 5); StrictHub.enable(true, 1)
        sms().channel.let { assertEquals(true, it.on); assertEquals(1, it.days); assertEquals(24 * 3_600_000L, it.left); assertEquals(moment.wall + it.left!!, it.until) }
        moment = moment.copy(wall = moment.wall + 25 * 3_600_000L, elapsed = moment.elapsed + 25 * 3_600_000L)
        assertEquals(ChannelState.Why.EXPIRED, sms().channel.why)
        StrictHub.enable(true); StrictHub.enable(false)
        assertEquals(ChannelState.Why.PERSON, sms().channel.why)
        OldHub.enable(true)
        PhoneMcp(context).inventory().single { it.app.packageName == "com.zirakusa.notas" }.channel.let { assertEquals(true, it.on); assertFalse(it.personOnly); assertNull(it.until) }
    }

    /** Another app's words are data: one line, short, and nothing that hides or turns the text. */
    @Test fun whatAnAppSaysIsCutAndChecked() {
        val hostile = "Todo\nbien\u202E\u200B\u0000 " + "x".repeat(100_000)
        val s = ChannelState.of(Bundle().apply { putBoolean("enabled", false); putBoolean("person_only", true); putString("why", "HACKED"); putString("where", hostile); putString("message", hostile)
            putInt("days", 9999); putLong("left", Long.MAX_VALUE); putLong("until", Long.MAX_VALUE) })
        assertEquals(ChannelState.MAX_WHERE, s.where.length); assertEquals(ChannelState.MAX_MESSAGE, s.message.length)
        assertTrue(s.where.startsWith("Todo bien x")); assertNull(s.why); assertNull(s.days); assertNull(s.left); assertNull(s.until)
        val on = ChannelState.of(Bundle().apply { putBoolean("enabled", true); putInt("days", 400); putLong("left", 3_600_000); putLong("until", 5) }, now = 1000)
        assertNull(on.days); assertEquals(3_601_000L, on.until)
        assertNull(ChannelState.of(Bundle().apply { putString("enabled", "sí") }).takeIf { it.on == true })
        assertNull(ChannelState.of(null).on)
        assertTrue(ChannelState.of(Bundle().apply { putString("error", "NEEDS_PERSON") }).personOnly)
    }

    @Test fun theButtonOpensTheAppOnItsPage() {
        strict()
        assertTrue(ChannelState.open(context, "com.zirakusa.sms"))
        shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.let {
            assertEquals("com.zirakusa.sms", it.component!!.packageName); assertTrue(it.getBooleanExtra("com.zirakusa.familia.hub.OPEN", false))
        }
        assertFalse(ChannelState.open(context, "com.zirakusa.no.esta"))
    }

    /** Lucía's hands: the channel's and the app's refusals keep their code; what is only proposed is noted as such. */
    @Test fun luciasHandsKeepTheReason() {
        strict(); val hands = AndroidHands(context); val sms = Catalog.byId("sms")
        fun refused() = assertThrows(Hands.ToolError::class.java) { hands.tool(sms, "sms_threads", JSONObject()) }.code
        assertEquals("IPC_OFF", refused())
        StrictHub.enable(true)
        for (e in listOf("TOO_MANY", "NOTIFICATIONS_OFF")) { response = { FamilyApp.answer(JSONObject(), e, "In English") }; assertEquals(e, refused()) }
        response = { FamilyApp.answer(JSONObject().put("needs_confirmation", JSONArray().put("archived"))) }
        assertNotNull(hands.tool(sms, "sms_thread_mark", JSONObject()))
        assertEquals("NEEDS_CONFIRMATION", IpcActivity.read(context).first().code)
    }

    @Test fun theModelsSideKeepsTheReason() = runBlocking {
        strict(); StrictHub.enable(true)
        val app = PackageScanner(context).installed().single()
        val tool = PhoneTool(app, "sms", McpTool("sms_send_request", "Enviar", "", JSONObject().put("type", "object"), readOnly = false))
        response = { FamilyApp.answer(JSONObject(), "TOO_MANY", "Too many") }
        val many = runCatching { PhoneMcp(context).callFamily(tool, JSONObject()) }.exceptionOrNull() as PhoneMcpError
        assertEquals("TOO_MANY", many.code); assertTrue("No se hizo nada" in many.text!!)
        StrictHub.enable(false)
        val off = runCatching { PhoneMcp(context).callFamily(tool, JSONObject()) }.exceptionOrNull() as PhoneMcpError
        assertEquals(PhoneMcpStatus.IPC_OFF, off.status); assertTrue("Enciéndela en" in off.text!!)
    }

    private companion object {
        const val REQUEST = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"sms_threads","arguments":{}}}"""
    }
}
