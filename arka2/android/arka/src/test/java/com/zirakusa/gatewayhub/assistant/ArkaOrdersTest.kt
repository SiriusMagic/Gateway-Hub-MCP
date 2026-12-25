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

    @Test fun lookingAtAnApp() {
        listOf("analiza un apk", "analiza este APK", "revisa una app", "quiero revisar una app", "abre Rea", "abre rea ligero", "abre revisar una app", "¿qué puede hacer esta app?", "inspecciona un xapk", "examina la app").forEach {
            assertEquals(it, "REVIEW", p(it)["page"])
        }
        mapOf("¿Qué puede hacer la app WhatsApp?" to listOf("whatsapp"), "qué permisos tiene la aplicación de Facebook" to listOf("facebook"), "analiza la app Mercado Libre" to listOf("mercado libre"),
            "revisa la app Notas y Listas" to listOf("notas y listas", "notas"), "qué puede hacer la app Banco si lee mis sms y llama a Ana" to listOf("banco si lee mis sms y llama a ana", "banco")).forEach { (said, names) ->
            assertEquals(said, "REVIEW_APP", p(said)["page"]); assertEquals(said, names, ArkaOrders.reviewed(said))
        }
        listOf("qué puedes hacer", "qué puede hacer la inteligencia artificial", "analiza este texto", "revisa mi app de ventas", "abre real racing", "qué hace la app Duolingo", "revisa la seguridad").forEach {
            assertNotEquals(it, "REVIEW", p(it)["page"]); assertNotEquals(it, "REVIEW_APP", p(it)["page"])
        }
        // A sentence as long as a chat message doesn't stall it.
        val long = "analiza la app " + "y ".repeat(50_000)
        val t0 = System.nanoTime(); p(long); org.junit.Assert.assertTrue((System.nanoTime() - t0) / 1e9 < 3)
    }

    @Test fun theOtherPhone() {
        mapOf("PHONE_SERVER_USE" to listOf("usa el teléfono servidor", "usa mi teléfono servidor", "cambia al teléfono servidor", "usa Arka Servidor", "usa el modelo del otro teléfono"),
            "PHONE_SERVER_STOP" to listOf("deja de usar el teléfono servidor", "no uses el teléfono servidor", "deja de usar Arka Servidor", "vuelve al modelo de este teléfono"),
            "PHONE_SERVER" to listOf("teléfono servidor", "abre el teléfono servidor", "conecta con el teléfono servidor", "empareja un teléfono servidor")).forEach { (page, all) ->
            all.forEach { assertEquals(it, page, p(it)["page"]) }
        }
        listOf("usa el teléfono", "qué es un teléfono servidor", "usa el teléfono servidor de mi primo para llamar", "deja de usar el teléfono", "abre los servidores MCP", "usa el altavoz").forEach {
            org.junit.Assert.assertFalse(it, p(it)["page"].orEmpty().startsWith("PHONE_SERVER"))
        }
    }

    @Test fun otherOrdersAreNotPages() {
        assertEquals("network_speed_test", p("haz una prueba de velocidad")["tool"])
        assertNotEquals(Action.ARKA_PAGE, p("mide la velocidad de internet").action)
        assertNotEquals(Action.ARKA_PAGE, p("pon música de Queen").action)
        assertNotEquals(Action.ARKA_PAGE, p("revisa la seguridad").action)
    }
}
