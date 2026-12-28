package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class LabSkillsTest {
    private val day = LocalDate.of(2026, 12, 28)
    private fun skill(p: String) = Skills.every.firstNotNullOfOrNull { s -> s.args(Said(Words.normalize(p), p), day)?.let { s.tool to it.values } }
    private fun args(tool: String, p: String) = (skill(p) ?: error(p)).let { (t, a) -> assertEquals(p, tool, t); a }
    private fun say(tool: String, json: String, vararg a: Pair<String, String>) = LabSpeech.say(tool, JSONObject(json), JSONObject(a.toMap()))!!

    @Before fun spanish() { Idioma.en(false) }

    @Test fun shakesAndStatus() {
        for (p in listOf("¿Qué sacudidas guardó el teléfono?", "cuántas vibraciones registró el sismógrafo", "el sismógrafo registró algún temblor", "detectó alguna vibración el sismógrafo", "mis sacudidas guardadas"))
            assertEquals(p, 5, args("level_lab_events", p)["limit"])
        for (p in listOf("la última sacudida", "cuándo fue la última sacudida", "el último temblor que registró el sismógrafo")) assertEquals(p, "last", args("level_lab_events", p)["_ask"])
        for ((p, ask) in listOf("¿Está encendido el sismógrafo?" to "watch", "el sismógrafo está vigilando" to "watch", "qué midió el sonar" to "sonar", "qué gravedad salió en el video" to "video")) assertEquals(p, ask, args("level_lab_status", p)["_ask"])
    }

    @Test fun motors() {
        args("level_machine_check", "un motor que vibra a 3,5 milímetros por segundo está bien").let { assertEquals(3.5, it["velocity_mm_s"]); assertEquals("size", it["_ask"]) }
        args("level_machine_check", "¿Qué tan mal está un motor de 30 kW que vibra a 4,5 mm por segundo y gira a 1750 rpm?").let { assertEquals(4.5, it["velocity_mm_s"]); assertEquals(1750.0, it["rpm"]); assertEquals("medium", it["size"]) }
        assertEquals("small", args("level_machine_check", "un motor de 20 hp que vibra a 2 milímetros por segundo")["size"])   // 14,9 kW
        assertEquals("saved", args("level_machine_check", "cómo salió el motor")["_ask"])
    }

    @Test fun physics() {
        args("level_physics", "¿A qué distancia cayó el rayo si el trueno tardó tres segundos?").let { assertEquals(3.0, it["seconds"]); assertEquals("far", it["_ask"]) }
        assertEquals(2.5, args("level_physics", "qué tan lejos cayó el rayo si el trueno tardó 2,5 segundos en llegar")["seconds"])
        assertEquals(30.0, args("level_physics", "velocidad del sonido a 30 grados")["celsius"])
        assertFalse("celsius" in args("level_physics", "¿Cuál es la velocidad del sonido?"))
        assertEquals(10.0, args("level_physics", "cuánto tarda en caer una piedra desde 10 metros")["height_m"])
        assertEquals(0.5, args("level_physics", "periodo de un péndulo de 50 centímetros")["length_m"])
        args("level_physics", "qué gravedad da un péndulo de 1 metro que tarda 2 segundos").let { assertEquals(1.0, it["length_m"]); assertEquals(2.0, it["period_s"]) }
        assertNull(skill("periodo de un péndulo de 50"))   // 50 what
    }

    @Test fun otherPhrasesStayWhereTheyWere() {
        for (p in listOf("enciende el sismógrafo", "apaga el sismógrafo", "pon la vibración", "activa la vibración", "quita la vibración del teléfono", "hubo un temblor en Quito", "pon la canción Temblor", "el último video", "llama al mecánico del motor",
            "cuánto tarda en llegar Ana", "a qué distancia está", "mide la distancia", "Velocidad del sonido", "la velocidad del sonido", "a qué distancia está la farmacia", "qué tiempo hace", "pon un temporizador de 3 segundos", "recuérdame revisar el motor", "motor", "el sismógrafo", "velocidad de internet"))
            assertFalse(p, skill(p)?.first in setOf("level_lab_status", "level_lab_events", "level_machine_check", "level_physics"))
    }

    @Test fun saysOnlyWhatItWasTold() {
        assertEquals("El sismógrafo está apagado. Se enciende en Herramientas › Sismógrafo.", say("level_lab_status", """{"seismograph_watching":false,"events_kept":2}""", "_ask" to "watch"))
        assertTrue(say("level_lab_status", """{"last_sonar":{"distance_m":2.41,"at":"2026-12-28T15:00:00Z"}}""", "_ask" to "sonar").startsWith("El sonar midió 2,41 metros"))
        assertEquals("No hay ninguna medida del sonar guardada.", say("level_lab_status", """{"last_sonar":null}""", "_ask" to "sonar"))
        assertEquals("El sismógrafo no tiene ninguna sacudida guardada.", say("level_lab_events", """{"total":0,"events":[]}"""))
        say("level_lab_events", """{"total":2,"events":[{"at":"2026-12-28T15:00:00Z","peak_mg":37.88,"seconds":22.7}]}""").let { assertTrue(it, it.startsWith("Hay 2 sacudidas en el teléfono. La última fue el 28 de diciembre")); assertTrue(it, "37,9 milésimas" in it && "no solo un temblor" in it) }
        say("level_machine_check", """{"velocity_mm_s":4.6,"zone":"D"}""", "_ask" to "size").let { assertTrue(it, it.startsWith("4,6 milímetros por segundo es zona D")); assertTrue("15 kilovatios" in it && "no reemplaza a un técnico" in it) }
        assertEquals("A unos 1 kilómetros. Si truena, ponte a cubierto.".replace("1 kilómetros", "1,4 kilómetros"), say("level_physics", """{"calculation":"sound","celsius":20,"distance_m":1372.8,"sound_m_s":343.2}""", "_ask" to "far"))
        assertEquals("Tarda 1,43 segundos y llega a 50 kilómetros por hora, sin contar el aire.", say("level_physics", """{"calculation":"fall","seconds":1.428,"speed_km_h":50.4}"""))
        assertEquals("Da 9,87 metros por segundo al cuadrado; la de la Tierra es 9,81.", say("level_physics", """{"calculation":"pendulum","gravity_m_s2":9.87}"""))
    }
}
