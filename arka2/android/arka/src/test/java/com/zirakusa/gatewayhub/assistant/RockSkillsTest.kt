package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class RockSkillsTest {
    private val day = LocalDate.of(2026, 12, 28)
    private fun skill(p: String) = Skills.every.firstNotNullOfOrNull { s -> s.args(Said(Words.normalize(p), p), day)?.let { s.tool to it.values } }
    private fun args(tool: String, p: String) = (skill(p) ?: error(p)).let { (t, a) -> assertEquals(p, tool, t); a }
    private fun say(tool: String, json: String) = RockSpeech.say(tool, JSONObject(json))!!

    @Before fun spanish() { Idioma.en(false) }

    @Test fun theLog() {
        for (p in listOf("¿Qué rocas medí?", "cuántas rocas tengo guardadas", "mis medidas de geología", "cuántas medidas de geología tengo guardadas", "el registro de geología", "léeme el registro geológico"))
            assertFalse(p, "structure" in args("compass_rocks", p))
        for ((p, kind) in listOf("¿Qué fallas medí?" to "fault", "cuántas diaclasas tengo guardadas" to "joint", "las vetas que medí" to "vein", "cuántos estratos he medido" to "bedding", "qué contactos geológicos medí" to "contact"))
            assertEquals(p, kind, args("compass_rocks", p)["structure"])
    }

    @Test fun oneMeasurement() {
        for (p in listOf("cuál fue la última roca que medí", "cómo salió la última medida de geología", "qué rumbo y buzamiento dio la última roca que medí", "hacia dónde buza la última roca que medí")) assertFalse(p, "id" in args("compass_rock", p))
        for (p in listOf("cuánto buza la medida 4", "dime la medida G-004", "qué rumbo tiene la G-004", "léeme la medida número 4 de geología", "cuánto buza la medida cuatro")) assertEquals(p, "G-004", args("compass_rock", p)["id"])
        args("compass_rock", "¿Cuánto buza la medida 12 en un corte a 113,5 grados?").let { assertEquals("G-012", it["id"]); assertEquals(113.5, it["section"]) }
        for (p in listOf("dónde se cruzan las medidas 1 y 2", "qué ángulo hay entre las medidas G-001 y G-002")) args("compass_rock", p).let { assertEquals(p, "G-001", it["id"]); assertEquals(p, "G-002", it["with"]) }
    }

    /** Through the whole way a phrase takes, numbers included. */
    @Test fun theParserKeepsTheNumbers() {
        assertEquals("compass_rock", RockSkills.find("cuánto buza la medida 4 en un corte a 90 grados", day)!!.first.tool)
        for (p in listOf("mide la distancia", "mis medidas", "qué fallas tiene el teléfono", "qué contactos tengo guardados", "cuántas medidas tengo guardadas", "dime la medida de la sala", "la última medida", "pon rock", "geología", "busca rocas", "qué es una falla", "el registro de llamadas", "cuánto mide el pasillo"))
            assertFalse(p, skill(p)?.first.orEmpty().startsWith("compass_rock"))
    }

    @Test fun saysOnlyWhatItWasTold() {
        val fault = """{"id":"G-004","kind":"measurement","structure":"fault","strike":86.1,"dip":30,"north":"true","grade":"good"}"""
        assertEquals("G-004, una falla: rumbo 86, buza 30 grados hacia el sur.", say("compass_rock", fault))
        assertEquals("Hay 7 registros. El último: G-004, una falla: rumbo 86, buza 30 grados hacia el sur.", say("compass_rocks", """{"count":7,"rocks":[$fault]}"""))
        assertTrue(say("compass_rocks", """{"count":0,"rocks":[]}""").startsWith("No hay ninguna medida"))
        say("compass_rock", fault.dropLast(1) + ""","section":113,"apparent_dip":14.6,"with":"G-002","angle_between":60,"intersection":{"trend":0,"plunge":12}}""").let {
            assertTrue(it, "En un corte a 113 grados se ve buzar 15." in it); assertTrue(it, "Forma 60 grados con G-002 y se cruzan en una línea que baja 12 grados hacia 0." in it) }
        assertEquals("G-005: buza 41 grados; se midió sin norte. Es una medida mala: conviene repetirla.", say("compass_rock", """{"id":"G-005","kind":"measurement","structure":"other","strike":null,"dip":41.2,"north":null,"grade":"poor"}"""))
        assertEquals("G-006, una lineación: baja 15 grados hacia 186, desde el norte magnético.", say("compass_rock", """{"id":"G-006","kind":"measurement","structure":"lineation","strike":null,"dip":null,"line":{"trend":185.9,"plunge":15.3},"north":"magnetic","grade":"fair"}"""))
        assertEquals("R-001, una foto de granito.", say("compass_rock", """{"id":"R-001","kind":"photo","rock_name":"granito"}"""))
        Idioma.en(true); assertEquals("G-004, a fault: strike 86, dips 30 degrees to the south.", say("compass_rock", fault)); Idioma.en(false)
    }
}
