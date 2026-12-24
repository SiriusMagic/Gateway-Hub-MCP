package com.zirakusa.gatewayhub.data

import android.content.Context
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import com.zirakusa.gatewayhub.assistant.agent.RemoteServer
import com.zirakusa.gatewayhub.assistant.agent.ServerRules
import java.io.File
import org.robolectric.RuntimeEnvironment

// Lo que hacía el AgentStore de 1.1.2 con los servidores MCP. Arka 2 ya no los guarda ni los usa: solo hace falta para
// dejar el teléfono como lo dejaba 1.1.2.

private val context: Context get() = RuntimeEnvironment.getApplication()
private fun secret(id: Long) = KeystoreSecret(context, "mcp_server_$id")

internal fun AgentStore.saveServer(server: RemoteServer, value: String): List<ServerRules.Problem> {
    val s = server.copy(id = 1)
    check(secret(s.id).save(value))
    File(context.filesDir, AgentStore.SERVERS).writeText(ServerRules.toJson(listOf(s)))
    return emptyList()
}

internal fun AgentStore.headerValue(server: RemoteServer): String? = secret(server.id).load()
