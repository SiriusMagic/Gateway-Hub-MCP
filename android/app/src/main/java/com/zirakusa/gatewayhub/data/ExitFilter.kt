package com.zirakusa.gatewayhub.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * The last look before anything leaves the phone: verification codes, PINs, passwords, cards and accounts are hidden in
 * every text, and the apps that hold messages, calls or contacts are never read for the exit ([privateSource]). Pure.
 *
 * Two looks: the patterns below, text by text, and [Secrets] over everything that travels together, so that a hint in one
 * field or message («tu código:») still hides the number in the next. It works by patterns: `CHANGELOG.md` says what can
 * still get through.
 */
object ExitFilter {
    // Edges of a word. Not «\b»: over a long run of loose accents Java looks back to its start at every step.
    private const val L = "(?<![\\p{L}\\p{N}_])"
    private const val R = "(?![\\p{L}\\p{N}_])"
    private val codeWords = Regex("(c[oó]digos?|code|verificaci[oó]n|verification|${L}otp$R|${L}pin$R|contrase[nñ]as?|password|${L}claves?$R|token|2fa|" +
        "autenticaci[oó]n|${L}cvv$R|${L}cvc$R|transferencia|tarjeta)", RegexOption.IGNORE_CASE)
    /** 3–8 digits, whole, in one piece or split in groups («482 913», «48-29-13»); not a decimal nor part of a longer number. */
    private val digits = Regex("(?<![\\d])(?<!\\d[.,])(?:\\d{3,8}|\\d{2,4}(?:[- ]\\d{2,4}){1,3})(?!\\d)(?![.,]\\d)")
    /** Cards: 15 to 19 digits together that pass Luhn, or written in fours («4539 1488 0343 6467»). */
    private val card = Regex("(?<!\\d)(?:\\d{15,19}|(?:\\d{4}[ -]){3}\\d{1,7})(?!\\d)")
    private val bankWords = Regex("(${L}cuentas?$R|${L}ahorros?$R|${L}corriente$R|${L}bancos?$R|bancari|tarjeta|${L}iban$R|${L}cci$R|${L}cbu$R|${L}clabe$R|transferencia)", RegexOption.IGNORE_CASE)
    /** Account numbers: 9 to 24 digits, with or without separators, only next to [bankWords] (else it may be a phone or an id). */
    private val account = Regex("(?<!\\d)\\d(?:[ -]?\\d){8,23}(?!\\d)")
    /** «mi clave es Azul-22», «password: x», «tu código es AB12». */
    private val secret = Regex("($L(?:contrase[nñ]a|clave|password|pin|token|c[oó]digo)$R(?:[^\\n]{0,20}?\\ses\\s+|\\s*[:=]\\s*))(\\S+)", RegexOption.IGNORE_CASE)
    /** Fields whose whole value is a secret («password», «accessToken», «clave»); «next_page_token» is not. */
    private val secretKey = Regex("(contrase[nñ]a|passw(or)?d|passcode|passphrase|\\bclave\\b|\\bpin\\b|\\bnip\\b|\\botp\\b|\\bcvv\\b|\\bcvc\\b|\\bsecret\\b|" +
        "\\b(access|auth|refresh|session|bearer|id|api) (token|key)\\b|^token$)", RegexOption.IGNORE_CASE)

    private fun hide(m: String) = m.map { if (it.isDigit()) '•' else it }.joinToString("")

    private fun luhn(number: String): Boolean = number.filter(Char::isDigit).reversed().mapIndexed { i, c ->
        (c - '0').let { if (i % 2 == 0) it else (it * 2).let { d -> if (d > 9) d - 9 else d } }
    }.sum() % 10 == 0

    /** What the patterns see in one text by itself: the same text with «•» in place, and the [secret]s, written as «••••». */
    private class Seen(val text: String, val secrets: List<IntRange>)
    private fun patterns(text: String, bank: Boolean): Seen {
        var a = card.replace(text) { if (it.value.any { c -> !c.isDigit() } || luhn(it.value)) hide(it.value) else it.value }
        if (bank || bankWords.containsMatchIn(a)) a = account.replace(a) { hide(it.value) }
        if (!codeWords.containsMatchIn(a)) return Seen(a, emptyList())
        val secrets = ArrayList<IntRange>()
        a = secret.replace(a) { m -> m.groups[2]!!.let { secrets += it.range; m.groupValues[1] + "•".repeat(it.value.length) } }
        return Seen(digits.replace(a) { hide(it.value) }, secrets)
    }

    fun clean(text: String): String = Sheet().run { val t = add(text, 0); show(t) as String }

    /** Every text and number inside [value], cleaned together; also JSON kept inside a text. */
    fun clean(value: Any?): Any? = Sheet().run { val v = add(value, 0); show(v) }

    /** A chat completions request: its messages (together, the instructions apart), and what its tools say of themselves. */
    fun request(body: JSONObject): JSONObject = JSONObject().also { out ->
        for (k in body.keys()) out.put(k, when (k) {
            "messages" -> body.optJSONArray(k)?.let(::messages) ?: clean(body.get(k))
            "tools" -> body.optJSONArray(k)?.let(::tools) ?: clean(body.get(k))
            // «max_tokens: 2000» is Arka's own limit, not somebody's token.
            in LIMITS -> body.get(k).let { if (it is Number) it else clean(it) }
            else -> clean(body.get(k))
        })
    }

    private fun messages(list: JSONArray): JSONArray {
        val talk = Sheet()
        val out = (0 until list.length()).map { i ->
            val m = list.opt(i) as? JSONObject ?: return@map talk to talk.add(list.opt(i), 1)
            // Arka's own instructions talk of «identificadores» or «códigos»: that says nothing about the person's words.
            val sheet = if (m.optString("role") == "system") Sheet() else talk
            sheet to sheet.message(m)
        }
        return JSONArray().also { a -> out.forEach { (sheet, m) -> a.put(sheet.show(m)) } }
    }

    /** A tool whose name would have to be hidden is not offered: the model could not call it. */
    private fun tools(list: JSONArray): JSONArray = JSONArray().also { out ->
        for (i in 0 until list.length()) {
            val tool = list.opt(i)
            val name = (tool as? JSONObject)?.optJSONObject("function")?.optString("name").orEmpty()
            if (clean(name.replace(serverPrefix, "")).count { it == '•' } < 4) out.put(words(tool, 0))
        }
    }
    /** The start [com.zirakusa.gatewayhub.assistant.agent.ServerRules.toolName] gives: a number of Arka's own. */
    private val serverPrefix = Regex("^mcp\\d{1,5}__")
    /** A schema: only its texts are looked at, one by one; its limits («maxLength») are not the person's. */
    private fun words(value: Any?, depth: Int): Any? = when {
        depth > MAX_DEPTH -> clean(value.toString())
        value is String -> clean("$SCHEMA$value").removePrefix(SCHEMA)
        value is JSONObject -> JSONObject().also { o -> value.keys().forEach { k -> o.put(clean("$SCHEMA$k").removePrefix(SCHEMA), if (depth == 1 && k == "name") value.get(k) else words(value.get(k), depth + 1)) } }
        value is JSONArray -> JSONArray().also { a -> (0 until value.length()).forEach { a.put(words(value.get(it), depth + 1)) } }
        else -> value
    }

    private val LIMITS = setOf("temperature", "max_tokens")
    private const val SCHEMA = "dato "
    private const val MAX_DEPTH = 40

    /**
     * Everything that travels together written on one sheet, each text knowing its place, so that [Secrets] reads it as the
     * other side will: «titulo: Tu código», «texto: 4829».
     */
    private class Sheet {
        private val all = StringBuilder()
        private val seen by lazy { Secrets.Masked(all.toString(), chat = true) }

        private sealed interface Piece
        private class Fixed(val value: Any?) : Piece
        private class Words(val from: Int, val until: Int, val value: Any, val seen: Seen) : Piece
        private class Fields(val list: List<Triple<String, Words, Any>>) : Piece
        private class Items(val list: List<Any>) : Piece
        private class Inside(val piece: Any) : Piece

        /** So far apart that two numbers are not read as one, but the hint still reaches. */
        private fun gap(size: Int) { repeat(size) { all.append('\n') } }

        /** The object being written talks of a bank account in one of its fields: «banco: Pichincha», «numero: 0991234567». */
        private var bank = false
        fun text(s: String): Any = written(s, s)
        private fun written(s: String, value: Any): Words { val from = all.length; all.append(s); return Words(from, all.length, value, patterns(s, bank)) }
        private val none = Seen("", emptyList())
        /** A field name of the protocol. */
        private fun name(k: String) = Words(all.length, all.length, k, none)

        /** [w] with what either look hides; null when nothing is. Whole pieces: half a code must not stay because one look saw only the other half. */
        private fun shown(w: Words): String? {
            val original = all.substring(w.from, w.until)
            val marked = w.seen.text
            fun first(i: Int) = marked[i] != original[i]
            fun hidden(i: Int) = first(i) || seen.hides(w.from + i)
            if (original.indices.none(::hidden)) return null
            return buildString {
                var i = 0
                while (i < original.length) {
                    if (!hidden(i)) { append(original[i++]); continue }
                    val start = i
                    while (i < original.length && hidden(i)) i++
                    // «G-482913»: the letter before the dash is the sender's, not the code's.
                    val sender = i - start > 2 && original[start].isLetter() && original[start + 1] == '-' && !first(start)
                    if ((start + (if (sender) 1 else 0) until i).any { original[it].isLetterOrDigit() && !first(it) }) { append("•".repeat(seen.count(w.from + start, w.from + i).coerceAtLeast(1))); continue }
                    var k = start
                    while (k < i) {
                        val secret = w.seen.secrets.firstOrNull { it.first == k }
                        if (secret == null) append(marked[k++]) else { append("••••"); k = secret.last + 1 }
                    }
                }
            }
        }

        fun add(value: Any?, depth: Int, key: String = ""): Any = when {
            depth > MAX_DEPTH -> text(value.toString())
            value is JSONObject -> Fields(value.keys().asSequence().toList().also { keys ->
                bank = keys.any { k -> bankWords.containsMatchIn(spaced(k)) || (value.get(k) as? String)?.let(bankWords::containsMatchIn) == true }
            }.map { k ->
                val here = bank
                val label = spaced(k)
                val name = written(label, k)
                all.append(": ")
                val v = value.get(k)
                val piece = if (v is String && v.length <= MAX_SECRET && v.isNotBlank() && secretKey.containsMatchIn(label)) Fixed("••••") else add(v, depth + 1, label)
                gap(if (v is Number) WIDE else FIELD)
                bank = here
                Triple(k, name, piece)
            }).also { bank = false }
            value is JSONArray -> Items((0 until value.length()).map { i -> value.get(i).let { v -> add(v, depth + 1, key).also { if (v is String || Secrets.level(key) >= Secrets.Level.CODE) all.append(", ") else gap(WIDE) } } })
            value is String -> json(value)?.let { Inside(add(it, depth + 1)) } ?: text(value)
            value is Number -> if (moment(value, key)) Fixed(value) else written(value.toString(), value)
            else -> Fixed(value)
        }

        /** One message; the ids and names the other side gave are sent back as they came. */
        fun message(m: JSONObject): Any = Fields(m.keys().asSequence().toList().map { k ->
            val v = m.get(k)
            val none = name(k)
            val piece: Any = when {
                k == "role" || k == "tool_call_id" -> Fixed(v)
                k == "tool_calls" && v is JSONArray -> Items((0 until v.length()).map { i -> (v.opt(i) as? JSONObject)?.let(::call) ?: add(v.opt(i), 1) })
                else -> add(v, 1)
            }
            gap(FIELD)
            Triple(k, none, piece)
        })
        private fun call(c: JSONObject): Any = Fields(c.keys().asSequence().toList().map { k ->
            val none = name(k)
            val v = c.get(k)
            Triple(k, none, when {
                k == "id" || k == "type" || k == "index" || k == "name" -> Fixed(v)
                k == "function" && v is JSONObject -> call(v)
                // Its arguments must still be JSON once something in them is hidden.
                k == "arguments" && v is String -> runCatching { JSONObject(v) }.getOrNull()?.let { Inside(add(it, 1)) } ?: text(v)
                else -> add(v, 1)
            }).also { gap(FIELD) }
        })

        /** JSON written by Arka or an app; anything a reader could understand otherwise is looked at as plain text. */
        private fun json(s: String): Any? {
            if (s.length < 2 || s[0] != '{' && s[0] != '[') return null
            return try { (if (s[0] == '{') JSONObject(s) else JSONArray(s)).takeIf { it.toString() == s } } catch (_: Exception) { null } catch (_: StackOverflowError) { null }
        }

        fun show(piece: Any): Any? = when (piece) {
            is Words -> shown(piece) ?: piece.value
            is Fields -> JSONObject().also { o -> piece.list.forEach { (key, name, v) ->
                var k = shown(name) ?: key
                while (o.has(k)) k += "•"
                o.put(k, show(v))
            } }
            is Items -> JSONArray().also { a -> piece.list.forEach { a.put(show(it)) } }
            is Inside -> show(piece.piece).toString()
            else -> (piece as Fixed).value
        }

        /** Milliseconds since 1970 (from 2017 on), what the family's apps use as date and id; never under a suspicious name. */
        private fun moment(value: Number, key: String) = value is Long && value in 1_500_000_000_000..1_999_999_999_999 && Secrets.level(key) == Secrets.Level.PLAIN
        /** «securityCode», «codigo_banco» → words. */
        private fun spaced(key: String) = buildString { key.forEachIndexed { i, c -> if (i > 0 && c.isUpperCase() && key[i - 1].isLowerCase()) append(' '); append(if (c == '_') ' ' else c) } }
    }

    private const val MAX_SECRET = 200
    private const val FIELD = 5
    private const val WIDE = 10

    /** What holds messages or notifications: hidden codes also for the phone's own model. */
    fun messageSource(appKey: String, tool: String): Boolean =
        appKey == "sms" || tool.startsWith("sms_") || "notif" in tool.lowercase() || "message" in tool.lowercase()

    private val privateApps = setOf("sms", "telefono", "contactos", "walkie")
    private val privateWords = setOf("sms", "phone", "call", "calls", "contact", "contacts", "walkie", "chat", "chats")
    /**
     * What is never offered to the exit nor read for it: messages, notifications, the call log, contacts and Walkie-Talkie
     * (whole apps, whatever their tools are called), and any other app's tool named after them.
     */
    fun privateSource(appKey: String, tool: String): Boolean =
        appKey in privateApps || messageSource(appKey, tool) || tool.lowercase().split('_', '.', '-').any { it in privateWords }
}

/** What the exit writes: it can only be made here, always filtered. The gate ([NetGate]) takes nothing else for the exit. */
internal class ExitBody private constructor(val bytes: ByteArray) {
    companion object {
        /** A chat completions request with the person's [model]. */
        fun chat(body: String, model: String) = ExitBody(ExitFilter.request(JSONObject(body)).put("model", model).toString().toByteArray())

        /** A JSON-RPC message for an MCP server: its parameters filtered; the tool's name is the server's own. */
        fun rpc(message: String) = ExitBody(JSONObject(message).also { m ->
            val params = m.optJSONObject("params") ?: return@also
            if (m.optString("method") == "tools/call") params.put("arguments", ExitFilter.clean(params.opt("arguments")))
            else m.put("params", ExitFilter.clean(params as Any))
        }.toString().toByteArray())
    }
}
