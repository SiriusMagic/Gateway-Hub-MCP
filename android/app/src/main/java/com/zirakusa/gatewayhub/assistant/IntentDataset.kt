package com.zirakusa.gatewayhub.assistant

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/**
 * The intents a dataset phrase may point to, and nothing else: Lucía's own actions (stable ids, «lucia.alarm_set») and
 * the family tools (their tool name, «calc_evaluate»). Each has a canonical phrase the rules already know
 * ([Examples]); a dataset phrase is only ever another way of saying that one. Pure.
 */
internal object DatasetIntents {
    /** Lucía's own actions: a stable id for each of [Examples.actions] (the same order; [DatasetTest] checks it). */
    private val luciaIds = listOf(
        "open_app", "play_from_position", "play_song", "play_recommended", "pause_music", "next_song",
        "volume_up", "volume_set", "alarm_set", "timer_set", "call", "message_send", "time_now", "date_today",
        "weather_now", "agenda_today", "greeting", "note_add", "tally_start", "flashlight_on", "flashlight_off",
        "call_answer", "call_hang_up", "photo_take", "qr_scan", "speed_test", "math_add", "math_subtract",
        "screen_off", "screenshot", "brightness_down", "security_check",
    ).map { "lucia.$it" }

    /** Intent id → the canonical phrase it stands for. */
    val canonical: Map<String, String> by lazy { luciaIds.zip(Examples.actions).toMap() + Examples.tools }

    /** Intents whose canonical phrase is a template ([Templates]): the person's name or message is a variable, not «Luis». */
    private val templates = mapOf(
        "lucia.call" to "llama a {${Templates.CONTACT}}",
        "lucia.message_send" to "manda un mensaje a {${Templates.CONTACT}} que {${Templates.BODY}}",
    )

    /** What [intent] is shown and asked as: its template when it has one, else its canonical phrase. */
    fun template(intent: String): String? = templates[intent] ?: canonical[intent]

    private val byPhrase by lazy { canonical.entries.associate { (id, phrase) -> phrase to id } }

    /** The intent of one of the rules shown in RS. */
    fun of(rule: Examples.Rule): String? = rule.tool ?: byPhrase[rule.phrase]

    /** The app whose RS group shows [intent] (null: Lucía's own). */
    fun app(intent: String): String? = Examples.rules.firstOrNull { of(it) == intent }?.app

    /** «pon una alarma a las 7» and «pon alarma a las 7» are the same order: what the rules decide, compared. */
    private fun sameOrder(a: Command, b: Command) = a.action == b.action && a["tool"] == b["tool"] && a["app"] == b["app"] &&
        a["key"] == b["key"] && (a["volume_step"] == null) == (b["volume_step"] == null)

    private fun parse(text: String, today: LocalDate): Command {
        val c = Parser.parse(text, today)
        return if (c.action != Action.UNKNOWN) c else Meaning.understand(text) { Parser.parse(it, today) } ?: c
    }

    /**
     * Whether [phrase] may stand for [intent]: the rules either don't know it (that is why it is in the dataset) or
     * already understand it as the same order. A phrase the rules read as something else is refused.
     */
    fun agrees(phrase: String, intent: String, today: LocalDate): Boolean {
        val c = parse(Templates.sample(phrase), today)
        if (c.action == Action.UNKNOWN) return true
        val target = (if (Templates.has(phrase)) template(intent) else canonical[intent]) ?: return false
        return sameOrder(c, parse(Templates.sample(target), today))
    }
}

/** One way of saying an intent. [lang]: ISO 639-1 («es», «en»). [generated]: written by a model, not by a person. */
internal data class DatasetPhrase(val intent: String, val text: String, val lang: String, val generated: Boolean)

/**
 * Lucía's dataset of phrases (`intents_dataset.lucia`): canonical intent → its phrases with their language. Matching is
 * a map lookup, offline and instant: the exact sentence, or the same sentence with other numbers («pon un temporizador
 * de 10 minutos» from a phrase written with 5), which are carried into the canonical order. Immutable; pure.
 */
internal class IntentDataset private constructor(val phrases: List<DatasetPhrase>) {
    private val plain = phrases.filterNot { Templates.has(it.text) }
    private val templated = phrases.filter { Templates.has(it.text) }
    private val exact: Map<String, DatasetPhrase> = plain.associateBy { key(it.text) }
    private val shapes: Map<String, DatasetPhrase> = plain.associateBy { shape(key(it.text)) }

    val size get() = phrases.size
    val languages: List<String> get() = phrases.map { it.lang }.distinct().sorted()
    fun of(intent: String) = phrases.filter { it.intent == intent }

    /**
     * The canonical order for [said], with its numbers, or null when no phrase says it. A template phrase
     * («telefonea a {contacto}») gives its intent's template filled with what was said («llama a Kuri»).
     */
    fun match(said: String): String? {
        val k = key(said)
        if (k.isBlank()) return null
        exact[k]?.let { p -> return order(p, numbers(k)) }
        shapes[shape(k)]?.let { p -> return order(p, numbers(k)) }
        for (p in templated) {
            val values = Templates.match(p.text, said) ?: continue
            val template = DatasetIntents.template(p.intent)?.takeIf(Templates::has) ?: continue
            return Templates.fill(template, values)
        }
        return null
    }

    /** [p]'s canonical phrase with [said]'s numbers in the places [p] had them. */
    private fun order(p: DatasetPhrase, said: List<String>): String? {
        val canonical = DatasetIntents.canonical[p.intent] ?: return null
        val mine = numbers(key(p.text))
        if (said == mine) return canonical
        if (said.size != mine.size) return null
        val target = Words.normalize(canonical)
        val slots = Regex("\\d+").findAll(target).toList()
        val used = BooleanArray(slots.size)
        val replace = arrayOfNulls<String>(slots.size)
        mine.forEachIndexed { i, value ->
            val j = slots.indices.firstOrNull { !used[it] && slots[it].value == value } ?: return null
            used[j] = true
            replace[j] = said[i]
        }
        val out = StringBuilder(target)
        for (j in slots.indices.reversed()) replace[j]?.let { out.replace(slots[j].range.first, slots[j].range.last + 1, it) }
        return out.toString()
    }

    /** The dataset with [more] added (a phrase already there keeps its first intent); beyond the limits, the rest waits. */
    fun plus(more: List<DatasetPhrase>): IntentDataset {
        val out = LinkedHashMap<String, DatasetPhrase>()
        phrases.forEach { out[key(it.text)] = it }
        val perIntent = phrases.groupingBy { it.intent }.eachCount().toMutableMap()
        for (p in more) {
            val k = key(p.text)
            if (k.isBlank() || k in out || out.size >= MAX_PHRASES || (perIntent[p.intent] ?: 0) >= MAX_PER_INTENT) continue
            out[k] = p
            perIntent[p.intent] = (perIntent[p.intent] ?: 0) + 1
        }
        return if (out.size == phrases.size) this else IntentDataset(out.values.toList())
    }

    fun minus(p: DatasetPhrase) = IntentDataset(phrases.filter { key(it.text) != key(p.text) })

    fun toJson(): String = JSONObject().put("schema", SCHEMA).put("version", VERSION).put("intents", JSONArray(
        phrases.groupBy { it.intent }.map { (intent, list) ->
            JSONObject().put("intent", intent).put("phrases", JSONArray(list.map { p ->
                JSONObject().put("text", p.text).put("lang", p.lang).put("generated", p.generated)
            }))
        })).toString(2)

    /** What reading a file gave: the valid phrases and how many were dropped; [ok] false when the file itself is not one. */
    data class Read(val dataset: IntentDataset, val dropped: Int, val ok: Boolean)

    companion object {
        const val FILE = "intents_dataset.lucia"
        const val SCHEMA = "arka.lucia.intents"
        const val VERSION = 1
        const val MAX_BYTES = 1024 * 1024
        const val MAX_PHRASES = 4000
        const val MAX_PER_INTENT = 60
        const val MAX_TEXT = 120
        val LANGUAGES = setOf("es", "en", "pt", "fr", "it", "de")
        private val PHRASE_KEYS = setOf("text", "lang", "generated")
        private val INTENT_KEYS = setOf("intent", "phrases")

        val EMPTY = IntentDataset(emptyList())

        fun key(text: String) = LearnedIntents.key(text)
        private fun shape(key: String) = key.replace(Regex("\\d+"), "#")
        private fun numbers(key: String) = Regex("\\d+").findAll(key).map { it.value.trimStart('0').ifEmpty { "0" } }.toList()

        /**
         * One phrase checked against the schema's rules: an allowed intent, a known language, a clean short text with
         * letters and exactly the canonical phrase's numbers (so they can be carried over), and the rules agreeing.
         */
        fun valid(p: DatasetPhrase, today: LocalDate): Boolean {
            val text = p.text
            if (Templates.has(text)) return validTemplate(p, today)
            val canonical = DatasetIntents.canonical[p.intent] ?: return false
            // A name or message fixed in the phrase («telefonea a Luis») would always call Luis: those intents take templates.
            if (DatasetIntents.template(p.intent)?.let(Templates::has) == true) return false
            if (p.lang !in LANGUAGES || text.length !in 2..MAX_TEXT || text != text.trim()) return false
            if (text.any { it.isISOControl() || it in "<>{}[]\\`|" } || text.none(Char::isLetter)) return false
            val k = key(text)
            if (k.isBlank()) return false
            if (numbers(k).sorted() != numbers(key(canonical)).sorted()) return false
            return DatasetIntents.agrees(text, p.intent, today)
        }

        /**
         * A template phrase: only known variables, exactly those of its intent's template (which must have them), a clean
         * literal part with letters and the template's numbers, and the rules agreeing once filled with sample values.
         */
        private fun validTemplate(p: DatasetPhrase, today: LocalDate): Boolean {
            val template = DatasetIntents.template(p.intent)?.takeIf(Templates::has) ?: return false
            val text = p.text
            if (p.lang !in LANGUAGES || text.length !in 2..MAX_TEXT || text != text.trim() || !Templates.wellFormed(text)) return false
            if (Templates.slots(text).toSet() != Templates.slots(template).toSet()) return false
            val literal = Templates.literal(text)
            if (literal.any { it.isISOControl() || it in "<>{}[]\\`|" } || literal.none(Char::isLetter)) return false
            if (numbers(key(literal)).sorted() != numbers(key(Templates.literal(template))).sorted()) return false
            return DatasetIntents.agrees(text, p.intent, today)
        }

        /** Builds a dataset from [list], keeping only [valid] phrases. */
        fun of(list: List<DatasetPhrase>, today: LocalDate = LocalDate.now()): Read {
            val good = list.filter { valid(it, today) }
            val dataset = EMPTY.plus(good)
            return Read(dataset, list.size - dataset.size, ok = true)
        }

        /**
         * Reads a `.lucia` file strictly: the right schema and version, then each intent and phrase with exactly the
         * expected fields and types. Anything else is dropped (and counted), never trusted, never a crash.
         */
        fun read(text: String?, today: LocalDate = LocalDate.now()): Read {
            val bad = Read(EMPTY, 0, ok = false)
            if (text == null || text.length > MAX_BYTES) return bad
            val root = runCatching { JSONObject(text) }.getOrNull() ?: return bad
            if (root.optString("schema") != SCHEMA || root.opt("version") != VERSION) return bad
            val intents = root.opt("intents") as? JSONArray ?: return bad
            val found = mutableListOf<DatasetPhrase>()
            var dropped = 0
            for (i in 0 until intents.length()) {
                val o = intents.opt(i) as? JSONObject
                val intent = o?.opt("intent") as? String
                val list = o?.opt("phrases") as? JSONArray
                if (o == null || intent == null || list == null || o.keys().asSequence().any { it !in INTENT_KEYS } ||
                    intent !in DatasetIntents.canonical) {
                    dropped += (list?.length() ?: 1)
                    continue
                }
                for (j in 0 until list.length()) {
                    val p = list.opt(j) as? JSONObject
                    val phrase = p?.let {
                        val t = it.opt("text") as? String
                        val lang = it.opt("lang") as? String
                        val generated = it.opt("generated") as? Boolean
                        if (t == null || lang == null || generated == null || it.keys().asSequence().any { k -> k !in PHRASE_KEYS }) null
                        else DatasetPhrase(intent, t, lang, generated)
                    }
                    if (phrase == null) dropped++ else found += phrase
                }
            }
            val made = of(found, today)
            return Read(made.dataset, dropped + made.dropped, ok = true)
        }
    }
}
