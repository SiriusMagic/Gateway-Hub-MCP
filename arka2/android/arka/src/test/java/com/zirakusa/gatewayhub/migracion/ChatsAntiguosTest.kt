package com.zirakusa.gatewayhub.migracion

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.ChatHistory
import com.zirakusa.gatewayhub.assistant.ChatKind
import com.zirakusa.gatewayhub.assistant.Command
import com.zirakusa.gatewayhub.assistant.Origin
import com.zirakusa.gatewayhub.assistant.Reply
import com.zirakusa.gatewayhub.assistant.SavedChat
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.Turn
import com.zirakusa.gatewayhub.assistant.TurnSource
import com.zirakusa.gatewayhub.assistant.local.ReplyMetrics
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Los `chats.json` los escribe [ChatHistory], el código de Arka 1.1.2. */
@RunWith(RobolectricTestRunner::class)
class ChatsAntiguosTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val f = File(app.filesDir, "chats.json")
    private val ahora = 1_800_000_000_000L

    @Before fun limpio() { f.delete(); app.getSharedPreferences("migracion_112", 0).edit().clear().commit() }

    private fun orden(dicho: String, r: Reply, ok: Boolean = true, voz: Boolean = false) =
        Turn(dicho, voz, Command(Action.ALARM, mapOf("hour" to "7"), origin = Origin.PERSON), Catalog.apps.first(), r, ok, 12)
    private fun charla(dicho: String, texto: String) = Turn(dicho, false, Command(Action.CHAT, origin = Origin.MODEL), null, Reply(Say.GENERATED, listOf(texto)), true, 900,
        source = TurnSource.LOCAL_MODEL, model = "Qwen3 4B", reasoning = "Pienso…", metrics = ReplyMetrics(10, 20, 100, 900), attachments = listOf("foto.jpg"))
    private fun chats(n: Int, letras: Int = 10) = (1..n).map { i ->
        SavedChat(1000L + i, ChatKind.MODEL, "Chat $i", ahora - i * 60_000, listOf(charla("Hola $i «ñ» \"\\", "x".repeat(letras)), orden("alarma", Reply(Say.ALARM_SET, listOf("7", "0")))))
    }
    private fun pagina(desde: Int = 0, letras: Int = 1_000_000) = ChatsAntiguos.pagina(f, desde, app.resources, ahora, letras)
    private fun JSONObject.lista() = getJSONArray("chats").let { a -> (0 until a.length()).map(a::getJSONObject) }
    private fun JSONObject.mensajes() = getJSONArray("mensajes").let { a -> (0 until a.length()).map(a::getJSONObject) }

    @Test fun trae_lo_que_se_dijo_y_lo_que_se_contesto() {
        f.writeText(ChatHistory.toJson(listOf(
            SavedChat(77, ChatKind.ASSISTANT, "Pon una alarma", ahora - 5000, listOf(
                orden("pon una alarma a las 7", Reply(Say.ALARM_SET, listOf("7", "0")), voz = true), charla("¿Qué ves?", "Un **gato**."),
                orden("abre X", Reply(Say.FAILED, listOf("X")), ok = false)), tainted = true))))
        val antes = f.readBytes()
        val p = pagina()
        assertEquals(0, p.getInt("danados")); assertEquals(-1, p.getInt("sigue"))
        val c = p.lista().single()
        assertEquals("arka1-0-77", c.getString("id")); assertEquals("⚠ Pon una alarma", c.getString("titulo")); assertEquals(ahora - 5000, c.getLong("cuando"))
        assertEquals(ChatsAntiguos.AJENO, c.getString("aviso"))
        val m = c.mensajes()
        assertEquals(listOf("persona", "arka", "persona", "modelo", "persona", "arka"), m.map { it.getString("de") })
        assertTrue(m[0].getBoolean("deArka")); assertTrue(m[0].getBoolean("voz"))
        assertTrue(m[1].getString("texto").contains("7:00")); assertEquals(Catalog.apps.first().name, m[1].getString("app"))
        assertEquals("¿Qué ves?\n[Adjuntos: foto.jpg]", m[2].getString("texto")); assertFalse(m[2].getBoolean("deArka"))
        assertEquals("Un **gato**.", m[3].getString("texto")); assertEquals("Pienso…", m[3].getString("razona")); assertEquals("Qwen3 4B", m[3].getString("modelo"))
        assertTrue(m[5].getBoolean("fallo"))
        assertArrayEquals(antes, f.readBytes())
    }

    @Test fun ninguna_respuesta_de_1_1_2_se_queda_sin_texto() {
        for (say in Say.entries) for (args in listOf(emptyList(), listOf("algo"), listOf("7", "30"), listOf("PAUSE", "1"))) {
            f.writeText(ChatHistory.toJson(listOf(SavedChat(1, ChatKind.ASSISTANT, "t", ahora, listOf(orden("dicho", Reply(say, args)))))))
            val m = pagina().lista().single().mensajes()
            assertEquals("dicho", m[0].getString("texto"))
            if (args.isNotEmpty()) assertTrue("$say $args", m.size == 2 && m[1].getString("texto").isNotBlank())
        }
    }

    @Test fun cortado_en_cualquier_punto_salva_lo_anterior() {
        val todos = chats(4)
        val entero = ChatHistory.toJson(todos)
        var antes = 0
        for (corte in 0..entero.length step 7) {
            f.writeText(entero.take(corte))
            val p = pagina(); val c = p.lista()
            assertTrue("$corte", c.size >= antes); antes = c.size
            c.dropLast(1).forEachIndexed { i, x -> assertEquals("Chat ${i + 1}", x.getString("titulo")); assertEquals(4, x.mensajes().size) }
            assertEquals("$corte", if (corte == 0) 0 else 1, p.getInt("danados"))
        }
        assertEquals(4, antes)
    }

    @Test fun lo_danado_no_arrastra_al_resto() {
        for (malo in listOf("", "{}", "[]", "hola", "\u0000\u0000", "null", "{\"chats\":3}", "{\"chats\":[]}", "{\"chats\":null}")) {
            f.writeText(malo)
            assertEquals(malo, 0, pagina().lista().size)
        }
        val hondo = "[".repeat(200_000) + "]".repeat(200_000)
        val bueno = JSONObject(ChatHistory.toJson(chats(1))).getJSONArray("chats").getJSONObject(0).toString()
        f.writeText("""{"version":1,"chats":[3,null,{"id":"x","turns":7},{"id":5,"at":"ayer","raro":$hondo,"turns":[4,{"heard":"sigue","say":"NO_EXISTE","args":["dato"],"action":"HUB"}]},$bueno]}""")
        val p = pagina(); val c = p.lista()
        assertEquals(2, c.size); assertEquals("arka1-3-5", c[0].getString("id"))
        assertEquals("sigue", c[0].getString("titulo")); assertEquals(listOf("sigue", "dato"), c[0].mensajes().map { it.getString("texto") })
        assertEquals("Chat 1", c[1].getString("titulo")); assertEquals(3, p.getInt("danados"))
    }

    @Test fun las_fechas_imposibles_no_salen() {
        for (at in listOf(0L, -5L, Long.MAX_VALUE, ahora + 1)) {
            f.writeText(ChatHistory.toJson(listOf(chats(1).single().copy(at = at)))); f.setLastModified(ahora - 9000)
            assertEquals(ahora - 9000, pagina().lista().single().getLong("cuando"))
        }
    }

    @Test fun uno_enorme_sale_por_paginas_sin_repetir_ni_saltar() {
        f.writeText(ChatHistory.toJson(chats(30, letras = 300_000)))
        assertTrue(f.length() > 8_000_000)   // más de lo que 1.1.2 llegaba a leer
        val ids = ArrayList<String>(); var desde = 0; var paginas = 0
        while (desde >= 0) { val p = pagina(desde); ids += p.lista().map { it.getString("id") }; desde = p.getInt("sigue"); paginas++; assertEquals(0, p.getInt("danados")) }
        assertEquals((0 until 30).map { "arka1-$it-${1001 + it}" }, ids); assertTrue(paginas in 5..30)
    }

    @Test fun una_sola_vez() {
        val m = Migracion(app)
        assertTrue(JSONObject(m.chats(0)).getBoolean("hecho"))
        f.writeText(ChatHistory.toJson(chats(2)))
        repeat(2) { assertEquals(2, JSONObject(m.chats(0)).lista().size) }   // cortado antes de acabar: se vuelve a ofrecer
        assertTrue(m.chatsHechos(2, 1))
        assertTrue(JSONObject(Migracion(app).chats(0)).getBoolean("hecho"))
        val e = JSONObject(m.estado()); assertEquals(2, e.getInt("chats")); assertEquals(1, e.getInt("danados")); assertTrue(e.getBoolean("aviso"))
        m.avisoVisto(); assertFalse(JSONObject(m.estado()).getBoolean("aviso")); assertTrue(f.exists())
    }
}
