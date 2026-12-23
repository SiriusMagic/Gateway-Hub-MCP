package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject

/**
 * One conversation in the side menu's «Recientes»: its chat (Asistente, Modelo o API), a one-line [title] (the first
 * thing said), when it last moved, and its turns. [id] keeps it the same conversation while it grows.
 */
/** [tainted]: a person-added MCP server answered in this chat; until a new chat, its tools with effects always ask. */
internal data class SavedChat(val id: Long, val kind: ChatKind, val title: String, val at: Long, val turns: List<Turn>, val tainted: Boolean = false)

/**
 * The recent conversations, newest first, as the side menu lists them. Kept only inside Arka (`chats.json`, out of
 * backups like everything of Arka); MCP calls in flight are not kept. Pure.
 */
internal object ChatHistory {
    const val MAX = 30
    const val FILE = "chats.json"
    private const val TITLE = 80

    /** The first thing said, on one line («Pon música de Queen»); empty when nothing was said. */
    fun title(turns: List<Turn>) = turns.firstOrNull()?.said.orEmpty().replace(Regex("\\s+"), " ").trim().take(TITLE)

    /** [chat] at the top (in place of its older copy); an empty one is never kept. */
    fun put(list: List<SavedChat>, chat: SavedChat): List<SavedChat> =
        if (chat.turns.isEmpty()) list else (listOf(chat) + list.filterNot { it.id == chat.id }).take(MAX)

    fun remove(list: List<SavedChat>, id: Long) = list.filterNot { it.id == id }

    /** The side menu's date groups (PocketPal's: Hoy, Ayer, Esta semana, Anteriores). */
    enum class Group(val label: Int) {
        TODAY(com.zirakusa.gatewayhub.R.string.drawer_today), YESTERDAY(com.zirakusa.gatewayhub.R.string.drawer_yesterday),
        WEEK(com.zirakusa.gatewayhub.R.string.drawer_week), OLDER(com.zirakusa.gatewayhub.R.string.drawer_older)
    }

    /** [list] (newest first) in its date groups, in order, as seen on [now]'s day in [zone]; empty groups are left out. */
    fun groups(list: List<SavedChat>, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<Pair<Group, List<SavedChat>>> {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun group(at: Long): Group {
            val days = java.time.temporal.ChronoUnit.DAYS.between(java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate(), today)
            return when { days <= 0 -> Group.TODAY; days == 1L -> Group.YESTERDAY; days < 7 -> Group.WEEK; else -> Group.OLDER }
        }
        val by = list.groupBy { group(it.at) }
        return Group.entries.mapNotNull { g -> by[g]?.let { g to it } }
    }

    /** The conversations whose title or words contain [query] (accents and case aside). */
    fun search(list: List<SavedChat>, query: String): List<SavedChat> {
        val q = Words.normalize(query).trim()
        if (q.isEmpty()) return list
        return list.filter { c -> Words.normalize(c.title).contains(q) || c.turns.any { Words.normalize(it.said).contains(q) } }
    }

    fun toJson(list: List<SavedChat>): String = JSONObject().put("version", 1).put("chats", JSONArray(list.map { c ->
        JSONObject().put("id", c.id).put("kind", c.kind.name).put("title", c.title).put("at", c.at).put("tainted", c.tainted)
            .put("turns", JSONArray(c.turns.map(::turn)))
    })).toString()

    /** What [toJson] wrote; anything damaged is dropped, never the whole list. */
    fun fromJson(text: String?): List<SavedChat> = runCatching {
        val a = JSONObject(text ?: return emptyList()).getJSONArray("chats")
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                val t = o.getJSONArray("turns")
                val turns = (0 until t.length()).mapNotNull { j -> runCatching { turn(t.getJSONObject(j)) }.getOrNull() }
                SavedChat(o.getLong("id"), ChatKind.from(o.optString("kind")), o.optString("title").take(TITLE).ifBlank { title(turns) },
                    o.optLong("at"), turns, o.optBoolean("tainted", false)).takeIf { it.turns.isNotEmpty() }
            }.getOrNull()
        }.take(MAX)
    }.getOrDefault(emptyList())

    private fun turn(t: Turn): JSONObject = JSONObject().put("heard", t.heard).put("voice", t.byVoice)
        .put("action", t.command.action.name).put("slots", JSONObject(t.command.slots)).put("origin", t.command.origin.name)
        .put("app", t.app?.id).put("say", t.reply.say.name).put("args", JSONArray(t.reply.args)).put("lines", JSONArray(t.reply.lines))
        .put("volume", t.reply.volume).put("ok", t.ok).put("millis", t.millis).put("source", t.source.name)
        .put("asked", t.asked).put("model", t.model).put("reasoning", t.reasoning).put("metrics", t.metrics?.toJson())
        .put("attachments", JSONArray(t.attachments))

    private fun turn(o: JSONObject): Turn {
        fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
        val slots = o.optJSONObject("slots")?.let { s -> s.keys().asSequence().associateWith { s.getString(it) } }.orEmpty()
        return Turn(o.getString("heard"), o.optBoolean("voice"), Command(Action.valueOf(OLD_ACTIONS[o.getString("action")] ?: o.getString("action")), slots,
            origin = if (o.optString("origin") == "MODEL") Origin.MODEL else Origin.PERSON),
            o.optString("app").takeIf { it.isNotBlank() }?.let { id -> Catalog.apps.firstOrNull { it.id == id } },
            if (o.getString("say") in GONE_SAYS) Reply(Say.GENERATED, listOf("Hecho."))
            else Reply(Say.valueOf(OLD_SAYS[o.getString("say")] ?: o.getString("say")), strings(o.optJSONArray("args")), strings(o.optJSONArray("lines")),
                if (o.has("volume") && !o.isNull("volume")) o.getInt("volume") else null),
            o.optBoolean("ok"), o.optLong("millis"), source = TurnSource.entries.firstOrNull { it.name == o.optString("source") } ?: if (o.optString("source") == "HUB") TurnSource.LOCAL_MODEL else TurnSource.RULE,
            asked = o.optString("asked").takeIf { o.has("asked") && !o.isNull("asked") && it.isNotBlank() },
            model = o.optString("model").takeIf { o.has("model") && !o.isNull("model") && it.isNotBlank() },
            reasoning = o.optString("reasoning").takeIf { o.has("reasoning") && !o.isNull("reasoning") && it.isNotBlank() },
            metrics = com.zirakusa.gatewayhub.assistant.local.ReplyMetrics.fromJson(o.optJSONObject("metrics")),
            attachments = strings(o.optJSONArray("attachments")).take(10))
    }

    /** What older versions wrote for orders and answers that are gone (the hub's, the accessibility service's). */
    private val OLD_ACTIONS = mapOf("HUB" to Action.PHONE_MCP.name)
    private val OLD_SAYS = mapOf("NEED_ACCESSIBILITY" to Say.SCREEN_BUTTONS.name)
    private val GONE_SAYS = setOf("SCREEN_OFF", "SCREENSHOT")
}
