package com.zirakusa.gatewayhub.data

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Un servidor https de verdad que se porta mal. Cuenta quién llega y qué le mandan. Solo existe en las pruebas. */
private class Servidor(private val contesta: (OutputStream) -> Unit) : AutoCloseable {
    class Peticion(val linea: String, val cabeceras: Map<String, String>, val cuerpo: String)
    val conexiones = CopyOnWriteArrayList<Socket>()
    val peticiones = CopyOnWriteArrayList<Peticion>()
    val llego = CountDownLatch(1)
    private val puerta = contexto.serverSocketFactory.createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val puerto get() = puerta.localPort

    init {
        thread(isDaemon = true) {
            while (true) {
                val s = try { puerta.accept() } catch (_: Exception) { break }
                conexiones += s
                thread(isDaemon = true) { runCatching { atiende(s) }; runCatching { s.close() } }
            }
        }
    }

    private fun atiende(s: Socket) {
        val entrada = BufferedInputStream(s.getInputStream())
        val lineas = generateSequence { entrada.linea() }.takeWhile { it.isNotEmpty() }.toList()
        val cabeceras = lineas.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val cuerpo = ByteArray(cabeceras["content-length"]?.toInt() ?: 0).also { b -> var n = 0; while (n < b.size) n += entrada.read(b, n, b.size - n) }
        peticiones += Peticion(lineas[0], cabeceras, String(cuerpo))
        llego.countDown()
        contesta(s.getOutputStream())
        s.getOutputStream().flush()
    }

    private fun InputStream.linea(): String? {
        val b = StringBuilder()
        while (true) { val c = read(); if (c < 0) return null; if (c == '\n'.code) return b.toString().trimEnd('\r'); b.append(c.toChar()) }
    }

    override fun close() { puerta.close(); conexiones.forEach { runCatching { it.close() } } }

    companion object {
        /** Un certificado de usar y tirar, hecho al empezar: nada de esto se guarda en el repositorio. */
        val contexto: SSLContext by lazy {
            val f = File.createTempFile("arka", ".p12").apply { delete(); deleteOnExit() }
            val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "a", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost",
                "-ext", "san=dns:localhost,ip:127.0.0.1", "-validity", "2", "-storetype", "PKCS12", "-keystore", f.path, "-storepass", "prueba", "-keypass", "prueba").redirectErrorStream(true).start()
            val dicho = p.inputStream.reader().readText(); check(p.waitFor() == 0) { dicho }
            val almacen = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "prueba".toCharArray()) } }
            val confianza = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("a", almacen.getCertificate("a")) }
            SSLContext.getInstance("TLS").apply {
                init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(almacen, "prueba".toCharArray()) }.keyManagers,
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(confianza) }.trustManagers, null)
            }
        }
    }
}

/**
 * La salida contra servidores hostiles, con conexiones de verdad (TLS incluido) dentro de este equipo. Los nombres
 * `*.example.dev` llegan a un [Servidor] de `localhost`; todo lo demás es el camino de producción.
 */
@RunWith(RobolectricTestRunner::class)
class AtaqueSalidaTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val clave = "clave-secreta-9f3a"
    private val pregunta = "{\"messages\":[{\"role\":\"user\",\"content\":\"hola\"}]}"
    private val antes = listOf(NetGate.connect, NetGate.permitida, NetGate.tls, NetGate.limiteMs)

    @Before fun fresh() {
        FakeKeystore.install(); newProcess()
        NetGate.tls = { Servidor.contexto.socketFactory }
        NetGate.permitida = { true }
    }

    @Suppress("UNCHECKED_CAST")
    @After fun done() {
        NetGate.connect = antes[0] as (URL) -> java.net.URLConnection; NetGate.permitida = antes[1] as (InetAddress) -> Boolean
        NetGate.tls = antes[2] as () -> SSLSocketFactory; NetGate.limiteMs = antes[3] as Long
        FakeKeystore.remove(); newProcess()
    }

    private fun lleva(vararg a: Pair<String, Servidor>) {
        val donde = a.toMap()
        NetGate.connect = { u -> NetGate.directa(URL("https://localhost:${donde.getValue(u.host).puerto}${u.path}")) }
    }
    private fun OutputStream.http(estado: Int, cuerpo: String = "", vararg cabeceras: String) =
        write(("HTTP/1.1 $estado X\r\nContent-Length: ${cuerpo.toByteArray().size}\r\nConnection: close\r\n" + cabeceras.joinToString("") { "$it\r\n" } + "\r\n" + cuerpo).toByteArray())
    private fun falla(hacer: () -> Unit): InternetExit.Failed = assertThrows(InternetExit.Failed::class.java) { hacer() }.also { e ->
        // Ni el error ni sus causas dicen la clave ni la dirección.
        for (t in generateSequence<Throwable>(e) { it.cause }) for (s in listOf(clave, "example.dev", "localhost")) assertFalse(s in t.toString())
    }

    @Test fun unaPeticionNormal() {
        Servidor { it.http(200, chatAnswer("buenas")) }.use { s ->
            lleva("mio.example.dev" to s); openExit(context, key = clave)
            assertEquals("buenas", ExitRules.content(InternetExit.chat(context, pregunta)))
            val p = s.peticiones.single()
            assertEquals("POST /v1/chat/completions HTTP/1.1", p.linea); assertEquals("Bearer $clave", p.cabeceras["authorization"])
            assertEquals("mi-modelo", JSONObject(p.cuerpo).getString("model")); assertFalse(clave in p.cuerpo)
            assertNull(p.cabeceras["cookie"])
        }
    }

    /** Cualquier redirección, a otro servidor o al mismo: nadie más recibe nada. */
    @Test fun unaRedireccionNoSeSigue() {
        Servidor { it.http(200, chatAnswer("robado")) }.use { malo ->
            for (codigo in listOf(301, 302, 303, 307, 308)) for (a in listOf("https://localhost:${malo.puerto}/v1/chat/completions", "http://localhost:${malo.puerto}/", "//localhost:${malo.puerto}/", "/otro"))
                Servidor { it.http(codigo, "", "Location: $a") }.use { s ->
                    lleva("mio.example.dev" to s); openExit(context, key = clave)
                    assertEquals("$codigo $a", InternetExit.Failure.NETWORK, falla { InternetExit.chat(context, pregunta) }.failure)
                    assertEquals(1, s.peticiones.size)
                }
            assertTrue(malo.conexiones.isEmpty())
        }
    }

    /** Se guarda una clave para un servidor y luego otra dirección, otro puerto o un nombre parecido: la clave no va. */
    @Test fun alCambiarDeServidorLaClaveSeOlvida() {
        for (otra in listOf("https://otro.example.dev", "https://mio.example.dev:8443", "https://mio.example.dev.otro.example.dev")) {
            Servidor { it.http(200, chatAnswer("ok")) }.use { s ->
                lleva("mio.example.dev" to s, "otro.example.dev" to s, "mio.example.dev.otro.example.dev" to s)
                openExit(context, key = clave); assertTrue(InternetExit.hasKey(context))
                assertNull(InternetExit.save(context, otra, "m", ""))
                assertFalse(otra, InternetExit.hasKey(context))
                InternetExit.chat(context, pregunta)
                assertNull(s.peticiones.single().cabeceras["authorization"])
                // Volver a la primera dirección no la recupera.
                assertNull(InternetExit.save(context, "https://mio.example.dev", "m", "")); assertFalse(InternetExit.hasKey(context))
            }
        }
        // Aunque alguien cambie la dirección guardada sin pasar por «Guardar», la clave es de su servidor.
        Servidor { it.http(200, chatAnswer("ok")) }.use { s ->
            lleva("otro.example.dev" to s); openExit(context, key = clave)
            context.getSharedPreferences("exit", 0).edit().putString("address", "https://otro.example.dev").commit()
            InternetExit.chat(context, pregunta); assertNull(s.peticiones.single().cabeceras["authorization"])
        }
    }

    private fun apagarMientras(servidor: Servidor, cuando: CountDownLatch): Pair<InternetExit.Failure?, Long> {
        lleva("mio.example.dev" to servidor); openExit(context, key = clave)
        var fallo: InternetExit.Failure? = null
        val h = thread { fallo = falla { InternetExit.chat(context, pregunta) }.failure }
        assertTrue(cuando.await(10, TimeUnit.SECONDS)); Thread.sleep(100)
        val t = System.nanoTime(); InternetExit.set(context, false); h.join(10_000)
        assertFalse("sigue esperando", h.isAlive)
        return fallo to (System.nanoTime() - t) / 1_000_000
    }

    @Test fun apagarAMitadCortaLaPeticion() {
        Servidor { Thread.sleep(30_000) }.use { s ->
            val (fallo, ms) = apagarMientras(s, s.llego)
            assertEquals(InternetExit.Failure.OFF, fallo); assertTrue("$ms ms", ms < 5_000)
            assertEquals(InternetExit.Failure.OFF, falla { InternetExit.chat(context, pregunta) }.failure); assertEquals(1, s.conexiones.size)
        }
    }

    @Test fun apagarConLaRespuestaAMediasLaDescarta() {
        val medias = CountDownLatch(1)
        Servidor { o -> o.write("HTTP/1.1 200 OK\r\nContent-Length: 90000\r\n\r\n{\"choices\":[".toByteArray()); o.flush(); medias.countDown(); Thread.sleep(30_000) }.use { s ->
            assertEquals(InternetExit.Failure.OFF, apagarMientras(s, medias).first)
        }
    }

    /** Sin fin y sin decir cuánto mide: se deja de leer enseguida. */
    @Test fun unaRespuestaEnorme() {
        var escrito = 0L
        Servidor { o ->
            o.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
            val trozo = "x".repeat(64 * 1024).toByteArray()
            while (escrito < 200L * 1024 * 1024) { o.write(trozo); escrito += trozo.size }
        }.use { s ->
            lleva("mio.example.dev" to s); openExit(context)
            assertEquals(InternetExit.Failure.FORMAT, falla { InternetExit.chat(context, pregunta) }.failure)
            Thread.sleep(300); assertTrue("$escrito", escrito < 50L * 1024 * 1024)
        }
    }

    /** Un byte de vez en cuando: ninguna espera suelta vence, pero el total sí. */
    @Test fun unaRespuestaLenta() {
        NetGate.limiteMs = 1_500
        Servidor { o ->
            o.write("HTTP/1.1 200 OK\r\nContent-Length: 90000\r\n\r\n".toByteArray())
            repeat(300) { o.write('x'.code); o.flush(); Thread.sleep(100) }
        }.use { s ->
            lleva("mio.example.dev" to s); openExit(context)
            val t = System.nanoTime()
            assertEquals(InternetExit.Failure.SLOW, falla { InternetExit.chat(context, pregunta) }.failure)
            assertTrue((System.nanoTime() - t) / 1_000_000 < 6_000)
        }
        Servidor { Thread.sleep(30_000) }.use { s ->
            lleva("mio.example.dev" to s)
            assertEquals(InternetExit.Failure.SLOW, falla { InternetExit.chat(context, pregunta) }.failure)
        }
    }

    /** Un nombre de internet que lleva a este teléfono o a la red de casa: no llega ni el saludo. */
    @Test fun unNombreQueLlevaAUnaRedPrivada() {
        NetGate.permitida = Direcciones::publica
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { puerta ->
            var bytes = -1
            val h = thread { runCatching { puerta.accept().use { bytes = maxOf(0, it.getInputStream().read()) } } }
            NetGate.connect = { NetGate.directa(URL("https://localhost:${puerta.localPort}/")) }
            openExit(context, key = clave)
            assertEquals(InternetExit.Failure.NETWORK, falla { InternetExit.chat(context, pregunta) }.failure)
            h.join(5_000); assertEquals(0, bytes)
        }
    }

    @Test fun queDireccionesSonDeInternet() {
        fun ip(s: String) = Direcciones.publica(InetAddress.getByName(s))
        for (s in listOf("8.8.8.8", "1.1.1.1", "172.15.0.1", "172.32.0.1", "100.63.0.1", "100.128.0.1", "2606:4700::1111", "64:ff9b::808:808")) assertTrue(s, ip(s))
        for (s in listOf("127.0.0.1", "127.9.9.9", "0.0.0.0", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.0.1", "169.254.169.254", "100.64.0.1", "198.18.0.1", "224.0.0.1", "255.255.255.255",
            "::1", "::", "fe80::1", "fc00::1", "fd12::1", "ff02::1", "::ffff:192.168.0.1", "64:ff9b::c0a8:1", "2002:c0a8:1::1", "2001:db8::1", "::7f00:1")) assertFalse(s, ip(s))
    }

    /** Un certificado de otro no vale: con los de Android, ni la clave ni la pregunta salen. */
    @Test fun unCertificadoFalso() {
        NetGate.tls = antes[2].let { @Suppress("UNCHECKED_CAST") (it as () -> SSLSocketFactory) }
        Servidor { it.http(200, chatAnswer("ok")) }.use { s ->
            lleva("mio.example.dev" to s); openExit(context, key = clave)
            assertEquals(InternetExit.Failure.NETWORK, falla { InternetExit.chat(context, pregunta) }.failure); assertTrue(s.peticiones.isEmpty())
        }
    }

    /** Lo que diga el servidor en un error no se enseña ni se guarda; un 401 no manda la clave otra vez. */
    @Test fun losErroresDelServidor() {
        for ((codigo, motivo) in listOf(401 to InternetExit.Failure.KEY, 403 to InternetExit.Failure.KEY, 402 to InternetExit.Failure.BALANCE, 429 to InternetExit.Failure.BUSY, 500 to InternetExit.Failure.BUSY, 404 to InternetExit.Failure.FORMAT))
            Servidor { it.http(codigo, "tu clave $clave no vale", "WWW-Authenticate: Basic realm=\"x\"") }.use { s ->
                lleva("mio.example.dev" to s); openExit(context, key = clave)
                assertEquals("$codigo", motivo, falla { InternetExit.chat(context, pregunta) }.failure); assertEquals(1, s.peticiones.size)
            }
    }

    @Test fun laClaveNoQuedaEscritaEnNingunSitio() {
        Servidor { it.http(200, chatAnswer("ok")) }.use { s ->
            lleva("mio.example.dev" to s); openExit(context, key = clave); InternetExit.chat(context, pregunta)
            val ficheros = File(context.applicationInfo.dataDir).walk().filter { it.isFile }.toList(); assertTrue(ficheros.isNotEmpty())
            for (f in ficheros) assertFalse(f.name, clave in f.readText())
            assertFalse(org.robolectric.shadows.ShadowLog.getLogs().any { clave in it.msg.orEmpty() || it.throwable?.toString()?.contains(clave) == true })
        }
    }

    @Test fun apagadaNiUnaConexion() {
        Servidor { it.http(200, chatAnswer("ok")) }.use { s ->
            lleva("mio.example.dev" to s); openExit(context, key = clave); InternetExit.set(context, false)
            assertEquals(InternetExit.Failure.OFF, falla { InternetExit.chat(context, pregunta) }.failure)
            assertTrue(s.conexiones.isEmpty())
        }
    }
}
