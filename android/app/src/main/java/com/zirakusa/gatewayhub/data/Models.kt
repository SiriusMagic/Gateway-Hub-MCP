package com.zirakusa.gatewayhub.data

import org.json.JSONArray
import org.json.JSONObject

/** One app inside the hub ("notes_", "utils_"). The phone's apps never go through the hub. */
data class HubModule(val prefix: String, val title: String, val summary: String)

/** An AI client with its own link. The hub never sends its token back, only this description. */
data class Agent(
    val id: String, val name: String, val modules: List<String>, val readOnly: Boolean,
    val paused: Boolean, val status: String, val expiresAt: Long, val created: Long, val lastUsed: Long,
    /** It called the hub in the last 5 minutes. */
    val online: Boolean = false,
    /** Its calls in the last hour (a flood shows here). */
    val callsHour: Int = 0,
) {
    val allApps: Boolean get() = "*" in modules
}

data class CallStat(val name: String, val calls: Int, val errors: Int, val avgMs: Double)
data class Metrics(val calls: Int, val errors: Int, val byAgent: List<CallStat>, val byApp: List<CallStat>, val byTool: List<CallStat>)

/** The owner token on /mcp: it cannot be paused from here (only replaced with wrangler), so it is shown apart. */
data class OwnerUse(val lastUsed: Long, val online: Boolean, val callsHour: Int)

data class HubState(
    val version: String, val modules: List<HubModule>,
    val agents: List<Agent>, val day: Metrics, val week: Metrics,
    /** «Cerrar el hub»: no AI is served, not even with the owner token. */
    val lockdown: Boolean = false,
    val owner: OwnerUse = OwnerUse(0, false, 0),
) {
    /** Who used the hub in the last 5 minutes. */
    val connected: List<Agent> get() = agents.filter { it.online && !it.paused }
}

/** A new agent: [url] and [token] are shown once and never stored by this app. */
data class CreatedAgent(val agent: Agent, val url: String, val token: String)

internal object HubJson {
    private fun <T> JSONArray.map(transform: (JSONObject) -> T) = (0 until length()).map { transform(getJSONObject(it)) }
    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    fun agent(o: JSONObject) = Agent(o.getString("id"), o.getString("name"), o.getJSONArray("modules").strings(),
        o.getBoolean("readOnly"), o.getBoolean("paused"), o.getString("status"), o.getLong("expiresAt"),
        o.getLong("created"), o.getLong("lastUsed"), o.optBoolean("online"), o.optInt("callsHour"))

    private fun stats(a: JSONArray) = a.map { CallStat(it.getString("name"), it.getInt("calls"), it.getInt("errors"), it.optDouble("avgMs", 0.0)) }
    private fun metrics(o: JSONObject) = Metrics(o.getInt("calls"), o.getInt("errors"),
        stats(o.getJSONArray("byAgent")), stats(o.getJSONArray("byApp")), stats(o.getJSONArray("byTool")))

    fun state(text: String): HubState {
        val o = JSONObject(text)
        val m = o.getJSONObject("metrics")
        val owner = o.optJSONObject("owner")
        return HubState(o.getString("version"), o.getJSONArray("modules").map { HubModule(it.getString("prefix"), it.getString("title"), it.getString("summary")) },
            o.getJSONArray("agents").map(::agent), metrics(m.getJSONObject("day")), metrics(m.getJSONObject("week")),
            o.optBoolean("lockdown"), OwnerUse(owner?.optLong("lastUsed") ?: 0, owner?.optBoolean("online") ?: false, owner?.optInt("callsHour") ?: 0))
    }

    fun created(text: String) = JSONObject(text).let { CreatedAgent(agent(it.getJSONObject("agent")), it.getString("url"), it.getString("token")) }
}
