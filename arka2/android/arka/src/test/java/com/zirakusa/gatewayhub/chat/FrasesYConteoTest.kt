package com.zirakusa.gatewayhub.chat

import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.LearnedRules
import java.io.File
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

/** Lo que la persona le corrige a Arka, y «vamos a contar» dentro de un chat. */
@RunWith(RobolectricTestRunner::class)
class FrasesYConteoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private var ahora = 1_000_000L
    private val manos = FakeHands()
    private val frases by lazy { Frases(app) }
    private fun nuevas(m: FakeHands = manos) = OrdenesDelChat(m, app.resources, { ahora }, { true }, frases = frases)

    @Before fun limpia() { File(app.filesDir, Frases.CHARLA).delete(); File(app.filesDir, LearnedRules.FILE).delete() }

    @Test fun unaFraseEnsenadaEsUnaOrden() {
        val o = nuevas()
        assertFalse(o.entiende("dame luz porfa", "a"))
        assertNull(frases.ensenar("dame luz porfa", "lucia.flashlight_on"))
        assertTrue(o.entiende("Dame luz porfa", "a"))
        assertEquals(Estado.HECHO, o.atender("dame luz porfa", false, "a").single().estado)
        assertEquals(listOf("torch true"), manos.done)
        // Sigue ahí al arrancar de nuevo, y se olvida cuando se pide.
        assertNotNull(Frases(app).orden("dame luz porfa") { true })
        assertNull(frases.olvidar("lucia.flashlight_on", "dame luz porfa"))
        assertFalse(o.entiende("dame luz porfa", "a"))
        assertNull(Frases(app).orden("dame luz porfa") { true })
    }

    @Test fun noSeEnsenaNiUnaLlamadaNiUnMensaje() {
        for (id in listOf("lucia.call", "lucia.message_send", "no_existe")) assertEquals(id, "NOT_ALLOWED", frases.ensenar("avisa en casa", id))
        assertFalse(nuevas().entiende("avisa en casa", "a"))
    }

    @Test fun loQueNoEraUnaOrdenVaAlModelo() {
        val o = nuevas()
        assertTrue(o.entiende("pon música", "a"))
        assertNull(frases.noEsOrden("Pon música"))
        assertFalse(o.entiende("pon música.", "a")); assertEquals(emptyList<Respuesta>(), o.atender("pon música", false, "a"))
        assertTrue(o.entiende("pon música de Queen", "a"))   // solo esa frase
        assertEquals(listOf("Pon música"), Frases(app).charla)
        // Enseñarla después manda, y al revés también.
        assertNull(frases.ensenar("pon música", "lucia.flashlight_on")); assertTrue(frases.charla.isEmpty()); assertTrue(o.entiende("pon música", "a"))
        assertNull(frases.noEsOrden("pon música")); assertFalse(o.entiende("pon música", "a")); assertTrue(frases.reglas.rules.isEmpty())
        assertNull(frases.olvidarCharla("PON MÚSICA")); assertTrue(o.entiende("pon música", "a"))
        assertTrue(manos.done.isEmpty())
    }

    @Test fun unSiNoSeCambiaPorUnaFraseEnsenada() {
        val o = nuevas()
        assertNull(frases.ensenar("cancelado queda", "lucia.flashlight_on"))
        assertEquals(Estado.PREGUNTA, o.atender("llama a Ana", false, "a").single().estado)
        o.atender("cancelado queda", false, "a")
        assertFalse("torch true" in manos.done)
    }

    @Test fun unFicheroRotoNoRompeNada() {
        File(app.filesDir, Frases.CHARLA).writeText("{"); File(app.filesDir, LearnedRules.FILE).writeText("no")
        Frases(app).let { assertTrue(it.charla.isEmpty()); assertTrue(it.reglas.rules.isEmpty()); assertNull(it.noEsOrden("pon música")) }
        assertEquals(1, Frases(app).charla.size)
    }

    private fun OrdenesDelChat.di(t: String, chat: String = "a") = atender(t, false, chat).single()

    @Test fun seCuentaHastaTermina() {
        val o = nuevas()
        assertEquals(Conteo.EMPIEZA, o.di("vamos a contar la casa Pérez").texto.also { assertTrue(manos.notes.isEmpty()) })
        assertEquals("Tomacorriente: 2", o.di("dos tomacorrientes").texto)
        assertEquals("Foco: 1", o.di("foco").texto)
        assertEquals("Tomacorriente: 1", o.di("quita un tomacorriente").texto)
        assertEquals("Tomacorriente: 1, Foco: 1. Total: 2.", o.di("¿cuántos van?").texto)
        // Lo que no se cuenta: una orden sigue siéndolo y una pregunta va al modelo. El conteo sigue.
        assertEquals(Estado.HECHO, o.di("dime la hora").estado)
        for (t in listOf("¿qué es un tomacorriente?", "explícame la ley de Ohm", "gracias", "escribe un correo para el cliente", "hola", "ayúdame con la tarea", "Luis vive en Quito", "me puedes ayudar", "te quiero", "para", "sigue")) assertFalse(t, o.entiende(t, "a"))
        assertEquals("Interruptor de tres vías: 1", o.di("interruptor de tres vías").texto); o.di("quita un interruptor de tres vías")
        assertFalse(o.entiende("dos focos", "b"))   // en otro chat no se cuenta
        assertEquals("Foco: 3", o.di("dos focos").texto)
        assertEquals("Guardado en Notas. Tomacorriente: 1, Foco: 3. Total: 4.", o.di("termina").texto)
        assertEquals("Conteos", manos.notes.single().third)
        assertFalse(o.entiende("dos focos", "a"))
    }

    @Test fun sinNotasNoDiceGuardadoNiPierdeLaCuenta() {
        val sin = FakeHands(installed = emptySet()); val o = nuevas(sin)
        o.di("vamos a contar"); o.di("tres focos")
        o.di("termina").let { assertEquals(Estado.FALLO, it.estado); assertTrue(it.texto, "Foco: 3" in it.texto) }
        assertEquals("Foco: 4", o.di("otro").texto)
        o.di("cancela el conteo").let { assertTrue(it.texto, "sin guardar" in it.texto && "Foco: 4" in it.texto) }
        assertFalse(o.entiende("otro", "a"))
    }

    @Test fun unConteoOlvidadoCaduca() {
        val o = nuevas(); o.di("vamos a contar"); o.di("foco")
        ahora += Conteo.DURA_MS + 1
        assertFalse(o.entiende("dos focos", "a"))
    }
}
