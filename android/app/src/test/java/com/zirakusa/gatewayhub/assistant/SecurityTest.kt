package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.assistant.security.AccessEntry
import com.zirakusa.gatewayhub.assistant.security.AccessLogs
import com.zirakusa.gatewayhub.assistant.security.AccessStats
import com.zirakusa.gatewayhub.assistant.security.AccessVia
import com.zirakusa.gatewayhub.assistant.security.Exposure
import com.zirakusa.gatewayhub.assistant.security.PortScanner
import com.zirakusa.gatewayhub.assistant.security.Ports
import com.zirakusa.gatewayhub.assistant.security.Risk
import com.zirakusa.gatewayhub.assistant.security.SecurityScreen
import com.zirakusa.gatewayhub.assistant.security.SecuritySource
import com.zirakusa.gatewayhub.ui.HubTheme
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals("?", entries.last().from)                          // only addresses are shown
        val stats = AccessStats.of(entries, now)
        assertEquals(5, stats.refused); assertEquals(5, stats.refusedToday)
        assertEquals(listOf("203.0.113.9" to 3), stats.suspects)
        assertTrue(stats.alarm)
        assertEquals("HUB_ONLY", entries.first { it.via == AccessVia.PHONE }.reason)
        assertTrue(AccessLogs.parse("X", "no").isEmpty())
        assertFalse(AccessStats.of(entries.filter { !it.refused }, now).alarm)
    }

    @Test fun screen() {
        val entries = listOf(
            AccessEntry("Grabadora", now - 60_000, AccessVia.RELAY, "203.0.113.9", 401, "tools/list"),
            AccessEntry("Grabadora", now - 120_000, AccessVia.RELAY, "203.0.113.9", 401, "tools/list"),
            AccessEntry("Grabadora", now - 180_000, AccessVia.RELAY, "203.0.113.9", 401, "tools/list"),
            AccessEntry("Notas", now - 240_000, AccessVia.RELAY, "198.51.100.7", 200, "tools/call notes_list"),
            AccessEntry("Stone", now - 300_000, AccessVia.PHONE, "local", 403, "tools/list"),
        )
        val source = SecuritySource({ _, progress -> progress(1f); Ports.findings(listOf(8765, 5555), listOf(5555)) }, { entries }, { now })
        compose.setContent { HubTheme { SecurityScreen(source) } }
        compose.waitForIdle()
        compose.onNodeWithText("Alguien intenta entrar sin permiso.").assertExists()
        compose.onNodeWithText("203.0.113.9 · rechazos: 3").assertExists()
        compose.onNodeWithText("ADB por Wi‑Fi (depuración)").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/mcp-security.png")
    }
}
