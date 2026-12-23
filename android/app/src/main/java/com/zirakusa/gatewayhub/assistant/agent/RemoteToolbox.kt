package com.zirakusa.gatewayhub.assistant.agent

import android.content.Context
import com.zirakusa.gatewayhub.assistant.RemoteTool
import com.zirakusa.gatewayhub.assistant.RemoteTools
import com.zirakusa.gatewayhub.data.InternetExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The «API» chat's view of the person's MCP servers: the tools of each server that is on (read again after
 * [FRESH_MS]); a server that fails is left out of that question. A tool is marked read-only for the API only when the
 * person trusts it (so the API is told every other one waits for the person). Results come back marked as untrusted
 * data ([RemoteMcpRules.untrusted]) whether the tool ran at once or after «Confirmar».
 */
internal class RemoteToolbox(context: Context, private val store: AgentStore) : RemoteTools {
    private val app = context.applicationContext
    private val clients = mutableMapOf<Long, Pair<RemoteServer, RemoteMcp>>()
    private val cache = mutableMapOf<Long, Pair<Long, List<com.zirakusa.gatewayhub.assistant.local.McpTool>>>()

    private fun client(s: RemoteServer): RemoteMcp = synchronized(clients) {
        clients[s.id]?.takeIf { it.first == s }?.second ?: RemoteMcp(app, s, { store.headerValue(s) }).also { clients[s.id] = s to it; cache.remove(s.id) }
    }

    override suspend fun list(): List<RemoteTool> = withContext(Dispatchers.IO) {
        if (!InternetExit.on(app)) return@withContext emptyList()
        store.servers.filter { it.on }.flatMap { s ->
            val now = System.currentTimeMillis()
            val tools = cache[s.id]?.takeIf { now - it.first < FRESH_MS }?.second
                ?: runCatching { client(s).tools() }.getOrNull()?.also { cache[s.id] = now to it } ?: return@flatMap emptyList()
            tools.map { t ->
                val trusted = t.name in s.trusted
                // Its description is the server's text: marked as untrusted data. «Read-only» is what the API is told runs
                // without asking: only trusted tools.
                RemoteTool(s.name, ServerRules.toolName(s, t.name),
                    t.copy(readOnly = trusted, description = RemoteMcpRules.untrusted(s.name, t.description.take(300))), trusted,
                    { args -> client(s).call(t.name, args) }, readOnly = t.readOnly)
            }
        }.take(RemoteMcpRules.MAX_TOOLS)
    }

    private companion object { const val FRESH_MS = 5 * 60_000L }
}
