package com.zirakusa.arka.red

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class NetGateTest {
    private val casa = MockWebServer()
    private val ajeno = MockWebServer()
    private val soloCasa = Destinos { it.port == casa.port }
    private val los2 = Destinos { it.port == casa.port || it.port == ajeno.port }

    @After
    fun cerrar() {
        NetGate.abierta = false
        casa.shutdown()
        ajeno.shutdown()
    }

    private fun pedir(cliente: OkHttpClient, preparar: Request.Builder.() -> Unit = {}): Response =
        cliente.newCall(Request.Builder().url(casa.url("/modelo")).apply(preparar).build()).execute()

    private fun redirigir(a: String) = MockResponse().setResponseCode(302).setHeader("Location", a)

    @Test
    fun soloHuggingFacePorHttps() {
        fun permite(url: String) = Destinos.HUGGING_FACE.permite(url.toHttpUrl())
        listOf(
            "https://huggingface.co/x", "https://hf.co/x", "https://cas-bridge.xethub.hf.co/x",
            "https://cdn-lfs-us-1.huggingface.co/x",
        ).forEach { assertTrue(it, permite(it)) }
        listOf(
            "http://huggingface.co/x", "https://huggingface.co:8443/x", "https://huggingface.co.example.com/x",
            "https://malhuggingface.co/x", "https://usuario:clave@huggingface.co/x", "https://example.com/",
            "http://192.168.1.41:8080/", "http://localhost/",
        ).forEach { assertFalse(it, permite(it)) }
    }

    @Test
    fun cerradaNoSaleNada() {
        val cliente = NetGate.cliente(OkHttpClient.Builder(), soloCasa)
        assertThrows(RedCerradaException::class.java) { pedir(cliente) }
        assertEquals(0, casa.requestCount)

        NetGate.abierta = true
        casa.enqueue(MockResponse().setBody("hola"))
        assertEquals("hola", pedir(cliente).use { it.body!!.string() })
    }

    @Test
    fun soloDejaLeerYSinWebSocket() {
        val cliente = NetGate.clienteDescargas(soloCasa)
        assertThrows(RedCerradaException::class.java) { pedir(cliente) { post("x".toRequestBody()) } }
        assertThrows(RedCerradaException::class.java) { pedir(cliente) { header("Upgrade", "websocket") } }
        assertEquals(0, casa.requestCount)
    }

    @Test
    fun compruebaCadaRedireccion() {
        casa.enqueue(redirigir("/otro"))
        casa.enqueue(redirigir(ajeno.url("/robo").toString()))
        assertThrows(RedCerradaException::class.java) { pedir(NetGate.clienteDescargas(soloCasa)) }
        assertEquals(2, casa.requestCount)
        assertEquals(0, ajeno.requestCount)
    }

    @Test
    fun laClaveNoPasaAOtroServidorYSeConservaLaCadena() {
        casa.enqueue(redirigir("/otro").setHeader("x-linked-size", "7"))
        casa.enqueue(redirigir(ajeno.url("/cdn").toString()))
        ajeno.enqueue(MockResponse().setBody("modelo"))

        pedir(NetGate.clienteDescargas(los2)) {
            header("Authorization", "Bearer x")
            header("Range", "bytes=3-")
        }.use {
            assertEquals("modelo", it.body!!.string())
            assertEquals("/cdn", it.request.url.encodedPath)
            assertEquals("7", it.priorResponse!!.priorResponse!!.header("x-linked-size"))
        }

        assertEquals("Bearer x", casa.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer x", casa.takeRequest().getHeader("Authorization"))
        val final = ajeno.takeRequest()
        assertNull(final.getHeader("Authorization"))
        assertEquals("bytes=3-", final.getHeader("Range"))
    }

    @Test
    fun unBucleDeRedireccionesTermina() {
        repeat(10) { casa.enqueue(redirigir("/modelo")) }
        assertThrows(IOException::class.java) { pedir(NetGate.clienteDescargas(soloCasa)) }
        assertEquals(6, casa.requestCount)
    }

    @Test
    fun laPuertaDeUrlCierraYNoSigueRedirecciones() {
        val puerta = PuertaUrl("http", URL("http://localhost/"), soloCasa)
        fun url(direccion: String) = URL(null, direccion, puerta)
        val direccion = casa.url("/voz").toString()

        assertThrows(RedCerradaException::class.java) { url(direccion).openConnection() }
        NetGate.abierta = true
        assertThrows(RedCerradaException::class.java) { url(ajeno.url("/").toString()).openConnection() }

        casa.enqueue(redirigir(ajeno.url("/robo").toString()))
        val conexion = url(direccion).openConnection() as HttpURLConnection
        assertEquals(302, conexion.responseCode)
        assertEquals(0, ajeno.requestCount)
        // La dirección siguiente hereda la puerta.
        assertThrows(RedCerradaException::class.java) {
            URL(url(direccion), conexion.getHeaderField("Location")).openConnection()
        }
    }
}
