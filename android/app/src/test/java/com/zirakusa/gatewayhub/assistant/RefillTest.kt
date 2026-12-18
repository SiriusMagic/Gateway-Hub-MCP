package com.zirakusa.gatewayhub.assistant

import org.junit.Assert.assertNotNull

import android.app.job.JobScheduler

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
import com.zirakusa.gatewayhub.assistant.refill.DatasetCounts
import com.zirakusa.gatewayhub.assistant.refill.FailureCounts
import com.zirakusa.gatewayhub.assistant.refill.RefillNow
import com.zirakusa.gatewayhub.assistant.refill.RefillStats
import com.zirakusa.gatewayhub.assistant.refill.RefillStatus
import com.zirakusa.gatewayhub.assistant.refill.RefillStep
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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

    @Test fun activeFillingAndTheAnalytics() {
        // Off, on and waiting for a charge, or filling now; a step left behind by a killed job is not «rellenando».
        assertEquals(RefillNow.RUNNING, RefillStatus.now(false, RefillStep.SONGS, at, at))     // «Empezar ahora» with the switch off
        assertEquals(RefillNow.OFF, RefillStatus.now(false, null, at, at))
        assertEquals(RefillNow.OFF, RefillStatus.now(false, RefillStep.SONGS, at, at + RefillStatus.STALE_MS + 1))
        assertTrue(RefillStatus.canStart(RefillNow.OFF))
        assertTrue(RefillStatus.canStart(RefillNow.WAITING))
        assertFalse(RefillStatus.canStart(RefillNow.RUNNING))
        assertEquals(RefillNow.WAITING, RefillStatus.now(true, null, at, at))
        assertEquals(RefillNow.RUNNING, RefillStatus.now(true, RefillStep.ORDERS, at, at + 60_000))
        assertEquals(RefillNow.WAITING, RefillStatus.now(true, RefillStep.ORDERS, at, at + RefillStatus.STALE_MS + 1))
        assertEquals(4, RefillStatus.apiUsed("2026-12-03", "2026-12-03", 4))
        assertEquals(0, RefillStatus.apiUsed("2026-12-04", "2026-12-03", 4))
        // Every charge added up; only the last seven as bars.
        var stats = RefillStats()
        repeat(9) { i -> stats = stats.plus(RefillReport(at + i, transcribed = 1, lyrics = i, learned = 1, stopped = i == 8)) }
        assertEquals(9, stats.charges); assertEquals(9, stats.transcribed); assertEquals(36, stats.lyrics); assertEquals(1, stats.stopped)
        assertEquals(RefillStats.RECENT, stats.recent.size); assertEquals(listOf(4, 5, 6, 7, 8, 9, 10), stats.bars); assertEquals(10, stats.top)
        assertEquals(stats, RefillStats.fromJson(stats.toJson()))
        assertEquals(RefillStats(), RefillStats.fromJson("no")); assertEquals(1, RefillStats().top)
        // The failure history and the dataset in numbers.
        val log = FailureLog().add(Failure(FailureKind.ORDER, "a", "", "NO_MATCH", at)).add(Failure(FailureKind.ORDER, "b", "", "NO_MATCH", at))
            .add(Failure(FailureKind.MCP, "x/y", "x", "UNKNOWN_TOOL", at)).let { it.mark(it.items.last().key, FailureState.LEARNED) }
        assertEquals(FailureCounts(pending = 2, learned = 1, newFunctions = 0, gaveUp = 0), FailureCounts.of(log))
        val d = DatasetCounts.of(listOf(Triple("lucia.time", "es", true), Triple("lucia.time", "en", true), Triple("weather_now", "es", false)))
        assertEquals(DatasetCounts(intents = 2, phrases = 3, generated = 2, languages = listOf("es" to 2, "en" to 1)), d)
    }

    @Test fun cardShowsWhetherItIsFillingNow() {
        val context = RuntimeEnvironment.getApplication()
        RefillStore.set(context, on = true, mode = RefillMode.LIMITED_API)
        RefillStore.saveReport(context, RefillReport(System.currentTimeMillis() - 7_200_000, transcribed = 1, lyrics = 3, genres = 2))
        RefillStore.saveReport(context, RefillReport(System.currentTimeMillis() - 3_600_000, lyrics = 6, genres = 9, learned = 2, stopped = true))
        compose.setContent { HubTheme { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            RefillCard(DatasetCounts(intents = 157, phrases = 851, generated = 851, languages = listOf("es" to 527, "en" to 324)))
        } } }
        compose.onNodeWithText("Activo: rellena en la próxima carga").assertExists()
        // The job writes its step: the card shows it at once, with the moving bar.
        RefillStore.setStep(context, RefillStep.SONGS)
        compose.onNodeWithText("Rellenando ahora: letras y etiquetas de Stone").assertExists()
        compose.onNodeWithText("Analítica").assertExists()
        compose.onNodeWithText("Cargas").assertExists()
        compose.onNodeWithText("Consultas a la API hoy: 0 de ${Refill.API_PER_DAY}").assertExists()
        compose.onNodeWithText("Dataset · frases: 851 · intenciones: 157 · escritas por IA: 851 · es: 527 · en: 324").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Últimas cargas: 6, 17").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/settings-refill-now.png")
        RefillStore.setStep(context, null)
        compose.onNodeWithText("Activo: rellena en la próxima carga").assertExists()
        assertEquals(2, RefillStore.stats(context).charges)
        RefillStore.set(context, on = false)
        compose.onNodeWithText("Apagado").assertExists()
    }

    @Test fun startNowWorksChargingOrNot() {
        val context = RuntimeEnvironment.getApplication()
        RefillStore.set(context, on = false)
        compose.setContent { HubTheme { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { RefillCard() } } }
        compose.onNodeWithText("Apagado").assertExists()
        compose.onNodeWithText("Empezar ahora").performClick()
        compose.onNodeWithText("Empieza en unos segundos, con o sin cargador.").assertExists()
        val job = context.getSystemService(JobScheduler::class.java).getPendingJob(RefillStore.NOW_ID)
        assertNotNull(job)
        assertFalse(job!!.isRequireCharging)                                  // no charger needed
        assertTrue(job.extras.getBoolean(RefillStore.NOW))
        assertFalse(RefillStore.startNow(context))                            // already asked: not doubled
        compose.onRoot().captureRoboImage("build/screenshots/settings-refill-start.png")
        // While it runs the button goes away; after, it comes back.
        RefillStore.setStep(context, RefillStep.RECORDINGS)
        compose.onNodeWithText("Rellenando ahora: transcripciones de Grabadora", substring = true).assertExists()
        compose.onNodeWithText("Empezar ahora").assertDoesNotExist()
        RefillStore.setStep(context, null)
        compose.onNodeWithText("Empezar ahora").assertExists()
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
        compose.onNodeWithText("Claude").performClick()
        assertEquals(ApiProvider.CLAUDE, RefillStore.provider(context))
        compose.onNodeWithText("Clave de Claude (Anthropic)").assertExists()
        assertFalse(RefillStore.saveClaude(context, "sk-123"))
        compose.onRoot().captureRoboImage("build/screenshots/settings-refill-claude.png")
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
