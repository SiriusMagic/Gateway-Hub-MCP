package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.refill.CustomApi
import com.zirakusa.gatewayhub.assistant.refill.ApiProvider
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
        val limited = RefillMode.LIMITED_API
        assertEquals(Refill.API_PER_DAY, Refill.apiLeft(limited, "2026-12-03", null, 0))
        assertEquals(3, Refill.apiLeft(limited, "2026-12-03", "2026-12-03", Refill.API_PER_DAY - 3))
        assertEquals(0, Refill.apiLeft(limited, "2026-12-03", "2026-12-03", 99))
        assertEquals(Refill.API_PER_DAY, Refill.apiLeft(limited, "2026-12-04", "2026-12-03", 99))   // a new day starts again
        // «Ilimitado (API)»: the person's big model or own server, no daily cap; same reach as the local mode.
        assertEquals(Int.MAX_VALUE, Refill.apiLeft(RefillMode.UNLIMITED_API, "2026-12-03", "2026-12-03", 10_000))
        assertEquals(Refill.limits(RefillMode.UNLIMITED_LOCAL), Refill.limits(RefillMode.UNLIMITED_API))
        assertTrue(RefillMode.UNLIMITED_API.usesApi && RefillMode.LIMITED_API.usesApi && !RefillMode.UNLIMITED_LOCAL.usesApi)
    }

    @Test fun ownServer() {
        assertEquals("https://ia.example.com/v1/chat/completions", CustomApi.endpoint(" https://ia.example.com/v1/ "))
        assertEquals("https://ia.example.com:8443/chat/completions", CustomApi.endpoint("https://ia.example.com:8443"))
        assertEquals("https://openrouter.ai/api/v1/chat/completions", CustomApi.endpoint("https://openrouter.ai/api/v1/chat/completions"))
        assertNull(CustomApi.endpoint("http://192.168.1.10:11434/v1"))          // only https: the key never travels in clear
        assertNull(CustomApi.endpoint("https://user:pw@ia.example.com/v1"))
        assertNull(CustomApi.endpoint("https://ia.example.com/v1?x=1"))
        assertNull(CustomApi.endpoint("https://..example.com"))
        assertNull(CustomApi.endpoint("ftp://ia.example.com"))
        assertNull(CustomApi.endpoint("https://" + "a".repeat(300) + ".com"))
        assertTrue(CustomApi.validModel("llama3.1:70b")); assertTrue(CustomApi.validModel("meta-llama/Llama-3.3-70B-Instruct"))
        assertFalse(CustomApi.validModel("")); assertFalse(CustomApi.validModel("dos palabras"))
        val body = CustomApi.withModel(IntentRecovery.request("pon música"), "qwen2.5:32b")
        assertEquals("qwen2.5:32b", org.json.JSONObject(body).getString("model"))
        assertEquals("json_object", org.json.JSONObject(body).getJSONObject("response_format").getString("type"))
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
        compose.setContent { HubTheme { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { RefillCard() } } }
        compose.onNodeWithText("Limitado (tu API)").assertExists()
        compose.onNodeWithText("Ilimitado (local)").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-refill.png")
        compose.onNodeWithText("Ilimitado (API)").performClick()
        assertEquals(RefillMode.UNLIMITED_API, RefillStore.mode(context))
        compose.onNodeWithText("Servidor propio").performClick()
        assertEquals(ApiProvider.CUSTOM, RefillStore.provider(context))
        assertFalse(RefillStore.saveCustom(context, "http://ia.example.com/v1", "llama3", null))
        assertTrue(RefillStore.saveCustom(context, "https://ia.example.com/v1", "llama3.1:70b", null))
        assertEquals("https://ia.example.com/v1/chat/completions", RefillStore.api(context)?.first)
        compose.onNodeWithText("Guardar servidor").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-refill-server.png")
        compose.onNodeWithText("DeepSeek").performClick()
        compose.onNodeWithText("Historial de fallos").performScrollTo().performClick()
        compose.onNodeWithText("«pon música en la tele»").assertExists()
        compose.onNodeWithText("stone/play_on_tv").assertExists()
        compose.onNodeWithText("Borrar historial").performClick()
        compose.onNodeWithText("Sin fallos guardados.").assertExists()
        assertTrue(RefillStore.failures(context).items.isEmpty())
        RefillStore.set(context, on = false)
    }
}
