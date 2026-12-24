package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Herramientas' building calculators, the room, the materials and the projects by voice, and Brújula's Alineación and Giro. */
@RunWith(RobolectricTestRunner::class)
class BuildSkillsTest {
    private val hands = WorkshopHands()
    private fun say(phrase: String): String { hands.calls.clear(); return Brain(hands).handle(phrase).reply.let { assertEquals("$phrase: $it", Say.TOOL_RESULT, it.say); it.args.single() } }
    private fun has(text: String, vararg parts: String) = parts.forEach { assertTrue("«$it» in: $text", it in text) }
    private fun tool(phrase: String) = Parser.parse(phrase)["tool"]

    /** Each phrase goes through the app's real calculator ([WorkshopHands]): its id and the start of the answer. */
    @Test fun calculators() {
        mapOf(
            "¿Cuántos sacos para una losa de 4 por 3 metros y 10 centímetros?" to ("slab" to "Hacen falta 110 sacos: 1,320 m³"),
            "cuántos sacos de cemento necesito para una losa de 4 por 2,5 metros por 10 cm" to ("slab" to "Hacen falta 92 sacos"),
            "losa de 4 x 3 x 0,1 m con 10% de desperdicio" to ("slab" to "Hacen falta 110 sacos"),
            "cuántos sacos de cemento para una losa de 13 por 10 pies y 4 pulgadas" to ("slab" to "Hacen falta 80 sacos: 47,67 ft³"),
            "zapata de 10 metros por 40 cm por 30 cm" to ("footing" to "Hacen falta 110 sacos"),
            "cuántos sacos para 4 columnas redondas de 30 centímetros de diámetro y 3 metros de alto" to ("column" to "Hacen falta 78 sacos"),
            "cuántos escalones para subir 2,8 metros" to ("stairs" to "Son 16 subidas de 17,5 cm"),
            "cuántos montantes para una pared de 4 metros cada 40 centímetros" to ("studs" to "Hacen falta 11 montantes"),
            "cuántas placas de yeso para una pared de 4 por 2,4 metros" to ("boards" to "Hacen falta 4 placas"),
            "cuántos bloques para una pared de 5 por 2,4 metros" to ("masonry" to "Hacen falta 165 piezas"),
            "cuántos azulejos de 60 por 30 centímetros para un piso de 4 por 3 metros" to ("tile" to "Hacen falta 73 piezas"),
            "cuánta pintura para una pared de 5 por 2,5 metros con dos manos" to ("paint" to "Hacen falta 2,5 L de pintura"),
            "cuánta grava para un patio de 5 por 4 metros y 10 centímetros" to ("gravel" to "Hacen falta 2,200 m³"),
            "cuánta tierra sale de una zanja de 10 por 0,5 por 1 metros" to ("excavation" to "Son 5,000 m³"),
            "cuántos balaustres para una baranda de 3 metros" to ("balusters" to "Hacen falta 25 balaustres"),
            "pendiente de un techo que sube 1 metro en 4 metros" to ("pitch" to "La pendiente es de 14,0°"),
            "cuánto mide un cabio con pendiente 6 en 12 y 8 metros de ancho" to ("rafter" to "El cabio mide 5,01 m"),
            "caída de un desagüe de 6 metros al 2 por ciento" to ("pipe_fall" to "Tiene que bajar 12,0 cm"),
            "área de un círculo de 2 metros de diámetro" to ("area" to "Son 3,14 m²"),
            "caída de tensión a 30 metros con 15 amperios en cable 12" to ("voltage_drop" to "Se pierden 5,82 V, un 4,8 %"),
            "caída de voltaje de 240 voltios a 100 pies con 20 amperios en calibre 10" to ("voltage_drop" to "Se pierden 4,96 V"),
            "cuántos cables 12 caben en tubo de media" to ("conduit_fill" to "Caben 9 como máximo"),
            "caben 9 cables calibre 12 en tubo de media" to ("conduit_fill" to "Sí caben: ocupan 39,4 %"),
            "cuántos amperios son 1500 vatios a 120 voltios" to ("ohm" to "Son 12,50 A."),
            "¿cabe un sofá de 200 por 90 por 80 por una puerta de 75?" to ("fits_door" to "No cabe: faltan 5,0 cm"),
            "cabe una nevera de 180 por 70 por 70 por una puerta de 80 por 200" to ("fits_door" to "Sí cabe: sobran 10,0 cm"),
            "cabe una mesa de 200 por 90 por 80 cm por un pasillo de 90 y 100 cm" to ("fits_corner" to "Sí cabe"),
        ).forEach { (phrase, want) ->
            val text = say(phrase)
            assertEquals(phrase, "level_build_calc" to want.first, hands.calls.single().let { it.first to it.second.getString("calculator") })
            assertTrue("$phrase: $text", text.startsWith(want.second))
        }
        has(say("qué calculadoras de obra tienes"), "27 calculadoras", "caída de tensión", "azulejo")
    }

    @Test fun typicalValuesAndTheCodeAreSaid() {
        has(say("¿Cuántos sacos para una losa de 4 por 3 metros y 10 centímetros?"), "Ojo, usé valores típicos que no me diste: desperdicio 10 %, rendimiento del saco 0,012 m³")
        say("losa de 4 x 3 x 0,1 m con 10% de desperdicio").let { has(it, "rendimiento del saco"); assertFalse(it, "desperdicio" in it) }
        has(say("cuántos sacos para una losa de 4 por 3 metros"), "También supuse grueso 10 cm")
        has(say("cuánta pintura para una pared de 5 por 2,5 metros con dos manos"), "rendimiento de la pintura 10 m² por litro")
        has(say("caída de tensión a 30 metros con 15 amperios en cable 12"), "Pasa del 3 % recomendado", "También supuse fase monofásica, voltaje 120 voltios", "Comprueba la norma local")
        has(say("cuántos cables 12 caben en tubo de media"), "Comprueba la norma local")
        assertFalse("típicos" in say("cuántos amperios son 1500 vatios a 120 voltios"))
    }

    @Test fun aRoomByItsWalls() {
        assertEquals("La superficie es de 12,00 m² y el perímetro de 14,00 m. La última pared, que cierra sola, mide 3 m.", say("Cuarto: derecha 4 metros, arriba 3, izquierda 4: ¿qué superficie tiene?"))
        has(say("cuarto: derecha 4 metros, arriba 3 metros, izquierda 4 metros, con techo de 2,5 metros"), "Las paredes suman 35 m² y el volumen es de 30 m³")
        Brain(hands).handle("cuarto: derecha 4 metros, izquierda 4 metros, arriba 3").reply.let { assertEquals(Say.TOOL_ERROR, it.say); assertTrue(it.args.toString(), "revísalos" in it.args[1]) }
        listOf("cuarto de 3 por 4", "enciende la luz del cuarto", "cuarto: derecha 4, arriba").forEach { assertFalse(it, tool(it) == "level_room") }
    }

    @Test fun materialsAndProjects() {
        assertEquals("Te falta 1 por comprar: Cemento 12 sacos.", say("¿Qué me falta por comprar?"))
        assertTrue(hands.calls.single().second.getBoolean("pending_only"))
        assertEquals("Hay 2 en la lista, 1 por comprar: Cemento 12 sacos; Tubo de 1/2 10 (comprado).", say("lista de materiales"))
        assertEquals("Tienes 1 proyecto: Cocina.", say("mis proyectos"))
        assertEquals("En el proyecto Cocina hay 1: tubo Cuadro.", say("¿Qué hay en el proyecto Cocina?"))
        assertEquals(3, hands.calls.last().second.getInt("project_id"))
        hands.answers["level_materials"] = { JSONObject("""{"total":2,"pending":0,"items":[]}""") }
        assertEquals("No te falta nada por comprar.", say("qué materiales me faltan"))
    }

    @Test fun alignment() {
        fun level(rest: String) { hands.answers["compass_level"] = { JSONObject("{\"pitch\":1,$rest}") } }
        level(""""aligned":false,"heading_locked":true,"missing":["turn","raise_edge"],"turn_degrees":-12.4,"turn_side":"left","raise_edge":"right","raise_degrees":4.2""")
        assertEquals("Todavía no: gira 12 grados a la izquierda y levanta el borde derecho 4 grados.", say("¿qué me falta para alinearlo?"))
        assertEquals("Todavía no: gira 12 grados a la izquierda y levanta el borde derecho 4 grados.", say("¿está alineado el teléfono?"))
        assertEquals("Gira 12 grados a la izquierda.", say("¿cuánto tengo que girar para volver al rumbo?"))
        assertEquals("{}", hands.calls.single().second.toString())
        level(""""aligned":true,"heading_locked":false,"missing":[],"turn_degrees":null,"turn_side":null""")
        assertEquals("Sí, está plano. No hay ningún rumbo fijado.", say("está alineado"))
        has(say("cuánto me falta para el rumbo"), "No hay ningún rumbo fijado")
        level(""""aligned":false,"heading_locked":true,"missing":["heading_unavailable","lay_flat"],"turn_degrees":null,"turn_side":null""")
        has(say("está alineado"), "no pude leer el rumbo", "ponlo plano")
        // Brújula 1.0.0 has compass_level without the alignment.
        hands.answers["compass_level"] = { JSONObject("""{"pitch":1,"level":true}""") }
        Brain(hands).handle("está alineado").reply.let { assertEquals(Say.TOOL_OLD, it.say); assertEquals(listOf("Brújula"), it.args) }
    }

    @Test fun turns() {
        fun turn(json: String) { hands.answers["compass_turn"] = { JSONObject(json) } }
        turn("""{"phase":"running","degrees":765.2,"side":"right","turns":2,"goal_degrees":1080,"remaining_degrees":314.8,"sets":3,"affected_by_metal":false}""")
        assertEquals("Has girado 765 grados a la derecha.", say("¿cuánto he girado?"))
        assertEquals("Llevas 2 vueltas. Has girado 765 grados a la derecha.", say("¿cuántas vueltas llevo?"))
        assertEquals("Llevas 3 series. Has girado 765 grados a la derecha.", say("¿cuántas series de giros hice?"))
        assertEquals("Te faltan 315 grados para el objetivo de 1080 grados.", say("¿cuánto me falta para el objetivo?"))
        turn("""{"phase":"paused","degrees":-90,"side":"left","turns":0,"goal_degrees":null,"remaining_degrees":null,"sets":0,"affected_by_metal":true}""")
        assertEquals("El giro es libre, sin objetivo. Has girado 90 grados a la izquierda. Está en pausa. Lo mide con la brújula: el metal cercano puede moverlo.", say("cuánto me falta para el objetivo"))
        turn("""{"phase":"idle","degrees":0,"side":"none","turns":0,"sets":0}""")
        has(say("cuánto he girado"), "No hay ningún giro en marcha")
        hands.answers["compass_turn"] = { throw Hands.ToolError("NO_SENSOR", "in English") }
        Brain(hands).handle("cuánto he girado").reply.let { assertEquals(Say.TOOL_ERROR, it.say); assertFalse("English" in it.args.toString()) }
        hands.answers["compass_turn"] = { throw Hands.ToolError("UNKNOWN_TOOL", "") }
        assertEquals(Say.TOOL_OLD, Brain(hands).handle("cuánto he girado").reply.say)
    }

    /** The other apps' phrases next to these, and half-said ones. */
    @Test fun theRestStaysWhereItWas() {
        mapOf("área de un triángulo de 3, 4 y 5" to "level_area", "área de un cuarto de 3 por 4" to "level_area", "haz el plano de un cuarto de 3 por 4" to "level_plan",
            "caída de tensión de 1500 vatios a 120 voltios en 30 metros con cable 12" to "calc_voltage_drop", "¿cuánto es 12 y media por 3?" to "calc_evaluate",
            "cuantos metros de cable hay en 5 kilos de cable 12" to "calc_cable_meters", "convierte 5 metros a pies" to "calc_convert_units",
            "cuánto me falta para Quito" to "compass_route_to", "está nivelado" to "level_reading", "qué pendiente tiene el techo" to "level_ar_tape").forEach { (p, t) -> assertEquals(p, t, tool(p)) }
        assertEquals(Action.CALCULATE, Parser.parse("calcula 25 por 4").action); assertEquals(Action.VOLUME, Parser.parse("sube el volumen 10 por ciento").action)
        assertEquals(Action.TIMER, Parser.parse("pon un temporizador de 12 minutos").action)
        listOf("cuántos sacos para una losa", "caída de tensión en 30 metros con 15 amperios", "cuántos cables calibre 1/0 caben en tubo de media", "cabe un sofá de 200 por 90 por una puerta de 75",
            "cuántos ladrillos para un muro de 5 metros por 90", "cuántas canciones caben en 12 gigas", "pinta una pared de 5 por 2", "cuánto cuesta la pintura", "lee mis materiales de estudio",
            "qué hay en la lista de la compra", "recuérdame comprar 3 sacos de cemento para la losa de 4 por 3 metros", "cuántas vueltas tiene un kilómetro", "cuánto he caminado", "gira")
            .forEach { p -> assertFalse(p, tool(p).orEmpty().let { it.startsWith("level_") || it.startsWith("compass_") }) }
    }

    @Test fun measuresAsSaid() {
        mapOf("12 y 3/8 pulgadas" to "12.375in", "12 3/8" to "12.375", "doce y media" to "12.5", "12 pulgadas y media" to "12.5in", "12½\"" to "12.5in", "media pulgada" to "0.5in", "tres cuartos" to "0.75",
            "5 octavos de pulgada" to "0.625in", "doce coma cinco" to "12.5", "2,5 m" to "2.5m", "treinta y dos" to "32", "ciento veinte" to "120", "doscientos cinco" to "205", "veintidós grados" to "22deg",
            "30°" to "30deg", "10 %" to "10pct", "cable 1/0" to "cable 1/0", "un cuarto" to "un cuarto").forEach { (said, want) -> assertEquals(said, want, Measures.read(said)) }
        assertEquals("67in", Measures.read("5 pies 7 pulgadas", join = true)); assertEquals("1.2m", Measures.read("1 metro y 20 centímetros", join = true))
        assertEquals("""{"a":[1.5,"x\"y"],"b":true}""", Json.of(mapOf("a" to listOf(1.5, "x\"y"), "b" to true)).text)
    }
}
