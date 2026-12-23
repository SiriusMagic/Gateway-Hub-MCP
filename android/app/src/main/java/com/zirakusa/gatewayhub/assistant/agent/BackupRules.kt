package com.zirakusa.gatewayhub.assistant.agent

import com.zirakusa.gatewayhub.assistant.ChatHistory
import com.zirakusa.gatewayhub.assistant.SavedChat
import org.json.JSONObject

/**
 * «Copia de seguridad»: chats, memory, skills, scheduled tasks and the list of MCP servers in one JSON file the person
 * saves where they choose (SAF), and reads back. Never in it: API keys, a token inside a server's address, the servers' header values (they stay in the
 * Keystore of this phone), nor anything else of Arka. Each part is read with its own strict reader. Pure.
 */
internal object BackupRules {
    const val KIND = "arka-backup"
    const val MAX_BYTES = 8 * 1024 * 1024

    data class Parts(
        val chats: List<SavedChat>, val facts: List<Fact>, val memoryOn: Boolean, val skills: List<Skill>,
        val tasks: List<ScheduledTask>, val servers: List<RemoteServer>,
    )

    fun write(p: Parts, now: Long): String = JSONObject().put("kind", KIND).put("version", 1).put("created", now)
        .put("chats", JSONObject(ChatHistory.toJson(p.chats)))
        .put("memory", JSONObject(MemoryRules.toJson(p.facts, p.memoryOn)))
        .put("skills", JSONObject(SkillRules.toJson(p.skills)))
        .put("tasks", JSONObject(ScheduleRules.toJson(p.tasks)))
        .put("servers", JSONObject(ServerRules.toJson(p.servers.map { it.copy(url = ServerRules.withoutSecrets(it.url)) })))
        .toString()

    /** The parts of a backup, or null when it isn't one of Arka's (or is too big). Tasks and servers come back switched off. */
    fun read(text: String): Parts? {
        if (text.length > MAX_BYTES) return null
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (o.optString("kind") != KIND || o.optInt("version") != 1) return null
        val (facts, on) = MemoryRules.fromJson(o.optJSONObject("memory")?.toString())
        return Parts(
            ChatHistory.fromJson(o.optJSONObject("chats")?.toString()), facts, on,
            SkillRules.fromJson(o.optJSONObject("skills")?.toString()),
            // Restored tasks wait for the person to switch them on again (another phone, another time).
            ScheduleRules.fromJson(o.optJSONObject("tasks")?.toString()).map { it.copy(on = false) },
            // A file can be crafted: servers come back off, trusting nothing, until the person looks at them again.
            ServerRules.fromJson(o.optJSONObject("servers")?.toString())
                .map { it.copy(on = false, trusted = emptySet(), url = ServerRules.withoutSecrets(it.url)) },
        )
    }
}
