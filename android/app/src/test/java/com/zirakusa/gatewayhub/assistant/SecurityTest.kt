package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.assistant.security.AccessEntry
import com.zirakusa.gatewayhub.assistant.security.AccessLogs
import com.zirakusa.gatewayhub.assistant.security.AccessStats
import com.zirakusa.gatewayhub.assistant.security.AppAudit
import com.zirakusa.gatewayhub.assistant.security.AppFacts
import com.zirakusa.gatewayhub.assistant.security.Channel
import com.zirakusa.gatewayhub.assistant.security.OpenComponent
import com.zirakusa.gatewayhub.assistant.security.Protocols
import com.zirakusa.gatewayhub.assistant.security.SecurityCheck
import com.zirakusa.gatewayhub.assistant.security.Sensitive
import com.zirakusa.gatewayhub.assistant.security.Exposure
import com.zirakusa.gatewayhub.assistant.security.PortScanner
import com.zirakusa.gatewayhub.assistant.security.Ports
import com.zirakusa.gatewayhub.assistant.security.Risk
import com.zirakusa.gatewayhub.assistant.security.SecurityScreen
import com.zirakusa.gatewayhub.assistant.security.SecuritySource
import com.zirakusa.gatewayhub.ui.HubTheme
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Arka › MCP › «Puertos y accesos»: open ports and how exposed they are, and the family's access history. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class SecurityTest {
    @get:Rule val compose = createComposeRule()
    private val now = 1_795_000_000_000L

    @Test fun portRisks() {
        val found = Ports.findings(phone = listOf(8765, 5555, 40123), network = listOf(5555, 8765))
        assertEquals(listOf(5555, 8765, 40123), found.map { it.port }.sorted())
        assertEquals(Risk.HIGH, found.first { it.port == 8765 }.risk)        // ours, open to the Wi‑Fi: never
        assertEquals(Risk.HIGH, found.first { it.port == 5555 }.risk)        // ADB over Wi‑Fi
        assertEquals(Risk.WATCH, found.first { it.port == 40123 }.risk)      // someone else's, phone only
        assertEquals(Risk.OK, Ports.findings(listOf(8765), emptyList()).single().risk)   // Stone on 127.0.0.1: as it should be
        assertEquals(Risk.HIGH, found.first().risk)                           // the worst first
        assertEquals(Risk.WATCH, Ports.findings(listOf(3000), listOf(3000)).single().risk)
    }

    @Test fun scannerSeesAnOpenLoopbackPortAndNotAClosedOne() = runBlocking {
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { server ->
            val closed = ServerSocket(0).let { s -> s.localPort.also { s.close() } }
            val found = PortScanner(timeoutMs = 300).scan(listOf(server.localPort, closed))
            assertEquals(listOf(server.localPort), found.map { it.port })
            assertEquals(Exposure.PHONE_ONLY, found.single().exposure)   // bound to 127.0.0.1: the network can't reach it
        }
    }

    /** 56998 on a real phone: the scanner's own connection, not another app. */
    @Test fun aConnectionToItselfIsNotAnOpenPort() {
        val loopback = InetAddress.getLoopbackAddress()
        Socket().use { s ->
            s.bind(InetSocketAddress(loopback, 0))
            s.connect(InetSocketAddress(loopback, s.localPort), 1_000)              // nobody listens there, and it connects
            assertTrue(s.isConnected); assertTrue(PortScanner.toItself(s))
        }
        ServerSocket(0, 5, loopback).use { server -> Socket(loopback, server.localPort).use { assertFalse(PortScanner.toItself(it)) } }
        // Two of its connections that met: neither port is open; the one next to them is.
        fun pair(local: Int, remote: Int) = PortScanner.Pair(local, remote)
        assertEquals(listOf(8080), PortScanner.answered(listOf(pair(40001, 40002), pair(40002, 40001), pair(40003, 8080))))
    }

    @Test fun aPortThatClosesBeforeTheSecondLookIsNotShown() = runBlocking {
        val gone = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { stays ->
            var looked = 0
            val found = PortScanner(timeoutMs = 300, bannerMs = 50, settle = { looked++; gone.close() }).scan(listOf(gone.localPort, stays.localPort))
            assertEquals(1, looked); assertEquals(listOf(stays.localPort), found.map { it.port })
        }
    }

    /** «Todo en orden» only when nothing on the list says «Revisar» or «Peligro». */
    @Test fun theSummaryAgreesWithTheList() {
        for (ports in listOf(emptyList(), Ports.findings(listOf(56998), emptyList()), Ports.findings(listOf(8080), emptyList()), Ports.findings(listOf(5555, 56998), listOf(5555)))) {
            val check = SecurityCheck.of(ports, emptyList(), null)
            assertEquals(ports.count { it.risk != Risk.OK }, check.toReview); assertEquals(ports.all { it.risk == Risk.OK }, check.ok)
        }
        val refused = (1..3).map { AccessEntry("SMS", now - it * 1000L, "com.example.spy", 403, "tools/list") }
        SecurityCheck.of(emptyList(), emptyList(), AccessStats.of(refused, now)).let { assertFalse(it.ok); assertEquals(1, it.toReview) }
    }

    @Test fun anUnknownPortIsSaidAsItIs() {
        val source = SecuritySource({ _, _ -> Ports.findings(listOf(56998), emptyList()) }, { emptyList() }, { now })
        compose.setContent { HubTheme { SecurityScreen(source) } }
        compose.waitForIdle()
        compose.onNodeWithText("Hay cosas que revisar.").assertExists(); compose.onNodeWithText("Todo en orden.").assertDoesNotExist()
        compose.onNodeWithText("Puertos abiertos: 1 · a la red: 0 · apps: 0 · por revisar: 1").assertExists()
        compose.onNodeWithText("De otra app o del sistema. Android no permite saber cuál.").assertExists()
        compose.onNodeWithText("Revisar").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/mcp-security-unknown.png")
    }

    @Test fun protocolsFromTheGreeting() {
        assertEquals("SSH", Protocols.identify("SSH-2.0-OpenSSH_9.6\r\n".toByteArray()))
        assertEquals("FTP", Protocols.identify("220 ProFTPD Server ready\r\n".toByteArray()))
        assertEquals("VNC", Protocols.identify("RFB 003.008\n".toByteArray()))
        assertEquals("Telnet", Protocols.identify(byteArrayOf(0xFF.toByte(), 0xFD.toByte(), 0x18)))
        assertEquals("IMAP", Protocols.identify("* OK ready".toByteArray()))
        assertNull(Protocols.identify(ByteArray(0))); assertNull(Protocols.identify("hola".toByteArray()))
        assertEquals("HTTP · JSON-RPC (MCP)", Ports.findings(listOf(8765), emptyList()).single().protocol)
        // An unknown port that greets as SSH, open to the Wi‑Fi: a remote shell, whatever its number.
        val ssh = Ports.findings(listOf(40022), listOf(40022), mapOf(40022 to "SSH")).single()
        assertEquals("SSH", ssh.protocol); assertEquals(Risk.HIGH, ssh.risk)
        assertEquals(Risk.WATCH, Ports.findings(listOf(40022), emptyList(), mapOf(40022 to "SSH")).single().risk)
    }

    @Test fun scannerHearsTheProtocolWithoutSendingAnything() = runBlocking {
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { server ->
            val greeter = Thread {
                repeat(3) { runCatching { server.accept().use { c -> c.getOutputStream().write("SSH-2.0-Test\r\n".toByteArray()); c.getOutputStream().flush(); Thread.sleep(200) } } }
            }.apply { isDaemon = true; start() }
            val found = PortScanner(timeoutMs = 300, bannerMs = 1_000).scan(listOf(server.localPort)).single()
            assertEquals("SSH", found.heard)
            greeter.join(3_000)
        }
    }

    private fun app(label: String, pkg: String, vararg change: (AppFacts) -> AppFacts) = change.fold(AppFacts(label, pkg, sameDeveloper = true,
        internet = true, cleartext = false, debuggable = false, allowBackup = false, sensitive = emptySet(), openComponents = emptyList(),
        hubLink = true, summary = false, ipc = false, ports = AppAudit.portsOf(pkg))) { f, c -> c(f) }

    @Test fun eachAppItsWaysInAndWhatToLookAt() {
        val notas = app("Notas", "com.zirakusa.notas", { it.copy(summary = true) })
        val stone = app("Stone Video", "com.zirakusa.stone.video", { it.copy(ipc = true, ports = listOf(8766), sensitive = setOf(Sensitive.MICROPHONE)) })
        val odd = app("Rara", "com.example.rara", { it.copy(sameDeveloper = false, cleartext = true, allowBackup = true,
            openComponents = listOf(OpenComponent(OpenComponent.Kind.PROVIDER, ".Data"), OpenComponent(OpenComponent.Kind.ACTIVITY, ".Share"))) })
        val scan = Ports.findings(listOf(8766), listOf(8766))
        val reports = AppAudit.reports(listOf(notas, stone, odd), scan)
        assertEquals(listOf("Rara", "Stone Video", "Notas"), reports.map { it.facts.label })     // the riskiest first
        assertEquals(Risk.OK, reports.last().risk)
        assertEquals(listOf(Channel.HUB_LINK, Channel.SUMMARY), reports.last().channels.map { it.first })
        val s = reports[1]
        // No app has a link on the internet any more: IPC on is the signed channel with Arka, not a way in from outside.
        assertEquals(listOf(Channel.LOCAL_PORT, Channel.HUB_LINK), s.channels.map { it.first })
        assertEquals("127.0.0.1:8766", s.channels[0].second)
        assertEquals(listOf("PORT_ON_NETWORK"), s.issues.map { it.code }); assertEquals(Risk.HIGH, s.risk)
        val r = reports.first()
        assertEquals(listOf("OTHER_SIGNATURE", "CLEARTEXT", "BACKUP", "OPEN_PROVIDER", "OPEN_COMPONENT"), r.issues.map { it.code })
        assertEquals(Risk.OK, r.issues.last().risk)                                          // an open share screen is usual
        // An old Stone Video on 127.0.0.1 only and its link off: nothing to look at.
        assertEquals(Risk.OK, AppAudit.report(app("Stone Video", "com.zirakusa.stone.video", { it.copy(ports = listOf(8766)) }), Ports.findings(listOf(8766), emptyList())).risk)
        // Stone 1.8.0 and Stone Video 0.8.0 have no port: only their signed link.
        assertEquals(listOf(Channel.HUB_LINK), AppAudit.report(app("Stone", "com.zirakusa.stone"), scan).channels.map { it.first })
        assertTrue(AppAudit.portsOf("com.zirakusa.stone.video").isEmpty())
        assertEquals(setOf(Sensitive.CAMERA, Sensitive.SMS), Sensitive.of(listOf("android.permission.CAMERA", "android.permission.SEND_SMS", "x")))
        val check = SecurityCheck.of(scan, reports, null)
        assertFalse(check.ok); assertEquals(1, check.network); assertEquals(2, check.appsToWatch)
        assertTrue(SecurityCheck.of(emptyList(), listOf(AppAudit.report(notas, null)), null).ok)
    }

    @Test fun accessLogsAndSuspects() {
        val json = """{"v":1,"log":[
            {"at":${now - 1000},"via":"relay","from":"203.0.113.9","status":401,"what":"tools/list"},
            {"at":${now - 2000},"via":"relay","from":"203.0.113.9","status":401,"what":"tools/list"},
            {"at":${now - 3000},"via":"relay","from":"203.0.113.9","status":429,"what":""},
            {"at":${now - 4000},"via":"relay","from":"198.51.100.7","status":200,"what":"tools/call rec_list"},
            {"at":${now - 5000},"via":"phone","from":"local","status":403,"what":"tools/list"},
            {"at":0,"via":"relay","from":"x","status":401},
            {"at":${now - 6000},"via":"relay","from":"<script>","status":401,"what":"x"}
        ]}"""
        val entries = AccessLogs.parse("Grabadora", json)
        assertEquals(6, entries.size)                                   // the one without a time is dropped
        assertEquals("?", entries.last().from)                          // only names and addresses are shown
        val stats = AccessStats.of(entries, now)
        assertEquals(5, stats.refused); assertEquals(5, stats.refusedToday)
        assertEquals(listOf("203.0.113.9" to 3), stats.suspects)
        assertTrue(stats.alarm)
        assertEquals("HUB_ONLY", entries.first { it.from == "local" }.reason)
        assertTrue(AccessLogs.parse("X", "no").isEmpty())
        assertFalse(AccessStats.of(entries.filter { !it.refused }, now).alarm)
    }

    /** What the person saw: Arka listing every app; SMS (switch on) said 200, the others (switch off) 403. No alarm. */
    @Test fun arkaMeetingSwitchesOffIsNoIntrusion() {
        val arka = "com.zirakusa.gatewayhub"
        val entries = listOf("Notas", "Reloj", "Filem", "Teléfono", "Clima", "Luma").flatMap { app ->
            (1..3).map { AccessEntry(app, now - it * 60_000L, arka, 403, "tools/list") }
        } + AccessEntry("SMS", now - 60_000, arka, 200, "tools/list")
        val stats = AccessStats.of(entries, now)
        assertEquals(0, stats.refused); assertTrue(stats.suspects.isEmpty()); assertFalse(stats.alarm)
        assertTrue(entries.first().switchOff); assertEquals("IPC_OFF", entries.first().reason)
        // Any other package turned away still counts, and three refusals raise the alarm.
        val other = (1..3).map { AccessEntry("SMS", now - it * 1000L, "com.example.spy", 403, "tools/call sms_list") }
        val alarm = AccessStats.of(entries + other, now)
        assertEquals(listOf("com.example.spy" to 3), alarm.suspects); assertTrue(alarm.alarm)
        assertFalse(other.first().switchOff); assertEquals("HUB_ONLY", other.first().reason)
    }

    @Test fun screen() {
        val entries = listOf(
            AccessEntry("Grabadora", now - 60_000, "203.0.113.9", 401, "tools/list"),
            AccessEntry("Grabadora", now - 120_000, "203.0.113.9", 401, "tools/list"),
            AccessEntry("Grabadora", now - 180_000, "203.0.113.9", 401, "tools/list"),
            AccessEntry("Notas", now - 240_000, "198.51.100.7", 200, "tools/call notes_list"),
            AccessEntry("Stone", now - 300_000, "local", 403, "tools/list"),
        )
        val apps = listOf(app("Grabadora", "com.zirakusa.grabadora", { it.copy(ipc = true, sensitive = setOf(Sensitive.MICROPHONE)) }),
            app("Stone", "com.zirakusa.stone"))
        val source = SecuritySource({ _, progress -> progress(1f); Ports.findings(listOf(8765, 5555), listOf(5555)) }, { entries }, { now }, { apps })
        compose.setContent { HubTheme { SecurityScreen(source) } }
        compose.waitForIdle()
        compose.onNodeWithText("Hay cosas que revisar.").assertExists()
        compose.onNodeWithText("Protocolo habitual: ADB").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/mcp-security.png")
        // Further down: each app and its ways in, then who tried to get in.
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("com.zirakusa.grabadora"))
        compose.onAllNodesWithText("Canal con Arka", substring = true).onFirst().assertExists()          // its signed channel
        compose.onNodeWithText("Modo MCP", substring = true).assertDoesNotExist()                       // no app on the internet
        compose.onNodeWithText("relay", substring = true, ignoreCase = true).assertDoesNotExist()
        list.performScrollToNode(hasText("Alguien intenta entrar sin permiso."))
        compose.onNodeWithText("Alguien intenta entrar sin permiso.").assertExists()
        compose.onNodeWithText("203.0.113.9 · rechazos: 3").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/mcp-security-access.png")
    }
}
