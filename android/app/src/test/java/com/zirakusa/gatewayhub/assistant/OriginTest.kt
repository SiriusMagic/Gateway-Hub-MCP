package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.FakeHands
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A model's orders ([Origin.MODEL]) never write memory, answer or hang up, or change a family app without the person's «sí». */
@RunWith(RobolectricTestRunner::class)
class OriginTest {
    private class Hands : FakeHands() {
        val facts = mutableListOf<String>(); val tools = mutableListOf<String>()
        override fun remember(fact: String) = facts.add(fact)
        override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? { tools += name; return JSONObject().put("ok", true) }
    }

    private fun model(brain: Brain, said: String) = brain.handle(said, false, brain.commandFor(said).copy(origin = Origin.MODEL))

    @Test fun memoryFromAModelWaitsForYesWithTheExactFact() {
        val hands = Hands(); val brain = Brain(hands)
        val t = model(brain, "guarda en tu memoria que mi banco es Pichincha")
        assertEquals(Say.CONFIRM, t.reply.say)
        assertTrue(t.reply.args[0].contains("«mi banco es Pichincha»"))
        assertTrue(hands.facts.isEmpty())
        brain.handle("sí")
        assertEquals(listOf("mi banco es Pichincha"), hands.facts)
        // «No»: nothing is kept.
        model(brain, "memoriza que tengo dos gatos"); brain.handle("no")
        assertEquals(1, hands.facts.size)
    }

    @Test fun thePersonsOwnWordsRunAtOnce() {
        val hands = Hands(); val brain = Brain(hands)
        assertEquals(Say.REMEMBERED, brain.handle("guarda en tu memoria que mi hija se llama Ana").reply.say)
        assertEquals(listOf("mi hija se llama Ana"), hands.facts)
    }

    @Test fun aModelsChangeToAFamilyAppAsksFirstButReadsRun() {
        val hands = Hands(); val brain = Brain(hands)
        assertEquals(Say.CONFIRM, model(brain, "cuelga el walkie").reply.say)
        assertTrue(hands.tools.isEmpty())
        brain.handle("sí")
        assertEquals(listOf("walkie_hangup"), hands.tools)
        assertEquals(Say.CONFIRM, model(brain, "que nadie me llame en el walkie").reply.say)
        assertEquals(Say.CANCELLED, brain.handle("no").reply.say)
        assertEquals(listOf("walkie_hangup"), hands.tools)
        model(brain, "quién está en el walkie")                 // only reads
        assertEquals(listOf("walkie_hangup", "walkie_status"), hands.tools)
    }

    @Test fun phoneCallsFromAModelAskFirst() {
        val hands = Hands(); val brain = Brain(hands)
        assertEquals(Say.CONFIRM, model(brain, "cuelga la llamada").reply.say)
        assertTrue("hang up" !in hands.done.joinToString())
        assertNull(OriginRules.question(Command(Action.ANSWER, origin = Origin.PERSON)))   // the person's own words: no question
        assertTrue(OriginRules.question(Command(Action.ANSWER, origin = Origin.MODEL))!!.contains("contestar"))
        assertNull(OriginRules.question(Command(Action.ARKA_PAGE, mapOf("page" to "SERVERS"), Origin.MODEL)))
    }

    /** Fails closed: every skill says whether it only reads; a new one fails here until it is listed. */
    @Test fun everySkillIsDeclaredReadOrWrite() {
        val undeclared = Skills.every.map { it.tool }.distinct().filter { (it in SkillEffects.READS) == (it in SkillEffects.WRITES) }
        assertEquals("sin declarar (o en las dos listas)", emptyList<String>(), undeclared)
        val unknown = (SkillEffects.READS + SkillEffects.WRITES) - Skills.every.map { it.tool }.toSet()
        assertEquals("declaradas pero sin habilidad", emptySet<String>(), unknown)
    }

    @Test fun writingToolsWithoutTheirOwnQuestionAskWhenAModelProposesThem() {
        for (tool in listOf("tasks_create", "calendar_event_create", "clock_alarm_enable", "camera_settings_set")) {
            val skill = Skills.byTool(tool)!!
            val c = Command(Action.TOOL, mapOf("app" to skill.app, "tool" to tool, "arg:text" to "x"), origin = Origin.MODEL)
            assertTrue(tool, OriginRules.question(c)!!.startsWith("El modelo propone"))
            assertNull(OriginRules.question(c.copy(origin = Origin.PERSON)))
        }
        // A tool Lucía doesn't know asks too.
        assertTrue(OriginRules.question(Command(Action.TOOL, mapOf("tool" to "nueva_cosa"), origin = Origin.MODEL)) != null)
        val hands = Hands(); val brain = Brain(hands)
        assertEquals(Say.CONFIRM, model(brain, "agrega tarea comprar pan").reply.say)
        assertTrue(hands.tools.isEmpty())
    }

    @Test fun everyActionIsDecidedAndOnlyHarmlessOnesRunAlone() {
        for (a in Action.entries) {
            val asks = OriginRules.question(Command(a, mapOf("tool" to "x"), origin = Origin.MODEL)) != null
            // Every action that doesn't ask has its reason written down.
            if (!asks && a != Action.TOOL) assertTrue(a.name, a in OriginRules.HARMLESS)
        }
        for (a in listOf(Action.NOTE, Action.ALARM, Action.VOLUME, Action.CALL, Action.MESSAGE, Action.SCREENSHOT, Action.UNDO, Action.WEB_SEARCH))
            assertTrue(a.name, OriginRules.question(Command(a, emptyMap(), origin = Origin.MODEL)) != null)
        for (a in listOf(Action.TORCH, Action.BRIGHTNESS, Action.TIMER, Action.OPEN, Action.PLAY_MUSIC))
            assertNull(a.name, OriginRules.question(Command(a, emptyMap(), origin = Origin.MODEL)))
        val hands = Hands(); val brain = Brain(hands)
        assertEquals(Say.CONFIRM, model(brain, "anota comprar leche").reply.say)
    }

    /** What the person saw is what runs: the step is turned into the number before asking. */
    @Test fun aModelsVolumeIsWorkedOutBeforeAsking() {
        val hands = Hands(); val brain = Brain(hands)
        val before = hands.volume()
        val t = model(brain, "sube el volumen")
        assertEquals(Say.CONFIRM, t.reply.say)
        val shown = Regex("al (\\d+) %").find(t.reply.args[0])!!.groupValues[1].toInt()
        assertEquals(Volume.apply(Volume.Change.Step(true), before), shown)
        brain.handle("sí")
        assertEquals(shown, hands.volume())
    }

    @Test fun sourcesThatAreAModels() {
        assertEquals(Origin.PERSON, Origin.of(TurnSource.RULE)); assertEquals(Origin.PERSON, Origin.of(TurnSource.HUMAN))
        listOf(TurnSource.LOCAL_MODEL, TurnSource.SAVED, TurnSource.LEARNED, TurnSource.DATASET, TurnSource.API, TurnSource.HUB)
            .forEach { assertEquals(it.name, Origin.MODEL, Origin.of(it)) }
    }
}

/** Family apps that answer «waiting» or a refusal code: Spanish, never «Listo». */
@RunWith(RobolectricTestRunner::class)
class ToolStatusTest {
    private class Walkie(val answer: () -> JSONObject) : FakeHands() {
        override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? = answer()
    }

    @Test fun waitingIsNeverDone() {
        val brain = Brain(Walkie { JSONObject().put("ok", true).put("status", "waiting_for_person") })
        brain.handle("llama a Luis por el walkie")
        assertEquals("Falta que lo confirmes en el walkie.", brain.handle("sí").reply.args[0])
        assertEquals("Falta que lo confirmes en el walkie.", Speech.say("walkie_calls_from", JSONObject().put("status", "waiting_for_person"), java.time.LocalDate.now()))
        assertEquals("Falta que lo confirmes en la app.", Speech.say("gallery_move", JSONObject().put("status", "pending_confirmation"), java.time.LocalDate.now()))
    }

    @Test fun refusalsInSpanish() {
        val brain = Brain(Walkie { throw Hands.ToolError("NOT_VERIFIED", "Luis has not proved its identity key") })
        brain.handle("llama a Luis por el walkie")
        val t = brain.handle("sí")
        assertEquals(Say.TOOL_ERROR, t.reply.say)
        assertEquals("Ese teléfono todavía no ha demostrado que es el mismo de antes.", t.reply.args[1])
        val busy = Brain(Walkie { throw Hands.ToolError("BUSY", "A call is already in progress") }).handle("cuelga el walkie")
        assertTrue(busy.reply.args[1].contains("cuélgala primero"))
    }
}
