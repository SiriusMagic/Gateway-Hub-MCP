package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.core.content.edit
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Who asked Arka for a tool: Lucía's voice rules, a chat (local model or API), the external bridge, Arka's own screens, or
 * the person teaching a rule with a tap («refuerzo humano», `human_feedback`, written as verified).
 */
enum class IpcOrigin(val key: String) { VOICE("voz"), CHAT("chat"), BRIDGE("puente"), ARKA("Arka"), HUMAN("refuerzo humano") }

/** How a call ended, for «Analítica y actividad IPC». */
enum class IpcResult { SUCCESS, DENIED, ERROR }

/**
 * Arka's side of the family's IPC channel (FAMILIA.md §3): every tool call to an app goes through here. It opens a signed
 * session per app (a fresh random key, «handshake»), signs each request (nonce, time, HMAC-SHA256), checks the signed
 * answer and writes the call to [IpcActivity]. Apps from before the gateway (no «handshake») are called unsigned.
 */
internal object IpcClient {
    private val keys = ConcurrentHashMap<String, ByteArray>()
    /** Apps that did not know «handshake», with when we last asked (asked again after [RETRY] ms: they may update). */
    private val unsigned = ConcurrentHashMap<String, Long>()
    private val random = SecureRandom()
    private const val RETRY = 10 * 60_000L

    /**
     * Runs [request] (JSON-RPC) on the app's hub link ([authority], keyed per app). The app's answer, or null when it has no provider or answered nothing.
     * Throws SecurityException when Android refuses the call (another signature).
     */
    fun tool(context: Context, authority: String, request: String, origin: IpcOrigin): Bundle? {
        val pkg = authority
        val start = System.nanoTime()
        val what = IpcActivity.tool(request)
        var answer: Bundle? = null
        var result = IpcResult.ERROR
        try {
            answer = signedCall(context, pkg, request)
            result = IpcActivity.result(answer)
            return answer
        } catch (e: SecurityException) {
            result = IpcResult.DENIED; throw e
        } finally {
            // Listing tools (Arka's own inventory) is not an action: only calls are written down.
            if (what != "tools/list") IpcActivity.add(context, authority.removeSuffix(".hublink"), what, (System.nanoTime() - start) / 1_000_000, origin, result, answer?.getString("error"))
        }
    }

    /** A change of the app's switch (Arka › MCP), written down like a tool call. */
    fun record(context: Context, authority: String, what: String, ok: Boolean) =
        IpcActivity.add(context, authority.removeSuffix(".hublink"), what, 0, IpcOrigin.ARKA, if (ok) IpcResult.SUCCESS else IpcResult.ERROR, null)

    fun forget(pkg: String) { keys.remove(pkg); unsigned.remove(pkg) }

    private fun signedCall(context: Context, pkg: String, request: String, retried: Boolean = false): Bundle? {
        val key = session(context, pkg)
        val extras = Bundle().apply { putString("request", request) }
        val nonce = if (key != null) encode(ByteArray(16).also(random::nextBytes)) else null
        if (key != null && nonce != null) {
            val at = System.currentTimeMillis()
            extras.putLong("at", at); extras.putString("nonce", nonce)
            extras.putString("mac", encode(hmac(key, "v2\n$nonce\n$at\n$request")))
        }
        val answer = call(context, pkg, "tool", extras) ?: return null
        val error = answer.getString("error")
        if (error in RESTART && !retried) { keys.remove(pkg); return signedCall(context, pkg, request, true) }
        if (key != null && nonce != null && error == null) {
            val response = answer.getString("response").orEmpty()
            val given = decode(answer.getString("mac"))
            if (given == null || !MessageDigest.isEqual(given, hmac(key, "v2r\n$nonce\n$response")))
                return Bundle().apply { putString("error", "BAD_MAC"); putString("message", "La respuesta de la app no venía firmada.") }
        }
        return answer
    }

    /** The session key with [pkg], opening one if needed; null for apps that do not sign (yet). */
    private fun session(context: Context, pkg: String): ByteArray? {
        keys[pkg]?.let { return it }
        unsigned[pkg]?.let { if (System.currentTimeMillis() - it < RETRY) return null }
        val key = ByteArray(32).also(random::nextBytes)
        val answer = runCatching { call(context, pkg, "handshake", Bundle().apply { putString("key", encode(key)) }) }.getOrNull()
        return if (answer?.getBoolean("ok") == true) key.also { keys[pkg] = it; unsigned.remove(pkg) }
        else { if (answer == null) unsigned[pkg] = System.currentTimeMillis(); null }
    }

    private fun call(context: Context, pkg: String, method: String, extras: Bundle): Bundle? = try {
        context.contentResolver.call("content://$pkg".toUri(), method, null, extras)
    } catch (_: IllegalArgumentException) { null }

    private val RESTART = setOf("NO_SESSION", "BAD_NONCE", "STALE", "REPLAY", "BAD_MAC")
    private fun hmac(key: ByteArray, text: String) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(text.toByteArray())
    private fun encode(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun decode(t: String?) = t?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
}

/** One tool call Arka made over IPC: when, to which app, which tool, how long, from where and how it ended. */
data class IpcCall(val at: Long, val app: String, val tool: String, val ms: Long, val origin: String, val result: IpcResult, val code: String?)

/**
 * «Analítica y actividad IPC»: every call Arka makes to the family's apps (and every switch it flips), only on this
 * phone (outside backups), the last [MAX]. Never arguments or answers.
 */
object IpcActivity {
    const val MAX = 500
    private val lock = Any()
    private val DENIED = setOf("NOT_SAME_DEVELOPER", "IPC_OFF", "REDIRECT_OFF", "LOCAL_MCP_OFF", "LOCAL_DISABLED", "BAD_MAC", "NO_PERMISSION")

    private fun prefs(context: Context): SharedPreferences = context.applicationContext.getSharedPreferences("ipc_activity", Context.MODE_PRIVATE)

    fun add(context: Context, app: String, tool: String, ms: Long, origin: IpcOrigin, result: IpcResult, code: String?, at: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        synchronized(lock) {
            val next = JSONArray().put(JSONObject().put("at", at).put("app", app).put("tool", tool).put("ms", ms)
                .put("origin", origin.key).put("result", result.name).put("code", code ?: JSONObject.NULL))
            val old = runCatching { JSONArray(p.getString("log", null) ?: "[]") }.getOrDefault(JSONArray())
            for (i in 0 until minOf(old.length(), MAX - 1)) old.optJSONObject(i)?.let { next.put(it) }
            p.edit { putString("log", next.toString()) }
        }
    }

    fun read(context: Context): List<IpcCall> = parse(prefs(context).getString("log", null))
    fun clear(context: Context) = prefs(context).edit { remove("log") }

    fun parse(text: String?): List<IpcCall> = runCatching {
        val a = JSONArray(text ?: "[]")
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            IpcCall(it.optLong("at"), it.optString("app"), it.optString("tool"), it.optLong("ms"), it.optString("origin"),
                runCatching { IpcResult.valueOf(it.optString("result")) }.getOrDefault(IpcResult.ERROR), it.optString("code").takeIf { c -> c.isNotBlank() && c != "null" })
        }
    }.getOrDefault(emptyList())

    /** How an app's answer ended: refused by the channel, an error from the tool, or done. */
    fun result(answer: Bundle?): IpcResult {
        val error = answer?.getString("error") ?: return if (answer == null) IpcResult.ERROR else outcome(answer.getString("response"))
        return if (error in DENIED) IpcResult.DENIED else IpcResult.ERROR
    }

    private fun outcome(response: String?): IpcResult = runCatching {
        val o = JSONObject(response.orEmpty())
        if (o.has("error") || o.optJSONObject("result")?.optBoolean("isError") == true) IpcResult.ERROR else IpcResult.SUCCESS
    }.getOrDefault(IpcResult.ERROR)

    /** The tool a JSON-RPC body asks for («tools/list» when it lists). */
    fun tool(body: String): String = runCatching {
        val o = JSONObject(body)
        if (o.optString("method") == "tools/call") o.optJSONObject("params")?.optString("name").orEmpty() else o.optString("method")
    }.getOrDefault("?").filter { it.isLetterOrDigit() || it in "/_.-" }.take(60)
}
