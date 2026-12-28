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
            "cuánto me deben los vendedores" to "ventas_debts", "quién me debe de fiado" to "ventas_debts", "qué vendedores me deben" to "ventas_debts", "cuánto debo de cupo" to "ventas_debts",
            "cuánta gente hay conectada a mi wifi" to "ventas_online", "cuántos clientes tengo conectados" to "ventas_online", "a qué hora hay más gente en mi wifi" to "ventas_report", "ventas del mes pasado" to "ventas_report",
            "cuánto le queda al código K7MX-Q2PA" to "ventas_code", "consulta la ficha K7MXQ2PA" to "ventas_code").forEach { (said, tool) -> assertEquals(said, tool, p(said)["tool"]) }
        for ((said, period) in listOf("cuánto vendí este mes" to "month", "cuánto vendí esta semana" to "week", "cuánto vendí el mes pasado" to "last_month", "reporte de ventas" to "month", "ventas de la semana" to "week", "reporte de ventas de este mes" to "month"))
            p(said).let { assertEquals(said, "ventas_report", it["tool"]); assertEquals(said, period, it["arg:period"]) }
        assertEquals("K7MXQ2PA", p("cuánto le queda al código K7MX-Q2PA")["arg:code"])
    }

    /** Ask for a recharge or to charge one: Arka opens the screen and nothing else. */
    @Test fun moneyOnlyOpensAScreen() {
        for (said in listOf("recarga mis gigas", "quiero comprar internet", "abre una recarga", "recárgame gigas", "abre la recarga de gigas")) p(said).let { assertEquals(said, Action.OPEN, it.action); assertEquals(said, "gigas_recarga", it["app"]) }
        for (said in listOf("escanea el QR para cobrar", "cobra una recarga", "abre el escáner de gigas", "escanea el código de gigas")) p(said).let { assertEquals(said, Action.OPEN, it.action); assertEquals(said, "ventas_escaner", it["app"]) }
        assertEquals("gigas_abrir", p("abre gigas")["app"]); assertEquals(listOf("com.zirakusa.gigas.vendedor", "com.zirakusa.gigas"), Catalog.byId("gigas_abrir").packages)
        assertEquals("ventas", p("abre Gigas Vendedor")["app"])
        assertEquals("com.zirakusa.gigas.Atajo", Catalog.byId("gigas_recarga").activity)
        assertEquals("gigas", Catalog.byPackage("com.zirakusa.gigas")?.id); assertEquals("ventas", Catalog.byPackage("com.zirakusa.gigas.vendedor")?.id)
        assertTrue(GigasSkills.all.all { it.tool in SkillEffects.READS })
    }

    @Test fun otherPhrasesStayWhereTheyWere() {
        for (said in listOf("cuánto espacio me queda", "mira el código completo", "revisa el código para esto", "cuánta batería me queda", "qué tengo hoy", "recarga la página", "escanea el QR", "cuánto pesan mis fotos", "cómo está mi conexión", "mide la velocidad de internet", "compra leche", "cuánto me debe Juan", "cuánto me deben", "cuánto debo", "quién está conectado a mi wifi", "ventas de garaje", "qué tengo este mes"))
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
        val ana = """{"name":"Ana","cents":1000}"""
        assertEquals("Te deben $18.00: Rosa, $18.00.", say("ventas_debts", """{"whose":"business","cents":1800,"debtors":[{"name":"Rosa","cents":1800}]}"""))
        assertTrue(say("ventas_debts", """{"whose":"business","cents":5000,"debtors":[$ana,$ana,$ana,$ana,$ana]}""").endsWith("Ana, $10.00, y 2 más."))
        assertEquals("Ningún vendedor te debe.", say("ventas_debts", """{"whose":"business","cents":0,"debtors":[]}"""))
        assertEquals("Debes $5.00 de cupo fiado.", say("ventas_debts", """{"whose":"seller","cents":500}"""))
        val mes = """"sales":62,"cents":7050,"busiest_hour":15,"sellers":[{"name":"Luis","cents":100},{"name":"Rosa","cents":1900}]}"""
        assertEquals("Este mes: 62 ventas por $70.50. Quien más vendió fue Rosa, con $19.00. Hay más gente de 15 a 17 h.", say("ventas_report", """{"period":"month",$mes"""))
        assertEquals("El mes pasado no hubo ventas.", say("ventas_report", """{"period":"last_month","sales":0,"cents":0,"busiest_hour":null,"sellers":[]}"""))
        assertEquals("Hay 5 personas conectadas, 2 más que hace una semana a esta hora. Hoy pasaron 14.", say("ventas_online", """{"now":5,"week_ago":3,"today":14}"""))
        assertEquals("Hay 1 persona conectada, igual que hace una semana a esta hora. Hoy pasaron 1.", say("ventas_online", """{"now":1,"week_ago":1,"today":1}"""))
        assertEquals("Hoy todavía no hay ventas.", say("ventas_today", """{"whose":"business","sales":0,"cents":0}"""))
    }
}
