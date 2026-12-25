package com.zirakusa.gatewayhub.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import java.io.IOException
import java.net.URI
import java.net.URL
import org.json.JSONObject

/** «Salida a internet»: what the person may type, and what a chat completions answer holds. Pure. */
object ExitRules {
    const val MAX_URL = 200
    const val MAX_KEY = 500

    enum class Problem { ADDRESS, MODEL, KEY, KEYSTORE }

    /**
     * The chat completions address for what the person typed («https://mio.example», «…/v1», or the whole path), or null
     * when it is not a plain https address of the internet (no user, no query: a key never goes in the address; never this
     * phone nor a private network, [Direcciones]).
     */
    fun endpoint(typed: String): String? {
        val url = typed.trim().takeIf { it.length in 9..MAX_URL } ?: return null
        val m = Regex("^https://([A-Za-z0-9.-]+)(:[0-9]{1,5})?(/[A-Za-z0-9._~/-]*)?$").matchEntire(url) ?: return null
        val host = m.groupValues[1]
        if (!validHost(host) || !Direcciones.nombrePublico(host)) return null
        if (m.groupValues[2].drop(1).let { it.isNotEmpty() && it.toInt() !in 1..65535 }) return null
        if (m.groupValues[3].let { p -> "//" in p || p.split('/').any { it == "." || it == ".." } }) return null
        val path = m.groupValues[3].trimEnd('/')
        return "https://" + host.lowercase() + m.groupValues[2] + when {
            path.isEmpty() -> "/v1/chat/completions"
            path.endsWith("/chat/completions") -> path
            else -> "$path/chat/completions"
        }
    }

    /**
     * Labels as DNS allows them (letters and digits at both ends, up to 63). Only numbers must be a whole IPv4 address, without zeros in
     * front («012» is 10 for some readers and 12 for others); a name never ends in a label that starts with a digit («0x1»). */
    private fun validHost(host: String): Boolean {
        val labels = host.split('.')
        if (labels.any { it.length !in 1..63 || it.startsWith('-') || it.endsWith('-') }) return false
        if (labels.last().any { !it.isDigit() }) return !labels.last().first().isDigit()
        return labels.size == 4 && labels.all { l -> l.length <= 3 && (l.length == 1 || l[0] != '0') && l.all(Char::isDigit) && l.toInt() <= 255 }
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
 * «Salida a internet»: the one way Arka talks to a model outside the phone, through the address of the person's own
 * Worker (OpenAI‑compatible). Off from the factory; off, nothing goes out, not even in the background. The key is sealed
 * in the Keystore, only travels in the Authorization header, only to the address it was typed for, and is never logged.
 */
object InternetExit {
    enum class Failure { OFF, KEY, BALANCE, BUSY, NETWORK, SLOW, FORMAT }
    class Failed(val failure: Failure) : IOException(failure.name)

    private const val MAX_ANSWER = 512 * 1024
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("exit", Context.MODE_PRIVATE)
    private fun secret(context: Context) = KeystoreSecret(context.applicationContext, "exit")

    /** The switch. Never on before the credentials of older versions are gone ([CredentialWipe]). */
    fun on(context: Context): Boolean { return prefs(context).getBoolean("on", false) && CredentialWipe.ensure(context) }
    fun address(context: Context): String { return prefs(context).getString("address", null).orEmpty() }
    fun model(context: Context): String { return prefs(context).getString("model", null).orEmpty() }
    fun hasKey(context: Context): Boolean { return secret(context).present }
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
        return null
    }

    /** Turns it on (only once it is set up) or off, cutting what was under way. */
    fun set(context: Context, on: Boolean): Boolean {
        if (on && !configured(context)) return false
        prefs(context).edit(commit = true) { putBoolean("on", on) }
        if (!on) NetGate.cutExit()
        return true
    }

    /** Scheme, host and port the key would go to, or empty when no address is saved. */
    fun origin(context: Context): String = ExitRules.endpoint(address(context))?.let(ExitRules::origin).orEmpty()

    /** Keeps the key typed for [origin]; refused when the saved address is another server's by now. Null when saved. */
    fun saveKey(context: Context, key: String, origin: String): ExitRules.Problem? = when {
        key.isBlank() -> ExitRules.Problem.KEY
        origin.isEmpty() || origin != origin(context) -> ExitRules.Problem.ADDRESS
        else -> save(context, address(context), model(context), key)
    }

    /** Corta lo que esté en marcha sin apagar la salida («Detener»). */
    fun cut() = NetGate.cutExit()

    fun forgetKey(context: Context) { secret(context).clear() }

    /** «Borrar todas las credenciales»: off and empty. */
    @SuppressLint("UseKtx")   // whether it was written matters here, and the KTX version does not say
    internal fun reset(context: Context): Boolean = prefs(context).edit().clear().commit().also { NetGate.cutExit() }

    /**
     * One chat completions call with the person's model; blocking (off the main thread). [body] is the request without a
     * model; its texts go through [ExitFilter] first ([ExitBody]). [cortado]: the person stopped it before it was sent.
     */
    fun chat(context: Context, body: String, cortado: () -> Boolean = { false }): String {
        if (!on(context)) throw Failed(Failure.OFF)
        val endpoint = ExitRules.endpoint(address(context))?.takeIf { configured(context) } ?: throw Failed(Failure.OFF)
        val key = if (prefs(context).getString("key_origin", null) == ExitRules.origin(endpoint)) secret(context).load() else null
        try {
            return NetGate.exit(context, URL(endpoint), ExitBody.chat(body, model(context)), cortado, { c ->
                c.connectTimeout = 20_000
                c.readTimeout = 180_000
                key?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Accept", "application/json")
            }) { c ->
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
