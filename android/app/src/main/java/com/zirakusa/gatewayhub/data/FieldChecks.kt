package com.zirakusa.gatewayhub.data

/**
 * The simple rules of the fields the owner types, checked while typing so the error shows under the field that caused
 * it (the hub checks again; these only say it sooner). Pure.
 */
object FieldChecks {
    enum class Problem { NAME_EMPTY, NO_APPS }

    /** «Nuevo enlace» › name: the hub needs one (trimmed, up to 40 characters; the field already stops at 40). */
    fun agentName(name: String): Problem? = if (name.isBlank()) Problem.NAME_EMPTY else null

    /** «Nuevo enlace» › apps: at least one. */
    fun agentApps(apps: Collection<String>): Problem? = if (apps.isEmpty()) Problem.NO_APPS else null

    /**
     * The login paste: what [AccessParser] says is wrong with it (in Spanish), or null when it reads or is still empty
     * (an empty field only keeps «Conectar» off). Nothing goes to the hub here.
     */
    fun access(pasted: String, defaultUrl: String): String? =
        if (pasted.isBlank()) null
        else try { AccessParser.parse(pasted, defaultUrl); null } catch (e: HubException) { e.message }
}
