package com.zirakusa.gatewayhub.salida

import android.content.Context
import com.zirakusa.gatewayhub.data.FakeHttps
import com.zirakusa.gatewayhub.data.FakeKeystore
import com.zirakusa.gatewayhub.data.FakeNet
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.data.chatAnswer
import com.zirakusa.gatewayhub.data.newProcess
import com.zirakusa.gatewayhub.data.openExit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SalidaTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val salida by lazy { Salida(context) }
    private val hola = "[{\"role\":\"user\",\"content\":\"hola\"}]"

    @Before fun fresh() { FakeKeystore.install(); newProcess() }
    @After fun done() { FakeKeystore.remove(); newProcess() }

    private fun <T> espera(pedir: ((Result<T>) -> Unit) -> Unit): Result<T> =
        CompletableFuture<Result<T>>().also { f -> pedir { f.complete(it) } }.get(10, TimeUnit.SECONDS)
    private fun pregunta(m: String = hola) = espera<String> { salida.preguntar(m, it) }
    private fun motivo(r: Result<*>) = Salida.motivo(r.exceptionOrNull()!!)

    @Test fun deFabricaApagadaYSinNada() {
        val e = salida.estado()
        assertFalse(e.encendida); assertFalse(e.configurada); assertFalse(e.tieneClave); assertEquals("", e.servidor)
        assertFalse(salida.encender(true))
        FakeNet { FakeHttps(it, body = chatAnswer("x")) }.use { net ->
            assertEquals("OFF", motivo(pregunta())); assertEquals("OFF", motivo(espera<Unit> { salida.probar(it) }))
            // Preparada pero apagada: tampoco.
            assertEquals("", salida.guardar("https://mio.example.dev", "m")); assertEquals("OFF", motivo(pregunta()))
            assertTrue(net.asked.isEmpty())
        }
    }

    @Test fun contestaTexto() {
        openExit(context)
        FakeNet { FakeHttps(it, body = chatAnswer("{\"orden\":\"llama a Ana\"}")) }.use {
            assertEquals("{\"orden\":\"llama a Ana\"}", pregunta().getOrThrow())
        }
        FakeNet { FakeHttps(it, body = "{\"choices\":[{\"message\":{\"tool_calls\":[{\"function\":{\"name\":\"llamar\"}}]}}]}") }.use { assertEquals("FORMAT", motivo(pregunta())) }
    }

    /** De la interfaz solo salen los papeles y su texto: ni herramientas, ni imágenes, ni campos de más. */
    @Test fun soloSaleTexto() {
        val m = JSONArray("""[{"role":"system","content":"Eres amable","x":1},{"role":"user","content":[{"type":"image_url","image_url":{"url":"file:///foto.jpg"}}]},
            {"role":"tool","content":"mi agenda"},{"role":"assistant","content":"","tool_calls":[{"id":"a"}]},{"role":"user","content":"hola","tool_calls":[1]},7]""")
        val p = JSONObject(Salida.peticion(m.toString()))
        assertEquals(setOf("messages", "stream"), p.keys().asSequence().toSet())
        assertEquals("""[{"role":"system","content":"Eres amable"},{"role":"user","content":"hola"}]""", p.getJSONArray("messages").toString())
    }

    @Test fun laClaveEsDelServidorQueSeEnseno() {
        salida.guardar("https://mio.example.dev", "m")
        val servidor = salida.estado().servidor; assertEquals("https://mio.example.dev:443", servidor)
        assertEquals("", salida.guardarClave(" clave-1 ", servidor)); assertTrue(salida.estado().tieneClave)
        salida.guardar("https://otro.example.dev", "m"); assertFalse(salida.estado().tieneClave)
        // La ventana seguía abierta para el primero.
        assertEquals("ADDRESS", salida.guardarClave("clave-2", servidor)); assertFalse(salida.estado().tieneClave)
        assertEquals("KEY", salida.guardarClave("  ", salida.estado().servidor)); assertEquals("KEY", salida.guardarClave("dos palabras", salida.estado().servidor))
        assertFalse("clave" in salida.estado().toString().replace("tieneClave", ""))
    }

    @Test fun detenerDescartaLoPedidoYLoQueEsperaba() {
        openExit(context)
        val dentro = CountDownLatch(1); val sigue = CountDownLatch(1)
        FakeNet { dentro.countDown(); sigue.await(10, TimeUnit.SECONDS); FakeHttps(it, body = chatAnswer("tarde")) }.use { net ->
            val a = CompletableFuture<Result<String>>(); val b = CompletableFuture<Result<String>>()
            salida.preguntar(hola) { a.complete(it) }; salida.preguntar(hola) { b.complete(it) }
            assertTrue(dentro.await(10, TimeUnit.SECONDS)); salida.cortar(); sigue.countDown()
            assertEquals("CUT", motivo(a.get(10, TimeUnit.SECONDS))); assertEquals("CUT", motivo(b.get(10, TimeUnit.SECONDS)))
            // La segunda ni se abrió; la primera no llegó a escribir la pregunta.
            assertEquals(1, net.asked.size)
            assertEquals(0, net.asked.single().sent.size())
        }
        FakeNet { FakeHttps(it, body = chatAnswer("bien")) }.use { assertEquals("bien", pregunta().getOrThrow()) }
    }

    @Test fun borrarLasCredencialesApagaYVacia() {
        openExit(context, key = "clave"); assertTrue(salida.borrarCredenciales())
        val e = salida.estado(); assertFalse(e.encendida || e.configurada || e.tieneClave); assertEquals("", e.direccion)
        assertTrue(InternetExit.address(context).isEmpty())
    }
}
