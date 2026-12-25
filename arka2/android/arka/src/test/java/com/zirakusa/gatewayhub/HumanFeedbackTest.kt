package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.HumanRules
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.RecoveryFailure
import com.zirakusa.gatewayhub.assistant.ToolChoices
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
