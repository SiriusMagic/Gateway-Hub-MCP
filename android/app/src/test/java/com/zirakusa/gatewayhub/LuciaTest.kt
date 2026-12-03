package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.EnergyGate
import com.zirakusa.gatewayhub.assistant.Hearing
import com.zirakusa.gatewayhub.assistant.Parser
import com.zirakusa.gatewayhub.assistant.Vocabulary
import com.zirakusa.gatewayhub.assistant.WakeName
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Lucía's ears: the wake phrase, the energy gate, the vocabulary of orders and how the two recognizers are joined. */
@RunWith(RobolectricTestRunner::class)
class LuciaTest {
    private fun list(json: String) = JSONArray(json).let { a -> (0 until a.length()).map { a.getString(it) } }

    @Test fun wakePhrase() {
        // One name only: «Mocos», then the order. It wakes alone; look-alikes never do.
        assertEquals(listOf(WakeName.MOCOS), WakeName.entries.toList())
        val m = WakeName.MOCOS
        assertTrue(m.heard("mocos")); assertTrue(m.heard("Oye Mocos")); assertTrue(m.heard("[unk] mocos [unk]"))
        assertFalse(m.heard("pocos")); assertFalse(m.heard("los locos")); assertFalse(m.heard("mocosa")); assertFalse(m.heard("oye lucía"))
        val g = list(m.grammar())
        assertTrue("mocos" in g && "[unk]" in g && "pocos" in g); assertEquals(g.size, g.toSet().size)
        assertTrue(m.decoys.none { it == m.word })
        listOf(null, "LUCIA", "LUNA", "KIRA", "raro").forEach { assertEquals(WakeName.MOCOS, WakeName.from(it)) }   // old saved names
        assertEquals("pon música", WakeName.strip("Mocos, pon música")); assertEquals("qué hora es", WakeName.strip("oye mocos qué hora es"))
        assertEquals("", WakeName.strip("Mocos")); assertEquals("mocosa la niña", WakeName.strip("mocosa la niña"))
    }

    @Test fun energyGateSkipsSilence() {
        val g = EnergyGate()
        val quiet = ShortArray(1600) { ((it % 7) - 3).toShort() }
        val voice = ShortArray(1600) { (if (it % 2 == 0) 4000 else -4000).toShort() }
        assertTrue(g.rms(quiet) < 5); assertEquals(4000.0, g.rms(voice), 0.1)
        repeat(20) { assertFalse(g.open(g.rms(quiet))) }                                     // a quiet room: nothing decoded
        assertTrue(g.open(g.rms(voice)))
        repeat(6) { assertTrue(g.open(g.rms(quiet))) }                                       // the tail keeps the last syllables
        assertFalse(g.open(g.rms(quiet)))
        val noisy = EnergyGate()
        repeat(200) { noisy.open(900.0) }                                                     // a fan: the floor learns it
        assertTrue(noisy.floor > 500); assertFalse(noisy.open(1000.0)); assertTrue(noisy.open(4000.0))
    }

    @Test fun vocabularyAndHearing() {
        val words = list(Vocabulary.grammar(listOf("Ana Pérez", "José-Luis")))
        assertTrue(listOf("reproduce", "música", "alarma", "recomendaciones", "siete", "ana", "pérez", "josé", "luis", "stone", "cámara", "[unk]").all { it in words })
        assertEquals(words.size, words.toSet().size)
        assertEquals("pon mis recomendaciones día", Hearing.pick("pon mis recomendaciones día", "pon visa home naciones el liga"))
        assertEquals("abre la cámara", Hearing.pick("[unk] [unk]", "abre la cámara"))
        assertEquals("llama a dis led jefe", Hearing.pick("llama a [unk] jefe", "llama a dis led jefe"))   // a name the list doesn't know            // the list missed it, the free one has it
        assertEquals("manda un mensaje a ana que llego en diez minutos", Hearing.pick("manda un mensaje a ana", "manda un mensaje a ana que llego en diez minutos"))
        assertEquals("reproduce música", Hearing.pick("reproduce música [unk]", ""))
    }

    @Test fun whatTheSmallModelDropsStillWorks() {
        assertEquals(Action.WEATHER, Parser.parse("tiempo").action); assertEquals(Action.WEATHER, Parser.parse("tiempo hace").action)
        assertEquals("soda stereo", Parser.parse("pon música soda stereo")["query"])
        assertEquals(Action.AGENDA, Parser.parse("tengo hoy").action)
        assertEquals(300, Parser.parse("temporizador cinco minutos").int("seconds"))
        assertEquals(Action.PLAY_RECOMMENDED, Parser.parse("pon mis recomendaciones día").action)
        assertEquals("camara", Parser.parse("abre va cámara")["app"])
    }
}
