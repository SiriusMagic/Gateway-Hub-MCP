package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.DatasetIntents
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.IntentRecovery
import com.zirakusa.gatewayhub.assistant.MissReason
import com.zirakusa.gatewayhub.assistant.Missed
import com.zirakusa.gatewayhub.assistant.MissedIntents
import com.zirakusa.gatewayhub.assistant.MissedLog
import com.zirakusa.gatewayhub.assistant.Recovery
import com.zirakusa.gatewayhub.assistant.RecoveryFailure
import com.zirakusa.gatewayhub.assistant.RecoveryStore
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * «Regenerar con DeepSeek», «No reconocidas» and «Guardar en reglas»: the request carries the allow-list, the answer is
 * read strictly, only allowed intents reach the dataset, and the history keeps what Lucía missed without duplicates.
 */
@RunWith(RobolectricTestRunner::class)
class IntentRecoveryTest {
    private val today = LocalDate.of(2026, 12, 3)

    private fun result(id: Int = 0, intent: String = "lucia.time_now", app: String = "lucia", canonical: String = "qué hora es",
        variants: List<String> = listOf("dime la hora porfa", "qué horas son ya"), confidence: Any = 0.92) =
        JSONObject().put("id", id).put("intent_id", intent).put("app_target", app).put("canonical_phrase", canonical)
            .put("variants", JSONArray(variants)).put("confidence", confidence)

    private fun answer(vararg results: JSONObject, extra: Boolean = false) = answerOf(
        JSONObject().put("results", JSONArray(results.toList())).apply { if (extra) put("note", "hola") }.toString())

    private fun answerOf(content: String) = JSONObject().put("choices", JSONArray().put(JSONObject().put("message",
        JSONObject().put("content", content)))).toString()

    private fun one(o: JSONObject) = IntentRecovery.parse(answer(o), listOf("me dices la horita"))[0]
    private fun failure(r: Recovery) = (r as Recovery.Failed).failure

    @Test fun theRequestCarriesThePhrasesAndTheWholeAllowList() {
        val body = JSONObject(IntentRecovery.request(listOf("me dices la horita", "sube los bajos")))
        assertEquals(DeepSeek.MODEL, body.getString("model"))
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
        val system = body.getJSONArray("messages").getJSONObject(0).getString("content")
        listOf("intent_id", "app_target", "canonical_phrase", "variants", "confidence", "none").forEach { assertTrue(it, it in system) }
        val user = body.getJSONArray("messages").getJSONObject(1).getString("content")
        assertTrue("me dices la horita" in user && "sube los bajos" in user)
        val catalog = IntentRecovery.catalog()
        assertEquals(DatasetIntents.canonical.size, catalog.length())             // every allowed intent, nothing else
        val eq = (0 until catalog.length()).map { catalog.getJSONObject(it) }.first { it.getString("intent_id") == "equalizer_set_enabled" }
        assertEquals("stone", eq.getString("app_target"))
        assertEquals("lucia", IntentRecovery.appOf("lucia.time_now"))
        assertEquals("api.deepseek.com", DeepSeek.HOST)
    }

    @Test fun aValidAnswerIsFoundWithTheAppsOwnCanonicalPhrase() {
        val r = one(result(canonical = "¿Qué hora es?", variants = listOf(" dime la hora porfa. ", "qué horas son ya", "la hora por fa"))) as Recovery.Found
        assertEquals("lucia.time_now", r.intent.intentId)
        assertEquals("lucia", r.intent.appTarget)
        assertEquals("qué hora es", r.intent.canonicalPhrase)                     // ours, not DeepSeek's spelling
        assertEquals(listOf("dime la hora porfa", "qué horas son ya", "la hora por fa"), r.intent.variants)
        assertEquals(0.92, r.intent.confidence, 0.0)
        assertEquals("me dices la horita", r.intent.said)
    }

    @Test fun theSchemaIsReadStrictly() {
        assertEquals(RecoveryFailure.FORMAT, failure(one(result().put("lang", "es"))))                 // an extra field
        assertEquals(RecoveryFailure.FORMAT, failure(one(result().apply { remove("confidence") })))     // a missing one
        assertEquals(RecoveryFailure.FORMAT, failure(one(result(variants = listOf("solo una")))))       // 2 or 3 variants
        assertEquals(RecoveryFailure.FORMAT, failure(one(result(variants = listOf("a b", "c d", "e f", "g h")))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(result(variants = listOf("dime la hora", " ")))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(result(confidence = 1.5))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(result(confidence = "alta"))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(result(intent = "x").put("intent_id", 3))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(result(id = 7))))                              // not a phrase asked
        val said = listOf("me dices la horita")
        assertEquals(RecoveryFailure.FORMAT, failure(IntentRecovery.parse(answer(result(), extra = true), said)[0]))
        assertEquals(RecoveryFailure.FORMAT, failure(IntentRecovery.parse(answerOf("no es json"), said)[0]))
        assertEquals(RecoveryFailure.FORMAT, failure(IntentRecovery.parse("{}", said)[0]))
        // Fenced JSON is still read.
        assertTrue(IntentRecovery.parse(answerOf("```json\n" + JSONObject().put("results", JSONArray().put(result())) + "\n```"), said)[0] is Recovery.Found)
    }

    @Test fun onlyAllowedIntentsOfTheirOwnAppPass() {
        assertEquals(RecoveryFailure.NOT_ALLOWED, failure(one(result(intent = "lucia.launch_rockets"))))
        assertEquals(RecoveryFailure.NOT_ALLOWED, failure(one(result(app = "stone"))))                  // the wrong app
        assertEquals(RecoveryFailure.NOT_ALLOWED, failure(one(result(canonical = "pon música"))))       // another phrase
        assertEquals(RecoveryFailure.NO_MATCH, failure(one(result(intent = "none", app = "none", canonical = "", variants = emptyList(), confidence = 0))))
        val low = one(result(confidence = 0.3)) as Recovery.Failed
        assertEquals(RecoveryFailure.NO_MATCH, low.failure)
        assertEquals("lucia.time_now", low.intent?.intentId)                                            // shown, never saved
        // Several phrases at once: each finds its own answer by id.
        val two = IntentRecovery.parse(answer(result(id = 1, intent = "equalizer_set_enabled", app = "stone", canonical = "activa el ecualizador",
            variants = listOf("prende el ecualizador", "enciende el ecualizador")), result(id = 0)), listOf("la horita", "prende el eq"))
        assertEquals("lucia.time_now", (two[0] as Recovery.Found).intent.intentId)
        assertEquals("equalizer_set_enabled", (two[1] as Recovery.Found).intent.intentId)
    }

    @Test fun savedPhrasesKeepTheCanonicalNumbersSoTheDatasetCarriesAnyValue() {
        assertEquals("ponme una alerta tras 5 minutos", IntentRecovery.alignNumbers("ponme una alerta tras 12 minutos", "pon un temporizador de 5 minutos"))
        assertEquals("sin números", IntentRecovery.alignNumbers("sin números", "qué hora es"))
        assertEquals("en", IntentRecovery.lang("set the timer please"))
        assertEquals("es", IntentRecovery.lang("ponme la hora porfa"))
        val found = one(result(intent = "lucia.timer_set", canonical = "pon un temporizador de 5 minutos",
            variants = listOf("avísame tras 12 minutos", "set an alert for 12 minutes"))) as Recovery.Found
        val phrases = IntentRecovery.phrases(found.intent.copy(said = "¿Necesito una alerta tras 12 minutos?"))
        assertEquals(listOf(
            DatasetPhrase("lucia.timer_set", "Necesito una alerta tras 5 minutos", "es", false),
            DatasetPhrase("lucia.timer_set", "avísame tras 5 minutos", "es", true),
            DatasetPhrase("lucia.timer_set", "set an alert for 5 minutes", "en", true),
        ), phrases)
        val dataset = IntentDataset.of(phrases, today).dataset
        assertEquals(dataset.phrases.toString(), 3, dataset.size)
        assertEquals("pon un temporizador de 12 minutos", dataset.match("necesito una alerta tras 12 minutos"))
        // «Ponme …» is music for the rules: that phrase can never be kept as a timer.
        assertEquals(0, IntentDataset.of(listOf(DatasetPhrase("lucia.timer_set", "ponme una alerta tras 5 minutos", "es", false)), today).dataset.size)
    }

    private class Log : MissedLog {
        val log = MissedIntents()
        override val items get() = log.items
        override fun add(said: String, reason: MissReason) { log.add(said, 1_000, reason) }
        override fun remove(said: String) { log.remove(said) }
    }

    private fun store(key: String?, log: Log, kept: MutableList<DatasetPhrase>, reply: (String) -> String) = RecoveryStore(
        key = { key }, keyPresent = { key != null }, learn = { p -> IntentDataset.of(p, today).dataset.phrases.also { kept += it }.size },
        where = { "Descargas/model/" }, missed = { log }, scope = CoroutineScope(Dispatchers.Unconfined), send = { _, body -> reply(body) },
        io = Dispatchers.Unconfined)

    @Test fun withoutAKeyNothingIsSentAndTheHistoryStays() {
        val log = Log().apply { add("me dices la horita", MissReason.NO_MATCH) }
        var sent = 0
        val s = store(null, log, mutableListOf()) { sent++; "" }
        s.recover(listOf("me dices la horita"))
        assertEquals(RecoveryFailure.NO_KEY, failure(requireNotNull(s.of("Me dices la horita"))))
        assertEquals(0, sent)
        assertEquals(1, log.items.size)
    }

    @Test fun aFoundIntentIsSavedInTheRulesAndLeavesTheHistory() {
        val log = Log().apply { add("me dices la horita", MissReason.NO_MATCH); add("tralalá", MissReason.NO_MATCH) }
        val kept = mutableListOf<DatasetPhrase>()
        var asked = ""
        val s = store("sk-test-0123456789abcdef", log, kept) { body -> asked = body; answer(result(id = 1), result(id = 0, intent = "none",
            app = "none", canonical = "", variants = emptyList(), confidence = 0)) }
        s.recover(log.items.map(Missed::said))                       // «Analizar todo con DeepSeek»: one request
        assertTrue("tralalá" in asked && "me dices la horita" in asked)
        assertFalse(s.analyzing)
        assertEquals(RecoveryFailure.NO_MATCH, failure(requireNotNull(s.of("tralalá"))))
        s.save("tralalá")                                            // nothing found: nothing to save
        assertTrue(kept.isEmpty())
        s.save("me dices la horita")
        val saved = s.of("me dices la horita") as Recovery.Saved
        assertEquals(3, saved.added)
        assertEquals("Descargas/model/", saved.where)
        assertEquals(saved, s.lastSaved)
        assertEquals(setOf("me dices la horita", "dime la hora porfa", "qué horas son ya"), kept.map { it.text }.toSet())
        assertTrue(kept.all { it.intent == "lucia.time_now" })
        assertEquals(listOf("tralalá"), log.items.map { it.said })   // the saved one left «No reconocidas»
    }

    @Test fun deepSeekFailuresAndRejectedPhrasesAreClearNotices() {
        val log = Log().apply { add("me dices la horita", MissReason.NO_MATCH) }
        val refused = store("sk-test-0123456789abcdef", log, mutableListOf()) { throw DeepSeek.Failed(DeepSeek.Failure.KEY) }
        refused.recover(listOf("me dices la horita"))
        assertEquals(RecoveryFailure.KEY, failure(requireNotNull(refused.of("me dices la horita"))))
        val broken = store("sk-test-0123456789abcdef", log, mutableListOf()) { throw IllegalStateException() }
        broken.recover(listOf("me dices la horita"))
        assertEquals(RecoveryFailure.NETWORK, failure(requireNotNull(broken.of("me dices la horita"))))
        // Phrases the rules read as another order never pass: nothing saved, the phrase stays in the history.
        val other = store("sk-test-0123456789abcdef", log, mutableListOf()) {
            answer(result(variants = listOf("pon una alarma a las 7", "abre la cámara")))
        }
        other.recover(listOf("pon una alarma a las 7"))
        other.save("pon una alarma a las 7")
        assertEquals(RecoveryFailure.REJECTED, failure(requireNotNull(other.of("pon una alarma a las 7"))))
        assertEquals(1, log.items.size)
    }

    @Test fun theHistoryHasNoExactDuplicatesAndSurvivesABrokenFile() {
        val m = MissedIntents()
        assertTrue(m.add("Ponme algo bonito", 1, MissReason.NO_MATCH))
        assertTrue(m.add("otra cosa rara", 2, MissReason.MODEL_ERROR))
        assertTrue(m.add("¡ponme algo BONITO!", 3, MissReason.MODEL_NO_ORDER))         // the same sentence: moves to the top
        assertFalse(m.add("  ¿?  ", 4, MissReason.NO_MATCH))
        assertEquals(listOf("¡ponme algo BONITO!", "otra cosa rara"), m.items.map { it.said })
        assertEquals(Missed("¡ponme algo BONITO!", 3, MissReason.MODEL_NO_ORDER, times = 2), m.items[0])
        val back = MissedIntents.fromJson(m.toJson())
        assertEquals(m.items, back.items)
        repeat(MissedIntents.MAX + 5) { m.add("frase $it rara", 10L + it, MissReason.NO_MATCH) }
        assertEquals(MissedIntents.MAX, m.items.size)
        assertTrue(m.remove("FRASE 204 RARA"))
        val broken = """{"missed":[{"said":"vale","at":5,"reason":"NO_MATCH"},{"said":"x y","at":"ayer","reason":"NO_MATCH"},
            {"said":"z w","at":6,"reason":"OTRA"},3]}"""
        assertEquals(listOf("vale"), MissedIntents.fromJson(broken).items.map { it.said })
        assertTrue(MissedIntents.fromJson("no").items.isEmpty())
    }

    @Test fun luciaRecordsWhatSheDidNotUnderstandAndAsksDeepSeekFromTheChat() {
        val log = Log()
        val state = AssistantState(Brain(FakeHands()))
        state.missed = log
        state.send("tralalá la tetera verde", byVoice = false)
        state.send("qué hora es", byVoice = false)
        state.send("Tralalá, la tetera verde", byVoice = false)
        assertEquals(Say.NOT_UNDERSTOOD, state.last?.reply?.say)
        assertEquals(1, log.items.size)                                          // understood orders are not recorded
        assertEquals(2, log.items[0].times)
        assertEquals(MissReason.NO_MATCH, log.items[0].reason)

        val kept = mutableListOf<DatasetPhrase>()
        val recovery = store("sk-test-0123456789abcdef", log, kept) { answer(result()) }
        state.recovery = recovery
        val turn = requireNotNull(state.last)
        state.deepSeek(turn)
        state.deepSeek(turn)                                                     // one card per turn
        assertEquals(listOf(turn), state.deepSeekTurns)
        assertTrue(recovery.of(turn.said) is Recovery.Found)
        state.newChat()
        assertTrue(state.deepSeekTurns.isEmpty())
        assertNull(state.last)
    }
}
