package com.zirakusa.gatewayhub.asistente

import com.zirakusa.gatewayhub.voz.Voces
import com.zirakusa.gatewayhub.voz.Voz
import com.zirakusa.gatewayhub.voz.VozWhisper
import com.zirakusa.gatewayhub.voz.rapido
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Que el micrófono se suelta siempre, y qué llega al modelo de voz. */
@RunWith(RobolectricTestRunner::class)
class OidoTest {
    /** Décimas de segundo: v = voz, . = silencio. Al acabarse, silencio para siempre. */
    private class Micro(private val guion: String, private val real: Boolean = false, private val rompe: Int = -1) : Microfono {
        @Volatile var empezado = false; @Volatile var suelto = 0; @Volatile var i = 0
        override fun empieza() { empezado = true }
        override fun lee(a: ShortArray): Int {
            if (suelto > 0) return -3
            if (i == rompe) return -6
            if (real) Thread.sleep(2)
            val v = guion.getOrElse(i++) { '.' } == 'v'
            for (k in a.indices) a[k] = if (v) (if (k % 2 == 0) 6000 else -6000).toShort() else 0
            return a.size
        }
        override fun suelta() { suelto++ }
    }
    private class Boca(override val rapida: Boolean = false, val dice: String? = "hola", val abre: Boolean = true) : Voz {
        val pasadas = CopyOnWriteArrayList<Pair<Int, Boolean>>(); @Volatile var micSuelto: (() -> Boolean)? = null; @Volatile var sueltoAlEscribir = true
        override fun carga() = abre
        override fun escribe(pcm: FloatArray, fin: Boolean, parar: AtomicBoolean): String? { pasadas += pcm.size to fin; if (fin) sueltoAlEscribir = micSuelto?.invoke() != false; return dice }
        override fun suelta() = Unit
    }
    private class Apunta : Oido.Oyente {
        val fin = CountDownLatch(1); val pasos = CopyOnWriteArrayList<String>()
        override fun nivel(n: Float) = Unit
        override fun vaEntendiendo(texto: String) { pasos += "va $texto" }
        override fun escribiendo() { pasos += "escribiendo" }
        override fun dicho(texto: String) { pasos += "dicho $texto"; fin.countDown() }
        override fun falla(f: Oido.Fallo) { pasos += f.name; fin.countDown() }
        fun espera() = apply { assertTrue(fin.await(10, TimeUnit.SECONDS)) }
    }
    private fun oido(m: Micro?, b: Boca = Boca(), permiso: Boolean = true) = OidoDelTelefono({ permiso }, { m }, { b to null })
    private fun hasta(que: () -> Boolean) { repeat(500) { if (que()) return; Thread.sleep(10) }; assertTrue(que()) }

    @Test fun unaFraseYUnaPausa() {
        val m = Micro("...vvvvvvvvvv"); val b = Boca().apply { micSuelto = { m.suelto > 0 } }; val a = Apunta()
        oido(m, b).empieza({ true }, a); a.espera()
        assertEquals(listOf("escribiendo", "dicho hola"), a.pasos); assertTrue(m.suelto > 0); assertTrue("el micrófono ya estaba suelto", b.sueltoAlEscribir)
        val (n, fin) = b.pasadas.single(); assertTrue(fin); assertTrue("$n", n in 16_000..24_000)
    }

    @Test fun elSilencioLoSuelta() {
        val m = Micro(""); val a = Apunta(); val b = Boca(); oido(m, b).empieza({ true }, a); a.espera()
        assertEquals(listOf("SILENCIO"), a.pasos); assertTrue(m.suelto > 0); assertEquals(60, m.i); assertTrue(b.pasadas.isEmpty())
        // Un golpe suelto no es hablar.
        val m2 = Micro("....v"); val a2 = Apunta(); oido(m2).empieza({ true }, a2); a2.espera(); assertEquals(listOf("SILENCIO"), a2.pasos)
    }

    @Test fun nadieHablaSinParar() { val m = Micro("v".repeat(1000)); val a = Apunta(); oido(m).empieza({ true }, a); a.espera(); assertTrue("${m.i}", m.i in 20..200); assertTrue(m.suelto > 0) }

    @Test fun cerrarLoSueltaYNoEntregaNada() {
        val m = Micro("v".repeat(100_000), real = true); val a = Apunta(); val b = Boca(); val o = oido(m, b); o.empieza({ true }, a); hasta { m.i > 5 }
        o.suelta(); assertTrue("en el acto", m.suelto > 0); Thread.sleep(100); assertTrue(a.pasos.isEmpty()); assertTrue(b.pasadas.isEmpty())
    }

    @Test fun bloquearseLoSueltaSinQueNadieAvise() {
        val m = Micro("v".repeat(100_000), real = true); val a = Apunta(); val sigue = AtomicBoolean(true)
        oido(m).empieza({ sigue.get() }, a); hasta { m.i > 5 }; val i = m.i; sigue.set(false); hasta { m.suelto > 0 }
        assertTrue("${m.i - i}", m.i - i <= 12); Thread.sleep(100); assertTrue(a.pasos.isEmpty())
    }

    @Test fun yaTermineEscribeLoOido() {
        val m = Micro("v".repeat(100_000), real = true); val a = Apunta(); val o = oido(m); o.empieza({ true }, a); hasta { m.i > 10 }; o.acaba(); a.espera()
        assertEquals(listOf("escribiendo", "dicho hola"), a.pasos); assertTrue(m.suelto > 0)
    }

    @Test fun unoNuevoTiraElDeAntes() {
        val m1 = Micro("v".repeat(100_000), real = true); val m2 = Micro("vvvvvv"); val cola = ArrayDeque(listOf(m1, m2)); val a1 = Apunta(); val a2 = Apunta()
        val o = OidoDelTelefono({ true }, { synchronized(cola) { cola.removeFirst() } }, { Boca() to null })
        o.empieza({ true }, a1); hasta { m1.i > 5 }; o.empieza({ true }, a2); assertTrue(m1.suelto > 0); a2.espera(); assertTrue(a1.pasos.isEmpty())
    }

    @Test fun losFallosSeDicenYSeSuelta() {
        fun pasos(o: OidoDelTelefono) = Apunta().also { o.empieza({ true }, it); it.espera() }.pasos.last()
        assertEquals("SIN_PERMISO", pasos(oido(Micro("v"), permiso = false))); assertEquals("SIN_MICROFONO", pasos(oido(null)))
        val roto = Micro("vvvvvvvvv", rompe = 4); assertEquals("SIN_MICROFONO", pasos(oido(roto))); assertTrue(roto.suelto > 0)
        assertEquals("SIN_MODELO", pasos(oido(Micro("vvvvvv"), Boca(abre = false)))); assertEquals("SIN_MODELO", pasos(oido(Micro("vvvvvv"), Boca(dice = null))))
        assertEquals("SIN_MEMORIA", pasos(OidoDelTelefono({ true }, { Micro("v") }, { null to Oido.Fallo.SIN_MEMORIA })))
        val sinBiblioteca = object : Voz { override val rapida = true; override fun carga() = throw UnsatisfiedLinkError(); override fun escribe(pcm: FloatArray, fin: Boolean, parar: AtomicBoolean) = null; override fun suelta() = Unit }
        assertEquals("SIN_MODELO", pasos(OidoDelTelefono({ true }, { Micro("vvvvvv") }, { sinBiblioteca to null })))
    }

    @Test fun conUnModeloRapidoSeVeLoQueEntiende() {
        val m = Micro("v".repeat(60), real = true); val a = Apunta(); val b = Boca(rapida = true); oido(m, b).empieza({ true }, a); a.espera()
        assertTrue(a.pasos.toString(), a.pasos.first() == "va hola" && a.pasos.last() == "dicho hola"); assertEquals(1, b.pasadas.count { it.second })
        assertTrue("después de escribiendo ya no llega nada provisional", a.pasos.dropWhile { it != "escribiendo" }.none { it.startsWith("va") })
    }

    // ── Qué modelo ──

    @Test fun elElegidoYSiNoElQueHaya() {
        val app = RuntimeEnvironment.getApplication(); val v = Voces(app) { 500_000_000 }; assertNull(v.cual())
        fun pon(m: Voces.Modelo, version: Int = 1) { val d = File(app.filesDir, "asr/${m.id}").apply { mkdirs() }; m.ficheros.forEach { File(d, it).writeText("x") }; File(d, "model-version.json").writeText("{\"version\":$version}") }
        pon(Voces.Modelo.BASE, 0); assertNull("a medio descargar", v.cual())
        pon(Voces.Modelo.SMALL); v.elige("cohere", "es"); assertEquals(Voces.Modelo.SMALL, v.cual())
        pon(Voces.Modelo.COHERE); assertEquals(Voces.Modelo.COHERE, v.cual()); assertFalse(v.cabe(Voces.Modelo.COHERE)); assertTrue(v.cabe(Voces.Modelo.BASE))
        v.elige("../../x", "../"); assertEquals(Voces.Modelo.SMALL, v.cual()); assertTrue(v.idioma.matches(Regex("[a-z]{2}")))
    }

    @Test fun whisper() {
        assertEquals("pon música", VozWhisper.limpia(" [Música] pon  música (risas)"))
        val si = "Features\t: fp asimd fphp asimdhp asimddp"; assertTrue(rapido("$si\n$si")); assertFalse(rapido("$si\nFeatures : fp asimd")); assertFalse(rapido(""))
    }
}
