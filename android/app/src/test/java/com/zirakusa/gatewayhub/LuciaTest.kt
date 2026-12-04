package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.EnergyGate
import com.zirakusa.gatewayhub.assistant.Parser
import com.zirakusa.gatewayhub.assistant.WakeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Lucía's ears: her name in front of an order and the energy gate that cuts phrases for Whisper. */
@RunWith(RobolectricTestRunner::class)
class LuciaTest {
    @Test fun wakePhrase() {
        // One name only: «Mocos», said in front of the order, never part of it.
        assertEquals(listOf(WakeName.MOCOS), WakeName.entries.toList())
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

    @Test fun whatTheSmallModelDropsStillWorks() {
        assertEquals(Action.WEATHER, Parser.parse("tiempo").action); assertEquals(Action.WEATHER, Parser.parse("tiempo hace").action)
        assertEquals("soda stereo", Parser.parse("pon música soda stereo")["query"])
        assertEquals(Action.AGENDA, Parser.parse("tengo hoy").action)
        assertEquals(300, Parser.parse("temporizador cinco minutos").int("seconds"))
        assertEquals(Action.PLAY_RECOMMENDED, Parser.parse("pon mis recomendaciones día").action)
        assertEquals("camara", Parser.parse("abre va cámara")["app"])
    }
}
