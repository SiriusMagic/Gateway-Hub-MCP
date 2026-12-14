package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject

/**
 * What «Contratos Gosbi» takes as a test command, checked while typing so a wrong one is said under the field (pure):
 * «acción» or «acción clave=valor» (play query=bohemian rhapsody, toggle, next…), or JSON with its "action". Before, a
 * word without «=» after the action («play bohemian») was dropped without a word.
 */
internal object GosbiCommand {
    private val ACTION = Regex("^[A-Za-z_]+$")
    private val PAIR = Regex("^[A-Za-z_][A-Za-z0-9_]*\\s*=\\s*\\S.*$", RegexOption.DOT_MATCHES_ALL)

    /** True for an empty field too: nothing to say until something is typed. */
    fun valid(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return true
        if (text.startsWith("{")) return runCatching { JSONObject(text).optString("action").isNotBlank() }.getOrDefault(false)
        val parts = text.split(Regex("\\s+"), limit = 2)
        return ACTION.matches(parts[0]) && (parts.size == 1 || PAIR.matches(parts[1]))
    }
}
