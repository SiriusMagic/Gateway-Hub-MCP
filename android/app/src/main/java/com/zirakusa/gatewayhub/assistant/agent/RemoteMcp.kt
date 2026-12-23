package com.zirakusa.gatewayhub.assistant.agent

import android.content.Context
import com.zirakusa.gatewayhub.BuildConfig
import com.zirakusa.gatewayhub.assistant.local.McpTool
import com.zirakusa.gatewayhub.data.ExitFilter
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.data.NetGate
import com.zirakusa.gatewayhub.data.readAtMost
import java.io.IOException
import java.net.URL
import org.json.JSONObject

/**
 * A client for one MCP server the person added («Streamable HTTP» over HTTPS). Only the address the person typed is
 * ever contacted: redirects are not followed, so neither the server nor a model can send Arka elsewhere. The header
 * value goes only in that header and is never logged. Only while «Salida a internet» is on ([NetGate.exit]). Blocking: call off the main thread.
 */
internal class RemoteMcp(private val context: Context, private val server: RemoteServer, private val headerValue: () -> String?) {
    private var session: String? = null
    private var protocol = RemoteMcpRules.PROTOCOL
    private var nextId = 1
    private var ready = false

    private fun post(body: String, expectAnswer: Boolean): Pair<String?, String> = try {
        NetGate.exit(context, URL(server.url), { c ->
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 60_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json, text/event-stream")
            c.setRequestProperty("MCP-Protocol-Version", protocol)
            session?.let { c.setRequestProperty("Mcp-Session-Id", it) }
            if (server.header.isNotEmpty()) headerValue()?.let { c.setRequestProperty(server.header, it) }
        }) { c ->
            c.outputStream.use { it.write(body.toByteArray()) }
            val status = c.responseCode
            c.getHeaderField("Mcp-Session-Id")?.takeIf { it.length <= 200 && it.all { ch -> ch.code in 0x21..0x7e } }?.let { session = it }
            when {
                status == 401 || status == 403 -> throw RemoteMcpRules.Failed("UNAUTHORIZED")
                status in 300..399 -> throw RemoteMcpRules.Failed("REDIRECT_REFUSED")
                status == 202 && !expectAnswer -> null to ""
                status !in 200..299 -> throw RemoteMcpRules.Failed("HTTP_$status")
                else -> c.contentType to (c.inputStream.reader().use { it.readAtMost(MAX_BYTES) } ?: throw RemoteMcpRules.Failed("TOO_BIG"))
            }
        }
    } catch (_: InternetExit.Failed) {
        throw RemoteMcpRules.Failed("EXIT_OFF")
    } catch (_: IOException) {
        throw RemoteMcpRules.Failed("NETWORK")
    }

    private fun ask(make: (Int) -> String): JSONObject {
        val id = nextId++
        val (type, body) = post(make(id), true)
        return RemoteMcpRules.result(type, body, id)
    }

    private fun start() {
        if (ready) return
        val result = ask { RemoteMcpRules.initialize(it, BuildConfig.VERSION_NAME) }
        result.optString("protocolVersion").takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }?.let { protocol = it }
        post(RemoteMcpRules.notification("notifications/initialized"), false)
        ready = true
    }

    fun tools(): List<McpTool> { start(); return RemoteMcpRules.tools(ask { RemoteMcpRules.request(it, "tools/list") }) }

    /** The arguments leave the phone: codes and passwords in them are hidden first ([ExitFilter]). */
    fun call(tool: String, arguments: JSONObject): String {
        start()
        val clean = ExitFilter.clean(arguments as Any) as JSONObject
        return RemoteMcpRules.text(ask { RemoteMcpRules.call(it, tool, clean) })
    }

    private companion object { const val MAX_BYTES = 1024 * 1024 }
}
