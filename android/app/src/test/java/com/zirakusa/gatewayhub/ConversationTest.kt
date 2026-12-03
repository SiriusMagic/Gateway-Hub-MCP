package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.Conversation
import com.zirakusa.gatewayhub.assistant.MediaKey
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Changing one's mind: «mejor no» undoes the last change, «en vez de 7, 78» corrects the order. */
@RunWith(RobolectricTestRunner::class)
class ConversationTest {
    private fun undoes(s: String) = Conversation.undoes(Words.normalize(s))

    @Test fun undoPhrases() {
        listOf("Mejor no", "mejor no, anterior", "mejor no anterior", "el anterior", "No, el anterior", "déjalo como estaba", "vuelve al anterior",
            "deshaz eso", "como estaba", "no, no, mejor no", "regrésalo como estaba").forEach { assertTrue(it, undoes(it)) }
        listOf("pon el anterior video de bad bunny", "no me acuerdo", "mejor pon salsa", "anterior canción").forEach { assertFalse(it, undoes(it)) }
    }

    @Test fun correctionsInTheSameSentenceOrTheNext() {
        assertEquals("cuanto es 8*78", Conversation.correct("cuanto es 8*7 no perdón mejor en vez de 7, 78", null))
        assertEquals("cuánto es 8 por 78", Conversation.correct("cuánto es 8 por 7, no, perdón, en lugar de 7 pon 78", null))
        assertEquals("llama a Luis", Conversation.correct("en vez de Ana, Luis", "llama a Ana"))
        assertEquals("cuánto es 8*78", Conversation.correct("no perdón, mejor en vez de 7 78", "cuánto es 8*7"))
        assertEquals("pon una alarma a las 8", Conversation.correct("en lugar de las 7, 8", "pon una alarma a las 7"))
        assertEquals("abre la cámara", Conversation.correct("en vez de cámara, cámara", "abre la camara"))      // accents aside
        // Nothing to correct: the word isn't there, or there is no correction at all.
        assertNull(Conversation.correct("pon salsa en lugar de reggaeton urbano", null))
        assertNull(Conversation.correct("en vez de 9, 10", "cuánto es 8*7"))
        assertNull(Conversation.correct("en vez de 7, 78", null))
        assertNull(Conversation.correct("pon música al 30 por ciento", "cuánto es 8*7"))
        assertNull(Conversation.correct("cuánto es 70 más 8", null))                                  // «7» is part of «70»
    }

    /** The screenshot's conversation: music at 30 %, then 5 %, then 12 %, then «mejor no, anterior» → back to 5 %. */
    @Test fun mejorNoGoesBackOneChangeAtATime() {
        val hands = FakeHands().apply { level = 70 }
        var now = 1_000L
        val brain = Brain(hands) { now }
        val state = AssistantState(brain)
        state.send("pon música al 30 por ciento", byVoice = false); assertEquals(30, hands.level)
        state.send("5%", byVoice = false); assertEquals(5, hands.level)
        state.send("12%", byVoice = false); assertEquals(12, hands.level)
        state.send("mejor no anterior", byVoice = false)
        assertEquals(Action.UNDO, state.last!!.command.action); assertEquals(Say.UNDONE, state.last!!.reply.say)
        assertEquals(5, hands.level)
        state.send("mejor no", byVoice = false); assertEquals(30, hands.level)
        state.send("deshaz eso", byVoice = false); assertEquals(70, hands.level)
        // Nothing left: «el anterior» is the previous song again.
        state.send("el anterior", byVoice = false)
        assertEquals(Action.MEDIA, state.last!!.command.action); assertTrue("media ${MediaKey.PREVIOUS}" in hands.done)
        // Too late: two minutes after a change, «mejor no» is not an undo any more.
        state.send("volumen al 40 por ciento", byVoice = false)
        now += Conversation.WINDOW_MS + 1
        assertFalse(brain.canUndo)
        state.send("mejor no", byVoice = false); assertEquals(40, hands.level)
    }

    @Test fun theTorchAndTheCalculationAreCorrectedToo() {
        val hands = FakeHands(); val brain = Brain(hands); val state = AssistantState(brain)
        state.send("enciende la linterna", byVoice = false)
        state.send("mejor no", byVoice = false)
        assertEquals(listOf("torch true", "torch false"), hands.done)
        state.send("cuánto es 8 por 7 no perdón mejor en vez de 7, 78", byVoice = false)
        assertEquals("cuánto es 8 por 78", state.last!!.heard)
        assertEquals(Action.TOOL, state.last!!.command.action)
    }
}
