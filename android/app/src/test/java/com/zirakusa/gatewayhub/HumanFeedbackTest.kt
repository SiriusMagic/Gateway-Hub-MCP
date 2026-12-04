package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.HumanRules
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.LearnedControls
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.MissReason
import com.zirakusa.gatewayhub.assistant.MissedIntents
import com.zirakusa.gatewayhub.assistant.MissedLog
import com.zirakusa.gatewayhub.assistant.Recovery
import com.zirakusa.gatewayhub.assistant.RecoveryFailure
import com.zirakusa.gatewayhub.assistant.RecoveryStore
import com.zirakusa.gatewayhub.assistant.SaveOutcome
import com.zirakusa.gatewayhub.assistant.ToolChoices
import com.zirakusa.gatewayhub.assistant.TurnSource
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
 * «Refuerzo humano» in «No reconocidas / Pendientes»: approving a proposal the strict validator refused, choosing the
 * tool for any phrase, the verified rule in `learned_intents.lucia` (`source = "human_feedback"`, `human_verified`), its
 * priority over everything else and its line in the analytics.
 */
@RunWith(RobolectricTestRunner::class)
class HumanFeedbackTest {
    private val today = LocalDate.of(2026, 12, 4)

    private fun added(o: LearnedRules.Outcome) = (o as LearnedRules.Outcome.Added).rules

    @Test fun aNumberPhraseTheStrictRulesRefuseIsKeptAndCarriesAnyNumbers() {
        // The case of the screenshot: «8por 78» → calc_evaluate, whose canonical phrase is «cuánto es 25 por 4».
        val strict = LearnedRules.EMPTY.add("calc_evaluate", "8por 78", listOf("8 por 78"), "es", 1, IntentDataset.EMPTY, today)
        assertTrue(strict is LearnedRules.Outcome.Refused)
        val rules = added(LearnedRules.EMPTY.addHuman("calc_evaluate", listOf("8por 78", HumanRules.tidy("8por 78"), "cuánto es 8 por 78"), 1))
        val rule = rules.rules.single()
        assertTrue(rule.human)
        assertEquals(listOf("8por 78", "cuánto es 8 por 78"), rule.variants)          // «8 por 78» is the same phrase as «8por 78»
        assertEquals("cuánto es 8 por 78", rules.verified.match("8por 78"))
        assertEquals("cuánto es 3 por 5", rules.verified.match("3 por 5"))            // same shape, other numbers, by position
        assertNull(rules.verified.match("8 más 78"))
        assertEquals(0, rules.phrases.size)                                            // never mixed with the strict phrases
    }

    @Test fun theFileMarksItAsHumanFeedbackAndReadsItBack() {
        val rules = added(LearnedRules.EMPTY.addHuman("lucia.brightness_down", listOf("bájale a la luz de la pantalla"), 7))
        val json = JSONObject(rules.toJson())
        val o = json.getJSONArray("rules").getJSONObject(0)
        assertEquals("human_feedback", o.getString("source"))
        assertTrue(o.getBoolean("human_verified"))
        val read = LearnedRules.read(rules.toJson(), today)
        assertEquals(rules, read.rules)
        assertEquals("baja el brillo", read.rules.verified.match("Bájale a la luz de la pantalla"))
        // A file that says «human_feedback» without the verification (or the other way round) is not trusted.
        o.put("human_verified", false)
        assertEquals(0, LearnedRules.read(json.toString(), today).rules.rules.size)
    }

    @Test fun thePersonsChoiceTakesThePhraseFromAnyOtherRuleAndUnsafeTextOrTemplatesAreRefused() {
        val before = added(LearnedRules.EMPTY.add("lucia.time_now", "me dices la horita", listOf("dime la hora porfa"), "es", 1,
            IntentDataset.EMPTY, today))
        val after = added(before.addHuman("lucia.date_today", listOf("me dices la horita"), 2))
        assertEquals(listOf("dime la hora porfa"), after.rules.first { !it.human }.variants)
        assertEquals("qué día es", after.verified.match("me dices la horita"))
        assertEquals(RecoveryFailure.NOT_ALLOWED, (before.addHuman("lucia.call", listOf("llama a Ana"), 3) as LearnedRules.Outcome.Refused).failure)
        assertEquals(RecoveryFailure.NOT_ALLOWED, (before.addHuman("no_such_tool", listOf("hola"), 3) as LearnedRules.Outcome.Refused).failure)
        assertTrue(before.addHuman("lucia.time_now", listOf("<script>", "x"), 3) is LearnedRules.Outcome.Refused)
        assertEquals(0, (after.addHuman("lucia.date_today", listOf("Me dices la horita"), 4) as LearnedRules.Outcome.Added).kept)   // already taught
    }

    private class Log : MissedLog {
        val log = MissedIntents()
        override val items get() = log.items
        override fun add(said: String, reason: MissReason) { log.add(said, 1_000, reason) }
        override fun remove(said: String) { log.remove(said) }
    }

    private class Rules : LearnedControls {
        override var learned = LearnedRules.EMPTY
        override val where = "Descargas/model/"
        override fun setCategory(intent: String, category: String?, done: (LearnedControls.Saved) -> Unit) = Unit
        override fun remove(intent: String, text: String) { learned = learned.minus(intent, text) }
        override fun keepHuman(intent: String, texts: List<String>): SaveOutcome = when (val o = learned.addHuman(intent, texts, 1)) {
            is LearnedRules.Outcome.Refused -> SaveOutcome.Refused(o.failure, o.detail)
            is LearnedRules.Outcome.Added -> { learned = o.rules; SaveOutcome.Kept(o.kept, where) }
        }
    }

    private fun store(log: Log, rules: Rules, reinforced: MutableList<String>, reply: String) = RecoveryStore(
        key = { "sk-test-0123456789abcdef" }, keyPresent = { true },
        verify = { SaveOutcome.Refused(RecoveryFailure.REJECTED, "25 por 4") },
        keep = { SaveOutcome.Refused(RecoveryFailure.REJECTED) }, missed = { log },
        scope = CoroutineScope(Dispatchers.Unconfined), keepHuman = rules::keepHuman, reinforced = { reinforced += it },
        send = { _, _ -> reply }, io = Dispatchers.Unconfined)

    private fun deepSeek(intent: String, canonical: String, variants: List<String>) = JSONObject().put("choices", JSONArray().put(
        JSONObject().put("message", JSONObject().put("content", JSONObject().put("matched", true).put("intent_id", intent)
            .put("app_target", "calculadora").put("canonical_phrase", canonical).put("variants", JSONArray(variants))
            .put("extracted_params", JSONObject()).put("language", "es").put("confidence", 0.9)
            .put("reason", "Multiplicación clara para calculadora").toString())))).toString()

    @Test fun approvingTheRefusedProposalSavesTheConfirmedChipsAndRemovesTheCard() {
        val log = Log().apply { add("8por 78", MissReason.NO_MATCH); add("baja el brillo", MissReason.NO_MATCH) }
        val rules = Rules()
        val analytics = mutableListOf<String>()
        val s = store(log, rules, analytics, deepSeek("calc_evaluate", "cuánto es 25 por 4", listOf("8 por 78", "cuánto es 8 por 78", "calcula 8 por 78")))
        s.recover(listOf("8por 78"))
        val failed = s.of("8por 78") as Recovery.Failed
        assertEquals(RecoveryFailure.REJECTED, failed.failure)                       // «no pasó la validación de las reglas»
        s.approve("8por 78", "calc_evaluate", listOf("cuánto es 8 por 78"))          // one chip left out by the person
        val saved = s.of("8por 78") as Recovery.Saved
        assertTrue(saved.human)
        assertEquals("Descargas/model/", saved.where)
        assertEquals(listOf("8por 78", "cuánto es 8 por 78"), rules.learned.rules.single().variants)
        assertEquals(listOf("baja el brillo"), log.items.map { it.said })
        assertEquals(listOf("calc_evaluate"), analytics)                              // the intent only, never the phrase
    }

    @Test fun choosingTheToolLearnsAnyPhraseWithoutAskingAnyone() {
        val log = Log().apply { add("apagar la pantalla", MissReason.NO_MATCH) }
        val rules = Rules()
        val analytics = mutableListOf<String>()
        val s = store(log, rules, analytics, "nunca se pregunta")
        s.approve("apagar la pantalla", "lucia.screen_off")
        assertTrue((s.of("apagar la pantalla") as Recovery.Saved).human)
        assertTrue(log.items.isEmpty())
        assertEquals("apaga la pantalla", rules.learned.verified.match("apagar la pantalla"))
        assertEquals(listOf("lucia.screen_off"), analytics)
        s.approve("algo", "lucia.call")                                               // no proposal and a template: nothing kept
        assertFalse(s.of("algo") is Recovery.Saved)
    }

    @Test fun theVerifiedRuleAnswersFirst() {
        val rules = Rules()
        rules.keepHuman("calc_evaluate", listOf("8por 78"))
        val state = AssistantState(Brain(FakeHands()))
        state.learned = rules
        state.send("3por 5", byVoice = false)
        assertEquals(TurnSource.HUMAN, state.last?.source)
        assertEquals("cuánto es 3 por 5", state.last?.heard)
    }

    @Test fun theChooserListsTheFamilysToolsInSpanishSystemFirst() {
        val all = ToolChoices.all
        assertEquals(ToolChoices.SYSTEM, all.first().app)
        assertTrue(all.any { it.intent == "calc_evaluate" && it.app == "Calculadora" })
        assertTrue(all.any { it.intent == "lucia.screenshot" })
        assertTrue(all.none { it.intent == "lucia.call" || it.intent == "lucia.message_send" })
        val apps = all.map { it.app }
        assertEquals(apps.distinct().size - 1, apps.zipWithNext().count { (a, b) -> a != b })   // each app in one block
    }
}
