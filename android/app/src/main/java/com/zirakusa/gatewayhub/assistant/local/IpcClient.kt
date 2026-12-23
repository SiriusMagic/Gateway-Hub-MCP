package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.assistant.ToolStatus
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
 * answer and writes the call to [IpcActivity]. Nothing is ever run unsigned: without a session the app's reason comes back
 * (or [UPDATE_APP], for an app from before «handshake»), and an answer without a good signature is thrown away
 * ([UNSIGNED_ANSWER]). A refused session is opened again once per call, never more.
 */
internal object IpcClient {
    /** The app does not know «handshake»: it has to be updated. */
    const val UPDATE_APP = "UPDATE_APP"
    /** The app's answer came without a good signature; the tool may have run. */
    const val UNSIGNED_ANSWER = "UNSIGNED_ANSWER"
    private val keys = ConcurrentHashMap<String, ByteArray>()
    private val opening = ConcurrentHashMap<String, Any>()
    private val random = SecureRandom()
    /** Tests move Arka's clock with it. */
    @VisibleForTesting internal var clock: () -> Long = System::currentTimeMillis

    /**
     * Runs [request] (JSON-RPC) on the app's hub link ([authority], keyed per app). The app's answer, or null when it has no provider or answered nothing.
     * Throws SecurityException when Android refuses the call or the app has another signature.
     */
    fun tool(context: Context, authority: String, request: String, origin: IpcOrigin): Bundle? {
        val start = System.nanoTime()
        val what = IpcActivity.tool(request)
        var answer: Bundle? = null
        var result = IpcResult.ERROR
        try {
            answer = signed(context, authority, "tool", request, "response")
            result = IpcActivity.result(answer)
            return answer
        } catch (e: SecurityException) {
            result = IpcResult.DENIED; throw e
        } finally {
            // Listing tools (Arka's own inventory) is not an action: only calls are written down.
            if (what != "tools/list") IpcActivity.add(context, authority.removeSuffix(".hublink"), what, (System.nanoTime() - start) / 1_000_000, origin, result, IpcActivity.code(answer))
        }
    }

    /**
     * The app's own record of who used its channel, asked signed. Apps from before the strict channel don't sign it (nor
     * need a session to give it): theirs is still read. One with the strict channel ([ChannelState.personOnly]) must sign.
     */
    fun accessLog(context: Context, authority: String): Bundle? {
        val answer = signed(context, authority, "access_log", "access_log", "log") ?: return null
        val error = answer.getString("error")
        if (error == null && answer.containsKey("mac")) return answer
        if (error !in setOf(null, "IPC_OFF", UPDATE_APP)) return answer
        // Unsigned, or the older channel is off (it gives its log all the same): fine only for an app without the strict one.
        if (ChannelState.of(call(context, authority, "status", null)).let { it.on == null || it.personOnly })
            return if (error == null) unsigned() else answer
        return if (error == null) answer else call(context, authority, "access_log", null)
    }

    /** «status», «connect» or «disconnect»: what the app says of its channel. They carry no data and run nothing. */
    fun ask(context: Context, authority: String, method: String): Bundle? = call(context, authority, method, null)

    /** A change of the app's switch (Arka › MCP), written down like a tool call. */
    fun record(context: Context, authority: String, what: String, ok: Boolean) =
        IpcActivity.add(context, authority.removeSuffix(".hublink"), what, 0, IpcOrigin.ARKA, if (ok) IpcResult.SUCCESS else IpcResult.ERROR, null)

    fun forget(authority: String) { keys.remove(authority) }

    /** One signed request and its checked answer ([field]); [retried]: a session was already opened again for it. */
    private fun signed(context: Context, authority: String, method: String, request: String, field: String, retried: Boolean = false): Bundle? {
        val key = when (val s = session(context, authority)) {
            is Session.Open -> s.key
            is Session.Refused -> return s.answer
            Session.None -> return null
        }
        val nonce = encode(ByteArray(16).also(random::nextBytes))
        val at = clock()
        val answer = call(context, authority, method, Bundle().apply {
            putString("request", request); putLong("at", at); putString("nonce", nonce)
            putString("mac", encode(hmac(key, "v2\n$nonce\n$at\n$request")))
        }) ?: return null
        val error = answer.getString("error")
        if (error in RESTART) {
            // Refused before running anything: the app restarted, or the phone's clock moved.
            keys.remove(authority, key)
            return if (retried) answer else signed(context, authority, method, request, field, true)
        }
        // An older app does not sign its log: [accessLog] decides. A log runs nothing, so the session stays.
        if (error != null || method == "access_log" && !answer.containsKey("mac")) return answer
        val given = decode(answer.getString("mac"))
        if (given == null || !MessageDigest.isEqual(given, hmac(key, "v2r\n$nonce\n${answer.getString(field).orEmpty()}"))) {
            // Not asked again: the tool may have run.
            keys.remove(authority, key)
            return unsigned()
        }
        return answer
    }

    private sealed interface Session {
        class Open(val key: ByteArray) : Session
        /** The app said no (off, for example), and why. */
        class Refused(val answer: Bundle) : Session
        /** No provider, or no answer. */
        data object None : Session
    }

    /** The session with an app, opening one if needed: one at a time, or two threads would close each other's. */
    private fun session(context: Context, authority: String): Session = synchronized(opening.getOrPut(authority) { Any() }) {
        keys[authority]?.let { return Session.Open(it) }
        val key = ByteArray(32).also(random::nextBytes)
        val answer = call(context, authority, "handshake", Bundle().apply { putString("key", encode(key)) })
        when {
            answer?.getBoolean("ok") == true -> { keys[authority] = key; Session.Open(key) }
            answer?.getString("error") != null -> Session.Refused(answer)
            // It answers, but not this: it is from before «handshake».
            call(context, authority, "status", null) != null -> Session.Refused(error(UPDATE_APP, "Esta versión de la app no sabe firmar."))
            else -> Session.None
        }
    }

    private fun unsigned() = error(UNSIGNED_ANSWER, "La respuesta de la app no venía bien firmada.")
    private fun error(code: String, message: String) = Bundle().apply { putString("error", code); putString("message", message) }

    /** Only to a provider of an app with Arka's own signature. */
    private fun call(context: Context, authority: String, method: String, extras: Bundle?): Bundle? {
        val pm = context.packageManager
        val owner = pm.resolveContentProvider(authority, 0)?.packageName ?: return null
        if (pm.checkSignatures(context.packageName, owner) != PackageManager.SIGNATURE_MATCH) throw SecurityException("Other signature: $owner")
        return try { context.contentResolver.call("content://$authority".toUri(), method, null, extras) } catch (_: IllegalArgumentException) { null }
    }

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
    private val DENIED = setOf("NOT_SAME_DEVELOPER", "IPC_OFF", "REDIRECT_OFF", "LOCAL_MCP_OFF", "LOCAL_DISABLED", "BAD_MAC", "NO_PERMISSION",
        IpcClient.UNSIGNED_ANSWER, IpcClient.UPDATE_APP)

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

    /** The code kept with a call: the channel's error, or that the app only noted it down for the person ([ToolStatus]). */
    fun code(answer: Bundle?): String? = answer?.getString("error") ?: runCatching {
        "NEEDS_CONFIRMATION".takeIf { ToolStatus.isWaiting(JSONObject(answer?.getString("response").orEmpty()).getJSONObject("result").getJSONObject("structuredContent")) }
    }.getOrNull()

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
