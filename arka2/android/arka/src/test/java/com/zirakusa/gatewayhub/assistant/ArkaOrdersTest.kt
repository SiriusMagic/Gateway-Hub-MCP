package com.zirakusa.gatewayhub.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Lucía's intents for Arka 1.0's own pages: they open the page and change nothing. */
class ArkaOrdersTest {
    private fun p(s: String) = Parser.parse(s)

    @Test fun benchmarkPhrases() {
        listOf("mide la velocidad del modelo", "abre el benchmark", "haz una prueba de velocidad del modelo", "mide el rendimiento", "qué tan rápido va el modelo").forEach {
            assertEquals(it, Action.ARKA_PAGE, p(it).action)
            assertEquals(it, "BENCH", p(it)["page"])
        }
    }

    @Test fun modelSettingsPhrases() {
        listOf("ajustes del modelo", "abre la configuración del modelo", "configura el modelo").forEach {
            assertEquals(it, Action.ARKA_PAGE, p(it).action)
            assertEquals(it, "MODEL_SETTINGS", p(it)["page"])
        }
    }

    @Test fun phase2Pages() {
        mapOf("abre la memoria" to "MEMORY", "qué recuerdas de mí" to "MEMORY", "tareas programadas" to "TASKS",
            "abre mis habilidades" to "SKILLS", "abre los servidores MCP" to "SERVERS").forEach { (said, page) ->
            assertEquals(said, Action.ARKA_PAGE, p(said).action)
            assertEquals(said, page, p(said)["page"])
        }
    }

    @Test fun otherOrdersAreNotPages() {
        assertEquals("network_speed_test", p("haz una prueba de velocidad")["tool"])
        assertNotEquals(Action.ARKA_PAGE, p("mide la velocidad de internet").action)
        assertNotEquals(Action.ARKA_PAGE, p("pon música de Queen").action)
        assertNotEquals(Action.ARKA_PAGE, p("revisa la seguridad").action)
    }
}
