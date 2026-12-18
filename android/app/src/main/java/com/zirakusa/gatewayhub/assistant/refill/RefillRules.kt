package com.zirakusa.gatewayhub.assistant.refill

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * «Rellenado»: while the phone charges, Arka fills in what the family is missing. [LIMITED_API] uses the person's API
 * for the failed orders, a few a day; [UNLIMITED_API] the same API with no daily limit (a big model they pay for, or
 * their own server); [UNLIMITED_LOCAL] only the model on the phone. Recordings (Whisper) and Stone's lyrics and tags
 * (lrclib.net, iTunes, by Stone itself) are the same in all; only how many per charge changes.
 */
enum class RefillMode { LIMITED_API, UNLIMITED_API, UNLIMITED_LOCAL;
    val usesApi get() = this != UNLIMITED_LOCAL
}

/** Whose API: DeepSeek (the key in Ajustes › Modelos y API) or the person's own OpenAI‑compatible server. */
/** [CLAUDE]: only the «API» chat; Rellenado keeps using the DeepSeek key, if there is one. */
enum class ApiProvider { DEEPSEEK, CUSTOM, CLAUDE }

/** The person's own server: «https://…/v1» (or the whole «…/chat/completions»), a model name and, if it needs one, a key. */
object CustomApi {
    const val MAX_URL = 200

    /** The chat completions address for what the person typed, or null when it is not a plain https address. */
    fun endpoint(typed: String): String? {
        val url = typed.trim().takeIf { it.length in 9..MAX_URL } ?: return null
        val m = Regex("^https://([A-Za-z0-9.-]+)(:[0-9]{1,5})?(/[A-Za-z0-9._~/-]*)?$").matchEntire(url) ?: return null
        val host = m.groupValues[1]
        if (host.startsWith('.') || host.endsWith('.') || ".." in host || '.' !in host && host != "localhost") return null
        val path = m.groupValues[3].trimEnd('/')
        return "https://" + host + m.groupValues[2] + (if (path.endsWith("/chat/completions")) path else "$path/chat/completions")
    }

    fun validModel(model: String) = Regex("^[A-Za-z0-9._:/@-]{1,100}$").matches(model.trim())

    /** The same request with the person's model in place of DeepSeek's. */
    fun withModel(body: String, model: String): String = JSONObject(body).put("model", model.trim()).toString()
}

/** How much one charge may do: failed orders to classify, recordings to write down, songs to look up. */
data class RefillLimits(val orders: Int, val recordings: Int, val songs: Int)

object Refill {
    /** DeepSeek calls a day in [RefillMode.LIMITED_API] (the person pays them). */
    const val API_PER_DAY = 10
    /** A failed order given up after this many tries (it stays in «No reconocidas»). */
    const val MAX_TRIES = 3

    fun limits(mode: RefillMode) = when (mode) {
        RefillMode.LIMITED_API -> RefillLimits(orders = API_PER_DAY, recordings = 5, songs = 10)
        RefillMode.UNLIMITED_API, RefillMode.UNLIMITED_LOCAL -> RefillLimits(orders = 200, recordings = 50, songs = 200)
    }

    /** API calls still allowed today, given what was used on [usedDay] ("yyyy-MM-dd"); only [RefillMode.LIMITED_API] counts. */
    fun apiLeft(mode: RefillMode, today: String, usedDay: String?, used: Int) = when {
        mode != RefillMode.LIMITED_API -> Int.MAX_VALUE
        usedDay == today -> (API_PER_DAY - used).coerceAtLeast(0)
        else -> API_PER_DAY
    }

    /** MCP error codes that mean «that tool (or app function) does not exist»: a new function to add. */
    val MISSING_TOOL = setOf("UNKNOWN_TOOL", "TOOL_UNAVAILABLE", "METHOD_NOT_FOUND", "NOT_IMPLEMENTED")
}

/** What a failure was: an order Mocos did not understand, an MCP call that failed, or a step of the «Rellenado». */
enum class FailureKind { ORDER, MCP, REFILL }

/** Where it stands: waiting for a try, turned into a rule, written as a «.newfuncion», or given up. */
enum class FailureState { PENDING, LEARNED, NEW_FUNCTION, GAVE_UP }

/**
 * One line of the failure history. [subject]: what was said (an order) or `app/tool` (MCP, «Rellenado»); [code]: why;
 * [note]: what the «Rellenado» did with it (the rule learned, the file written).
 */
data class Failure(
    val kind: FailureKind, val subject: String, val app: String, val code: String, val at: Long,
    val times: Int = 1, val state: FailureState = FailureState.PENDING, val tries: Int = 0, val note: String = "",
) {
    val key get() = kind.name + "|" + FailureLog.normal(subject) + "|" + code

    /** Whether it asks for something Lucía or the app cannot do yet. */
    val missingFunction get() = when (kind) {
        FailureKind.ORDER -> code == "NO_MATCH"
        else -> code in Refill.MISSING_TOOL
    }
}

/**
 * The failure history, newest first, without duplicates (the same thing failing again moves to the top and counts one
 * more). Only inside Arka; pure, [FailureFile] keeps it.
 */
class FailureLog(items: List<Failure> = emptyList()) {
    var items: List<Failure> = items.take(MAX); private set

    fun add(f: Failure): FailureLog {
        val old = items.firstOrNull { it.key == f.key }
        val next = if (old == null) f else f.copy(times = old.times + 1, state = if (old.state == FailureState.LEARNED) FailureState.PENDING else old.state,
            tries = old.tries, note = old.note)
        return FailureLog(listOf(next) + items.filterNot { it.key == f.key })
    }

    fun mark(key: String, state: FailureState, note: String = ""): FailureLog =
        FailureLog(items.map { if (it.key == key) it.copy(state = state, note = note.take(200)) else it })

    /** One more try that did not settle it; after [Refill.MAX_TRIES] it is given up. */
    fun tried(key: String): FailureLog = FailureLog(items.map {
        if (it.key != key) it else it.copy(tries = it.tries + 1, state = if (it.tries + 1 >= Refill.MAX_TRIES) FailureState.GAVE_UP else it.state)
    })

    fun pending(kind: FailureKind) = items.filter { it.kind == kind && it.state == FailureState.PENDING }

    fun clear() = FailureLog()

    fun toJson(): String = JSONObject().put("version", 1).put("failures", JSONArray(items.map { f ->
        JSONObject().put("kind", f.kind.name).put("subject", f.subject).put("app", f.app).put("code", f.code).put("at", f.at)
            .put("times", f.times).put("state", f.state.name).put("tries", f.tries).put("note", f.note)
    })).toString()

    companion object {
        const val MAX = 200
        const val FILE = "rellenado-fallos.json"

        fun fromJson(text: String?): FailureLog = runCatching {
            val a = JSONObject(text ?: return FailureLog()).getJSONArray("failures")
            FailureLog((0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val kind = FailureKind.entries.firstOrNull { it.name == o.optString("kind") } ?: return@mapNotNull null
                val subject = o.optString("subject").trim().take(200).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Failure(kind, subject, o.optString("app").take(40), o.optString("code").take(40), o.optLong("at"),
                    o.optInt("times", 1).coerceAtLeast(1),
                    FailureState.entries.firstOrNull { it.name == o.optString("state") } ?: FailureState.PENDING,
                    o.optInt("tries").coerceAtLeast(0), o.optString("note").take(200))
            })
        }.getOrDefault(FailureLog())

        /** Accents, case, punctuation and spaces aside. */
        fun normal(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9ñ/_ ]"), " ").replace(Regex("\\s+"), " ").trim()
    }
}

/**
 * «.newfuncion»: a function the person asked for that does not exist yet, written in «Descargas/model/» so the owner
 * knows what to add (FAMILIA.md §13: the function, its MCP tool and its intent in Arka). One file per request.
 */
object NewFunction {
    const val EXT = ".newfuncion"

    fun fileName(f: Failure): String {
        val slug = FailureLog.normal(f.subject).replace('/', '-').replace(' ', '-').replace(Regex("-+"), "-").trim('-')
        return (slug.ifBlank { "funcion" }).take(60) + EXT
    }

    fun text(f: Failure, guess: String?, zone: ZoneId, locale: Locale = Locale.forLanguageTag("es-EC")): String {
        val date = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale).format(Instant.ofEpochMilli(f.at).atZone(zone))
        val what = when (f.kind) {
            FailureKind.ORDER -> "Mocos no tiene ninguna orden que haga esto."
            else -> "La herramienta MCP «${f.subject}» no existe (${f.code})."
        }
        return buildString {
            appendLine("# Función nueva")
            appendLine()
            appendLine(if (f.kind == FailureKind.ORDER) "Lo que se pidió: «${f.subject}»" else "Lo que se llamó: ${f.subject}")
            if (f.app.isNotBlank()) appendLine("App: ${f.app}")
            appendLine("Veces: ${f.times} · Última: $date")
            appendLine("Por qué: $what")
            guess?.takeIf { it.isNotBlank() }?.let { appendLine("Pista del modelo: ${it.take(160)}") }
            appendLine()
            appendLine("Qué agregar (FAMILIA.md §13):")
            appendLine("- La función en la app, con su herramienta MCP y su prueba en McpTest.")
            appendLine("- Su intención en Arka: Skill + Examples + AllToolsTest.")
            appendLine("- Su fila en laucher-mcp/MCP-MAPA.md (python3 tools/mcp_map.py).")
        }
    }
}

/** What one charge did, for «Último rellenado» in Ajustes. */
data class RefillReport(
    val at: Long, val transcribed: Int = 0, val lyrics: Int = 0, val genres: Int = 0, val learned: Int = 0,
    val newFunctions: Int = 0, val failed: Int = 0, val stopped: Boolean = false,
) {
    /** Everything it filled in, as one number (the bar of the chart). */
    val work get() = transcribed + lyrics + genres + learned + newFunctions

    fun toJson(): String = JSONObject().put("at", at).put("transcribed", transcribed).put("lyrics", lyrics).put("genres", genres)
        .put("learned", learned).put("new_functions", newFunctions).put("failed", failed).put("stopped", stopped).toString()

    companion object {
        fun fromJson(text: String?): RefillReport? = runCatching {
            val o = JSONObject(text ?: return null)
            RefillReport(o.getLong("at"), o.optInt("transcribed"), o.optInt("lyrics"), o.optInt("genres"), o.optInt("learned"),
                o.optInt("new_functions"), o.optInt("failed"), o.optBoolean("stopped"))
        }.getOrNull()
    }
}

/** What a charge is doing now, for «Rellenando ahora: …» in Ajustes. */
enum class RefillStep { RECORDINGS, SONGS, ORDERS, TOOLS }

/** «Rellenado» off, on and waiting for the next charge, or filling right now. */
enum class RefillNow { OFF, WAITING, RUNNING }

object RefillStatus {
    /**
     * A step not touched for this long means Android stopped the job without telling (it never runs that long): it is
     * no longer «rellenando».
     */
    const val STALE_MS = 20 * 60_000L

    /** A fresh step is «rellenando» even with the switch off: «Empezar ahora» runs without it. */
    fun now(on: Boolean, step: RefillStep?, beat: Long, now: Long) = when {
        step != null && now - beat in 0..STALE_MS -> RefillNow.RUNNING
        !on -> RefillNow.OFF
        else -> RefillNow.WAITING
    }

    /** «Empezar ahora» can be tapped unless a run is already going (charging or not, switch on or off). */
    fun canStart(now: RefillNow) = now != RefillNow.RUNNING

    /** API calls made today ("yyyy-MM-dd"), from what was saved for [usedDay]. */
    fun apiUsed(today: String, usedDay: String?, used: Int) = if (usedDay == today) used.coerceAtLeast(0) else 0
}

/** «Analítica»: every charge added up, and the last few for the little chart. Pure; [RefillStore] keeps it. */
data class RefillStats(
    val charges: Int = 0, val transcribed: Int = 0, val lyrics: Int = 0, val genres: Int = 0, val learned: Int = 0,
    val newFunctions: Int = 0, val stopped: Int = 0, val recent: List<RefillReport> = emptyList(),
) {
    fun plus(r: RefillReport) = RefillStats(charges + 1, transcribed + r.transcribed, lyrics + r.lyrics, genres + r.genres,
        learned + r.learned, newFunctions + r.newFunctions, stopped + (if (r.stopped) 1 else 0), (recent + r).takeLast(RECENT))

    /** The bars: what each of the last charges did (oldest first), and the tallest, to scale them. */
    val bars get() = recent.map { it.work }
    val top get() = bars.maxOrNull()?.coerceAtLeast(1) ?: 1

    fun toJson(): String = JSONObject().put("charges", charges).put("transcribed", transcribed).put("lyrics", lyrics)
        .put("genres", genres).put("learned", learned).put("new_functions", newFunctions).put("stopped", stopped)
        .put("recent", JSONArray(recent.map { JSONObject(it.toJson()) })).toString()

    companion object {
        const val RECENT = 7

        fun fromJson(text: String?): RefillStats = runCatching {
            val o = JSONObject(text ?: return RefillStats())
            val a = o.optJSONArray("recent") ?: JSONArray()
            RefillStats(o.optInt("charges").coerceAtLeast(0), o.optInt("transcribed").coerceAtLeast(0), o.optInt("lyrics").coerceAtLeast(0),
                o.optInt("genres").coerceAtLeast(0), o.optInt("learned").coerceAtLeast(0), o.optInt("new_functions").coerceAtLeast(0),
                o.optInt("stopped").coerceAtLeast(0),
                (0 until a.length()).mapNotNull { RefillReport.fromJson(a.optJSONObject(it)?.toString()) }.takeLast(RECENT))
        }.getOrDefault(RefillStats())
    }
}

/** The failure history in numbers, for «Analítica». */
data class FailureCounts(val pending: Int, val learned: Int, val newFunctions: Int, val gaveUp: Int) {
    companion object {
        fun of(log: FailureLog) = log.items.groupingBy { it.state }.eachCount().let { c ->
            FailureCounts(c[FailureState.PENDING] ?: 0, c[FailureState.LEARNED] ?: 0, c[FailureState.NEW_FUNCTION] ?: 0, c[FailureState.GAVE_UP] ?: 0)
        }
    }
}

/** The phrase dataset in numbers: intents, phrases, how many a model wrote, and per language (most first). */
data class DatasetCounts(val intents: Int, val phrases: Int, val generated: Int, val languages: List<Pair<String, Int>>) {
    companion object {
        /** From (intent, lang, generated) of each phrase. */
        fun of(phrases: List<Triple<String, String, Boolean>>) = DatasetCounts(phrases.map { it.first }.distinct().size, phrases.size,
            phrases.count { it.third }, phrases.groupingBy { it.second }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key to it.value })
    }
}
