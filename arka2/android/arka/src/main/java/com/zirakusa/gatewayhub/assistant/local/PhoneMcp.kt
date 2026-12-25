package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.os.Bundle
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.ChannelErrors
import com.zirakusa.gatewayhub.assistant.Prefs
import com.zirakusa.gatewayhub.assistant.security.AccessEntry
import com.zirakusa.gatewayhub.assistant.security.AccessLogs
import com.zirakusa.gatewayhub.data.LocalApp
import com.zirakusa.gatewayhub.data.PackageScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class PhoneMcpStatus(val label: Int) {
    /** Stone answered with the two tools the local model may ask. */
    READY(R.string.phone_mcp_ready),
    /** «Permitir MCP local» is off in Arka. */
    OFF(R.string.phone_mcp_off),
    SIGNATURE(R.string.phone_mcp_signature),
    DECLARED(R.string.phone_mcp_declared),
    UNAVAILABLE(R.string.phone_mcp_unavailable),
    MISSING(R.string.phone_mcp_stone_missing),
    /** A family app answered with its tools (through its hub link). */
    LISTED(R.string.phone_mcp_ready),
    /** Its «Conexión IPC con Gateway Hub» is off: it answers no one, Arka included. */
    IPC_OFF(R.string.phone_mcp_link_off),
    /** It is from before the signed channel: Arka does not call it unsigned. */
    OUTDATED(R.string.phone_mcp_outdated)
}

/** [channel]: what it says of its «Conexión IPC con Gateway Hub»; [problem]: why it did not list its tools, for the person. */
internal data class PhoneMcpApp(val app: LocalApp, val status: PhoneMcpStatus, val tools: List<McpTool> = emptyList(),
    val channel: ChannelState = ChannelState(null), val problem: String? = null) {
    /** The switch is on; null when the app does not say. */
    val ipc: Boolean? get() = channel.on
}

/** «Conexión IPC en todas»: which apps are now as asked, which only the person can switch on (inside each) and which did not answer. */
internal data class SwitchedAll(val on: Boolean, val done: List<LocalApp>, val person: List<LocalApp>, val silent: List<LocalApp>)
/** One tool of a family app on this phone; [key] names the app («video», «reloj»…). */
internal data class PhoneTool(val app: LocalApp, val key: String, val tool: McpTool)

/** [code]: what the app or its channel said, with the app's [app] name and words ([said], another app's data). */
internal class PhoneMcpError(val status: PhoneMcpStatus, val code: String = "", val app: String = "", val said: String = "") : Exception() {
    /** For the person, when the code is known. */
    val text: String? get() = ChannelErrors.text(app, code)?.let { "$app: $it" }
}

/**
 * Arka runs the family's tools over signed Android IPC (FAMILIA.md §3), through each app's channel: it lists and calls
 * tools for Lucía (only with «Permitir MCP local» on) and turns each app's «Conexión IPC con Gateway Hub» on or off.
 * Apps have no link on the internet; this client has no URL, relay or hub credential.
 */
internal class PhoneMcp(private val context: Context) {
    private val scanner = PackageScanner(context)
    private val prefs = Prefs(context)
    private fun family() = scanner.installed().filter { it.sameDeveloper && it.linkAuthority != null }

    suspend fun inventory(): List<PhoneMcpApp> = withContext(Dispatchers.IO) {
        scanner.installed().sortedBy { it.label.lowercase() }.map(::inspect)
    }

    suspend fun stone(): PhoneMcpApp = withContext(Dispatchers.IO) {
        if (!prefs.localMcp) throw PhoneMcpError(PhoneMcpStatus.OFF)
        val apps = scanner.installed().filter { isStone(it) }.map(::inspect)
        apps.firstOrNull { it.status == PhoneMcpStatus.READY } ?: apps.firstOrNull() ?: throw PhoneMcpError(PhoneMcpStatus.MISSING)
    }

    /** Every tool of the family apps that answer through their hub link (same developer). */
    suspend fun allTools(): List<PhoneTool> = withContext(Dispatchers.IO) {
        if (!prefs.localMcp) return@withContext emptyList()
        // Apps with their switch off are not asked at all: a refused listing looked like someone knocking.
        family().filter { channel(it).on != false }.flatMap { app ->
            val key = Catalog.byPackage(app.packageName)?.id ?: app.packageName.substringAfterLast('.')
            list(app).tools.map { PhoneTool(app, key, it) }
        }
    }

    /** Runs one family tool through its app's hub link; its structuredContent. Arguments are checked against its schema. */
    suspend fun callFamily(target: PhoneTool, arguments: JSONObject, origin: IpcOrigin = IpcOrigin.CHAT): JSONObject = withContext(Dispatchers.IO) {
        require(McpArguments.valid(target.tool.schema, arguments))
        run(target.app, target.tool.name, arguments, origin)
    }

    /** The local model asks Stone: only its two read-only tools. */
    suspend fun call(app: PhoneMcpApp, selection: McpSelection): JSONObject = withContext(Dispatchers.IO) {
        require(isStone(app.app) && app.status == PhoneMcpStatus.READY)
        val tool = app.tools.single { it.name == selection.tool.name }
        require(tool.readOnly && McpArguments.valid(tool.schema, selection.arguments))
        run(app.app, tool.name, selection.arguments)
    }

    /**
     * One app's «Conexión IPC con Gateway Hub» on or off: how it is now (it may still be off: with the strict channel only
     * the person switches it on, inside the app).
     */
    suspend fun setIpc(app: LocalApp, on: Boolean): ChannelState = withContext(Dispatchers.IO) {
        val state = ChannelState.of(runCatching { ask(app, if (on) "connect" else "disconnect") }.getOrNull())
        app.linkAuthority?.let { IpcClient.record(context, it, if (on) "connect" else "disconnect", state.on == on) }
        state
    }

    /**
     * «Puertos y accesos»: each family app's record of who reached its IPC channel (asked signed, and its signature checked
     * when it signs); apps that keep none, or whose strict channel is off, are left out.
     */
    suspend fun accessLogs(): List<AccessEntry> = withContext(Dispatchers.IO) {
        family().flatMap { app ->
            val text = runCatching { IpcClient.accessLog(context, app.linkAuthority!!)?.takeIf { it.getString("error") == null }?.getString("log") }.getOrNull()
            AccessLogs.parse(app.label, text)
        }.sortedByDescending { it.at }
    }

    /** «Conexión IPC en todas»: switches those it can. The ones only the person can switch on are told apart, not asked. */
    suspend fun setIpcAll(on: Boolean): SwitchedAll = withContext(Dispatchers.IO) {
        val done = mutableListOf<LocalApp>(); val person = mutableListOf<LocalApp>(); val silent = mutableListOf<LocalApp>()
        for (app in family()) {
            val now = channel(app)
            val after = if (now.on == on || on && now.personOnly) now else setIpc(app, on)
            (if (after.on == on) done else if (on && after.personOnly) person else silent) += app
        }
        SwitchedAll(on, done, person, silent)
    }

    private fun isStone(app: LocalApp) = app.prefix == "music_" && app.packageName in Catalog.stoneMcpPackages

    private fun inspect(app: LocalApp): PhoneMcpApp {
        if (!app.sameDeveloper) return PhoneMcpApp(app, PhoneMcpStatus.SIGNATURE)
        val channel = channel(app)
        if (channel.on == false) return PhoneMcpApp(app, PhoneMcpStatus.IPC_OFF, channel = channel)
        val listed = list(app)
        if (!isStone(app) || listed.status != PhoneMcpStatus.LISTED) return listed.copy(channel = channel)
        val tools = listed.tools.filter { it.readOnly && it.name in STONE_TOOLS }
        return PhoneMcpApp(app, if (tools.isEmpty()) PhoneMcpStatus.UNAVAILABLE else PhoneMcpStatus.READY, tools, channel)
    }

    /** The app's «Conexión IPC con Gateway Hub» («status» is never written in its log). */
    private fun channel(app: LocalApp) = ChannelState.of(runCatching { ask(app, "status") }.getOrNull())

    /** A family app's tools as it lists them through its hub link, the same channel Lucía uses on the phone. */
    private fun list(app: LocalApp): PhoneMcpApp = try {
        val result = rpc(app, JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/list"))
        val list = result.optJSONArray("tools") ?: JSONArray()
        val tools = (0 until list.length()).mapNotNull { list.optJSONObject(it)?.let(McpTool::parse) }
        PhoneMcpApp(app, if (tools.isEmpty()) PhoneMcpStatus.UNAVAILABLE else PhoneMcpStatus.LISTED, tools)
    } catch (error: PhoneMcpError) {
        PhoneMcpApp(app, error.status, problem = error.text)
    }

    private fun run(app: LocalApp, name: String, arguments: JSONObject, origin: IpcOrigin = IpcOrigin.CHAT): JSONObject {
        if (!prefs.localMcp) throw PhoneMcpError(PhoneMcpStatus.OFF)
        val result = rpc(app, JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", arguments)), origin)
        val content = result.optJSONObject("structuredContent")
        if (result.optBoolean("isError")) content?.optJSONObject("error").let { e ->
            throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE, e?.optString("code").orEmpty(), app.label, e?.optString("message").orEmpty())
        }
        return content ?: JSONObject()
    }

    private fun rpc(app: LocalApp, request: JSONObject, origin: IpcOrigin = IpcOrigin.ARKA): JSONObject {
        val authority = app.linkAuthority ?: throw PhoneMcpError(PhoneMcpStatus.DECLARED)
        if (!app.sameDeveloper) throw PhoneMcpError(PhoneMcpStatus.SIGNATURE)
        val bundle = try { IpcClient.tool(context, authority, request.toString(), origin) } catch (_: SecurityException) { throw PhoneMcpError(PhoneMcpStatus.SIGNATURE) }
            ?: throw PhoneMcpError(PhoneMcpStatus.DECLARED)
        bundle.getString("error")?.let { code ->
            throw PhoneMcpError(when (code) {
                "LOCAL_DISABLED" -> PhoneMcpStatus.OFF
                "IPC_OFF" -> PhoneMcpStatus.IPC_OFF
                "NOT_SAME_DEVELOPER" -> PhoneMcpStatus.SIGNATURE
                IpcClient.UPDATE_APP -> PhoneMcpStatus.OUTDATED
                else -> PhoneMcpStatus.UNAVAILABLE
            }, code, app.label, bundle.getString("message").orEmpty())
        }
        val response = runCatching { JSONObject(bundle.getString("response").orEmpty()) }.getOrNull() ?: throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
        if (response.has("error")) throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
        return response.optJSONObject("result") ?: throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
    }

    /** One call to the app's IPC channel; null when it has none or answered nothing. */
    private fun ask(app: LocalApp, method: String): Bundle? {
        val authority = app.linkAuthority ?: return null
        if (!app.sameDeveloper) throw PhoneMcpError(PhoneMcpStatus.SIGNATURE)
        return try {
            IpcClient.ask(context, authority, method)
        } catch (_: SecurityException) {
            throw PhoneMcpError(PhoneMcpStatus.SIGNATURE)
        } catch (_: Exception) {
            null
        }
    }

    companion object { val STONE_TOOLS = setOf("library_search", "player_state") }
}
