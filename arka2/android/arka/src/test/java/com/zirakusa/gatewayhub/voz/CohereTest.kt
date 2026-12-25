package com.zirakusa.gatewayhub.voz

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CohereTest {
    private val pedidos = mutableListOf<Pair<Int, String>>()
    private var contesta: (Int, String, AtomicBoolean) -> Dicho? = { n, _, _ -> Dicho(" trozo $n ", false) }
    private val motor = object : Cohere.Motor {
        override fun carga(decoder: String, encoder: String) = decoder != "/no"
        override fun escribe(decoder: String, encoder: String, pcm: FloatArray, idioma: String, parar: AtomicBoolean): Dicho? { pedidos += pcm.size to idioma; return contesta(pedidos.size, idioma, parar) }
        override fun suelta() = Unit
    }
    private val c = Cohere(File("/d"), File("/e"), motor)
    /** Ruido, con silencio en los segundos [callado]. */
    private fun audio(segundos: Int, vararg callado: Int) = ByteArray(segundos * Cohere.RATE * 2) { i -> if (i / (2 * Cohere.RATE) in callado) 0 else if (i % 4 < 2) 0x20 else 0xE0.toByte() }
    private fun dice(pcm: ByteArray, idioma: String = "es", parar: AtomicBoolean = AtomicBoolean()) = c.transcribir(pcm, idioma, parar)?.toString()

    @Test fun unoCortoVaEnteroConSuIdioma() {
        assertEquals("[[0,4000,\"trozo 1\"]]", dice(audio(4))); assertEquals(listOf(4 * Cohere.RATE to "es"), pedidos)
        assertEquals("[]", dice(ByteArray(100))); assertEquals("[]", dice(ByteArray(0))); assertEquals(1, pedidos.size)
    }

    @Test fun unoLargoSeCortaEnLosSilencios() {
        val r = c.transcribir(audio(60, 20, 41), "", AtomicBoolean())!!
        assertEquals(3, r.length())
        assertTrue(r.getJSONArray(0).getLong(1) in 20_000..21_000); assertTrue(r.getJSONArray(1).getLong(1) in 41_000..42_000)
        for (i in 1 until 3) assertEquals(r.getJSONArray(i - 1).getLong(1), r.getJSONArray(i).getLong(0))
        assertEquals(60_000, r.getJSONArray(2).getLong(1)); assertEquals(60 * Cohere.RATE, pedidos.sumOf { it.first }); assertTrue(pedidos.all { it.first <= 35 * Cohere.RATE })
    }

    @Test fun siSeRepitePruebaSinIdioma() {
        contesta = { _, idioma, _ -> if (idioma == "es") Dicho("en su, en su, en su", true) else Dicho("Ask not", false) }
        assertEquals("[[0,4000,\"Ask not\"]]", dice(audio(4))); assertEquals(listOf("es", ""), pedidos.map { it.second })
        contesta = { _, _, _ -> Dicho("", true) }; pedidos.clear()
        assertEquals("[]", dice(audio(4))); assertEquals(2, pedidos.size)
        pedidos.clear(); assertEquals("[]", dice(audio(4), "")); assertEquals(1, pedidos.size)
    }

    @Test fun siSigueRepitiendoseParteElTrozoYDiceQueFaltaAlgo() {
        contesta = { n, _, _ -> if (n <= 2) Dicho("Muchos", true) else Dicho("parte $n", false) }
        assertEquals("[[0,8050,\"parte 3\"],[8050,16000,\"parte 4\"]]", dice(audio(16, 8)))
        contesta = { _, _, _ -> Dicho("Muchos", true) }; pedidos.clear()
        val r = c.transcribir(audio(25), "es", AtomicBoolean())!!
        assertEquals(4, r.length()); assertEquals("Muchos…", r.getJSONArray(0).getString(2)); assertEquals(14, pedidos.size)
        contesta = { _, _, _ -> Dicho("", true) }
        val vacio = c.transcribir(audio(25), "es", AtomicBoolean())!!
        assertTrue(vacio.length() > 1); for (i in 0 until vacio.length()) assertEquals("…", vacio.getJSONArray(i).getString(2))
        var n = 0; contesta = { _, _, parar -> if (++n == 4) { parar.set(true); null } else Dicho("x", true) }; assertNull(dice(audio(25)))
    }

    @Test fun pararNoEsUnFallo() {
        assertNull(dice(audio(4), parar = AtomicBoolean(true))); assertTrue(pedidos.isEmpty())
        contesta = { _, _, parar -> parar.set(true); null }; assertNull(dice(audio(60)))
        assertEquals(1, pedidos.size)
        contesta = { _, _, _ -> null }; assertThrows(Cohere.Fallo::class.java) { dice(audio(4)) }
        assertThrows(Cohere.Fallo::class.java) { Cohere(File("/no"), File("/e"), motor).cargar() }
    }

    @Test fun elAudioLlegaBien() {
        var visto = FloatArray(0)
        val m = object : Cohere.Motor by motor { override fun escribe(decoder: String, encoder: String, pcm: FloatArray, idioma: String, parar: AtomicBoolean) = Dicho("x", false).also { visto = pcm } }
        val pcm = ByteArray(Cohere.RATE); listOf(0x00, 0x80, 0xFF, 0x7F, 0xFF, 0xFF, 0x01, 0x00).forEachIndexed { i, b -> pcm[i] = b.toByte() }
        Cohere(File("/d"), File("/e"), m).transcribir(pcm, "es", AtomicBoolean())
        assertEquals(listOf(-1f, 32767 / 32768f, -1 / 32768f, 1 / 32768f), visto.take(4))
    }

    @Test fun losHilos() {
        assertEquals(4, Cohere.hilos(List(4) { 2_200_000L } + List(4) { 3_350_000L }, 8)); assertEquals(1, Cohere.hilos(listOf(3L, 1L), 2))
        assertEquals(4, Cohere.hilos(emptyList(), 8)); assertEquals(1, Cohere.hilos(listOf(0L), 1)); assertEquals(4, Cohere.hilos(List(8) { 1L }, 8))
    }
}
