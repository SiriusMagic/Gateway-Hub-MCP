package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.refill.Failure
import com.zirakusa.gatewayhub.assistant.refill.FailureKind
import com.zirakusa.gatewayhub.assistant.refill.FailureLog
import com.zirakusa.gatewayhub.assistant.refill.FailureState
import com.zirakusa.gatewayhub.assistant.refill.NewFunction
import com.zirakusa.gatewayhub.assistant.refill.Refill
import com.zirakusa.gatewayhub.assistant.refill.RefillMode
import com.zirakusa.gatewayhub.assistant.refill.RefillReport
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.assistant.refill.RefillCard
import com.zirakusa.gatewayhub.assistant.refill.RefillStore
import com.zirakusa.gatewayhub.ui.HubTheme
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Rellenado»: limits, the failure history, «.newfuncion» files and its card in Ajustes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class RefillTest {
    @get:Rule val compose = createComposeRule()
    private val zone = ZoneId.of("America/Guayaquil")
    private val at = 1_795_000_000_000L

    @Test fun limitsAndTheDailyApiBudget() {
        assertTrue(Refill.limits(RefillMode.LIMITED_API).orders < Refill.limits(RefillMode.UNLIMITED_LOCAL).orders)
        assertTrue(Refill.limits(RefillMode.LIMITED_API).songs < Refill.limits(RefillMode.UNLIMITED_LOCAL).songs)
        assertEquals(Refill.API_PER_DAY, Refill.apiLeft("2026-12-03", null, 0))
        assertEquals(3, Refill.apiLeft("2026-12-03", "2026-12-03", Refill.API_PER_DAY - 3))
        assertEquals(0, Refill.apiLeft("2026-12-03", "2026-12-03", 99))
        assertEquals(Refill.API_PER_DAY, Refill.apiLeft("2026-12-04", "2026-12-03", 99))   // a new day starts again
    }

    @Test fun historyHasNoDuplicatesAndGivesUp() {
        val f = Failure(FailureKind.ORDER, "Pon música en la tele", "", "NO_MATCH", at)
        var log = FailureLog().add(f).add(f.copy(subject = "pon musica en la tele!", at = at + 1))
        assertEquals(1, log.items.size); assertEquals(2, log.items[0].times); assertEquals(at + 1, log.items[0].at)
        log = log.add(Failure(FailureKind.MCP, "stone/play_on_tv", "stone", "UNKNOWN_TOOL", at + 2))
        assertEquals("stone/play_on_tv", log.items[0].subject)   // newest on top
        repeat(Refill.MAX_TRIES) { log = log.tried(f.key) }
        assertEquals(FailureState.GAVE_UP, log.items.first { it.kind == FailureKind.ORDER }.state)
        assertTrue(log.pending(FailureKind.ORDER).isEmpty())
        log = log.mark(log.items[0].key, FailureState.NEW_FUNCTION, "model/stone-play_on_tv.newfuncion")
        val back = FailureLog.fromJson(log.toJson())
        assertEquals(log.items, back.items)
        assertTrue(FailureLog.fromJson("{basura").items.isEmpty())
        assertTrue(FailureLog.fromJson("""{"failures":[{"kind":"NADA","subject":"x"},{"kind":"MCP","subject":" "}]}""").items.isEmpty())
        assertTrue(log.clear().items.isEmpty())
    }

    @Test fun whatCountsAsANewFunction() {
        assertTrue(Failure(FailureKind.ORDER, "x", "", "NO_MATCH", at).missingFunction)
        assertTrue(Failure(FailureKind.MCP, "stone/x", "stone", "UNKNOWN_TOOL", at).missingFunction)
        assertFalse(Failure(FailureKind.MCP, "stone/play", "stone", "STONE_CLOSED", at).missingFunction)
        assertFalse(Failure(FailureKind.REFILL, "stone/metadata_fetch_lyrics", "stone", "NETWORK", at).missingFunction)
    }

    @Test fun newFunctionFile() {
        val f = Failure(FailureKind.ORDER, "¿Pon música en la tele?", "", "NO_MATCH", at, times = 3)
        assertEquals("pon-musica-en-la-tele.newfuncion", NewFunction.fileName(f))
        assertEquals("stone-play_on_tv.newfuncion", NewFunction.fileName(Failure(FailureKind.MCP, "stone/play_on_tv", "stone", "UNKNOWN_TOOL", at)))
        assertEquals("funcion.newfuncion", NewFunction.fileName(f.copy(subject = "¿¡!?")))
        assertTrue(NewFunction.fileName(f.copy(subject = "a".repeat(300))).length <= 60 + NewFunction.EXT.length)
        val text = NewFunction.text(f, "Quiere enviar el audio a un televisor.", zone)
        assertTrue(text.contains("«¿Pon música en la tele?»")); assertTrue(text.contains("Veces: 3"))
        assertTrue(text.contains("Pista del modelo")); assertTrue(text.contains("MCP-MAPA.md")); assertTrue(text.contains("AllToolsTest"))
        assertFalse(NewFunction.text(f, null, zone).contains("Pista"))
    }

    @Test fun reportRoundTrip() {
        val r = RefillReport(at, transcribed = 2, lyrics = 5, genres = 7, learned = 1, newFunctions = 1, failed = 0, stopped = true)
        assertEquals(r, RefillReport.fromJson(r.toJson()))
        assertNull(RefillReport.fromJson("no"))
    }

    @Test fun cardInSettings() {
        val context = RuntimeEnvironment.getApplication()
        RefillStore.set(context, on = true, mode = RefillMode.LIMITED_API)
        RefillStore.saveReport(context, RefillReport(System.currentTimeMillis() - 3_600_000, transcribed = 2, lyrics = 6, genres = 9, learned = 1, newFunctions = 1))
        RefillStore.fail(context, FailureKind.MCP, "stone/play_on_tv", "stone", "UNKNOWN_TOOL")
        RefillStore.fail(context, FailureKind.ORDER, "pon música en la tele", "", "NO_MATCH")
        compose.setContent { HubTheme { Column(Modifier.padding(16.dp)) { RefillCard() } } }
        compose.onNodeWithText("Limitado (tu API)").assertExists()
        compose.onNodeWithText("Ilimitado (local)").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-refill.png")
        compose.onNodeWithText("Historial de fallos").performClick()
        compose.onNodeWithText("«pon música en la tele»").assertExists()
        compose.onNodeWithText("stone/play_on_tv").assertExists()
        compose.onNodeWithText("Borrar historial").performClick()
        compose.onNodeWithText("Sin fallos guardados.").assertExists()
        assertTrue(RefillStore.failures(context).items.isEmpty())
        RefillStore.set(context, on = false)
    }
}
