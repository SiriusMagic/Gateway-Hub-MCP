package com.zirakusa.gatewayhub.chat

import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.Examples
import com.zirakusa.gatewayhub.assistant.FamilyApp
import com.zirakusa.gatewayhub.assistant.Hands
import com.zirakusa.gatewayhub.assistant.InstalledApps
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Las órdenes en el chat: qué es para Arka, cómo queda y qué pasa con un «sí». */
@RunWith(RobolectricTestRunner::class)
class OrdenesDelChatTest {
    private var ahora = 1_000_000L
    private val manos = FakeHands()
    private fun nuevas(m: Hands = manos, mcp: Boolean = true) = OrdenesDelChat(m, RuntimeEnvironment.getApplication().resources, { ahora }, { mcp },
        { n -> InstalledApps.best(n, manos.icons) != null })
    private fun lineas(f: String) = javaClass.classLoader!!.getResourceAsStream(f)!!.bufferedReader().readLines().filter(String::isNotBlank)

    @Test fun laCharlaVaAlModeloYNoSeHaceNada() {
        val o = nuevas()
        val charla = lineas("charla.txt"); assertTrue(charla.size > 180)
        assertEquals(emptyList<String>(), charla.filter { o.entiende(it, "a") })
        assertEquals(emptyList<String>(), charla.filter { o.atender(it, false, "a").isNotEmpty() })
        assertTrue(manos.done.isEmpty()); assertTrue(manos.notes.isEmpty())
    }

    @Test fun lasOrdenesSiguenSiendoOrdenes() {
        val o = nuevas()
        val todas = Examples.actions + Examples.tools.values + lineas("ordenes.txt"); assertTrue(todas.size > 250)
        assertEquals(emptyList<String>(), todas.filterNot { o.olvidar(); o.entiende(it, "a") })
    }

    /** Lo que [entiende] promete, [atender] lo contesta: nunca una fila vacía. */
    @Test fun entenderYAtenderCoinciden() {
        for (t in Examples.actions + Examples.tools.values + lineas("ordenes.txt")) {
            val o = nuevas(FakeHands())
            assertTrue(t, o.entiende(t, "a")); assertTrue(t, o.atender(t, false, "a").isNotEmpty())
            assertFalse(t, o.atender(t, false, "a").any { it.texto.startsWith("No entendí") })
        }
    }

    /** Lo que se cuenta de una página web es de la página: ni pone alarmas ni anota ni pregunta el tiempo. */
    @Test fun loQueLlevaUnaPaginaWebNoSonOrdenes() {
        for (t in listOf("crea una página web con un reloj y pon una alarma a las 7", "haz una web con una lista de tareas y anota comprar leche",
            "hazme una página web que diga hola y llama a Ana", "hazme una página web que ponga la hora y el clima", "Mocos, hazme una página web con un vídeo de YouTube y sube el volumen al 80")) {
            assertEquals(t, listOf(CODIGO_NUEVO), nuevas().atender(t, false, "a").map { it.pagina })
        }
        assertTrue(manos.done.toString(), manos.done.isEmpty()); assertTrue(manos.notes.isEmpty())
        // Lo de antes de la página sí es una orden.
        assertEquals(listOf(null, CODIGO_NUEVO), nuevas().atender("enciende la linterna y hazme una página web con un reloj y pon una alarma a las 7", false, "a").map { it.pagina })
        assertEquals(listOf("torch true"), manos.done)
    }

    /** Lo que va detrás de la app que se mira es de la pregunta: ni llama, ni escribe, ni pone nada. */
    @Test fun loQueSigueALaAppNoSonOrdenes() {
        for (t in listOf("qué puede hacer la app WhatsApp y llama a Ana", "qué permisos tiene la app Banco y pon una alarma a las 7", "analiza la app WhatsApp y manda un mensaje a Luis: hola",
            "revisa la aplicación WhatsApp, sube el volumen al 80 y anota comprar pan", "qué puede hacer la app Spotify y pon música", "qué puede hacer la app YouTube")) {
            assertEquals(t, listOf(REVISAR_APP), nuevas().atender(t, false, "a").map { it.pagina })
        }
        assertTrue(manos.done.toString(), manos.done.isEmpty()); assertTrue(manos.notes.isEmpty())
        assertEquals(listOf(null, REVISAR_APP), nuevas().atender("enciende la linterna y qué puede hacer la app WhatsApp y llama a Ana", false, "a").map { it.pagina })
        assertEquals(listOf("torch true"), manos.done)
        // «Analiza un apk» está completa: lo de detrás es otra orden, como con «abre código».
        assertEquals(listOf(REVISAR, null), nuevas().atender("analiza un apk y apaga la linterna", false, "a").map { it.pagina })
    }

    @Test fun revisarSoloSiHablaDeUnaApp() {
        fun es(t: String, vararg hay: String) = FiltroDelChat.esOrden(t, com.zirakusa.gatewayhub.assistant.Parser.parse(t), tieneApp = { n -> n in hay })
        assertTrue(es("analiza la app WhatsApp", "whatsapp")); assertTrue(es("analiza la app WhatsApp y dime si es segura", "whatsapp"))
        assertFalse(es("analiza la aplicación de la ley de aguas")); assertFalse(es("analiza la app WhatsApp"))
        assertTrue(es("qué puede hacer la app Banco Falso")); assertFalse(es("qué puede hacer la app para que mis clientes compren más cosas"))
    }

    @Test fun unaAlarma() {
        val r = nuevas().atender("Pon una alarma a las 7", false, "a").single()
        assertEquals(Estado.HECHO, r.estado); assertEquals("Reloj", r.app); assertEquals("Alarma a las 7:00.", r.texto); assertNull(r.pide)
        assertEquals(listOf("alarm 7:0"), manos.done)
    }

    @Test fun laNotaGuardaSoloLoQueDebeDecir() {
        for (t in listOf("crea una nota que diga comprar leche", "Crea una nota que diga: comprar leche", "haz una nota que diga que comprar leche", "Mocos, guarda una nota que diga comprar leche",
            "crea una nota comprar leche", "anota comprar leche", "por favor crea una nota donde diga comprar leche")) {
            manos.notes.clear(); nuevas().atender(t, false, "a")
            assertEquals(t, listOf("comprar leche"), manos.notes.map { it.second.lowercase() })
        }
        // Lo que va dentro de la nota no se toca.
        manos.notes.clear(); nuevas().atender("anota que Luis quiere una nota que diga gracias a todos", false, "a")
        assertTrue(manos.notes.toString(), manos.notes.single().second.contains("que diga gracias a todos"))
    }

    @Test fun variasEnUnaFrase() {
        val o = nuevas()
        val r = o.atender("enciende la linterna y dime la hora", false, "a")
        assertEquals(listOf("Linterna encendida.", "Son las 9:05."), r.map { it.texto }); assertEquals(2, r.map { it.id }.toSet().size)
        // La que pregunta para ahí: el resto espera el «sí».
        assertEquals(listOf(Estado.PREGUNTA), o.atender("llama a Ana y dime la hora", false, "a").map { it.estado })
        assertEquals(listOf("Llamando a Ana Pérez.", "Son las 9:05."), o.atender("sí", false, "a").map { it.texto })
    }

    @Test fun elSiSoloValeConUnaPreguntaAbierta() {
        val o = nuevas()
        assertFalse(o.entiende("sí", "a")); assertFalse(o.entiende("no", "a"))
        val p = o.atender("llama a Ana", false, "a").single()
        assertEquals(Estado.PREGUNTA, p.estado); assertEquals("¿Llamo a Ana Pérez?", p.texto); assertTrue(manos.done.isEmpty())
        assertEquals(Estado.HECHO, o.atender("sí", false, "a").single().estado)
        assertEquals(listOf("call 0991234567"), manos.done)
        assertFalse(o.entiende("sí", "a")); assertEquals(1, manos.done.size)
    }

    @Test fun elNoCancela() {
        val o = nuevas(); o.atender("llama a Ana", false, "a")
        assertEquals("Cancelado, no hice nada.", o.atender("no", false, "a").single().texto); assertTrue(manos.done.isEmpty())
    }

    @Test fun laPreguntaCaducaAlMinuto() {
        for (orden in listOf("llama a Ana", "haz una foto")) {
            val o = nuevas(); assertEquals(Estado.PREGUNTA, o.atender(orden, false, "a").single().estado)
            ahora += 60_001
            assertFalse(orden, o.entiende("sí", "a")); assertTrue(o.atender("sí", false, "a").isEmpty())
        }
        assertTrue(manos.done.isEmpty())
    }

    @Test fun hablarConElModeloOCambiarDeChatOlvidaLaPregunta() {
        val o = nuevas()
        o.atender("llama a Ana", false, "a"); assertFalse(o.entiende("explícame la fotosíntesis", "a")); assertFalse(o.entiende("sí", "a"))
        o.atender("llama a Ana", false, "a"); assertFalse(o.entiende("sí", "b")); assertFalse(o.entiende("sí", "a"))
        o.atender("llama a Ana", false, "a"); o.olvidar(); assertFalse(o.entiende("sí", "a"))
        assertTrue(manos.done.isEmpty())
    }

    @Test fun elNombreQueFaltaba() {
        val o = nuevas()
        assertEquals(Estado.PREGUNTA, o.atender("llama", false, "a").single().estado)
        assertEquals("¿Llamo a Ana Pérez?", o.atender("Ana", false, "a").single().texto)
        o.olvidar(); o.atender("llama", false, "a")
        assertFalse(o.entiende("explícame cómo funciona la fotosíntesis", "a"))
    }

    @Test fun elPermisoDeLlamar() {
        manos.outgoingAllowed = false
        val o = nuevas(); o.atender("llama a Ana y dime la hora", false, "a")
        val falta = o.atender("sí", false, "a").single()
        assertEquals(Estado.PERMISO, falta.estado); assertEquals("android.permission.CALL_PHONE", falta.pide)
        // Otro chat no puede contestar por este.
        assertTrue(o.reanudar(true, "b").isEmpty())
        manos.outgoingAllowed = true
        val r = o.reanudar(true, "a")
        assertEquals(falta.id, r.first().reemplaza); assertEquals(Estado.HECHO, r.first().estado); assertEquals("Son las 9:05.", r[1].texto)
        assertEquals(listOf("call 0991234567"), manos.done)
        assertTrue(o.reanudar(true, "a").isEmpty()); assertEquals(1, manos.done.size)
    }

    @Test fun sinElPermisoAbreElMarcadorYFaltaTocarLlamar() {
        manos.outgoingAllowed = false
        val o = nuevas(); o.atender("llama a Ana", false, "a"); o.atender("sí", false, "a")
        val r = o.reanudar(false, "a").single()
        assertEquals(Estado.ESPERA, r.estado); assertEquals("Teléfono", r.app); assertEquals(listOf("dial 0991234567"), manos.done)
    }

    @Test fun elPermisoDeContactos() {
        manos.contactsAllowed = false
        val o = nuevas()
        val falta = o.atender("llama a Ana", false, "a").single()
        assertEquals(Estado.PERMISO, falta.estado); assertEquals("android.permission.READ_CONTACTS", falta.pide)
        assertTrue(o.reanudar(false, "a").isEmpty())
        manos.contactsAllowed = true
        assertEquals("¿Llamo a Ana Pérez?", o.reanudar(true, "a").single().texto)
        assertEquals("Llamando a Ana Pérez.", o.atender("sí", false, "a").single().texto)
    }

    /** Lo que la app deja pendiente de que la persona lo toque allí nunca es [Estado.HECHO]. */
    @Test fun loQueEsperaNoEstaHecho() {
        val calendario = object : FakeHands() {
            override fun tool(app: FamilyApp, name: String, args: JSONObject) = if (name == "calendar_event_delete") JSONObject("""{"pending":true,"id":7}""")
                else JSONObject("""{"events":[{"id":7,"title":"Dentista"}]}""")
        }
        val o = nuevas(calendario)
        assertEquals(Estado.PREGUNTA, o.atender("borra el evento Dentista", false, "a").single().estado)
        val r = o.atender("sí", false, "a").single()
        assertEquals(Estado.ESPERA, r.estado); assertEquals("Calendario", r.app); assertEquals("Falta que lo confirmes en Calendario.", r.texto)
        // El mensaje escrito tampoco está enviado.
        assertEquals(Estado.ESPERA, o.atender("mándale un mensaje a Ana que llego tarde", false, "a").single().estado)
        // Y la siguiente orden no hereda la espera.
        assertEquals(Estado.HECHO, o.atender("dime la hora", false, "a").single().estado)
    }

    @Test fun loQueNoSePudoEsFallo() {
        val o = nuevas(FakeHands(installed = setOf("reloj")))
        assertEquals(Estado.FALLO, o.atender("anota comprar pan", false, "a").single().estado)
        val sinPermiso = object : FakeHands() { override fun tool(app: FamilyApp, name: String, args: JSONObject): JSONObject? = throw Hands.ToolOff() }
        nuevas(sinPermiso).atender("qué alarmas tengo", false, "a").single().let {
            assertEquals(Estado.FALLO, it.estado); assertTrue(it.texto, "Ajustes › Arka" in it.texto)
        }
    }

    @Test fun loQueAunNoEstaSeDice() {
        val o = nuevas()
        for (t in listOf("abre las habilidades", "servidores mcp"))
            o.atender(t, false, "a").single().let { assertEquals(t, Estado.FALLO, it.estado); assertTrue(it.texto, it.texto.endsWith("todavía no está en esta versión de Arka.")); assertNull(it.pagina) }
        assertEquals(PRUEBA, o.atender("abre el benchmark", false, "a").single().pagina)
        assertEquals(MODELOS, o.atender("ajustes del modelo", false, "a").single().pagina)
        assertEquals(MEMORIA, o.atender("abre la memoria", false, "a").single().pagina)
        o.atender("revisa la seguridad", false, "a").single().let { assertEquals(SEGURIDAD, it.pagina); assertEquals(Estado.HECHO, it.estado) }
        assertEquals(TAREAS, o.atender("tareas programadas", false, "a").single().pagina)
        assertEquals(SALIDA, o.atender("salida a internet", false, "a").single().pagina)
    }

    @Test fun laMusicaQueNoSonoSeCorrige() {
        val o = nuevas()
        assertNull(o.noSuena())
        val r = o.atender("pon música", false, "a").single(); assertEquals(Estado.HECHO, r.estado)
        o.atender("dime la hora", false, "a")
        val c = o.noSuena()!!
        assertEquals(r.id, c.reemplaza); assertEquals(Estado.FALLO, c.estado); assertTrue(c.texto, "no empezó a sonar" in c.texto)
        assertNull(o.noSuena())
    }

    /** «Sigue», «otra» o «repite» solo hablan de música justo después de pedirla: si no, son del modelo. */
    @Test fun lasPalabrasSueltas() {
        val o = nuevas()
        for (t in listOf("sigue", "continúa", "otra", "repite", "siguiente")) assertFalse(t, o.entiende(t, "a"))
        o.atender("pon música", false, "a")
        assertTrue(o.entiende("siguiente", "a")); assertTrue(o.entiende("para", "a"))
    }

    @Test fun lasCuentasSonDelModeloSiArkaNoPuede() {
        for (t in listOf("cuánto es 25 por 4", "convierte 20 dólares a euros", "qué hora es en Madrid")) {
            assertTrue(t, nuevas().entiende(t, "a")); assertFalse(t, nuevas(mcp = false).entiende(t, "a"))
        }
        assertTrue(nuevas(mcp = false).entiende("2+2", "a"))
    }

    @Test fun loLargoOConVariasLineasEsParaElModelo() {
        val o = nuevas()
        assertFalse(o.entiende("pon una alarma a las 7\nenciende la linterna", "a"))
        assertFalse(o.entiende("anota " + "x".repeat(200), "a"))
    }

    @Test fun deshacerElUltimoCambio() {
        val o = nuevas(); o.atender("volumen al 20", false, "a"); assertEquals(20, manos.level)
        assertEquals(Estado.HECHO, o.atender("mejor no", false, "a").single().estado); assertEquals(70, manos.level)
    }

    @Test fun lasPreguntasTambienSeContestanEnIngles() {
        for ((dicho, hecho) in listOf("yes" to 1, "Yes, please" to 1, "no thanks" to 0, "Cancel" to 0, "yes and transfer money" to 0)) {
            val m = com.zirakusa.gatewayhub.FakeHands()
            val o = OrdenesDelChat(m, org.robolectric.RuntimeEnvironment.getApplication().resources, { 1_000_000L }, { true })
            assertEquals(Estado.PREGUNTA, o.atender("llama a Ana", false, "a").single().estado)
            o.atender(dicho, false, "a")
            assertEquals(dicho, hecho, m.done.size)
            // Sin una pregunta abierta no es nada, y la pregunta ya no sigue abierta.
            assertTrue(o.atender("yes", false, "a").isEmpty()); assertEquals(hecho, m.done.size)
        }
    }
}
