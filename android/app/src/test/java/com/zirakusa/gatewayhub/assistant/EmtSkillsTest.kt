package com.zirakusa.gatewayhub.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** EMT bending by voice: spoken sizes, directions, fractions and units, against Herramientas' real tool; never an invented mark. */
@RunWith(RobolectricTestRunner::class)
class EmtSkillsTest {
    private val hands = WorkshopHands()
    private fun say(phrase: String): String { hands.calls.clear(); return Brain(hands).handle(phrase).reply.let { assertEquals("$phrase: $it", Say.TOOL_RESULT, it.say); it.args.single() } }
    private fun sent(phrase: String): JSONObject { say(phrase); return hands.calls.single { it.first == "level_emt_bend" }.second }
    private fun route(phrase: String) = sent(phrase).getJSONArray("route").let { a -> (0 until a.length()).joinToString(" ") { i -> a.getJSONObject(i).run {
        getString("direction") + ":" + get("length").toString().removeSuffix(".0") + (if (has("turn_degrees")) "@${getInt("turn_degrees")}" else "") } } }
    private fun preset(phrase: String) = sent(phrase).getJSONObject("preset")
    private fun has(text: String, vararg parts: String) = parts.forEach { assertTrue("«$it» in: $text", it in text) }

    @Test fun routesWithDirectionsAndFractions() {
        mapOf(
            "dobla un tubo de media: 12 pulgadas abajo, 30 a la derecha y 14 arriba" to "down:12 right:30 up:14",
            "tubo de 1/2: abajo 12, derecha 30, arriba 14" to "down:12 right:30 up:14",
            "quiero doblar un tubo de media, doce pulgadas hacia abajo, luego treinta hacia la derecha y después catorce hacia arriba" to "down:12 right:30 up:14",
            "Lucía, dobla tubo de 3/4: 12 y 3/8 abajo, doce y media a la derecha, 14 pulgadas y media arriba" to "down:12.375 right:12.5 up:14.5",
            "dobla un tubo de media: 12 1/2\" abajo, 30\" derecha, 14 3/4\" arriba" to "down:12.5 right:30 up:14.75",
            "dobla un tubo de media: 7,5 pulgadas abajo, treinta y dos pulgadas a la derecha" to "down:7.5 right:32",
            "dobla un tubo de media: veinticuatro abajo, ciento veinte a la derecha" to "down:24 right:120",
            "dobla un tubo de media: 5 pies 7 pulgadas arriba y 30 pulgadas a la izquierda" to "up:67 left:30",
            "dobla un tubo de tres cuartos: 12 al frente, 20 a la izquierda y 16 abajo" to "front:12 left:20 down:16",
            "dobla un tubo de una pulgada: sube 20 pulgadas, derecha 30 y baja 15" to "up:20 right:30 down:15",
            "dobla emt de media 30 cm abajo, 80 cm a la derecha" to "down:30 cm right:80 cm",
            "dobla un tubo de media: 12 abajo, 30 a la derecha a 45 grados, 20 arriba" to "down:12 right:30@45 up:20",
        ).forEach { (phrase, want) -> assertEquals(phrase, want, route(phrase)) }
    }

    @Test fun spokenSizes() {
        mapOf("media" to "1/2", "1/2" to "1/2", "tres cuartos" to "3/4", "3/4" to "3/4", "una pulgada" to "1", "una pulgada y media" to "1-1/2", "una pulgada y cuarto" to "1-1/4", "dos pulgadas" to "2")
            .forEach { (said, key) -> assertEquals(said, key, EmtOrder.read("dobla un tubo de $said: 40 abajo y 60 a la derecha")!!.values["size"]) }
        assertFalse(sent("dobla un tubo: 12 abajo y 30 a la derecha").has("size"))
        has(say("dobla un tubo: 12 abajo y 30 a la derecha"), "Tubo de 1/2 pulgada (no dijiste el tamaño)")
        // Sizes EMT benders by hand don't have are not rounded to another one.
        listOf("dos y media", "5/8", "3 pulgadas", "pvc de media").forEach { assertEquals(it, null, EmtOrder.read("dobla un tubo de $it: 40 abajo y 60 a la derecha")) }
    }

    @Test fun presets() {
        assertEquals("""{"type":"offset","height":6,"distance":40,"angle":30}""", preset("desvío de 6 pulgadas a 30 grados en tres cuartos a 40 pulgadas del extremo").toString())
        assertEquals("""{"type":"offset","height":6,"distance":50,"angle":22.5}""", preset("offset de 6 a 22,5 grados en tubo de tres cuartos a 50 del extremo").toString())
        assertEquals("""{"type":"stub_90","height":12,"distance":40}""", preset("subida de 12 pulgadas y 40 de resto en tubo de media").toString())
        assertEquals("""{"type":"back_to_back","height":12,"distance":40,"width":12}""", preset("espalda con espalda de 40 pulgadas con subidas de 12 en tubo de media").toString())
        assertEquals("""{"type":"saddle_3","height":2,"distance":30}""", preset("silla de 3 puntos de 2 pulgadas en tubo de media a 30 pulgadas del centro").toString())
        preset("silla de cuatro puntos de 3 pulgadas a 30 grados y 8 de ancho en tubo de tres cuartos").let { assertEquals("saddle_4", it.getString("type")); assertEquals(8, it.getInt("width")) }
        listOf("Dobla un stub de 12 pulgadas en tubo de media", "¿dónde marco una subida de 12 en tubo de una pulgada?", "dónde marco un 90 de 15 pulgadas en tubo de tres cuartos")
            .forEach { assertEquals(it, "stub_90", preset(it).getString("type")) }
        assertEquals("end", sent("dobla un tubo de media: 12 abajo, 30 a la derecha y 14 arriba desde el otro extremo").getString("measure_from"))
    }

    @Test fun theAnswerGivesTheCutAndEachMark() {
        assertEquals("Tubo de 1/2 pulgada. Corta 51 1/8 pulgadas. Mide desde la punta por la que empiezas y pon ahí la flecha, con el gancho hacia ese extremo. " +
            "Marca 1 a 7 pulgadas: dobla a 90 grados. Marca 2 a 34 9/16 pulgadas: sin girar el tubo, dobla a 90 grados. Calculado con una toma de 5 pulgadas; compruébala en tu dobladora. " +
            "Máximo 360 grados entre cajas (NEC 358.26). Comprueba la norma local; no sustituye a un electricista.",
            say("dobla un tubo de media: 12 pulgadas abajo, 30 a la derecha y 14 arriba"))
        has(say("dobla un tubo de tres cuartos: 12 al frente, 20 a la izquierda y 16 abajo"), "gira el tubo 90 grados a la izquierda y dobla a 90 grados", "toma de 6 pulgadas")
        has(say("desvío de 6 pulgadas en tubo de media a 40 pulgadas del extremo"), "con 12 pulgadas después de la última curva", "gira el tubo media vuelta y dobla a 30 grados", "No dijiste el ángulo: usé 30 grados.")
        has(say("silla de 3 puntos de 2 pulgadas en tubo de media a 30 pulgadas del centro"), "Marca 3", "No dijiste el ángulo: usé 45 grados.")
    }

    @Test fun whatWasNotSaidIsNeverGivenAsANumber() {
        say("¿dónde marco una subida de 12 en tubo de una pulgada?").let { has(it, "Marca 1 a 4 pulgadas", "no te doy el corte", "toma de 8 pulgadas"); assertFalse(it, "Corta" in it) }
        say("desvío de 6 pulgadas a 30 grados en tubo de tres cuartos").let { has(it, "No dijiste a qué distancia va", "Marca 2, a 11 15/16 pulgadas de la primera"); assertFalse(it, "Corta" in it || "Marca 1 a" in it) }
        assertTrue(hands.calls.single().second.keys().asSequence().none { it.startsWith("_") })
    }

    @Test fun impossibleAndWarnings() {
        say("dobla un tubo de media 12 abajo y 3 derecha").let { has(it, "así no se puede doblar", "El tramo 2 es demasiado corto", "4 3/8 pulgadas"); assertFalse(it, "Marca" in it || "Corta" in it || "no dijiste el tamaño" in it) }
        has(say("dobla un tubo: 12 abajo y 3 a la derecha"), "Tubo de 1/2 pulgada (no dijiste el tamaño): así no se puede doblar")
        say("dobla un tubo de media: 12 abajo y 14 arriba").let { has(it, "El tramo 2 vuelve sobre el anterior"); assertFalse(it, "Marca" in it) }
        has(say("dobla un tubo de media: 12 abajo, 30 a la derecha a 45 grados, 20 arriba"), "Aviso: la curva 2 pasa de 90 grados (135 grados)")
        has(say("dobla un tubo de media: 24 arriba, 100 a la derecha y 40 abajo"), "del tubo 2)", "pon un cople a 115 1/4 pulgadas")
        val base = JSONObject().put("size", "1/2").put("possible", true).put("cut_length_in", 90).put("marks", JSONArray("""[{"mark_in":7,"angle_degrees":90,"rotate_degrees":0,"tube":1}]"""))
        fun with(code: String, value: Int) = BuildSpeech.say("level_emt_bend", JSONObject(base.toString()).put("warnings", JSONArray("""[{"code":"$code","stops":false,"leg":1,"value":$value}]""")), JSONObject().put("size", "1/2"))!!
        with("OVER_360", 450).let { has(it, "suma 450 grados", "NEC 358.26", "pon una caja en medio"); assertEquals(it, 1, Regex("358\\.26").findAll(it).count()) }
        has(with("SHOE", 3), "apoyar la zapata"); has(with("COLLIDES", 0), "choca consigo mismo")
        has(with("SOMETHING_NEW", 0), "hay algo más que revisar")
        // An answer without its numbers gives no mark at all.
        assertFalse("Marca 1" in BuildSpeech.say("level_emt_bend", JSONObject(base.toString()).put("marks", JSONArray("""[{"mark_in":7}]""")), JSONObject())!!)
    }

    @Test fun savedTubes() {
        assertEquals("Tienes 1 tubo guardado: Cuadro, de 3/4 pulgada.", say("qué tubos tengo guardados"))
        listOf("¿dónde marco el tubo Cuadro?", "dame las marcas del tubo Cuadro", "cómo doblo el tubo guardado cuadro").forEach {
            has(say(it), "«Cuadro», tubo de 3/4 pulgada. Corta 47 1/8 pulgadas", "Marca 1 a 14 pulgadas")
            assertEquals(it, listOf("level_emt_routes", "level_emt_routes"), hands.calls.map { c -> c.first }); assertEquals(7, hands.calls.last().second.getInt("route_id"))
        }
        assertNotEquals(Say.TOOL_RESULT, Brain(hands).handle("dónde marco el tubo Garaje").reply.say)
    }

    /** A plain number is inches; it takes centimetres or millimetres only saying so, and never metres, feet or yards. */
    @Test fun plainNumbersNextToAUnit() {
        assertEquals("down:30 cm right:80 cm", route("dobla un tubo de media: 30 centímetros abajo y 80 a la derecha"))
        has(say("dobla un tubo de media: 30 centímetros abajo y 80 a la derecha"), "Tomé 80 como centímetros.")
        assertEquals("down:300 mm right:800.5 mm up:400 mm", route("dobla un tubo de media: 300 milímetros abajo, 800,5 a la derecha y 400 arriba"))
        has(say("dobla un tubo de media: 300 milímetros abajo, 800,5 a la derecha y 400 arriba"), "Tomé 800,5 y 400 como milímetros.")
        has(say("desvío de 15 cm a 30 grados en tubo de media a 100 del extremo"), "Tomé 100 como centímetros.")
        say("dobla un tubo de media: 30 centímetros abajo y 5 a la derecha").let { has(it, "así no se puede doblar", "Tomé 5 como centímetros."); assertFalse(it, "Marca" in it) }
        listOf("dobla un tubo de media: 12 pulgadas abajo, 30 a la derecha y 14 arriba", "dobla un tubo de media: 12 abajo y 30 a la derecha", "dobla emt de media 30 cm abajo, 80 cm a la derecha")
            .forEach { assertFalse(it, "Tomé" in say(it)) }
        assertEquals("down:1.2 m right:80 cm", route("dobla un tubo de media: 1 metro 20 centímetros abajo y 80 centímetros a la derecha"))
        listOf("dobla un tubo de media: 1 metro 20 centímetros abajo y 30 a la derecha", "dobla un tubo de media: 2 metros abajo y 30 a la derecha", "dobla un tubo de media: 1 metro 20 abajo y 30 cm a la derecha",
            "dobla un tubo de media: 5 pies abajo y 30 a la derecha", "dobla un tubo de media: 30 cm abajo, 12 pulgadas a la derecha y 14 arriba", "desvío de 15 a 30 grados en tubo de media a 2 metros del extremo")
            .forEach { assertEquals(it, null, EmtOrder.read(it)); assertFalse(it, Parser.parse(it)["tool"].orEmpty().startsWith("level_")) }
    }

    /** «Marca…» is a task's, a favourite's or a call's before it is a bend that was not understood. */
    @Test fun markingOtherThings() {
        mapOf("marca la tarea cambiar tubo de agua número 3 como hecha" to "tasks_complete", "marca la tarea comprar 2 tubos emt como completada" to "tasks_complete",
            "marca la tarea arreglar la silla 4 como terminada" to "tasks_complete").forEach { (p, tool) -> assertEquals(p, tool, Parser.parse(p)["tool"]) }
        listOf("marca 611", "marca a Ana", "marca al 099 123 4567", "marca a Tubo Centro 2").forEach { assertEquals(it, Action.CALL, Parser.parse(it).action) }
        listOf("marca un stub de 10 en tubo de media desde el otro extremo", "marca un tubo de media 12 abajo y 5 pies a la derecha").forEach { assertEquals(it, Action.UNKNOWN, Parser.parse(it).action) }
    }

    /** What is not a whole order never becomes one: a leg is not dropped and a unit is not guessed. */
    @Test fun notABend() {
        listOf("dobla un tubo de media: 12 abajo, 30 a la derecha y 14", "dobla un tubo de media, 20 atrás y 5 pies a la derecha", "dobla un tubo de media 12 yardas arriba y 3 derecha",
            "dobla un tubo de media 12 pulgadas", "dobla el tubo", "dobla la ropa", "subida de 12", "desvío de 4 pulgadas", "silla de 4 puntos de 3 pulgadas en tubo de media",
            "gira 30 grados a la derecha", "sube el volumen a 12 y baja el brillo a 30", "el tubo de ensayo mide 12 abajo y 3 arriba", "dónde está la silla de 3 patas",
            "manda un mensaje a Ana que diga dobla el tubo de media 12 abajo y 30 a la derecha", "anota doblar un tubo de media 12 abajo y 30 a la derecha",
            "recuérdame marcar el tubo Cuadro", "dónde marco el tubo de media").forEach { assertFalse(it, Parser.parse(it)["tool"].orEmpty().startsWith("level_")) }
        assertEquals(Action.MESSAGE, Parser.parse("manda un mensaje a Ana que diga dobla el tubo de media 12 abajo y 30 a la derecha").action)
        assertEquals(Action.NOTE, Parser.parse("anota doblar un tubo de media 12 abajo y 30 a la derecha").action)
        // «Marca …» is also a phone call: never with a bend's numbers.
        assertEquals(Action.UNKNOWN, Parser.parse("marca un stub de 10 en tubo de media desde el otro extremo").action)
    }

    @Test fun anOlderHerramientasHasToBeUpdated() {
        hands.answers["level_emt_bend"] = { throw Hands.ToolError("UNKNOWN_TOOL", "No tool called «level_emt_bend».") }
        Brain(hands).handle("dobla un tubo de media: 12 abajo y 30 a la derecha").let { assertEquals(Say.TOOL_OLD, it.reply.say); assertEquals(listOf("Herramientas"), it.reply.args); assertFalse(it.ok) }
        hands.answers["level_emt_bend"] = { null }
        assertEquals(Say.TOOL_OLD, Brain(hands).handle("dobla un tubo de media: 12 abajo y 30 a la derecha").reply.say)
        hands.answers["level_emt_bend"] = { throw Hands.ToolError("BAD_ARGUMENT", "in English") }
        Brain(hands).handle("dobla un tubo de media: 12 abajo y 30 a la derecha").reply.let { assertEquals(Say.TOOL_ERROR, it.say); assertFalse("English" in it.args.toString()) }
    }
}
