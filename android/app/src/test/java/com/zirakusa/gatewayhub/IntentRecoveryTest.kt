package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.Categories
import com.zirakusa.gatewayhub.assistant.DatasetIntents
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.IntentRecovery
import com.zirakusa.gatewayhub.assistant.LearnedControls
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.LocalFallback
import com.zirakusa.gatewayhub.assistant.MissReason
import com.zirakusa.gatewayhub.assistant.Missed
import com.zirakusa.gatewayhub.assistant.MissedIntents
import com.zirakusa.gatewayhub.assistant.MissedLog
import com.zirakusa.gatewayhub.assistant.RecoveredIntent
import com.zirakusa.gatewayhub.assistant.Recovery
import com.zirakusa.gatewayhub.assistant.RecoveryFailure
import com.zirakusa.gatewayhub.assistant.RecoveryStore
import com.zirakusa.gatewayhub.assistant.SaveOutcome
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.Templates
import com.zirakusa.gatewayhub.assistant.TurnSource
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The structured DeepSeek client and `learned_intents.lucia`: the request (deepseek-chat, 0.1, JSON object, the catalog in
 * the system prompt), the strict schema, the double validation (matched and ≥ 0.75; an allowed intent of its own app;
 * 1–3 variants of 2–80 characters with no collision), templates, categories, the local model when DeepSeek can't answer,
 * and «No reconocidas».
 */
@RunWith(RobolectricTestRunner::class)
class IntentRecoveryTest {
    private val today = LocalDate.of(2026, 12, 3)
    private val said = "me dices la horita"

    private fun content(matched: Any = true, intent: String = "lucia.time_now", app: String = "lucia", canonical: String = "qué hora es",
        variants: List<Any> = listOf("dime la hora porfa", "qué horas son ya"), params: JSONObject = JSONObject(),
        language: Any = "es", confidence: Any = 0.92, reason: Any = "Pide la hora actual") =
        JSONObject().put("matched", matched).put("intent_id", intent).put("app_target", app).put("canonical_phrase", canonical)
            .put("variants", JSONArray(variants)).put("extracted_params", params).put("language", language)
            .put("confidence", confidence).put("reason", reason)

    private fun answerOf(content: String) = JSONObject().put("choices", JSONArray().put(JSONObject().put("message",
        JSONObject().put("content", content)))).toString()

    private fun answer(o: JSONObject) = answerOf(o.toString())
    private fun one(o: JSONObject, phrase: String = said) = IntentRecovery.parse(answer(o), phrase)
    private fun failure(r: Recovery?) = (r as Recovery.Failed).failure

    @Test fun theRequestIsDeepseekChatAtLowTemperatureWithTheCatalogInTheSystemPrompt() {
        val body = JSONObject(IntentRecovery.request(said))
        assertEquals("deepseek-chat", body.getString("model"))
        assertEquals(0.1, body.getDouble("temperature"), 0.0)
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
        val system = body.getJSONArray("messages").getJSONObject(0).getString("content")
        listOf("Eres un clasificador estricto de intenciones", "REGLAS ESTRICTAS", "CATÁLOGO PERMITIDO", "ESQUEMA DE SALIDA OBLIGATORIO",
            "\"matched\": boolean", "extracted_params", "UNKNOWN").forEach { assertTrue(it, it in system) }
        assertFalse("{CATALOGO_ACCIONES_JSON}" in system)                        // replaced by the real catalog
        assertTrue("llama a {contacto}" in system)                                // templates go as they are
        assertEquals(said, body.getJSONArray("messages").getJSONObject(1).getString("content"))
        val catalog = IntentRecovery.catalog()
        assertEquals(DatasetIntents.canonical.size, catalog.length())             // every allowed intent, nothing else
        val eq = (0 until catalog.length()).map { catalog.getJSONObject(it) }.first { it.getString("intent_id") == "equalizer_set_enabled" }
        assertEquals("stone", eq.getString("app_target"))
        assertEquals("lucia", IntentRecovery.appOf("lucia.time_now"))
        assertEquals("api.deepseek.com", DeepSeek.HOST)
    }

    @Test fun aValidAnswerIsFoundWithOurCanonicalPhrase() {
        val r = one(content(canonical = "¿Qué hora es?", variants = listOf(" dime la hora porfa ", "qué horas son ya", "la hora por fa"))) as Recovery.Found
        assertEquals("lucia.time_now", r.intent.intentId)
        assertEquals("lucia", r.intent.appTarget)
        assertEquals("qué hora es", r.intent.canonicalPhrase)                     // ours, not DeepSeek's spelling
        assertEquals(listOf("dime la hora porfa", "qué horas son ya", "la hora por fa"), r.intent.variants)
        assertEquals(0.92, r.intent.confidence, 0.0)
        assertEquals("es", r.intent.language)
        assertEquals("Pide la hora actual", r.intent.reason)
        assertEquals(said, r.intent.said)
    }

    @Test fun theSchemaIsReadStrictly() {
        assertEquals(RecoveryFailure.FORMAT, failure(one(content().put("lang", "es"))))                 // an extra field
        assertEquals(RecoveryFailure.FORMAT, failure(one(content().apply { remove("reason") })))        // a missing one
        assertEquals(RecoveryFailure.FORMAT, failure(one(content(matched = "true"))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(content(confidence = 1.5))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(content(confidence = "alta"))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(content(language = "klingon"))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(content(variants = listOf("dime la hora", 3)))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(content(params = JSONObject().put("x", JSONArray())))))
        assertEquals(RecoveryFailure.FORMAT, failure(one(content().put("intent_id", 3))))
        assertEquals(RecoveryFailure.FORMAT, failure(IntentRecovery.parse(answerOf("no es json"), said)))
        assertEquals(RecoveryFailure.FORMAT, failure(IntentRecovery.parse("{}", said)))
    }

    @Test fun nothingPassesWithoutAMatchEnoughConfidenceAnAllowedIntentAndGoodVariants() {
        // a) matched and confident enough (≥ 0.75); the reason is shown.
        val unknown = one(content(matched = false, intent = IntentRecovery.UNKNOWN, app = "none", canonical = "", variants = emptyList(),
            confidence = 0.1, reason = "Ruido de micrófono")) as Recovery.Failed
        assertEquals(RecoveryFailure.NO_MATCH, unknown.failure)
        assertEquals("Ruido de micrófono", unknown.reason)
        assertEquals(RecoveryFailure.NO_MATCH, failure(one(content(matched = false))))
        val low = one(content(confidence = 0.74)) as Recovery.Failed
        assertEquals(RecoveryFailure.LOW_CONFIDENCE, low.failure)
        assertEquals("lucia.time_now", low.intent?.intentId)                                           // shown, never saved
        assertTrue(one(content(confidence = 0.75)) is Recovery.Found)
        // b) an allowed intent of its own app.
        assertEquals(RecoveryFailure.NOT_ALLOWED, failure(one(content(intent = "lucia.launch_rockets"))))
        assertEquals(RecoveryFailure.NOT_ALLOWED, failure(one(content(app = "stone"))))
        // c) 1–3 variants of 2–80 characters, only known variables.
        assertEquals(RecoveryFailure.VARIANTS, failure(one(content(variants = emptyList()))))
        assertEquals(RecoveryFailure.VARIANTS, failure(one(content(variants = listOf("a b", "c d", "e f", "g h")))))
        val long = "dime la hora " + "x".repeat(70)
        val tooLong = one(content(variants = listOf("dime la hora", long))) as Recovery.Failed
        assertEquals(RecoveryFailure.VARIANTS to long, tooLong.failure to tooLong.detail)
        assertEquals(RecoveryFailure.VARIANTS, failure(one(content(variants = listOf("a")))))
        assertEquals(RecoveryFailure.VARIANTS, failure(one(content(variants = listOf("dime la hora a {alguien}")))))
    }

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

    /** «Guardar» on DeepSeek's card: what passes is kept, what collides or reads as another order is left out. */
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

    @Test fun templatesMatchAnyNameAndKeepTheirMarkers() {
        assertEquals(mapOf("contacto" to "José"), Templates.match("llama a {contacto}", "Llama a José."))
        assertEquals(mapOf("contacto" to "Kuri", "cuerpo" to "ya voy"),
            Templates.match("manda un mensaje a {contacto} que {cuerpo}", "Manda un mensaje a Kuri que ya voy"))
        assertNull(Templates.match("llama a {contacto}", "llama a"))
        assertNull(Templates.match("llama a {contacto}", "pon música"))
        assertEquals("échale un timbrazo a {contacto}", Templates.templatize("échale un timbrazo a Kuri", mapOf("contacto" to "Kuri"), setOf("contacto")))
        assertEquals("llama a {contacto}", DatasetIntents.template("lucia.call"))
        // A recovered call: the person's words and the variants become templates and match any name.
        val found = one(content(intent = "lucia.call", canonical = "llama a {contacto}", variants = listOf("telefonea a {contacto}", "márcale a {contacto}"),
            params = JSONObject().put("contacto", "Kuri")), "Échale un timbrazo a Kuri") as Recovery.Found
        assertEquals("llama a {contacto}", found.intent.canonicalPhrase)
        assertEquals("Échale un timbrazo a {contacto}", IntentRecovery.saidAsRule(found.intent))
        val rules = (LearnedRules.EMPTY.add("lucia.call", IntentRecovery.saidAsRule(found.intent), IntentRecovery.variantsAsRule(found.intent),
            "es", 1, IntentDataset.EMPTY, today) as LearnedRules.Outcome.Added)
        assertEquals(3, rules.kept)
        assertEquals("llama a José", rules.rules.phrases.match("Telefonea a José"))
        assertEquals("llama a Kuri", rules.rules.phrases.match("échale un timbrazo a Kuri"))
        // A fixed name instead of the marker is refused: the rule must carry any contact.
        assertEquals(RecoveryFailure.REJECTED, (LearnedRules.EMPTY.add("lucia.call", null, listOf("telefonea a Pedro"), "es", 1,
            IntentDataset.EMPTY, today) as LearnedRules.Outcome.Refused).failure)
    }

    @Test fun savedPhrasesKeepTheCanonicalNumbersSoTheRuleCarriesAnyValue() {
        assertEquals("ponme una alerta tras 5 minutos", IntentRecovery.alignNumbers("ponme una alerta tras 12 minutos", "pon un temporizador de 5 minutos"))
        assertEquals("sin números", IntentRecovery.alignNumbers("sin números", "qué hora es"))
        val found = one(content(intent = "lucia.timer_set", canonical = "pon un temporizador de 5 minutos",
            variants = listOf("avísame tras 12 minutos")), "¿Necesito una alerta tras 12 minutos?") as Recovery.Found
        assertEquals("Necesito una alerta tras 5 minutos", IntentRecovery.saidAsRule(found.intent))
        assertEquals(listOf("avísame tras 5 minutos"), IntentRecovery.variantsAsRule(found.intent))
        val rules = (LearnedRules.EMPTY.add("lucia.timer_set", IntentRecovery.saidAsRule(found.intent), IntentRecovery.variantsAsRule(found.intent),
            "es", 1, IntentDataset.EMPTY, today) as LearnedRules.Outcome.Added).rules
        assertEquals("pon un temporizador de 12 minutos", rules.phrases.match("necesito una alerta tras 12 minutos"))
    }

    /** `learned_intents.lucia` in memory, as LearnedStore keeps it. */
    private inner class Rules : LearnedControls {
        override var learned = LearnedRules.EMPTY
        override val where = "Descargas/model/"
        override fun setCategory(intent: String, category: String?, done: (LearnedControls.Saved) -> Unit) {
            learned = learned.withCategory(intent, category, 1) ?: return done(LearnedControls.Saved.FAILED)
            done(LearnedControls.Saved.SHARED)
        }
        override fun remove(intent: String, text: String) { learned = learned.minus(intent, text) }
        private fun attempt(r: RecoveredIntent) = learned.add(r.intentId, IntentRecovery.saidAsRule(r), IntentRecovery.variantsAsRule(r),
            r.language, 1, IntentDataset.EMPTY, today)
        fun verify(r: RecoveredIntent) = (attempt(r) as? LearnedRules.Outcome.Refused)?.let { SaveOutcome.Refused(it.failure, it.detail) }
        fun keep(r: RecoveredIntent): SaveOutcome = when (val o = attempt(r)) {
            is LearnedRules.Outcome.Refused -> SaveOutcome.Refused(o.failure, o.detail)
            is LearnedRules.Outcome.Added -> { learned = o.rules; SaveOutcome.Kept(o.kept, where) }
        }
    }

    private class Local(override val name: String?, val reply: () -> String) : LocalFallback {
        var asked = 0
        override suspend fun json(system: String, user: String): String { asked++; return reply() }
    }

    private class Log : MissedLog {
        val log = MissedIntents()
        override val items get() = log.items
        override fun add(said: String, reason: MissReason) { log.add(said, 1_000, reason) }
        override fun remove(said: String) { log.remove(said) }
    }

    private fun store(key: String?, log: Log, rules: Rules, local: LocalFallback? = null, reply: (String) -> String) = RecoveryStore(
        key = { key }, keyPresent = { key != null }, verify = rules::verify, keep = rules::keep, missed = { log },
        scope = CoroutineScope(Dispatchers.Unconfined), local = { local }, send = { _, body -> reply(body) }, io = Dispatchers.Unconfined)

    @Test fun withoutAKeyOrALocalModelNothingIsSentAndTheHistoryStays() {
        val log = Log().apply { add(said, MissReason.NO_MATCH) }
        var sent = 0
        val s = store(null, log, Rules()) { sent++; "" }
        s.recover(listOf(said))
        val r = s.of("Me dices la horita") as Recovery.Failed
        assertEquals(RecoveryFailure.NO_KEY, r.failure)
        assertTrue(r.noLocal)                                                    // «Usar modelo local» is offered
        assertEquals(0, sent)
        assertEquals(1, log.items.size)
    }

    @Test fun whenDeepSeekCantAnswerTheLocalModelDoesAndItIsSaid() {
        val log = Log().apply { add(said, MissReason.NO_MATCH) }
        val rules = Rules()
        val local = Local("qwen2.5-0.5b") { content().toString() }
        // Without balance or tokens: the local model answers, with the same checks, and says why.
        val broke = store("sk-test-0123456789abcdef", log, rules, local) { throw DeepSeek.Failed(DeepSeek.Failure.BALANCE) }
        broke.recover(listOf(said))
        val found = broke.of(said) as Recovery.Found
        assertEquals("qwen2.5-0.5b", found.intent.by.local)
        assertEquals(RecoveryFailure.BALANCE, found.intent.by.notice)
        // Saving still goes to the rules file.
        broke.save(said)
        assertEquals(Recovery.Saved::class, broke.of(said)!!::class)
        assertEquals("qué hora es", rules.learned.phrases.match(said))
        // No key or no network: the local model too.
        assertTrue(store(null, Log(), Rules(), local) { "" }.apply { recover(listOf(said)) }.of(said) is Recovery.Found)
        assertTrue(store("sk-test-0123456789abcdef", Log(), Rules(), local) { throw IllegalStateException() }.apply { recover(listOf(said)) }.of(said) is Recovery.Found)
        // A broken answer from DeepSeek is not a reason to ask another model.
        val asked = local.asked
        val broken = store("sk-test-0123456789abcdef", Log(), Rules(), local) { answerOf("no es json") }
        broken.recover(listOf(said))
        assertEquals(RecoveryFailure.FORMAT, failure(broken.of(said)))
        assertEquals(asked, local.asked)
        // The local model's answer is checked like DeepSeek's.
        val wrong = store(null, Log(), Rules(), Local("m") { content(intent = "lucia.launch_rockets").toString() }) { "" }
        wrong.recover(listOf(said))
        assertEquals(RecoveryFailure.NOT_ALLOWED to RecoveryFailure.NO_KEY, (wrong.of(said) as Recovery.Failed).let { it.failure to it.notice })
        // No model chosen or in the folder: the notice offers one.
        val none = store("sk-test-0123456789abcdef", Log(), Rules(), Local(null) { "" }) { throw DeepSeek.Failed(DeepSeek.Failure.BALANCE) }
        none.recover(listOf(said))
        assertTrue((none.of(said) as Recovery.Failed).noLocal)
    }

    @Test fun aFoundIntentIsSavedInTheLearnedFileAndLeavesTheHistory() {
        val log = Log().apply { add(said, MissReason.NO_MATCH); add("tralalá", MissReason.NO_MATCH) }
        val rules = Rules()
        val asked = mutableListOf<String>()
        val s = store("sk-test-0123456789abcdef", log, rules) { body ->
            val phrase = JSONObject(body).getJSONArray("messages").getJSONObject(1).getString("content").also { asked += it }
            answer(if (phrase == said) content() else content(matched = false, intent = "UNKNOWN", app = "none", canonical = "",
                variants = emptyList(), confidence = 0.0, reason = "No es una orden"))
        }
        s.recover(log.items.map(Missed::said))                       // «Analizar todo con DeepSeek»: one request per phrase
        assertEquals(setOf(said, "tralalá"), asked.toSet())
        assertFalse(s.analyzing)
        assertEquals(RecoveryFailure.NO_MATCH, failure(s.of("tralalá")))
        s.save("tralalá")                                            // nothing found: nothing to save
        assertEquals(LearnedRules.EMPTY, rules.learned)
        s.save(said)
        val saved = s.of(said) as Recovery.Saved
        assertEquals(3, saved.added)
        assertEquals("Descargas/model/", saved.where)
        assertEquals(saved, s.lastSaved)
        val rule = rules.learned.rules.single()
        assertEquals(listOf(said, "dime la hora porfa", "qué horas son ya"), rule.variants)
        assertEquals("lucia" to "qué hora es", rule.appTarget to rule.canonicalPhrase)
        assertEquals(listOf("tralalá"), log.items.map { it.said })   // the saved one left «No reconocidas»
    }

    @Test fun collisionsAndRejectedVariantsAreShownBeforeSavingAndNothingIsWritten() {
        val log = Log().apply { add(said, MissReason.NO_MATCH) }
        val rules = Rules()
        val s = store("sk-test-0123456789abcdef", log, rules) { answer(content(variants = listOf("dime la hora porfa", "abre la cámara"))) }
        s.recover(listOf(said))
        val r = s.of(said) as Recovery.Failed
        assertEquals(RecoveryFailure.COLLISION to "abre la cámara", r.failure to r.detail)
        assertNotNull(r.intent)
        s.save(said)                                                 // no «Guardar» for a refused one
        assertEquals(LearnedRules.EMPTY, rules.learned)
        assertEquals(1, log.items.size)
        val refused = store("sk-test-0123456789abcdef", log, rules) { throw DeepSeek.Failed(DeepSeek.Failure.KEY) }
        refused.recover(listOf(said))
        assertEquals(RecoveryFailure.KEY, failure(refused.of(said)))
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

    @Test fun luciaRecordsWhatSheMissedAsksFromTheChatAndAnswersFromTheSavedRuleAtOnce() {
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

        val rules = Rules()
        val recovery = store("sk-test-0123456789abcdef", log, rules) { answer(content(variants = listOf("dime la hora porfa"))) }
        state.recovery = recovery
        state.learned = rules
        val turn = requireNotNull(state.last)
        state.deepSeek(turn)
        state.deepSeek(turn)                                                     // one card per turn
        assertEquals(listOf(turn), state.deepSeekTurns)
        assertTrue(recovery.of(turn.said) is Recovery.Found)
        recovery.save(turn.said)
        // Without restarting: the saved rule answers the same words, marked as such.
        state.send("tralalá la tetera verde", byVoice = false)
        assertEquals(Say.TIME, state.last?.reply?.say)
        assertEquals(TurnSource.SAVED, state.last?.source)
        state.newChat()
        assertTrue(state.deepSeekTurns.isEmpty())
        assertNull(state.last)
    }
}
