package com.zirakusa.gatewayhub.asistente

import android.service.voice.VoiceInteractionSession
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.Command
import com.zirakusa.gatewayhub.assistant.Origin
import com.zirakusa.gatewayhub.assistant.SkillEffects
import com.zirakusa.gatewayhub.assistant.Skills
import com.zirakusa.gatewayhub.chat.HiloDeArka
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** El panel con las órdenes de verdad (las del chat), un teléfono de mentira y el micrófono en la mano. */
@RunWith(RobolectricTestRunner::class)
class PanelTest {
    @Volatile private var bloqueado = false
    private open inner class Manos : FakeHands() {
        val mensajes = mutableListOf<String>(); val llamadas = mutableListOf<String>(); val web = mutableListOf<String>(); val recuerdos = mutableListOf<String>()
        override fun message(number: String, text: String?): Boolean { mensajes += "$number $text"; return true }
        override fun placeCall(number: String, speaker: Boolean): Boolean { llamadas += number; return true }
        override fun searchWeb(query: String): Boolean { web += query; return true }
        override fun remember(fact: String): Boolean { recuerdos += fact; return true }
        override fun answerCall(): Boolean { llamadas += "contesta"; return true }
    }
    private var manos = Manos()
    private val hilos = mutableListOf<HiloDeArka>()
    private val cola = LinkedBlockingQueue<() -> Unit>()

    private inner class Micro : Oido {
        var o: Oido.Oyente? = null; var sigue: (() -> Boolean)? = null; var veces = 0; var acabado = 0
        val abierto get() = o != null
        override fun empieza(sigue: () -> Boolean, o: Oido.Oyente) { this.o = o; this.sigue = sigue; veces++ }
        override fun acaba() { acabado++ }
        override fun suelta() { o = null }
    }
    private val micro = Micro()
    private var dice: Modelo.Dice = Modelo.Dice.NoEsta
    private val alModelo = mutableListOf<String>(); private var parados = 0
    private val vistas = mutableListOf<Vista>(); private val destinos = mutableListOf<Destino>(); private var cierres = 0
    private val despues = mutableListOf<() -> Unit>()
    private val ordenes by lazy { OrdenesDelPanel { g -> HiloDeArka(RuntimeEnvironment.getApplication(), manos, { false }, g) {}.also { hilos += it } } }
    private val panel by lazy { Panel({ bloqueado }, ordenes, micro, { t, listo -> alModelo += t; listo(dice); { parados++ } }, { cola += it }, { vistas += it }, {}, { cierres++ }, { destinos += it }, { _, h -> despues += h }) }

    @Before fun enEspanol() = Idioma.en(false)
    @After fun cierra() = hilos.forEach { it.cerrar() }

    /** Espera a que acabe el hilo de las órdenes y hace lo que trajo a la interfaz. */
    private fun reposa() { repeat(3) { val fin = CountDownLatch(1); hilos.forEach { h -> h.en({ }) { fin.countDown() } }; if (hilos.isNotEmpty()) assertTrue(fin.await(10, TimeUnit.SECONDS)); while (true) (cola.poll() ?: break)() } }
    private fun di(t: String): Vista {
        if (!micro.abierto) panel.tocaMicrofono()
        val o = micro.o!!; micro.suelta(); o.escribiendo(); o.dicho(t); reposa(); return panel.vista
    }
    private fun abre() { panel.abre(true) }

    // ── Órdenes ──

    @Test fun elGestoEscuchaYHaceLaOrdenComoEnElChat() {
        abre(); assertEquals(Fase.ESCUCHA, panel.vista.fase); assertEquals(1, micro.veces)
        micro.o!!.vaEntendiendo("pon una"); reposa(); assertEquals("pon una", panel.vista.dicho)
        val v = di("pon una alarma a las 7")
        assertEquals("Alarma a las 7:00.", v.respuesta); assertEquals("Reloj", v.app); assertEquals(Fase.QUIETO, v.fase)
        assertEquals(listOf("alarm 7:0"), manos.done); assertTrue(alModelo.isEmpty()); assertFalse(micro.abierto)
    }

    @Test fun loQueNoEsOrdenVaAlModeloSiEsta() {
        abre(); dice = Modelo.Dice.Texto("Lima.")
        assertEquals("Lima.", di("¿cuál es la capital de Perú?").respuesta)
        assertEquals(listOf("¿cuál es la capital de Perú?"), alModelo); assertTrue(manos.done.isEmpty())
        dice = Modelo.Dice.NoEsta
        val v = di("explícame la fotosíntesis")
        assertEquals(Destino.Dicho("explícame la fotosíntesis"), v.destino); assertTrue("sigue en Arka" in v.respuesta)
        panel.tocaSeguir(); assertEquals(listOf<Destino>(Destino.Dicho("explícame la fotosíntesis")), destinos); assertEquals(1, cierres)
    }

    /** Lo que contesta el modelo solo se enseña: aunque parezca una orden, no se hace. */
    @Test fun loQueDiceElModeloNoEsUnaOrden() {
        abre(); dice = Modelo.Dice.Texto("pon una alarma a las 7")
        di("cuéntame un cuento corto"); assertTrue(manos.done.isEmpty()); assertEquals(Fase.QUIETO, panel.vista.fase)
    }

    @Test fun abrirOtraAppQuitaElPanel() {
        abre(); di("abre la calculadora"); assertEquals(0, cierres); despues.single()(); assertEquals(1, cierres)
        abre(); di("abre la calculadora"); di("enciende la linterna"); despues.last()(); assertEquals("ya se está con otra cosa", 1, cierres)
    }

    @Test fun unaPaginaDeArkaSeAbreEnArka() {
        abre(); di("abre la memoria de arka").let { if (destinos.isEmpty()) di("abre la página de memoria") }
        assertEquals(listOf<Destino>(Destino.Pagina("memoria")), destinos)
    }

    /** Código no se maneja desde aquí: se ofrece ir, y va lo dicho sin hacer nada. */
    @Test fun codigoSoloSeOfrece() {
        abre(); var v = di("hazme una página web que calcule pintura")
        assertTrue(v.respuesta, "Seguir en Arka" in v.respuesta); assertEquals(Fase.QUIETO, v.fase); assertTrue(destinos.isEmpty()); assertTrue(alModelo.isEmpty())
        panel.tocaSeguir(); assertEquals(Destino.Dicho("hazme una página web que calcule pintura"), destinos.last())
        abre(); v = di("abre código"); assertEquals(1, destinos.size); panel.tocaSeguir(); assertEquals(Destino.Pagina("codigo"), destinos.last())
    }

    /** Tampoco se revisan apps desde aquí. */
    @Test fun revisarSoloSeOfrece() {
        abre(); var v = di("qué puede hacer la app Banco y llama a Ana")
        assertTrue(v.respuesta, "Seguir en Arka" in v.respuesta); assertEquals(Fase.QUIETO, v.fase); assertTrue(destinos.isEmpty())
        panel.tocaSeguir(); assertEquals(Destino.Dicho("qué puede hacer la app Banco y llama a Ana"), destinos.last())
        abre(); v = di("analiza un apk"); assertEquals(1, destinos.size); panel.tocaSeguir(); assertEquals(Destino.Pagina("revisar"), destinos.last())
    }

    @Test fun contarNoEmpiezaAqui() { abre(); val v = di("vamos a contar tablas"); assertTrue(v.respuesta, v.fallo && "todavía" in v.respuesta) }

    // ── Con consecuencias: un toque ──

    @Test fun llamarSoloConUnToque() {
        abre()
        val v = di("llama a Ana"); assertEquals(Fase.PREGUNTA, v.fase); assertTrue(manos.llamadas.isEmpty())
        for (si in listOf("sí", "claro", "hazlo", "sí llama", "ok", "dale")) { di(si); assertTrue(si, manos.llamadas.isEmpty()); assertTrue(si, panel.vista.fase != Fase.PREGUNTA); panel.toca(true); reposa(); assertTrue(si, manos.llamadas.isEmpty()); di("llama a Ana") }
        panel.toca(true); reposa(); assertEquals(1, manos.llamadas.size)
        panel.toca(true); reposa(); assertEquals("una vez", 1, manos.llamadas.size)
    }

    /** Se contesta tocando: la pregunta no puede pedir que se diga «sí». */
    @Test fun lasPreguntasSonClarasYNoPidenHablar() {
        abre()
        val casos = mapOf("manda un mensaje a Ana que diga ya voy" to "¿Escribo a ana: «ya voy»?", "apaga la alarma de las 7" to "¿Apago la alarma de las 07:00?",
            "que solo me llamen mis favoritos en el walkie" to "¿Dejo que en el walkie solo te llamen tus favoritos?",
            "que cualquiera me llame por el walkie" to "¿Dejo que cualquiera te llame por el walkie?",
            "en el walkie llama Papá a Luis" to "¿Llamo «Papá» a Luis en el walkie?", "cuelga el walkie" to "¿Cuelgo el walkie?", "vacía la cola" to "¿Vacío la cola? La música se detiene.")
        for ((t, p) in casos) { assertEquals(p, di(t).respuesta); assertEquals(Fase.PREGUNTA, panel.vista.fase) }
    }

    @Test fun pedirQueSeApagueUnaAlarmaNoPoneOtra() {
        abre()
        for (t in listOf("sí, apaga la alarma de las 7", "ya apaga la alarma de las 7", "quiero quitar la alarma de las 7", "no pongas la alarma de las 7", "cancela mi alarma de las 7")) { di(t); assertTrue(t, manos.done.none { it.startsWith("alarm") }) }
        di("pon una alarma a las 7"); assertEquals("alarm 7:0", manos.done.last())
        di("despiértame a las 6"); assertEquals("alarm 6:0", manos.done.last())
    }

    @Test fun decirQueNo() { abre(); di("llama a Ana"); panel.toca(false); reposa(); assertTrue(manos.llamadas.isEmpty()); assertEquals(Fase.QUIETO, panel.vista.fase); panel.toca(true); reposa(); assertTrue(manos.llamadas.isEmpty()) }

    @Test fun mensajesBuscarMemoriaYContestarPidenToque() {
        abre()
        val casos = listOf<Pair<String, () -> List<String>>>("manda un mensaje a Ana que diga ya voy" to { manos.mensajes }, "busca en internet recetas de pan" to { manos.web },
            "recuerda que soy zurdo" to { manos.recuerdos }, "contesta la llamada" to { manos.llamadas })
        for ((t, hecho) in casos) {
            assertEquals(t, Fase.PREGUNTA, di(t).fase); assertTrue(t, hecho().isEmpty())
            di("sí"); assertTrue(t, hecho().isEmpty())
            di(t); panel.toca(true); reposa(); assertEquals(t, 1, hecho().size); assertEquals(t, Fase.QUIETO, panel.vista.fase)
        }
    }

    /** «Enciende la linterna y escribe a Ana…»: lo primero se hace, lo otro espera, y lo que seguía también. */
    @Test fun enUnaFraseConVariasCadaUnaPideLoSuyo() {
        abre(); val v = di("enciende la linterna y llama a Ana y pon una alarma a las 7")
        assertEquals(Fase.PREGUNTA, v.fase); assertEquals(1, manos.done.size); assertTrue(manos.llamadas.isEmpty())
        panel.toca(true); reposa(); assertEquals(1, manos.llamadas.size); assertTrue(manos.done.any { "alarm" in it })
    }

    /** Todas las acciones y todas las herramientas que cambian algo: o están como inofensivas, o preguntan. */
    @Test fun laReglaFallaCerrada() {
        val sueltas = Action.entries.filter { a -> ReglaDelPanel.pregunta(Command(a, mapOf("who" to "Ana", "text" to "x", "query" to "q", "fact" to "f", "tool" to "nueva_cosa"), Origin.PERSON)) == null }
        assertEquals((ReglaDelPanel.LIBRES + Action.CALL).sorted(), sueltas.sorted())
        for (a in listOf(Action.MESSAGE, Action.ANSWER, Action.HANG_UP, Action.WEB_SEARCH, Action.REMEMBER, Action.TOOL)) assertFalse(a in ReglaDelPanel.LIBRES)
        assertNotNull(ReglaDelPanel.pregunta(Command(Action.CALL, mapOf("who" to "099", "dial_only" to "1"), Origin.PERSON)))
        val borra = Regex("delete|trash|clear|remove|forget|send|walkie|call|share|import|fetch|rename|move")
        assertEquals(emptyList<String>(), ReglaDelPanel.ESCRIBEN_SIN_PELIGRO.filter { borra.containsMatchIn(it) })
        assertTrue(SkillEffects.WRITES.containsAll(ReglaDelPanel.ESCRIBEN_SIN_PELIGRO))
        for (t in SkillEffects.WRITES - ReglaDelPanel.ESCRIBEN_SIN_PELIGRO) {
            val q = ReglaDelPanel.pregunta(Command(Action.TOOL, mapOf("app" to "stone", "tool" to t), Origin.PERSON))
            assertTrue(t, q != null || Skills.byTool(t)?.confirm != null)
        }
    }

    // ── Bloqueado ──

    @Test fun bloqueadoNoEnsenaNiEscucha() {
        abre(); di("pon una alarma a las 7"); panel.cerrado(); vistas.clear(); bloqueado = true
        abre(); assertEquals(Vista(Fase.BLOQUEADO), panel.vista); assertEquals(1, micro.veces)
        panel.tocaMicrofono(); panel.toca(true); panel.tocaSeguir(); reposa()
        assertEquals(1, micro.veces); assertTrue(destinos.isEmpty()); assertTrue(vistas.all { it == Vista(Fase.BLOQUEADO) }); assertEquals(1, manos.done.size)
    }

    @Test fun bloquearMientrasEscucha() {
        abre(); val o = micro.o!!; val sigue = micro.sigue!!; assertTrue(sigue())
        bloqueado = true; assertFalse("el micrófono lo mira solo", sigue())
        o.vaEntendiendo("pon una"); o.dicho("pon una alarma a las 7"); reposa()
        assertEquals(Vista(Fase.BLOQUEADO), panel.vista); assertTrue(manos.done.isEmpty()); assertFalse(micro.abierto)
        bloqueado = false; o.dicho("pon una alarma a las 7"); reposa(); assertTrue("lo de antes ya no vale", manos.done.isEmpty())
    }

    @Test fun bloquearConUnaPreguntaLaBorra() {
        abre(); di("llama a Ana"); assertEquals(Fase.PREGUNTA, panel.vista.fase)
        bloqueado = true; panel.toca(true); reposa(); assertTrue(manos.llamadas.isEmpty()); assertEquals(Vista(Fase.BLOQUEADO), panel.vista)
        bloqueado = false; panel.toca(true); reposa(); assertTrue(manos.llamadas.isEmpty())
        abre(); panel.toca(true); reposa(); assertTrue(manos.llamadas.isEmpty())
    }

    /** Se bloquea entre una orden y la siguiente de la misma frase, en el hilo que las hace. */
    @Test fun bloquearAMitadDeVarias() {
        manos = object : Manos() { override fun torch(on: Boolean): Boolean = super.torch(on).also { bloqueado = true } }
        abre(); di("enciende la linterna y pon una alarma a las 7")
        assertFalse(manos.done.any { "alarm" in it }); assertEquals(Vista(Fase.BLOQUEADO), panel.vista)
    }

    @Test fun bloquearMientrasContestaElModelo() {
        abre(); var listo: ((Modelo.Dice) -> Unit)? = null; var parado = 0
        val p = Panel({ bloqueado }, ordenes, micro, { _, l -> listo = l; { parado++ } }, { cola += it }, { vistas += it }, {}, {}, {}, { _, _ -> })
        p.abre(true); micro.o!!.dicho("cuéntame un cuento corto"); reposa(); assertEquals(Fase.PIENSA, p.vista.fase)
        bloqueado = true; p.bloquea(); assertEquals(1, parado); bloqueado = false
        listo!!(Modelo.Dice.Texto("secreto")); reposa(); assertEquals(Vista(Fase.BLOQUEADO), p.vista); assertTrue(vistas.none { "secreto" in it.respuesta })
    }

    // ── El micrófono ──

    @Test fun elMicrofonoSeSuelta() {
        abre(); assertTrue(micro.abierto); panel.pierdeElFoco(); assertFalse(micro.abierto); assertEquals(Fase.QUIETO, panel.vista.fase)
        panel.tocaMicrofono(); assertTrue(micro.abierto); panel.cerrado(); assertFalse(micro.abierto)
        abre(); panel.bloquea(); assertFalse(micro.abierto)
        abre(); panel.tocaMicrofono(); assertEquals(1, micro.acabado)
    }

    @Test fun cerrarBorraLoPendienteYLoQueSeVeia() {
        abre(); di("llama a Ana"); panel.cerrado(); assertEquals(Vista(Fase.QUIETO), panel.vista)
        abre(); assertEquals("", panel.vista.dicho); panel.toca(true); reposa(); assertTrue(manos.llamadas.isEmpty())
    }

    @Test fun sinPermisoOSinModeloLoDiceYLlevaAArka() {
        for (f in Oido.Fallo.entries) { abre(); micro.o!!.falla(f); reposa(); assertEquals(Panel.deFallo(f), panel.vista.respuesta) }
        abre(); micro.o!!.falla(Oido.Fallo.SIN_MODELO); reposa(); panel.tocaSeguir(); assertEquals(Destino.Pagina("asistente"), destinos.last())
    }

    // ── Quién lo abre ──

    @Test fun otraAppNoLoAbre() {
        assertEquals(QuienAbre.OTRA_APP, QuienAbre.de(VoiceInteractionSession.SHOW_SOURCE_APPLICATION))
        assertEquals(QuienAbre.OTRA_APP, QuienAbre.de(VoiceInteractionSession.SHOW_SOURCE_ACTIVITY))
        for (f in 0..511) if (f and (8 or 16) != 0) assertEquals(QuienAbre.OTRA_APP, QuienAbre.de(f))
        assertEquals(QuienAbre.LA_PERSONA, QuienAbre.de(VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE or VoiceInteractionSession.SHOW_WITH_ASSIST))
        assertEquals(QuienAbre.NO_SE_SABE, QuienAbre.de(0))
        panel.abre(false); assertEquals(Fase.QUIETO, panel.vista.fase); assertEquals(0, micro.veces); assertNull(panel.vista.app)
    }
}
