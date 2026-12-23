package com.zirakusa.gatewayhub.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.IOException
import java.net.URI
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/** «Salida a internet»: what the person may type, and what a chat completions answer holds. Pure. */
object ExitRules {
    const val MAX_URL = 200
    const val MAX_KEY = 500

    enum class Problem { ADDRESS, MODEL, KEY, KEYSTORE }

    /**
     * The chat completions address for what the person typed («https://mio.example», «…/v1», or the whole path), or null
     * when it is not a plain https address (no user, no query: a key never goes in the address).
     */
    fun endpoint(typed: String): String? {
        val url = typed.trim().takeIf { it.length in 9..MAX_URL } ?: return null
        val m = Regex("^https://([A-Za-z0-9.-]+)(:[0-9]{1,5})?(/[A-Za-z0-9._~/-]*)?$").matchEntire(url) ?: return null
        val host = m.groupValues[1]
        if (host.startsWith('.') || host.endsWith('.') || ".." in host || '.' !in host && host != "localhost") return null
        if (m.groupValues[2].drop(1).let { it.isNotEmpty() && it.toInt() !in 1..65535 }) return null
        val path = m.groupValues[3].trimEnd('/')
        return "https://" + host.lowercase() + m.groupValues[2] + when {
            path.isEmpty() -> "/v1/chat/completions"
            path.endsWith("/chat/completions") -> path
            else -> "$path/chat/completions"
        }
    }

    fun validModel(model: String) = Regex("^[A-Za-z0-9._:/@-]{1,100}$").matches(model.trim())
    /** A key as it travels in a header: printable, no spaces. */
    fun validKey(key: String) = key.length in 1..MAX_KEY && key.all { it.code in 33..126 }

    /** Scheme, host and port: a key only ever goes to the origin it was typed for. */
    fun origin(endpoint: String): String = URI(endpoint).let { "https://${it.host}:${if (it.port > 0) it.port else 443}" }

    /** The text of the first choice in a chat completions answer, or null when it is not one. */
    fun content(answer: String): String? = runCatching {
        JSONObject(answer).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }.getOrNull()
}

/**
 * The last look before anything leaves the phone: verification codes, PINs and passwords are hidden in every text, and
 * the apps that hold messages or notifications are never read for the exit ([privateSource]). Pure.
 */
object ExitFilter {
    private val codeWords = Regex("(c[oó]digos?|code|verificaci[oó]n|verification|\\botp\\b|\\bpin\\b|contrase[nñ]as?|password|\\bclaves?\\b|token|2fa|" +
        "autenticaci[oó]n|\\bcvv\\b|\\bcvc\\b|transferencia|tarjeta)", RegexOption.IGNORE_CASE)
    /** 3–8 digits, whole, in one piece or split in groups («482 913», «48-29-13»); not a decimal nor part of a longer number. */
    private val digits = Regex("(?<![\\d])(?<!\\d[.,])(?:\\d{3,8}|\\d{2,4}(?:[- ]\\d{2,4}){1,3})(?!\\d)(?![.,]\\d)")
    /** Cards: 15 to 19 digits together that pass Luhn, or written in fours («4539 1488 0343 6467»). */
    private val card = Regex("(?<!\\d)(?:\\d{15,19}|(?:\\d{4}[ -]){3}\\d{1,7})(?!\\d)")
    private val bankWords = Regex("(\\bcuentas?\\b|\\bahorros?\\b|\\bcorriente\\b|\\bbancos?\\b|bancari|tarjeta|\\biban\\b|\\bcci\\b|\\bcbu\\b|\\bclabe\\b|transferencia)", RegexOption.IGNORE_CASE)
    /** Account numbers: 9 to 24 digits, with or without separators, only next to [bankWords] (else it may be a phone or an id). */
    private val account = Regex("(?<!\\d)\\d(?:[ -]?\\d){8,23}(?!\\d)")
    /** «mi clave es Azul-22», «password: x», «tu código es AB12». */
    private val secret = Regex("(\\b(?:contrase[nñ]a|clave|password|pin|token|c[oó]digo)\\b(?:[^\\n]{0,20}?\\ses\\s+|\\s*[:=]\\s*))(\\S+)", RegexOption.IGNORE_CASE)

    private fun hide(m: String) = m.map { if (it.isDigit()) '•' else it }.joinToString("")

    private fun luhn(number: String): Boolean = number.filter(Char::isDigit).reversed().mapIndexed { i, c ->
        (c - '0').let { if (i % 2 == 0) it else (it * 2).let { d -> if (d > 9) d - 9 else d } }
    }.sum() % 10 == 0

    fun clean(text: String): String {
        var a = card.replace(text) { if (it.value.any { c -> !c.isDigit() } || luhn(it.value)) hide(it.value) else it.value }
        if (bankWords.containsMatchIn(a)) a = account.replace(a) { hide(it.value) }
        if (!codeWords.containsMatchIn(a)) return a
        return digits.replace(secret.replace(a) { it.groupValues[1] + "••••" }) { hide(it.value) }
    }

    /** Every text inside [value], cleaned; also JSON kept inside a text. */
    fun clean(value: Any?): Any? = when (value) {
        is String -> clean(value)
        is JSONObject -> JSONObject().also { o -> value.keys().forEach { k -> o.put(k, clean(value.get(k))) } }
        is JSONArray -> JSONArray().also { a -> (0 until value.length()).forEach { a.put(clean(value.get(it))) } }
        else -> value
    }

    /** What is inside the family's messages app, and any tool about notifications: never offered to the exit nor read for it. */
    fun privateSource(appKey: String, tool: String): Boolean =
        appKey == "sms" || tool.startsWith("sms_") || "notif" in tool.lowercase() || "message" in tool.lowercase()
}

/**
 * «Salida a internet»: the one way Arka talks to a model outside the phone, through the address of the person's own
 * Worker (OpenAI‑compatible). Off from the factory; off, nothing goes out, not even in the background. The key is sealed
 * in the Keystore, only travels in the Authorization header, only to the address it was typed for, and is never logged.
 */
object InternetExit {
    enum class Failure { OFF, KEY, BALANCE, BUSY, NETWORK, FORMAT }
    class Failed(val failure: Failure) : IOException(failure.name)

    private const val MAX_ANSWER = 512 * 1024
    /** Screens that asked whether the exit is ready are drawn again when it changes. */
    private var changes by mutableIntStateOf(0)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("exit", Context.MODE_PRIVATE)
    private fun secret(context: Context) = KeystoreSecret(context.applicationContext, "exit")

    /** The switch. Never on before the credentials of older versions are gone ([CredentialWipe]). */
    fun on(context: Context): Boolean { changes; return prefs(context).getBoolean("on", false) && CredentialWipe.ensure(context) }
    fun address(context: Context): String { changes; return prefs(context).getString("address", null).orEmpty() }
    fun model(context: Context): String { changes; return prefs(context).getString("model", null).orEmpty() }
    fun hasKey(context: Context): Boolean { changes; return secret(context).present }
    fun configured(context: Context) = ExitRules.endpoint(address(context)) != null && ExitRules.validModel(model(context))
    fun ready(context: Context) = on(context) && configured(context)

    /**
     * Keeps the address, the model and, when typed, the key. An empty [key] keeps the saved one, unless the address is now
     * another server's: then the old key is deleted. Null when saved, else what is wrong (and nothing changes).
     */
    fun save(context: Context, address: String, model: String, key: String): ExitRules.Problem? {
        val endpoint = ExitRules.endpoint(address) ?: return ExitRules.Problem.ADDRESS
        if (!ExitRules.validModel(model)) return ExitRules.Problem.MODEL
        val typed = key.trim()
        if (typed.isNotEmpty() && !ExitRules.validKey(typed)) return ExitRules.Problem.KEY
        if (!CredentialWipe.ensure(context)) return ExitRules.Problem.KEYSTORE
        val origin = ExitRules.origin(endpoint)
        if (typed.isNotEmpty()) { if (!secret(context).save(typed)) return ExitRules.Problem.KEYSTORE }
        else if (prefs(context).getString("key_origin", null) != origin) secret(context).clear()
        prefs(context).edit(commit = true) { putString("address", address.trim()); putString("model", model.trim()); putString("key_origin", origin) }
        changes++
        return null
    }

    /** Turns it on (only once it is set up) or off, cutting what was under way. */
    fun set(context: Context, on: Boolean): Boolean {
        if (on && !configured(context)) return false
        prefs(context).edit(commit = true) { putBoolean("on", on) }
        changes++
        if (!on) NetGate.cutExit()
        return true
    }

    fun forgetKey(context: Context) { secret(context).clear(); changes++ }

    /** «Borrar todas las credenciales»: off and empty. */
    @SuppressLint("UseKtx")   // whether it was written matters here, and the KTX version does not say
    internal fun reset(context: Context): Boolean = prefs(context).edit().clear().commit().also { changes++; NetGate.cutExit() }

    /**
     * One chat completions call with the person's model; blocking (off the main thread). [body] is the request without a
     * model; its texts go through [ExitFilter] first.
     */
    fun chat(context: Context, body: String): String {
        if (!on(context)) throw Failed(Failure.OFF)
        val endpoint = ExitRules.endpoint(address(context))?.takeIf { configured(context) } ?: throw Failed(Failure.OFF)
        val key = if (prefs(context).getString("key_origin", null) == ExitRules.origin(endpoint)) secret(context).load() else null
        val request = JSONObject(body)
        request.optJSONArray("messages")?.let { request.put("messages", ExitFilter.clean(it as Any)) }
        val bytes = request.put("model", model(context)).toString().toByteArray()
        try {
            return NetGate.exit(context, URL(endpoint), { c ->
                c.requestMethod = "POST"
                c.connectTimeout = 20_000
                c.readTimeout = 180_000
                c.doOutput = true
                key?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Accept", "application/json")
            }) { c ->
                c.outputStream.use { it.write(bytes) }
                when (val status = c.responseCode) {
                    200 -> c.inputStream.reader().use { it.readAtMost(MAX_ANSWER) } ?: throw Failed(Failure.FORMAT)
                    401, 403 -> throw Failed(Failure.KEY)
                    402 -> throw Failed(Failure.BALANCE)
                    429, 500, 502, 503 -> throw Failed(Failure.BUSY)
                    else -> throw Failed(if (status in 300..399) Failure.NETWORK else Failure.FORMAT)
                }
            }
        } catch (e: Failed) {
            throw e
        } catch (_: IOException) {
            throw Failed(if (on(context)) Failure.NETWORK else Failure.OFF)
        }
    }
}

/** The whole text, or null when it is longer than [max] characters. */
internal fun java.io.Reader.readAtMost(max: Int): String? {
    val out = StringBuilder()
    val buffer = CharArray(8 * 1024)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toString()
        out.appendRange(buffer, 0, n)
        if (out.length > max) return null
    }
}
