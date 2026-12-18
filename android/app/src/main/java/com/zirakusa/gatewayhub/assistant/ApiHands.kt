package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.local.McpTool
import org.json.JSONArray
import org.json.JSONObject

/**
 * Arka's own hands for the «API» chat: open a family app, play music and press the media buttons, the same orders Lucía
 * already carries out by voice («abre Notas», «pon música», «pausa»). They run at once, as Lucía does, and only «ok» or
 * an error code goes back to the API (nothing of the phone is read). They are not new MCP tools: each one is an existing
 * Lucía intent (OPEN, PLAY_MUSIC, MEDIA) offered to the API, so they need no switch.
 */
internal object ApiHands {
    const val OPEN = "arka__open_app"
    const val PLAY = "arka__play_music"
    const val MEDIA = "arka__media"
    private val keys = mapOf("pause" to MediaKey.PAUSE, "resume" to MediaKey.RESUME, "next" to MediaKey.NEXT, "previous" to MediaKey.PREVIOUS)

    private fun schema(name: String, rule: JSONObject, required: Boolean) = JSONObject().put("type", "object")
        .put("properties", JSONObject().put(name, rule))
        .apply { if (required) put("required", JSONArray().put(name)) }

    /**
     * The three tools, keyed by the name the API uses. `readOnly` here means «runs without asking», as for a read: the
     * API is not told the person confirms them, because they don't (same as Lucía).
     */
    val tools: Map<String, McpTool> = mapOf(
        OPEN to McpTool(OPEN, "Arka: abrir app", "Abre en el teléfono una app de la familia.",
            schema("app", JSONObject().put("type", "string").put("enum", JSONArray(Catalog.apps.map { it.id }))
                .put("description", Catalog.apps.joinToString(", ") { "${it.id}: ${it.name} (${it.aliases.take(3).joinToString(", ")})" }), true),
            readOnly = true),
        PLAY to McpTool(PLAY, "Arka: reproducir música", "Reproduce música en Stone. «query»: canción, artista o álbum; " +
            "sin «query», música al azar.", schema("query", JSONObject().put("type", "string").put("maxLength", 120), false), readOnly = true),
        MEDIA to McpTool(MEDIA, "Arka: botones de música", "Pausa, sigue, siguiente o anterior en el reproductor que suena.",
            schema("key", JSONObject().put("type", "string").put("enum", JSONArray(keys.keys.toList())), true), readOnly = true),
    )

    /** Runs one of [tools] with arguments already checked against its schema; its short answer for the API. */
    fun run(hands: Hands, name: String, args: JSONObject): JSONObject {
        val ok = when (name) {
            OPEN -> {
                val app = Catalog.apps.firstOrNull { it.id == args.optString("app") } ?: return error("UNKNOWN_APP")
                if (!hands.installed(app)) return error("NOT_INSTALLED")
                hands.open(app)
            }
            PLAY -> hands.playMusic(args.optString("query").trim().takeIf { it.isNotEmpty() })
            MEDIA -> hands.media(keys[args.optString("key")] ?: return error("BAD_ARGUMENTS"))
            else -> return error("UNKNOWN_TOOL")
        }
        return if (ok) JSONObject().put("ok", true) else error("FAILED")
    }

    private fun error(code: String) = JSONObject().put("error", code)
}
