package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.FamilyApp
import com.zirakusa.gatewayhub.assistant.FollowUp
import com.zirakusa.gatewayhub.assistant.Hands
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.Words
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** «Mis notas» → «colócalas en una sola» / «la primera»: the next words are about the list just read out. */
@RunWith(RobolectricTestRunner::class)
class FollowUpTest {
    private class Notes : FakeHands() {
        val asked = mutableListOf<String>()
        val bodies = mapOf(1 to "Leche y pan", 2 to "Llamar al banco", 3 to "Ideas del viaje")
        val titles = mapOf(1 to "Compras", 2 to "Pendientes", 3 to "Viaje")
        var locked = setOf<Int>()
        var created: JSONObject? = null
        override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? {
            asked += name
            return when (name) {
                "notes_list" -> JSONObject().put("total", 3).put("notes", JSONArray(titles.map { (id, t) -> JSONObject().put("id", id).put("title", t) }))
                "notes_get" -> args.getInt("id").let { id ->
                    if (id in locked) throw Hands.ToolError("NOT_FOUND", "No note with id $id.")
                    JSONObject().put("id", id).put("title", titles[id]).put("body", bodies[id])
                }
                "notes_create" -> { created = args; JSONObject().put("id", 9).put("title", args.optString("title")) }
                else -> JSONObject().put("ok", true)
            }
        }
    }

    private val shown = FollowUp.Shown(Catalog.byId("notas")!!, FollowUp.shown(Catalog.byId("notas")!!, "notes_list",
        JSONObject().put("notes", JSONArray(List(6) { JSONObject().put("id", it + 1).put("title", "n$it") })), 0L)!!.kind,
        List(6) { JSONObject().put("id", it + 1) }, 0L)

    private fun ask(s: String) = FollowUp.ask(Words.normalize(s), shown)

    @Test fun phrases() {
        listOf("colocar en una sola", "Colócalas en una sola", "júntalas", "únelas en una nueva", "junta las notas", "ponlas todas en una sola nota",
            "todas en una sola", "en una sola", "combina estas notas en una nota", "pásalas a una nueva").forEach { assertEquals(it, FollowUp.Ask.Join, ask(it)) }
        assertEquals(FollowUp.Ask.Read(0), ask("la primera")); assertEquals(FollowUp.Ask.Read(1), ask("lee la segunda"))
        assertEquals(FollowUp.Ask.Read(5), ask("abre la última")); assertEquals(FollowUp.Ask.Read(2), ask("la nota 3"))
        assertEquals(FollowUp.Ask.Read(0), ask("primera"))
        // Not about the list: another order, a bare number, a place it doesn't have, «ábrela» with six to choose from.
        listOf("pon música", "2", "la nota 9", "la décima", "ábrela", "pon una alarma a las 7", "pon").forEach { assertNull(it, ask(it)) }
        assertNull(FollowUp.shown(Catalog.byId("notas")!!, "tasks_list", JSONObject().put("tasks", JSONArray()), 0L))
    }

    @Test fun theScreenshotsConversation() {
        val hands = Notes(); var now = 0L
        val state = AssistantState(Brain(hands) { now })
        state.send("mis notas", byVoice = false)
        state.send("colocar en una sola", byVoice = false)
        assertEquals(Say.CONFIRM, state.last!!.reply.say)
        assertTrue(state.last!!.reply.args[0], state.last!!.reply.args[0].startsWith("¿Junto las 3 notas en una nueva?"))
        assertNull(hands.created)
        hands.locked = setOf(2)
        state.send("sí", byVoice = false)
        val made = hands.created!!
        assertEquals(FollowUp.JOINED_TITLE, made.getString("title"))
        assertEquals("# Compras\nLeche y pan\n\n# Viaje\nIdeas del viaje", made.getString("body"))     // the locked one is left out
        assertTrue(state.last!!.reply.args[0], state.last!!.reply.args[0].contains("junté 2 notas"))
        // The list is used up after joining: «la primera» is not about it any more.
        state.send("la primera", byVoice = false)
        assertFalse(hands.asked.count { it == "notes_get" } > 3)
    }

    @Test fun readingOneAndForgetting() {
        val hands = Notes(); var now = 0L
        val state = AssistantState(Brain(hands) { now })
        state.send("qué notas tengo", byVoice = false)
        state.send("lee la segunda", byVoice = false)
        assertEquals(Say.TOOL_RESULT, state.last!!.reply.say); assertEquals("Pendientes:\nLlamar al banco", state.last!!.reply.args[0])
        state.send("no", byVoice = false)                                       // a «no» without a question changes nothing
        state.send("colócalas en una sola", byVoice = false)
        state.send("no", byVoice = false)
        assertEquals(Say.CANCELLED, state.last!!.reply.say); assertNull(hands.created)
        // Five minutes later the list is forgotten.
        now += FollowUp.WINDOW_MS + 1
        state.send("la última", byVoice = false)
        assertEquals(1, hands.asked.count { it == "notes_get" })
    }
}
