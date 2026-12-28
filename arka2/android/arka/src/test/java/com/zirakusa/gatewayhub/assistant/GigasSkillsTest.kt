package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class GigasSkillsTest {
    private fun p(text: String) = Parser.parse(text, LocalDate.of(2026, 12, 28))
    private fun say(tool: String, json: String) = GigasSpeech.say(tool, JSONObject(json))!!

    @Test fun eachPhraseAsksForItsOwn() {
        mapOf("¿Cuántas gigas me quedan?" to "gigas_balance", "cuánto internet me queda" to "gigas_balance", "mi saldo de gigas" to "gigas_balance", "cuándo vencen mis megas" to "gigas_balance",
            "cuánto vendí hoy" to "ventas_today", "ventas de hoy" to "ventas_today", "cómo va la caja" to "ventas_today",
            "cuánto le queda al código K7MX-Q2PA" to "ventas_code", "consulta la ficha K7MXQ2PA" to "ventas_code").forEach { (said, tool) -> assertEquals(said, tool, p(said)["tool"]) }
        assertEquals("K7MXQ2PA", p("cuánto le queda al código K7MX-Q2PA")["arg:code"])
    }

    /** Ask for a recharge or to charge one: Arka opens the screen and nothing else. */
    @Test fun moneyOnlyOpensAScreen() {
        for (said in listOf("recarga mis gigas", "quiero comprar internet", "abre una recarga", "recárgame gigas", "abre la recarga de gigas")) p(said).let { assertEquals(said, Action.OPEN, it.action); assertEquals(said, "gigas_recarga", it["app"]) }
        for (said in listOf("escanea el QR para cobrar", "cobra una recarga", "abre el escáner de gigas", "escanea el código de gigas")) p(said).let { assertEquals(said, Action.OPEN, it.action); assertEquals(said, "ventas_escaner", it["app"]) }
        assertEquals("gigas", p("abre gigas")["app"]); assertEquals("ventas", p("abre Gigas Vendedor")["app"])
        assertEquals("com.zirakusa.gigas.Atajo", Catalog.byId("gigas_recarga").activity)
        assertEquals("gigas", Catalog.byPackage("com.zirakusa.gigas")?.id); assertEquals("ventas", Catalog.byPackage("com.zirakusa.gigas.vendedor")?.id)
        assertTrue(GigasSkills.all.all { it.tool in SkillEffects.READS })
    }

    @Test fun otherPhrasesStayWhereTheyWere() {
        for (said in listOf("cuánto espacio me queda", "mira el código completo", "revisa el código para esto", "cuánta batería me queda", "qué tengo hoy", "recarga la página", "escanea el QR", "cuánto pesan mis fotos", "cómo está mi conexión", "mide la velocidad de internet", "compra leche"))
            p(said).let { assertFalse(said, it["tool"].orEmpty().let { t -> t.startsWith("gigas_") || t.startsWith("ventas_") } || it["app"].orEmpty().let { a -> a.startsWith("gigas") || a.startsWith("ventas") }) }
    }

    @Test fun itSaysOnlyWhatGigasAnswered() {
        assertEquals("Te quedan 1.25 GB. Vence el 3 de enero.", say("gigas_balance", """{"state":"active","left_bytes":1250000000,"left_seconds":null,"expires":"2027-01-03","demo":false}"""))
        assertEquals("Son datos de ejemplo. Le quedan 300 MB y 1 h.", say("ventas_code", """{"state":"unused","left_bytes":300000000,"left_seconds":3600,"expires":null,"demo":true}"""))
        assertEquals("No tiene límite.", say("gigas_balance", """{"state":"active","left_bytes":null,"left_seconds":null,"expires":null}"""))
        assertEquals("Esa ficha ya no tiene saldo.", say("ventas_code", """{"state":"used_up","left_bytes":0}"""))
        assertTrue(say("gigas_balance", """{"state":"used_up","left_bytes":0}""").contains("recarga mis gigas"))
        assertEquals("Hoy llevas 1 venta por $1.50.", say("ventas_today", """{"whose":"seller","sales":1,"cents":150}"""))
        assertEquals("Hoy el negocio lleva 12 ventas por $20.00.", say("ventas_today", """{"whose":"business","sales":12,"cents":2000}"""))
        assertEquals("Hoy todavía no hay ventas.", say("ventas_today", """{"whose":"business","sales":0,"cents":0}"""))
    }
}
