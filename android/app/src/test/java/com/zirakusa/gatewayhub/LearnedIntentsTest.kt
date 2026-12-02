package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.IntentMemory
import com.zirakusa.gatewayhub.assistant.LearnedIntents
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.TurnSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the model teaches the rules, and the chat actions that use it (Reintentar, Regenerar, Editar, Nuevo chat). */
@RunWith(RobolectricTestRunner::class)
class LearnedIntentsTest {
    private class Memory : IntentMemory {
        val intents = LearnedIntents()
        override fun recall(said: String) = intents.recall(said)
        override fun learn(said: String, orders: List<String>) { intents.learn(said, orders) }
        override fun forget(said: String) { intents.forget(said) }
        override val where = "Descargas/model/"
    }

    @Test fun theSameSentenceWithAccentsOrPunctuationIsRecalled() {
        val learned = LearnedIntents()
        assertTrue(learned.learn("Pónme algo para BAILAR", listOf("pon música bailable")))
        assertEquals(listOf("pon música bailable"), learned.recall("¿ponme algo para bailar?"))
        assertFalse(learned.learn("ponme algo para bailar", listOf("pon música bailable")))   // nothing new
        assertFalse(learned.learn("   ", listOf("x")))
        assertFalse(learned.learn("algo", listOf(" ")))
        assertTrue(learned.forget("ponme algo para bailar"))
        assertNull(learned.recall("ponme algo para bailar"))
    }

    @Test fun theFileKeepsTheNewestAndSkipsWhatIsBroken() {
        val learned = LearnedIntents()
        repeat(LearnedIntents.MAX + 5) { learned.learn("frase $it extra", listOf("qué hora es")) }
        assertEquals(LearnedIntents.MAX, learned.size)
        assertNull(learned.recall("frase 0 extra"))
        val again = LearnedIntents.fromJson(learned.toJson())
        assertEquals(LearnedIntents.MAX, again.size)
        assertEquals(listOf("qué hora es"), again.recall("frase 304 extra"))
        assertEquals(0, LearnedIntents.fromJson("no es json").size)
        assertEquals(1, LearnedIntents.fromJson("""{"intents":[{"said":"hola"},{"said":"di la hora","orders":["qué hora es"]}]}""").size)
        val a = LearnedIntents(); a.learn("x y", listOf("uno"))
        val b = LearnedIntents(); b.learn("x y", listOf("dos"))
        a.merge(b)
        assertEquals(listOf("dos"), a.recall("x y"))
    }

    @Test fun aLearnedSentenceAnswersByItsRuleAndRegenerateForgetsIt() {
        val memory = Memory()
        val hands = FakeHands()
        val state = AssistantState(Brain(hands))
        state.memory = memory
        state.send("tralalá la tetera verde", byVoice = false)
        assertEquals(Say.NOT_UNDERSTOOD, state.last?.reply?.say)
        memory.learn("tralalá la tetera verde", listOf("qué hora es"))
        state.send("Tralalá la tetera verde", byVoice = false)
        val learned = requireNotNull(state.last)
        assertEquals(TurnSource.LEARNED, learned.source)
        assertEquals("Tralalá la tetera verde", learned.said)
        assertEquals("qué hora es", learned.heard)

        state.retry(learned)                                  // the same words again: the saved rule answers again
        assertEquals(TurnSource.LEARNED, state.last?.source)
        state.edit(learned)
        assertEquals("Tralalá la tetera verde", state.typed)
        state.regenerate(learned)                             // no model here: the rule is forgotten and the rules try again
        assertNull(memory.recall("tralalá la tetera verde"))
        assertEquals(Say.NOT_UNDERSTOOD, state.last?.reply?.say)
        assertEquals(TurnSource.RULE, state.last?.source)

        state.newChat()
        assertTrue(state.turns.isEmpty())
        assertEquals("", state.typed)
    }
}
