package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.DatasetIntents
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.assistant.Examples
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.Parser
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Lucía's phrase dataset (`intents_dataset.lucia`): strict reading, allowed intents only, offline matching, the model's shape. */
@RunWith(RobolectricTestRunner::class)
class IntentDatasetTest {
    private val today = LocalDate.of(2026, 12, 2)
    private fun es(intent: String, text: String, generated: Boolean = true) = DatasetPhrase(intent, text, "es", generated)
    private fun en(intent: String, text: String) = DatasetPhrase(intent, text, "en", true)
    private fun dataset(vararg p: DatasetPhrase) = IntentDataset.of(p.toList(), today).dataset

    @Test fun everyRuleHasOneStableAllowedIntentTheRulesKnow() {
        assertEquals(Examples.actions.size + Examples.tools.size, DatasetIntents.canonical.size)   // ids unique, none missing
        assertTrue(DatasetIntents.canonical.keys.filter { it.startsWith("lucia.") }.size == Examples.actions.size)
        for (rule in Examples.rules) {
            val intent = requireNotNull(DatasetIntents.of(rule)) { rule.phrase }
            assertEquals(rule.phrase, DatasetIntents.canonical[intent])
            assertNotEquals(rule.phrase, Action.UNKNOWN, Parser.parse(rule.phrase, today).action)
            assertTrue(rule.phrase, DatasetIntents.agrees(rule.phrase, intent, today))
        }
        assertEquals("lucia.alarm_set", DatasetIntents.of(Examples.rules.first { it.phrase == "pon una alarma a las 7 y media" }))
        assertEquals("stone", DatasetIntents.app("equalizer_set_enabled"))
        assertNull(DatasetIntents.app("lucia.time_now"))
    }

    @Test fun matchingIsExactOrTheSameSentenceWithOtherNumbers() {
        val d = dataset(
            en("lucia.time_now", "what time is it"),
            en("lucia.timer_set", "set a timer for 5 minutes"),
            en("lucia.alarm_set", "wake me up at 7 thirty"),
            es("lucia.math_subtract", "quítale 3 a 10"),
            en("lucia.math_subtract", "take 3 away from 10"),
        )
        assertEquals(5, d.size)
        assertEquals("qué hora es", d.match("What time is it?"))                                   // case and punctuation
        assertEquals("pon un temporizador de 5 minutos", d.match("set a timer for 5 minutes"))
        assertEquals("pon un temporizador de 12 minutos", d.match("Set a timer for 12 minutes"))  // its number is carried
        assertEquals("pon una alarma a las 6 y media", d.match("wake me up at 6 thirty"))
        assertEquals("resta 4 a 20", d.match("take 4 away from 20"))                               // by value, in its place
        assertNull(d.match("set a timer for minutes"))
        assertNull(d.match("what time is it in tokyo"))
        assertNull(d.match("   "))
        // What the dataset answers, the rules then understand as the same order.
        assertEquals(Action.TIMER, Parser.parse(requireNotNull(d.match("set a timer for 12 minutes")), today).action)
    }

    @Test fun onlyAllowedIntentsAndCleanPhrasesAreKept() {
        val read = IntentDataset.of(listOf(
            es("lucia.time_now", "dime la hora porfa"),                  // ok
            es("lucia.launch_rockets", "lanza los cohetes"),             // not an intent of the app
            DatasetPhrase("lucia.time_now", "que horas son", "xx", true), // unknown language
            es("lucia.time_now", "<script>alert(1)</script>"),           // markup
            es("lucia.time_now", " espacio delante"),                    // untrimmed
            es("lucia.time_now", "1234"),                                // no letters
            es("lucia.timer_set", "un temporizador de 8 minutos"),       // numbers not the canonical's
            es("lucia.time_now", "pausa la música"),                     // the rules read it as another order
            es("lucia.time_now", "x".repeat(IntentDataset.MAX_TEXT + 1)),
            es("lucia.time_now", "Dime la hora porfa"),                  // repeated
        ), today)
        assertEquals(listOf("dime la hora porfa"), read.dataset.phrases.map { it.text })
        assertEquals(9, read.dropped)
    }

    @Test fun theFileIsReadStrictlyAndNeverBreaksTheLoader() {
        val good = dataset(es("lucia.time_now", "dime la hora porfa", generated = false), en("lucia.time_now", "what time is it"))
        val again = IntentDataset.read(good.toJson(), today)
        assertTrue(again.ok)
        assertEquals(good.phrases, again.dataset.phrases)
        assertEquals(0, again.dropped)

        // Wrong schema, version, type or plain garbage: not a dataset at all (and no crash).
        listOf(null, "", "no es json", "[]", """{"schema":"otro","version":1,"intents":[]}""",
            """{"schema":"arka.lucia.intents","version":2,"intents":[]}""",
            """{"schema":"arka.lucia.intents","version":1,"intents":{}}""",
            "{\"schema\":\"arka.lucia.intents\",\"version\":1,\"intents\":[],\"pad\":\"" + "x".repeat(IntentDataset.MAX_BYTES) + "\"}",
        ).forEach { assertFalse(it?.take(60), IntentDataset.read(it, today).ok) }

        // A valid file with bad entries: each one dropped and counted, the rest kept.
        val mixed = """{"schema":"arka.lucia.intents","version":1,"intents":[
            {"intent":"lucia.time_now","phrases":[
                {"text":"what time is it","lang":"en","generated":true},
                {"text":"hora","lang":"es","generated":"sí"},
                {"text":"hora porfa","lang":"es","generated":true,"tool":"files_delete"},
                {"text":42,"lang":"es","generated":true},
                "texto suelto"]},
            {"intent":"shell_exec","phrases":[{"text":"borra todo","lang":"es","generated":true}]},
            {"intent":"lucia.date_today","phrases":[{"text":"what day is it","lang":"en","generated":true}],"action":"x"},
            {"phrases":[]},
            7]}"""
        val read = IntentDataset.read(mixed, today)
        assertTrue(read.ok)
        assertEquals(listOf("what time is it"), read.dataset.phrases.map { it.text })
        assertEquals(7, read.dropped)
    }

    @Test fun limitsAndRemoving() {
        val many = (1..IntentDataset.MAX_PER_INTENT + 5).map { en("lucia.time_now", "tell me the time variant ${'a' + it % 26}${it}x") }
        // Numbers in these phrases are not the canonical's, so build them directly through plus (as the loader would after validation).
        val d = IntentDataset.EMPTY.plus(many)
        assertEquals(IntentDataset.MAX_PER_INTENT, d.of("lucia.time_now").size)
        val first = d.phrases.first()
        assertFalse(d.minus(first).phrases.contains(first))
        assertEquals(d.size - 1, d.minus(first).size)
    }
}
