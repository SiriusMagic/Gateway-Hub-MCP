package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.os.Bundle
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.Prefs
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
    IPC_OFF(R.string.phone_mcp_link_off)
}

/** [ipc]: its «Conexión IPC con Gateway Hub» switch is on; null when the app does not say. */
internal data class PhoneMcpApp(val app: LocalApp, val status: PhoneMcpStatus, val tools: List<McpTool> = emptyList(), val ipc: Boolean? = null)
/** One tool of a family app on this phone; [key] names the app («video», «reloj»…). */
internal data class PhoneTool(val app: LocalApp, val key: String, val tool: McpTool)

internal class PhoneMcpError(val status: PhoneMcpStatus) : Exception()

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
        family().filter { ipcOn(it) != false }.flatMap { app ->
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

    /** One app's «Conexión IPC con Gateway Hub» on or off. The new state, or null when the app did not answer. */
    suspend fun setIpc(app: LocalApp, on: Boolean): Boolean? = withContext(Dispatchers.IO) {
        val answer = ask(app, if (on) "connect" else "disconnect")
        app.linkAuthority?.let { IpcClient.record(context, it, if (on) "connect" else "disconnect", answer != null) }
        if (answer == null) return@withContext null
        when {
            answer.containsKey("enabled") -> answer.getBoolean("enabled")
            answer.containsKey("remote") -> answer.getBoolean("remote")
            else -> null
        }
    }

    /**
     * «Puertos y accesos»: each family app's record of who reached its IPC channel (signature-checked); apps that keep
     * none are left out.
     */
    suspend fun accessLogs(): List<com.zirakusa.gatewayhub.assistant.security.AccessEntry> = withContext(Dispatchers.IO) {
        family().flatMap { app ->
            val text = runCatching { ask(app, "access_log")?.getString("log") }.getOrNull()
            com.zirakusa.gatewayhub.assistant.security.AccessLogs.parse(app.label, text)
        }.sortedByDescending { it.at }
    }

    /** «Apagar IPC en todas» / «Encender»: how many apps did it (the rest did not answer). */
    suspend fun setIpcAll(on: Boolean): Int = withContext(Dispatchers.IO) { family().count { setIpc(it, on) == on } }

    private fun isStone(app: LocalApp) = app.prefix == "music_" && app.packageName in Catalog.stoneMcpPackages

    private fun inspect(app: LocalApp): PhoneMcpApp {
        if (!app.sameDeveloper) return PhoneMcpApp(app, PhoneMcpStatus.SIGNATURE)
        val ipc = ipcOn(app)
        if (ipc == false) return PhoneMcpApp(app, PhoneMcpStatus.IPC_OFF, ipc = false)
        val listed = list(app)
        if (!isStone(app) || listed.status != PhoneMcpStatus.LISTED) return listed.copy(ipc = ipc)
        val tools = listed.tools.filter { it.readOnly && it.name in STONE_TOOLS }
        return PhoneMcpApp(app, if (tools.isEmpty()) PhoneMcpStatus.UNAVAILABLE else PhoneMcpStatus.READY, tools, ipc)
    }

    /** The app's «Conexión IPC con Gateway Hub» («status» is never written in its log); null when it did not say. */
    private fun ipcOn(app: LocalApp): Boolean? = runCatching { ask(app, "status") }.getOrNull()
        ?.let { if (it.containsKey("enabled")) it.getBoolean("enabled") else if (it.containsKey("remote")) it.getBoolean("remote") else null }

    /** A family app's tools as it lists them through its hub link, the same channel Lucía uses on the phone. */
    private fun list(app: LocalApp): PhoneMcpApp = try {
        val result = rpc(app, JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/list"))
        val list = result.optJSONArray("tools") ?: JSONArray()
        val tools = (0 until list.length()).mapNotNull { list.optJSONObject(it)?.let(McpTool::parse) }
        PhoneMcpApp(app, if (tools.isEmpty()) PhoneMcpStatus.UNAVAILABLE else PhoneMcpStatus.LISTED, tools)
    } catch (error: PhoneMcpError) {
        PhoneMcpApp(app, error.status)
    }

    private fun run(app: LocalApp, name: String, arguments: JSONObject, origin: IpcOrigin = IpcOrigin.CHAT): JSONObject {
        if (!prefs.localMcp) throw PhoneMcpError(PhoneMcpStatus.OFF)
        val result = rpc(app, JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", arguments)), origin)
        if (result.optBoolean("isError")) throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
        return result.optJSONObject("structuredContent") ?: JSONObject()
    }

    private fun rpc(app: LocalApp, request: JSONObject, origin: IpcOrigin = IpcOrigin.ARKA): JSONObject {
        val authority = app.linkAuthority ?: throw PhoneMcpError(PhoneMcpStatus.DECLARED)
        if (!app.sameDeveloper) throw PhoneMcpError(PhoneMcpStatus.SIGNATURE)
        val bundle = try { IpcClient.tool(context, authority, request.toString(), origin) } catch (_: SecurityException) { throw PhoneMcpError(PhoneMcpStatus.SIGNATURE) }
            ?: throw PhoneMcpError(PhoneMcpStatus.DECLARED)
        when (bundle.getString("error")) {
            null -> Unit
            "LOCAL_DISABLED" -> throw PhoneMcpError(PhoneMcpStatus.OFF)
            "IPC_OFF" -> throw PhoneMcpError(PhoneMcpStatus.IPC_OFF)
            "NOT_SAME_DEVELOPER" -> throw PhoneMcpError(PhoneMcpStatus.SIGNATURE)
            else -> throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
        }
        val response = runCatching { JSONObject(bundle.getString("response").orEmpty()) }.getOrNull() ?: throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
        if (response.has("error")) throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
        return response.optJSONObject("result") ?: throw PhoneMcpError(PhoneMcpStatus.UNAVAILABLE)
    }

    /** One call to the app's IPC channel; null when it has none or answered nothing. */
    private fun ask(app: LocalApp, method: String, extras: Bundle? = null): Bundle? {
        val authority = app.linkAuthority ?: return null
        if (!app.sameDeveloper) throw PhoneMcpError(PhoneMcpStatus.SIGNATURE)
        return try {
            context.contentResolver.call("content://$authority".toUri(), method, null, extras)
        } catch (_: SecurityException) {
            throw PhoneMcpError(PhoneMcpStatus.SIGNATURE)
        } catch (_: Exception) {
            null
        }
    }

    companion object { val STONE_TOOLS = setOf("library_search", "player_state") }
}
