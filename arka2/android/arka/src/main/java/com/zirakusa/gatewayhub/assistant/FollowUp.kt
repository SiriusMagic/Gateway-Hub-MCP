package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma.t
import org.json.JSONObject

/**
 * The list Lucía just read out («mis notas» → «Hay 6 notas: …»), so the next words can be about it, as with a person:
 * - «colócalas en una sola», «júntalas», «une las notas en una nueva»: one new note with all of them (after «sí»; the
 *   originals stay as they are).
 * - «la primera», «lee la segunda», «abre la última», «la nota 3», «ábrela» (when there was only one): that item, read.
 * Only for [WINDOW_MS] after the list and only for lists whose items can be read or joined ([kinds]). Pure.
 */
internal object FollowUp {
    const val WINDOW_MS = 5 * 60_000L
    /** At most this many notes go into one. */
    const val MAX_JOIN = 20
    val JOINED_TITLE get() = t("Notas juntas", "Joined notes")

    /** How a list's items are read ([read] with [id]) and joined into one ([join]). */
    class Kind(val list: String, val noun: Dos, val read: String, val id: String, val join: String? = null)

    private val notes = Kind("notes", Dos("notas", "notes"), "notes_get", "id", "notes_create")
    private val kinds = mapOf("notes_list" to notes, "notes_search" to notes)

    /** A list read out: its app, what it holds and when. */
    class Shown(val app: FamilyApp, val kind: Kind, val items: List<JSONObject>, val at: Long)

    sealed interface Ask {
        /** One item, by its place (0 is the first, -1 the last). */
        data class Read(val index: Int) : Ask
        data object Join : Ask
    }

    /** [r], the answer of [tool], as a list to follow up on; null when it isn't one. */
    fun shown(app: FamilyApp, tool: String, r: JSONObject, at: Long): Shown? {
        val kind = kinds[tool] ?: return null
        val a = r.optJSONArray(kind.list) ?: return null
        val items = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.has(kind.id) && !it.isNull(kind.id) }
        return if (items.isEmpty()) null else Shown(app, kind, items, at)
    }

    private const val VERB = "(?:coloca|colocar|colocalas|pon|poner|ponlas|junta|juntar|juntalas|une|unir|unelas|combina|combinar|combinalas|" +
        "fusiona|fusionar|fusionalas|agrupa|agrupar|agrupalas|mete|meter|metelas|guarda|guardalas|pasa|pasalas)"
    private const val WHICH = "(?: (?:todas|todos|las|los|mis|esas|estas|esos|estos|notas|ellas|juntas|5|6|7|8|9|10|2|3|4))*"
    private val joinInOne = Regex("^(?:$VERB$WHICH |todas |todo )?(?:en|a|dentro de) (?:una|1) (?:sola|nota|nueva)(?: (?:sola|nota|nueva))*$")
    private val joinThem = Regex("^(?:juntalas|unelas|combinalas|fusionalas|agrupalas)(?: todas)?$|^(?:junta|une|combina|fusiona|agrupa)(?: todas)? (?:las|mis|esas|estas) notas$")

    private val ordinals = listOf("primera", "segunda", "tercera", "cuarta", "quinta", "sexta", "septima", "octava", "novena", "decima")
    private val read = Regex("^(?:(?:abre|abreme|lee|leeme|muestrame|ensename|dime|que dice|cual es|y) )?(?:(?:la|el) )?(?:nota )?(?:(?:numero|n) )?" +
        "(${ordinals.joinToString("|")}|ultima|\\d{1,2})(?: nota)?$")
    private val it_ = Regex("^(?:abrela|leela|leemela|muestramela|ensenamela|que dice)$")

    /** What [t] (normalized) asks about [shown]; null when it is about something else. */
    fun ask(t: String, shown: Shown): Ask? {
        if (shown.kind.join != null && shown.items.size > 1 && (joinInOne.matches(t) || joinThem.matches(t))) return Ask.Join
        if (it_.matches(t)) return if (shown.items.size == 1) Ask.Read(0) else null
        val m = read.matchEntire(t) ?: return null
        val w = m.groupValues[1]
        if (w == t && w !in ordinals) return null                                       // a bare «2» is not about the list
        val index = when (w) { "ultima" -> shown.items.size - 1; in ordinals -> ordinals.indexOf(w); else -> w.toInt() - 1 }
        return if (index in shown.items.indices) Ask.Read(index) else null
    }

    /** The new note: «# Title» and its text, one after the other. */
    fun joined(notes: List<JSONObject>): String = notes.joinToString("\n\n") { n ->
        val title = n.optString("title").takeIf { it.isNotBlank() && it != "null" }
        val body = n.optString("body").takeIf { it != "null" }.orEmpty().trim()
        listOfNotNull(title?.let { "# $it" }, body.ifBlank { null }).joinToString("\n")
    }.take(100_000)
}
