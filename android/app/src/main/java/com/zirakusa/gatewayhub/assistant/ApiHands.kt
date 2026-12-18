package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.local.McpTool
import org.json.JSONArray
import org.json.JSONObject

/**
 * Arka's own hands for the «API» chat and the «Modelo» chat: open an app (a family one, or any on the home screen:
 * Spotify, YouTube, TikTok…), play music, press the media buttons and switch the torch, the same orders Lucía already
 * carries out by voice («abre Spotify», «pon música», «pausa», «apaga la linterna»). They run at once, as Lucía does,
 * and only «ok» (with the app's name) or an error code goes back (nothing of the phone is read). They are not new MCP
 * tools: each one is an existing Lucía intent (OPEN, PLAY_MUSIC, MEDIA, TORCH) offered to the model, so they need no switch.
 */
internal object ApiHands {
    const val OPEN = "arka__open_app"
    const val PLAY = "arka__play_music"
    const val MEDIA = "arka__media"
    const val TORCH = "arka__torch"
    private val keys = mapOf("pause" to MediaKey.PAUSE, "resume" to MediaKey.RESUME, "next" to MediaKey.NEXT, "previous" to MediaKey.PREVIOUS)

    private fun schema(name: String, rule: JSONObject, required: Boolean) = JSONObject().put("type", "object")
        .put("properties", JSONObject().put(name, rule))
        .apply { if (required) put("required", JSONArray().put(name)) }

    /**
     * The three tools, keyed by the name the API uses. `readOnly` here means «runs without asking», as for a read: the
     * API is not told the person confirms them, because they don't (same as Lucía).
     */
    val tools: Map<String, McpTool> = mapOf(
        OPEN to McpTool(OPEN, "Arka: abrir app", "Abre una app del teléfono: una de la familia o cualquier otra instalada " +
            "(Spotify, YouTube, TikTok, WhatsApp, Instagram…), por su nombre.",
            schema("app", JSONObject().put("type", "string").put("minLength", 1).put("maxLength", 60)
                .put("description", "El nombre de la app como la dice la persona («Spotify», «YouTube»), o el id de una de la familia: " +
                    Catalog.apps.joinToString(", ") { "${it.id} (${it.name})" }), true),
            readOnly = true),
        PLAY to McpTool(PLAY, "Arka: reproducir música", "Reproduce música en Stone. «query»: canción, artista o álbum; " +
            "sin «query», música al azar.", schema("query", JSONObject().put("type", "string").put("maxLength", 120), false), readOnly = true),
        MEDIA to McpTool(MEDIA, "Arka: botones de música", "Pausa, sigue, siguiente o anterior en el reproductor que suena.",
            schema("key", JSONObject().put("type", "string").put("enum", JSONArray(keys.keys.toList())), true), readOnly = true),
        TORCH to McpTool(TORCH, "Arka: linterna", "Enciende (on: true) o apaga (on: false) la linterna del teléfono.",
            schema("on", JSONObject().put("type", "boolean"), true), readOnly = true),
    )

    /** Runs one of [tools] with arguments already checked against its schema; its short answer for the API. */
    fun run(hands: Hands, name: String, args: JSONObject): JSONObject {
        val ok = when (name) {
            OPEN -> {
                val said = args.optString("app").trim()
                if (!InstalledApps.valid(said)) return error("UNKNOWN_APP")
                val family = Catalog.apps.firstOrNull { it.id == said } ?: Catalog.find(Words.normalize(said))
                if (family != null && hands.installed(family)) {
                    return if (hands.open(family)) JSONObject().put("ok", true).put("opened", family.name) else error("FAILED")
                }
                // Not a family app, or the family one is missing: any app of the home screen with that name.
                val opened = hands.openInstalled(said) ?: return error("NOT_INSTALLED")
                return JSONObject().put("ok", true).put("opened", opened)
            }
            PLAY -> hands.playMusic(args.optString("query").trim().takeIf { it.isNotEmpty() })
            MEDIA -> hands.media(keys[args.optString("key")] ?: return error("BAD_ARGUMENTS"))
            TORCH -> hands.torch(args.optBoolean("on"))
            else -> return error("UNKNOWN_TOOL")
        }
        return if (ok) JSONObject().put("ok", true) else error("FAILED")
    }

    private fun error(code: String) = JSONObject().put("error", code)

    private val asks = Regex("(^| )(abre|abrir|abreme|inicia|lanza|entra|app|aplicacion|linterna|flash|musica|cancion|reproduce|" +
        "pon|ponme|pausa|para|sigue|continua|siguiente|anterior|enciende|prende|apaga)( |$)")

    /** Whether a phrase may be one of these orders: only then the phone's model is offered them (each costs a pass). */
    fun mayFit(said: String) = asks.containsMatchIn(Words.normalize(said))

    /** What Lucía says once the phone's model used one of them. */
    fun say(name: String, args: JSONObject, r: JSONObject): String = when {
        r.has("error") -> when (r.optString("error")) {
            "NOT_INSTALLED", "UNKNOWN_APP" -> "No encontré «${args.optString("app")}» en el teléfono."
            else -> "No pude hacerlo."
        }
        name == OPEN -> "Abriendo ${r.optString("opened")}."
        name == PLAY -> "Reproduciendo música."
        name == TORCH -> if (args.optBoolean("on")) "Linterna encendida." else "Linterna apagada."
        else -> "Hecho."
    }
}
