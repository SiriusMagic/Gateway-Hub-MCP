package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class FocusSkillsTest {
    private val day = LocalDate.of(2026, 12, 29)
    private fun tool(p: String) = Parser.parse(p, day).let { c -> c["tool"].orEmpty() to c }
    private fun say(tool: String, json: String, vararg args: Pair<String, String>) = FocusSpeech.say(tool, JSONObject(json), JSONObject(args.toMap()), day)!!

    @Test fun ordersNameTheWorkout() {
        mapOf("pausa el entrenamiento" to "pause", "ponle pausa al entreno" to "pause", "para mi rutina" to "pause", "sigue con el entrenamiento" to "resume", "reanuda la rutina" to "resume",
            "serie hecha" to "next", "ya hice la serie" to "next", "salta el descanso" to "next", "siguiente ejercicio" to "next", "siguiente serie" to "next")
            .forEach { (p, a) -> val (t, c) = tool(p); assertEquals(p, "focus_control", t); assertEquals(p, a, c["arg:action"]) }
        mapOf("¿Cómo va mi entrenamiento?" to "focus_now", "cuánto me falta de descanso" to "focus_now", "en qué serie voy" to "focus_now", "qué ejercicio sigue" to "focus_now",
            "qué rutinas tengo" to "focus_routines", "cuánto entrené esta semana" to "focus_progress", "cuándo entrené por última vez" to "focus_progress", "cuál es mi récord en sentadilla" to "focus_progress")
            .forEach { (p, t) -> assertEquals(p, t, tool(p).first) }
    }

    @Test fun otherPhrasesStayWhereTheyWere() {
        for (p in listOf("pausa", "sigue", "para", "siguiente", "siguiente canción", "pausa la música", "continúa", "cuánto falta para mi alarma", "qué tengo esta semana", "mi récord de pasos",
            "mis pruebas de velocidad", "crea un evento entrenamiento mañana a las 6 de la tarde", "termina el entrenamiento", "empieza mi rutina", "borra mi rutina", "crea una nota rutina de pierna", "busca la serie Dark"))
            assertFalse(p, tool(p).first.startsWith("focus_"))
    }

    @Test fun saysOnlyWhatFocusAnswered() {
        val rest = """{"training":true,"routine":"Fuerza","kind":"sets","phase":"rest","paused":false,"exercise":"Remo","number":2,"of":3,"sets_done":4,"seconds_left":75}"""
        assertEquals("Descanso, quedan 1 minuto y 15 segundos. Sigue: Remo, serie 2 de 3.", say("focus_now", rest))
        assertEquals("Está en pausa. Remo, serie 2 de 3.", say("focus_now", """{"training":true,"kind":"sets","phase":"set","paused":true,"exercise":"Remo","number":2,"of":3,"seconds_elapsed":12}"""))
        assertEquals("Tabata, quedan 20 segundos.", say("focus_now", """{"training":true,"routine":"Tabata","kind":"time","phase":"closing","exercise":null,"number":0,"of":0,"seconds_left":20}"""))
        assertEquals("No hay ningún entrenamiento en marcha.", say("focus_now", """{"training":false}"""))
        assertEquals("Entrenamiento en pausa.", say("focus_control", """{"training":true,"action":"pause"}""")); assertEquals("Terminaste el entrenamiento.", say("focus_control", """{"training":false,"action":"next"}"""))
        val p = """{"unit":"kg","this_week":{"days":2,"sets":18,"total_weight":6831.5},"records":[{"exercise":"Press de banca","metric":"estimated_max","best":76.0},{"exercise":"Plancha","metric":"seconds","best":45}],"last_workouts":[{"name":"Fuerza","day":"2026-12-27","seconds":1830,"sets":9}]}"""
        assertEquals("Esta semana entrenaste 2 días: 18 series y 6831.5 kilos en total.", say("focus_progress", p, "_ask" to "week"))
        assertEquals("El último fue Fuerza, hace 2 días: 30 minutos y 9 series.", say("focus_progress", p, "_ask" to "last"))
        assertEquals("Press de banca: tu máximo estimado es 76 kilos. Es un cálculo, no una prueba.", say("focus_progress", p, "_ask" to "record", "_name" to "banca"))
        assertEquals("Plancha: tu mejor marca es 45 segundos.", say("focus_progress", p, "_ask" to "record", "_name" to "plancha")); assertEquals("No tengo ninguna marca de remo en Stone Focus.", say("focus_progress", p, "_ask" to "record", "_name" to "remo"))
        assertEquals("Esta semana todavía no has entrenado.", say("focus_progress", """{"this_week":{"days":0}}"""))
        assertEquals("2 rutinas: Tabata, 4 minutos; Fuerza, 9 series.", say("focus_routines", """{"routines":[{"name":"Tabata","kind":"time","seconds":240},{"name":"Fuerza","kind":"sets","sets":9}]}"""))
        val app = Catalog.byId("focus")
        assertEquals("no hay ningún entrenamiento en marcha. Empiézalo tú en la app.", ToolStatus.errorText(app, "NOT_TRAINING"))
    }
}
