package com.zirakusa.gatewayhub

import android.net.Uri
import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.DatasetControls
import com.zirakusa.gatewayhub.assistant.DatasetIntents
import com.zirakusa.gatewayhub.assistant.DatasetNote
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.assistant.Examples
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.Parser
import com.zirakusa.gatewayhub.assistant.RsFilter
import com.zirakusa.gatewayhub.assistant.TurnSource
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import com.zirakusa.gatewayhub.assistant.rsGroups
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Lucía's phrase dataset (`intents_dataset.lucia`): strict reading, allowed intents only, offline matching, DeepSeek's shape. */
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

    @Test fun rsShowsDatasetPhrasesWithLanguageAndGeneratedFilters() {
        val d = dataset(en("lucia.time_now", "what time is it"), es("lucia.time_now", "dime la hora porfa", generated = false),
            en("equalizer_set_enabled", "turn on the equalizer"))
        val english = rsGroups("", d, RsFilter(lang = "en"))
        assertEquals(listOf(null, "stone"), english.map { it.app?.id })
        assertTrue(english.flatMap { it.rules }.all { r -> r.dimmed && r.phrases.all { it.lang == "en" } })
        val generated = rsGroups("", d, RsFilter(generated = true))
        assertEquals(2, generated.sumOf { it.extra })
        assertEquals(3, rsGroups("", d).sumOf { it.extra })
        assertEquals(Examples.rules.size, rsGroups("", d).sumOf { it.rules.size })
        // Search finds a dataset phrase too, and shows its rule.
        val found = rsGroups("turn on the equal", d)
        assertEquals("equalizer_set_enabled", found.single().rules.single().intent)
    }

    private class Fake(override var dataset: IntentDataset) : DatasetControls {
        override val where = "Descargas/model/"
        override val expanding: String? = null
        override val note: DatasetNote? = null
        override val hasKey = false
        override fun expand(group: String, asks: List<DatasetAsk>) = Unit
        override fun expandAll(groups: List<Pair<String, List<DatasetAsk>>>) = Unit
        override fun import(uri: Uri) = Unit
        override fun remove(phrase: DatasetPhrase) = Unit
        override fun saveKey(key: String) = false
        override fun forgetKey() = Unit
    }

    @Test fun luciaAnswersADatasetPhraseOfflineAndSaysWhereItCameFrom() {
        val state = AssistantState(Brain(FakeHands()))
        state.dataset = Fake(dataset(en("lucia.time_now", "what time is it")))
        state.send("What time is it?", byVoice = false)
        val turn = requireNotNull(state.last)
        assertEquals(TurnSource.DATASET, turn.source)
        assertEquals("What time is it?", turn.said)
        assertEquals("qué hora es", turn.heard)
        assertTrue(turn.ok)
        state.send("qué hora es", byVoice = false)                     // the rules themselves still come first
        assertEquals(TurnSource.RULE, state.last?.source)
    }

    @Test fun deepSeekRequestIsFixedAndItsAnswerOnlyKeepsAllowedShapes() {
        val body = JSONObject(DeepSeek.request(listOf(DatasetAsk("lucia.time_now", "qué hora es", "Hora"))))
        assertEquals(DeepSeek.MODEL, body.getString("model"))
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
        assertTrue(body.getJSONArray("messages").getJSONObject(1).getString("content").contains("lucia.time_now"))
        assertEquals("api.deepseek.com", DeepSeek.HOST)

        val content = """{"variants":[{"intent":"lucia.time_now","text":"what's the time.","lang":"EN"},
            {"intent":"files_delete","text":"borra todo","lang":"es"},{"intent":"lucia.time_now","lang":"es"},"x"]}"""
        val answer = JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("content", content)))).toString()
        val found = DeepSeek.variants(answer, setOf("lucia.time_now"))
        assertEquals(listOf(DatasetPhrase("lucia.time_now", "what's the time", "en", true)), found)
        assertThrows(DeepSeek.Failed::class.java) { DeepSeek.variants("{}", setOf("lucia.time_now")) }
        assertThrows(DeepSeek.Failed::class.java) {
            DeepSeek.variants(JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("content", "hola")))).toString(), setOf("x"))
        }
    }
}
