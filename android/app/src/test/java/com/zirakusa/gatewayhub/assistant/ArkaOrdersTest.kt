package com.zirakusa.gatewayhub.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Lucía's intents for Arka 1.0's own pages: they open the page and change nothing. */
class ArkaOrdersTest {
    private fun p(s: String) = Parser.parse(s)

    @Test fun benchmarkPhrases() {
        listOf("mide la velocidad del modelo", "abre el benchmark", "haz una prueba de velocidad", "qué tan rápido va el modelo").forEach {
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

    @Test fun otherOrdersAreNotPages() {
        assertNotEquals(Action.ARKA_PAGE, p("pon música de Queen").action)
        assertNotEquals(Action.ARKA_PAGE, p("revisa la seguridad").action)
    }
}
