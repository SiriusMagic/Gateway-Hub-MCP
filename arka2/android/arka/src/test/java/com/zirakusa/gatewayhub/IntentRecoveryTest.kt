package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.Categories
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.RecoveryFailure
import java.time.LocalDate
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
 * The structured classifier and `learned_intents.lucia`: the request (0.1, JSON object, the catalog in
 * the system prompt), the strict schema, the double validation (matched and ≥ 0.75; an allowed intent of its own app;
 * 1–3 variants of 2–80 characters with no collision), templates, categories, the local model when the exit can't answer,
 * and «No reconocidas».
 */
@RunWith(RobolectricTestRunner::class)
class IntentRecoveryTest {
    private val today = LocalDate.of(2026, 12, 3)
    private val said = "me dices la horita"

    @Test fun aRuleIsKeptOnlyWhenNoVariantCollidesOrReadsAsAnotherOrder() {
        val empty = IntentDataset.EMPTY
        // A variant that is another intent's phrase: nothing is kept, and the notice names it.
        val collision = LearnedRules.EMPTY.add("lucia.time_now", said, listOf("dime la hora porfa", "abre la cámara"), "es", 1, empty, today)
        assertEquals(LearnedRules.Outcome.Refused(RecoveryFailure.COLLISION, "abre la cámara"), collision)
        val dataset = IntentDataset.of(listOf(DatasetPhrase("lucia.date_today", "en qué fecha estamos", "es", true)), today).dataset
        assertEquals(RecoveryFailure.COLLISION,
            (LearnedRules.EMPTY.add("lucia.time_now", null, listOf("en qué fecha estamos"), "es", 1, dataset, today) as LearnedRules.Outcome.Refused).failure)
        // One the rules read as another order.
        assertEquals(LearnedRules.Outcome.Refused(RecoveryFailure.REJECTED, "pon una alarma a las 9"),
            LearnedRules.EMPTY.add("lucia.time_now", null, listOf("pon una alarma a las 9"), "es", 1, empty, today))
        // A good one: the person's words join, and the same again adds nothing.
        val added = LearnedRules.EMPTY.add("lucia.time_now", said, listOf("dime la hora porfa", "qué horas son ya"), "es", 1, empty, today)
            as LearnedRules.Outcome.Added
        assertEquals(3, added.kept)
        assertEquals("qué hora es", added.rules.phrases.match("Me dices la horita?"))
        assertEquals(0, (added.rules.add("lucia.time_now", said, listOf("dime la hora porfa"), "es", 2, empty, today) as LearnedRules.Outcome.Added).kept)
        // The person's words only join when they pass themselves.
        val noSaid = LearnedRules.EMPTY.add("lucia.time_now", "abre la cámara", listOf("dime la hora porfa"), "es", 1, empty, today) as LearnedRules.Outcome.Added
        assertEquals(1, noSaid.kept)
    }

    /** «Guardar» on the model's card: what passes is kept, what collides or reads as another order is left out. */
    @Test fun saveValidKeepsOnlyThePhrasesThatPass() {
        val empty = IntentDataset.EMPTY
        val kept = LearnedRules.EMPTY.add("lucia.time_now", said, listOf("dime la hora porfa", "abre la cámara", "pon una alarma a las 9", "a"),
            "es", 1, empty, today, lenient = true) as LearnedRules.Outcome.Added
        assertEquals(2, kept.kept)                                                       // the person's words and «dime la hora porfa»
        assertEquals(listOf(said, "dime la hora porfa"), kept.rules.rules.single().variants)
        // Nothing left that passes: refused, naming the first that failed.
        assertEquals(LearnedRules.Outcome.Refused(RecoveryFailure.COLLISION, "abre la cámara"),
            LearnedRules.EMPTY.add("lucia.time_now", "abre la cámara", listOf("abre la cámara"), "es", 1, empty, today, lenient = true))
        // An intent that is not allowed stays refused.
        assertEquals(LearnedRules.Outcome.Refused(RecoveryFailure.NOT_ALLOWED),
            LearnedRules.EMPTY.add("lucia.nada", said, listOf("dime la hora porfa"), "es", 1, empty, today, lenient = true))
    }

    @Test fun theLearnedFileIsWrittenAndReadStrictly() {
        val rules = (LearnedRules.EMPTY.add("lucia.time_now", said, listOf("dime la hora porfa"), "es", 7, IntentDataset.EMPTY, today)
            as LearnedRules.Outcome.Added).rules.withCategory("lucia.time_now", Categories.CAMARA, 9)!!
        val json = JSONObject(rules.toJson())
        assertEquals(setOf("schema", "version", "rules", "category_overrides"), json.keys().asSequence().toSet())
        val rule = json.getJSONArray("rules").getJSONObject(0)
        assertEquals(setOf("intent_id", "app_target", "canonical_phrase", "variants", "language", "created_at"), rule.keys().asSequence().toSet())
        assertEquals("lucia", rule.getString("app_target"))
        assertEquals("qué hora es", rule.getString("canonical_phrase"))
        assertEquals("sistema", json.getJSONArray("category_overrides").getJSONObject(0).getString("original"))   // traceable
        val back = LearnedRules.read(rules.toJson(), today)
        assertTrue(back.ok)
        assertEquals(0, back.dropped)
        assertEquals(rules, back.rules)
        // Anything off is dropped, never trusted.
        fun tampered(edit: JSONObject.() -> Unit) = LearnedRules.read(JSONObject(rules.toJson()).apply(edit).toString(), today)
        assertFalse(tampered { put("schema", "otra") }.ok)
        assertFalse(tampered { put("extra", 1) }.ok)
        assertEquals(1, tampered { getJSONArray("rules").getJSONObject(0).put("intent_id", "lucia.launch_rockets") }.dropped)
        assertEquals(1, tampered { getJSONArray("rules").getJSONObject(0).put("app_target", "stone") }.dropped)
        assertEquals(1, tampered { getJSONArray("rules").getJSONObject(0).put("canonical_phrase", "abre la cámara") }.dropped)
        assertEquals(1, tampered { getJSONArray("rules").getJSONObject(0).put("variants", JSONArray(listOf("pon una alarma a las 9"))) }.dropped)
        assertEquals(1, tampered { getJSONArray("category_overrides").getJSONObject(0).put("original", "musica") }.dropped)
        assertEquals(1, tampered { getJSONArray("category_overrides").getJSONObject(0).put("category", "cohetes") }.dropped)
        assertFalse(LearnedRules.read("no", today).ok)
    }

    @Test fun categoriesAreFunctionalAndAChangeIsATraceableOverride() {
        assertEquals(Categories.CAMARA, Categories.default("lucia.open_app"))       // «abre la cámara»
        assertEquals(Categories.CAMARA, Categories.default("lucia.photo_take"))
        assertEquals(Categories.SISTEMA, Categories.default("lucia.volume_set"))
        assertEquals(Categories.SISTEMA, Categories.default("lucia.flashlight_on"))
        assertEquals(Categories.MUSICA, Categories.default("lucia.play_song"))
        assertEquals(Categories.MUSICA, Categories.default("equalizer_set_enabled"))  // Stone
        assertEquals(Categories.MUSICA, Categories.ofApp("stone"))
        assertEquals(Categories.VIDEO, Categories.ofApp("video"))
        assertEquals("stone", Categories.app(Categories.MUSICA)?.id)
        assertNull(Categories.app(Categories.SISTEMA))
        val moved = LearnedRules.EMPTY.withCategory("lucia.flashlight_on", Categories.CAMARA, 5)!!
        assertEquals(Categories.CAMARA, moved.category("lucia.flashlight_on"))
        assertTrue(moved.overridden("lucia.flashlight_on"))
        assertEquals(Categories.SISTEMA, moved.overrides.single().original)
        val back = moved.withCategory("lucia.flashlight_on", null, 6)!!                // «Restablecer»
        assertFalse(back.overridden("lucia.flashlight_on"))
        assertEquals(LearnedRules.EMPTY, moved.withCategory("lucia.flashlight_on", Categories.SISTEMA, 7))   // the default: no override
        assertNull(moved.withCategory("lucia.flashlight_on", "cohetes", 8))
        assertNull(moved.withCategory("lucia.launch_rockets", Categories.CAMARA, 8))
        // Both files joined: the newest change per intent.
        val other = LearnedRules.EMPTY.withCategory("lucia.flashlight_on", Categories.VIDEO, 9)!!
        assertEquals(Categories.VIDEO, moved.merge(other).category("lucia.flashlight_on"))
    }
}
