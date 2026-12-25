package com.zirakusa.gatewayhub.text

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** What a family app (Notas) may ask: a fixed set, never free actions. */
enum class TextOperation(val wire: String) {
    IMPROVE("improve"), REWRITE("rewrite"), ORGANIZE("organize"), SUMMARIZE("summarize"), EXPAND("expand"),
    CORRECT("correct"), CUSTOM("custom");

    companion object { fun of(wire: String?) = entries.firstOrNull { it.wire == wire } }
}

enum class TextStyle(val wire: String) {
    NEUTRAL("neutral"), TECHNICAL("technical"), COLLOQUIAL("colloquial");

    companion object { fun of(wire: String?) = entries.firstOrNull { it.wire == wire } }
}

/** Every answer's status (the wire name) and a stable number for logs. */
enum class TextStatus(val code: Int) {
    SUCCESS(0), NO_MODEL_AVAILABLE(10), MODEL_ERROR(11), QUOTA_EXCEEDED(12), TIMEOUT(13), CANCELLED(14),
    INVALID_REQUEST(20), INVALID_JSON(21), PERMISSION_DENIED(30)
}

/** A checked `transform_text` request. [attempt] > 0 is «Regenerar»: same operation and style, a new version. */
data class TextRequest(
    val requestId: String,
    val source: String,
    val operation: TextOperation,
    val style: TextStyle,
    val language: String,
    val text: String,
    val instructions: String,
    val preserveMeaning: Boolean = true,
    val preserveQuantities: Boolean = true,
    val preserveUnits: Boolean = true,
    val listMarker: String = "- ",
    val attempt: Int = 0,
) {
    val regenerate get() = attempt > 0

    companion object {
        const val ACTION = "transform_text"
        const val MAX_TEXT = 20_000
        const val MAX_INSTRUCTIONS = 1_000
        private const val MAX_JSON = 64 * 1024
        private val id = Regex("[A-Za-z0-9_-]{1,64}")
        private val sourceName = Regex("[a-z_]{1,32}")
        private val lang = Regex("[a-z]{2}")
        private val markers = setOf("", "- ", "• ", "* ")

        sealed interface Parsed
        data class Ok(val request: TextRequest) : Parsed
        data class Bad(val status: TextStatus, val reason: String, val requestId: String? = null) : Parsed

        /** Strict reading: unknown operations, styles, sizes or types are refused, never guessed. Pure. */
        fun parse(json: String?): Parsed {
            if (json.isNullOrBlank() || json.length > MAX_JSON) return Bad(TextStatus.INVALID_JSON, "empty or too long")
            val o = try { JSONTokener(json).nextValue() as? JSONObject } catch (_: JSONException) { null } catch (_: StackOverflowError) { null }   // thousands of nested braces
                ?: return Bad(TextStatus.INVALID_JSON, "not a JSON object")
            val requestId = (o.opt("request_id") as? String)?.takeIf { id.matches(it) }
                ?: return Bad(TextStatus.INVALID_REQUEST, "request_id")
            fun bad(reason: String) = Bad(TextStatus.INVALID_REQUEST, reason, requestId)
            if (o.opt("action") != ACTION) return bad("action")
            val source = (o.opt("source") as? String)?.takeIf { sourceName.matches(it) } ?: return bad("source")
            val operation = TextOperation.of(o.opt("operation") as? String) ?: return bad("operation")
            val style = if (o.isNull("style")) TextStyle.NEUTRAL else TextStyle.of(o.opt("style") as? String) ?: return bad("style")
            val language = if (o.isNull("language")) "es" else (o.opt("language") as? String)?.takeIf { lang.matches(it) } ?: return bad("language")
            val text = ((o.opt("input") as? JSONObject)?.opt("text") as? String)?.takeIf { it.isNotBlank() && it.length <= MAX_TEXT }
                ?: return bad("input.text")
            val instructions = if (o.isNull("instructions")) "" else (o.opt("instructions") as? String)?.trim()
                ?.takeIf { it.length <= MAX_INSTRUCTIONS } ?: return bad("instructions")
            if (operation == TextOperation.CUSTOM && instructions.isBlank()) return bad("instructions")
            val options = o.optJSONObject("options") ?: JSONObject()
            fun flag(name: String) = when (val v = options.opt(name)) { null -> true; is Boolean -> v; else -> null }
            val meaning = flag("preserve_meaning") ?: return bad("options.preserve_meaning")
            val quantities = flag("preserve_quantities") ?: return bad("options.preserve_quantities")
            val units = flag("preserve_units") ?: return bad("options.preserve_units")
            val marker = if (options.isNull("list_marker")) "- " else (options.opt("list_marker") as? String)?.takeIf { it in markers }
                ?: return bad("options.list_marker")
            val attempt = when (val v = options.opt("attempt")) { null -> 0; is Int -> v.takeIf { it in 0..50 }; else -> null }
                ?: return bad("options.attempt")
            return Ok(TextRequest(requestId, source, operation, style, language, text, instructions, meaning, quantities, units, marker, attempt))
        }
    }
}

/** The answer sent back: never the input, only the new text (on success) and what happened. */
data class TextResponse(
    val status: TextStatus,
    val trackingId: String,
    val requestId: String? = null,
    val text: String? = null,
    /** Which engine wrote it: `rules`, `local_model` or `external_api`. */
    val engine: String? = null,
    /** Its name for people («Reglas de Arka», the model's name). */
    val engineName: String? = null,
    val message: String? = null,
    val elapsedMs: Long = 0,
) {
    fun toJson(): String = JSONObject()
        .put("status", status.name)
        .put("code", status.code)
        .put("tracking_id", trackingId)
        .put("request_id", requestId ?: JSONObject.NULL)
        .put("text", text ?: JSONObject.NULL)
        .put("engine", engine ?: JSONObject.NULL)
        .put("engine_name", engineName ?: JSONObject.NULL)
        .put("message", message ?: JSONObject.NULL)
        .put("elapsed_ms", elapsedMs)
        .toString()
}
