package com.zirakusa.gatewayhub.assistant

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/**
 * One rule saved with «Guardar en reglas»: an allowed intent, its app, its canonical phrase or template, and its variants.
 * [human]: taught by the person with a tap («Aprobar y guardar» or choosing the tool), written as
 * `source = "human_feedback"` and `human_verified = true`; it is matched first ([HumanRules]).
 */
internal data class LearnedRule(val intentId: String, val appTarget: String, val canonicalPhrase: String, val variants: List<String>,
    val language: String, val createdAt: Long, val human: Boolean = false)

/** A rule moved to another category: traceable ([original] is where it was by default) and never changing what it does. */
internal data class CategoryOverride(val intentId: String, val category: String, val original: String, val changedAt: Long)

/**
 * `learned_intents.lucia`: the rules saved from the exit's model (or the local model) and the category changes. Read strictly
 * (schema, version, exact fields and types, allowed intents and categories, every variant validated like the dataset);
 * what is wrong is dropped and counted, never trusted. Immutable; pure.
 */
internal class LearnedRules private constructor(val rules: List<LearnedRule>, val overrides: List<CategoryOverride>) {
    /** Every variant as a dataset phrase, for matching what is said (offline, at once). */
    val phrases: IntentDataset by lazy {
        IntentDataset.of(rules.filterNot { it.human }.flatMap { r -> r.variants.map { DatasetPhrase(r.intentId, it, r.language, generated = true) } }).dataset
    }

    /** What the person taught with a tap: matched before anything else, numbers carried by position. */
    val verified: HumanRules by lazy { HumanRules(rules.filter { it.human }) }

    fun category(intent: String) = overrides.firstOrNull { it.intentId == intent }?.category ?: Categories.default(intent)
    fun overridden(intent: String) = overrides.any { it.intentId == intent }

    /** [intent] moved to [category] (null or its default: back to the default); null when either is not allowed. */
    fun withCategory(intent: String, category: String?, at: Long): LearnedRules? {
        if (intent !in DatasetIntents.canonical || (category != null && !Categories.valid(category))) return null
        val original = Categories.default(intent)
        val rest = overrides.filter { it.intentId != intent }
        return LearnedRules(rules, if (category == null || category == original) rest else rest + CategoryOverride(intent, category, original, at))
    }

    /** Without the variant [text] of [intent]; a rule left with none goes. */
    fun minus(intent: String, text: String) = LearnedRules(rules.mapNotNull { r ->
        if (r.intentId != intent) r else r.copy(variants = r.variants.filter { IntentDataset.key(it) != IntentDataset.key(text) }).takeIf { it.variants.isNotEmpty() }
    }, overrides)

    /** What [add] did: the new rules and how many variants were kept, or why nothing was kept. */
    sealed interface Outcome {
        data class Added(val rules: LearnedRules, val kept: Int) : Outcome
        data class Refused(val failure: RecoveryFailure, val detail: String? = null) : Outcome
    }

    /**
     * Adds a rule for [intent]: every one of [variants] must be 2–[MAX_VARIANT] characters, pass the dataset's validation
     * and not belong to another intent (in [existing], these rules or the canonical phrases); otherwise nothing is kept.
     * [said] (the person's own words, as a template when it can be) joins only when it passes too.
     */
    fun add(intent: String, said: String?, variants: List<String>, language: String, at: Long, existing: IntentDataset,
        today: LocalDate = LocalDate.now(), lenient: Boolean = false): Outcome {
        val canonical = DatasetIntents.template(intent) ?: return Outcome.Refused(RecoveryFailure.NOT_ALLOWED)
        if (language !in IntentDataset.LANGUAGES) return Outcome.Refused(RecoveryFailure.FORMAT)
        val owners = owners(existing)
        fun owner(text: String) = owners[IntentDataset.key(text)]
        fun problem(text: String): RecoveryFailure? = when {
            text.length !in 2..MAX_VARIANT -> RecoveryFailure.VARIANTS
            owner(text).let { it != null && it != intent } -> RecoveryFailure.COLLISION
            !IntentDataset.valid(DatasetPhrase(intent, text, language, generated = true), today) -> RecoveryFailure.REJECTED
            else -> null
        }
        val asked = variants.map(String::trim)
        // [lenient] («Guardar» on the card): the variants that fail are left out; only when none is left is it refused.
        val clean = if (lenient) asked.filter { problem(it) == null }.take(MAX_FROM_MODEL) else asked
        if (lenient && clean.isEmpty() && said?.trim()?.let(::problem) != null) {
            val bad = asked.firstOrNull { problem(it) != null } ?: said.trim()
            return Outcome.Refused(problem(bad) ?: RecoveryFailure.VARIANTS, bad)
        }
        if (!lenient) {
            if (clean.isEmpty() || clean.size > MAX_FROM_MODEL) return Outcome.Refused(RecoveryFailure.VARIANTS)
            for (v in clean) problem(v)?.let { return Outcome.Refused(it, v) }
        }
        val mine = (listOfNotNull(said?.trim()?.takeIf { it.length in 2..MAX_VARIANT && problem(it) == null }) + clean)
            .distinctBy(IntentDataset::key)
        val known = rules.filter { it.intentId == intent }.flatMap { it.variants }.map(IntentDataset::key).toSet()
        val fresh = mine.filter { IntentDataset.key(it) !in known }
        if (fresh.isEmpty()) return Outcome.Added(this, 0)
        val rule = LearnedRule(intent, IntentRecovery.appOf(intent), canonical, fresh, language, at)
        return Outcome.Added(LearnedRules((rules + rule).takeLast(MAX_RULES), overrides), fresh.size)
    }

    /**
     * Human feedback: the person approved a proposal or chose the tool for a phrase. The strict validator (numbers equal
     * to the canonical phrase's, the rules agreeing, no collision) is not applied: there is an explicit approval. Only
     * what keeps the file safe is checked ([HumanRules.valid]); the phrases leave any other rule, so they are never
     * ambiguous. Not for intents with a name or message template («llama a {contacto}»).
     */
    fun addHuman(intent: String, texts: List<String>, at: Long): Outcome {
        val canonical = DatasetIntents.template(intent)?.takeUnless(Templates::has) ?: return Outcome.Refused(RecoveryFailure.NOT_ALLOWED)
        val clean = texts.map(String::trim).filter { HumanRules.valid(intent, it) }.distinctBy(HumanRules::key).take(MAX_HUMAN)
        if (clean.isEmpty()) return Outcome.Refused(RecoveryFailure.VARIANTS, texts.firstOrNull())
        val keys = clean.map(HumanRules::key).toSet()
        val mine = rules.filter { it.human && it.intentId == intent }
        val others = (rules - mine.toSet()).mapNotNull { r -> r.copy(variants = r.variants.filter { HumanRules.key(it) !in keys }).takeIf { it.variants.isNotEmpty() } }
        val known = mine.flatMap { it.variants }.map(HumanRules::key).toSet()
        val fresh = clean.filter { HumanRules.key(it) !in known }
        val kept = (others + mine).sortedBy { it.createdAt }
        if (fresh.isEmpty()) return Outcome.Added(LearnedRules(kept, overrides), 0)
        val rule = LearnedRule(intent, IntentRecovery.appOf(intent), canonical, fresh, "es", at, human = true)
        return Outcome.Added(LearnedRules((kept + rule).takeLast(MAX_RULES), overrides), fresh.size)
    }

    /** Which intent each phrase already belongs to: the canonical phrases and templates, the dataset and these rules. */
    private fun owners(existing: IntentDataset): Map<String, String> {
        val out = HashMap<String, String>()
        DatasetIntents.canonical.forEach { (id, p) -> out[IntentDataset.key(p)] = id }
        DatasetIntents.canonical.keys.forEach { id -> DatasetIntents.template(id)?.let { out[IntentDataset.key(it)] = id } }
        existing.phrases.forEach { out.putIfAbsent(IntentDataset.key(it.text), it.intent) }
        rules.forEach { r -> r.variants.forEach { out.putIfAbsent(IntentDataset.key(it), r.intentId) } }
        return out
    }

    /** Both files joined (Arka and Arka Prueba): every rule once, and for each intent the newest category change. */
    fun merge(other: LearnedRules): LearnedRules {
        val seen = rules.map { Triple(it.intentId, it.variants.map(IntentDataset::key), it.human) }.toMutableSet()
        val joined = rules + other.rules.filter { seen.add(Triple(it.intentId, it.variants.map(IntentDataset::key), it.human)) }
        val newest = (overrides + other.overrides).groupBy { it.intentId }.map { (_, l) -> l.maxBy { it.changedAt } }
        return LearnedRules(joined.sortedBy { it.createdAt }.takeLast(MAX_RULES), newest)
    }

    fun toJson(): String = JSONObject().put("schema", SCHEMA).put("version", VERSION)
        .put("rules", JSONArray(rules.map { r ->
            JSONObject().put("intent_id", r.intentId).put("app_target", r.appTarget).put("canonical_phrase", r.canonicalPhrase)
                .put("variants", JSONArray(r.variants)).put("language", r.language).put("created_at", r.createdAt)
                .apply { if (r.human) put("source", HUMAN_SOURCE).put("human_verified", true) }
        }))
        .put("category_overrides", JSONArray(overrides.map { o ->
            JSONObject().put("intent_id", o.intentId).put("category", o.category).put("original", o.original).put("changed_at", o.changedAt)
        })).toString(2)

    /** What reading a file gave; [ok] false when it is not one at all. */
    data class Read(val rules: LearnedRules, val dropped: Int, val ok: Boolean)

    override fun equals(other: Any?) = other is LearnedRules && other.rules == rules && other.overrides == overrides
    override fun hashCode() = rules.hashCode() * 31 + overrides.hashCode()

    companion object {
        const val FILE = "learned_intents.lucia"
        const val SCHEMA = "arka.lucia.learned"
        const val VERSION = 1
        const val MAX_BYTES = 512 * 1024
        const val MAX_RULES = 500
        const val MAX_VARIANT = 80
        /** The model's variants for one rule (the person's own words come on top). */
        const val MAX_FROM_MODEL = 3
        /** The person's phrase, its normalized form and the variants they confirmed. */
        const val MAX_HUMAN = 6
        const val HUMAN_SOURCE = "human_feedback"
        private val RULE_KEYS = setOf("intent_id", "app_target", "canonical_phrase", "variants", "language", "created_at")
        private val HUMAN_KEYS = RULE_KEYS + setOf("source", "human_verified")
        private val OVERRIDE_KEYS = setOf("intent_id", "category", "original", "changed_at")
        val EMPTY = LearnedRules(emptyList(), emptyList())

        private fun JSONObject.keySet() = keys().asSequence().toSet()
        private fun JSONObject.time(name: String) = (opt(name) as? Number)?.toLong()?.takeIf { it >= 0 && opt(name) !is Double }

        fun read(text: String?, today: LocalDate = LocalDate.now()): Read {
            val bad = Read(EMPTY, 0, ok = false)
            if (text == null || text.length > MAX_BYTES) return bad
            val root = runCatching { JSONObject(text) }.getOrNull() ?: return bad
            if (root.keySet() != setOf("schema", "version", "rules", "category_overrides") || root.optString("schema") != SCHEMA ||
                root.opt("version") != VERSION) return bad
            val rules = root.opt("rules") as? JSONArray ?: return bad
            val overrides = root.opt("category_overrides") as? JSONArray ?: return bad
            var dropped = 0
            val goodRules = (0 until minOf(rules.length(), MAX_RULES)).mapNotNull { i ->
                rule(rules.opt(i) as? JSONObject, today).also { if (it == null) dropped++ }
            }
            val goodOverrides = (0 until minOf(overrides.length(), 1000)).mapNotNull { i ->
                override(overrides.opt(i) as? JSONObject).also { if (it == null) dropped++ }
            }.groupBy { it.intentId }.map { (_, l) -> l.maxBy { it.changedAt } }
            return Read(LearnedRules(goodRules, goodOverrides), dropped + maxOf(0, rules.length() - MAX_RULES), ok = true)
        }

        private fun rule(o: JSONObject?, today: LocalDate): LearnedRule? {
            if (o == null) return null
            val human = o.keySet() == HUMAN_KEYS
            if (!human && o.keySet() != RULE_KEYS) return null
            if (human && (o.opt("source") != HUMAN_SOURCE || o.opt("human_verified") != true)) return null
            val intent = o.opt("intent_id") as? String ?: return null
            val app = o.opt("app_target") as? String ?: return null
            val canonical = o.opt("canonical_phrase") as? String ?: return null
            val language = o.opt("language") as? String ?: return null
            val at = o.time("created_at") ?: return null
            val list = o.opt("variants") as? JSONArray ?: return null
            if (DatasetIntents.template(intent) != canonical || IntentRecovery.appOf(intent) != app || language !in IntentDataset.LANGUAGES) return null
            val variants = (0 until minOf(list.length(), if (human) MAX_HUMAN else MAX_FROM_MODEL + 1)).mapNotNull { list.opt(it) as? String }
                .filter { if (human) HumanRules.valid(intent, it) else it.length in 2..MAX_VARIANT && IntentDataset.valid(DatasetPhrase(intent, it, language, true), today) }
            return if (variants.isEmpty()) null else LearnedRule(intent, app, canonical, variants, language, at, human)
        }

        private fun override(o: JSONObject?): CategoryOverride? {
            if (o == null || o.keySet() != OVERRIDE_KEYS) return null
            val intent = o.opt("intent_id") as? String ?: return null
            val category = o.opt("category") as? String ?: return null
            val original = o.opt("original") as? String ?: return null
            val at = o.time("changed_at") ?: return null
            if (intent !in DatasetIntents.canonical || !Categories.valid(category) || original != Categories.default(intent)) return null
            return CategoryOverride(intent, category, original, at)
        }
    }
}

/**
 * The rules the person taught with a tap («refuerzo humano»). The exact phrase, or the same phrase with other numbers
 * («8 por 78» taught → «3 por 5» works too): the numbers go into the canonical order by position («cuánto es 3 por 5»).
 * Digits stuck to words count as apart («8por 78» = «8 por 78»). The newest teaching of a phrase wins. Pure.
 */
internal class HumanRules(rules: List<LearnedRule>) {
    private val exact = HashMap<String, String>()
    private val shapes = HashMap<String, String>()

    init {
        rules.sortedBy { it.createdAt }.forEach { r -> r.variants.forEach { v -> key(v).let { k -> exact[k] = r.intentId; shapes[shape(k)] = r.intentId } } }
    }

    val size get() = exact.size

    /** The canonical order for [said], or null when the person never taught it. */
    fun match(said: String): String? {
        val k = key(said)
        if (k.isBlank()) return null
        val numbers = numbers(k)
        val intent = exact[k] ?: shapes[shape(k)]?.takeIf { numbers.isNotEmpty() } ?: return null
        val canonical = DatasetIntents.canonical[intent] ?: return null
        val slots = DIGITS.findAll(canonical).toList()
        return when {
            numbers.isEmpty() -> canonical
            numbers.size == slots.size -> {
                var i = 0
                DIGITS.replace(canonical) { numbers[i++] }
            }
            k in exact -> canonical
            else -> null
        }
    }

    companion object {
        private val DIGITS = Regex("\\d+")
        private val STUCK = Regex("(?<=\\d)(?=\\p{L})|(?<=\\p{L})(?=\\d)")

        /** «8por 78» → «8 por 78»: the phrase as written, with digits and words apart and single spaces. */
        fun tidy(text: String) = text.replace(STUCK, " ").replace(Regex("\\s+"), " ").trim()
        fun key(text: String) = IntentDataset.key(tidy(text))
        private fun shape(key: String) = key.replace(DIGITS, "#")
        private fun numbers(key: String) = DIGITS.findAll(key).map { it.value.trimStart('0').ifEmpty { "0" } }.toList()

        /** What keeps the file safe: an allowed intent without a template, a short clean text with a word or a number. */
        fun valid(intent: String, text: String): Boolean {
            if (DatasetIntents.canonical[intent] == null || DatasetIntents.template(intent)?.let(Templates::has) == true) return false
            if (text.length !in 2..LearnedRules.MAX_VARIANT || text != text.trim()) return false
            if (text.any { it.isISOControl() || it in "<>{}[]\\`|" } || text.none(Char::isLetterOrDigit)) return false
            return key(text).isNotBlank()
        }
    }
}

/** RS's and the chat's handle on `learned_intents.lucia` ([com.zirakusa.gatewayhub.assistant.local.LearnedStore]; a fake in tests). */
internal interface LearnedControls {
    val learned: LearnedRules
    /** «Descargas/model/» when the file is kept in the shared folder; null while only inside Arka. */
    val where: String?
    /** «Refuerzo humano»: [texts] kept as a verified rule of [intent] ([LearnedRules.addHuman]). */
    fun keepHuman(intent: String, texts: List<String>): SaveOutcome = SaveOutcome.Refused(RecoveryFailure.STORAGE)
    /** Moves [intent] to [category] (null: back to its default), saves at once and tells [done] where it went. */
    fun setCategory(intent: String, category: String?, done: (Saved) -> Unit = {})
    fun remove(intent: String, text: String)
    /** Where a write ended up. */
    enum class Saved { SHARED, PRIVATE, FAILED }
}
