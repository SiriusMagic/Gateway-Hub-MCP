package com.zirakusa.gatewayhub.servidor

import android.content.Context
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.FakeKeystore
import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.Tramas
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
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

/** Lo que Arka guarda y dice. El servidor de verdad y los ataques se prueban en `servidor/`, con este mismo [com.zirakusa.telefonoservidor.cliente.Llamada]. */
@RunWith(RobolectricTestRunner::class)
class TelefonoServidorTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val otro = Otro("a")
    private var hayWifi = true
    private val redes = DeMentira()
    private val enlaces = Enlaces(redes, ocioMs = 300, esperaMs = 1500)
    private val servidor by lazy { TelefonoServidor(context, redes, enlaces) }
    private val red = RedDirecta.de("DIRECT-xy-Arka123456", "clave-de-la-red-9")!!

    /** Android: una red de casa y las directas que se le pidan. */
    private inner class DeMentira : Redes {
        override var directo = true
        val pedidas = CopyOnWriteArrayList<RedDirecta>(); val sueltas = AtomicInteger(); val porCasa = AtomicInteger()
        /** Lo que hace Android con la petición; null: la red aparece. */
        @Volatile var responde: ((Redes.Oye) -> Unit)? = null
        @Volatile var oye: Redes.Oye? = null
        override fun casa() = if (hayWifi) Desvio.also { porCasa.incrementAndGet() } else null
        override fun pide(red: RedDirecta, oye: Redes.Oye): AutoCloseable {
            pedidas += red; this.oye = oye
            responde?.invoke(oye) ?: oye.lista(Desvio)
            val una = AtomicBoolean()
            return AutoCloseable { if (una.compareAndSet(false, true)) sueltas.incrementAndGet() }
        }
        fun todasSueltas() { val fin = System.nanoTime() + 5_000_000_000; while (sueltas.get() != pedidas.size) { if (System.nanoTime() > fin) throw AssertionError("quedó una red sin soltar"); Thread.sleep(10) } }
    }


    @Before fun nuevo() { FakeKeystore.install() }
    @After fun fin() { otro.close(); FakeKeystore.remove() }

    private fun <T> espera(hacer: ((Result<T>) -> Unit) -> Unit): Result<T> = CompletableFuture<Result<T>>().also { f -> hacer(f::complete) }.get(20, TimeUnit.SECONDS)
    private fun empareja(codigo: String = otro.codigo()) = espera<EstadoDelServidor> { servidor.emparejar(codigo, {}, it) }
    private fun motivo(r: Result<*>) = r.exceptionOrNull()?.let(TelefonoServidor::motivo)
    private fun genera(oye: (Int, JSONObject) -> Unit = { _, _ -> }) = espera<String> { servidor.generar("""{"messages":[{"role":"user","content":"hola"}]}""", oye, it) }

    @Test fun emparejaUsaYOlvida() {
        assertFalse(servidor.estado().emparejado)
        assertEquals("NO_EMPAREJADO", motivo(genera())); assertEquals(0, otro.visto.size)
        assertEquals(EstadoDelServidor(true, "El viejo", "Mentira 1B", 4096), empareja().getOrThrow())
        val trozos = CopyOnWriteArrayList<String>()
        val fin = genera { tipo, d -> if (tipo == Tramas.TROZO) trozos += d.getString("c") }
        assertEquals("hola mundo", JSONObject(fin.getOrThrow()).getString("content")); assertEquals(listOf("hola ", "mundo"), trozos)
        // Otra instancia, como al abrir Arka de nuevo.
        assertEquals("El viejo", TelefonoServidor(context, redes).estado().nombre)
        // El token no queda a la vista en ningún ajuste.
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        assertTrue(dir.walk().filter(File::isFile).none { otro.token in it.readText() })
        servidor.olvidar()
        assertFalse(servidor.estado().emparejado); assertEquals("NO_EMPAREJADO", motivo(genera()))
    }

    @Test fun borrarTodasLasCredencialesLoBorra() {
        empareja().getOrThrow()
        CredentialWipe.now(context)
        assertFalse(servidor.estado().emparejado)
    }

    /** El router le dio otra dirección: se escanea otra vez y no hay que tocar nada en el otro teléfono. */
    @Test fun cambiaDeDireccionSinVolverAEmparejar() {
        empareja().getOrThrow()
        otro.visto.clear()
        assertTrue(empareja(otro.codigo("192.168.1.99")).isSuccess)
        assertEquals(listOf(Tramas.ENTRAR), otro.visto)
        assertTrue(genera().isSuccess); assertEquals("192.168.1.99", Desvio.ultima)
        // Si allí lo quitaron, se empareja como si fuera nuevo.
        otro.conoce = false; otro.visto.clear()
        assertTrue(empareja().isSuccess); assertEquals(listOf(Tramas.ENTRAR, Tramas.EMPAREJAR, Tramas.ENTRAR), otro.visto)
    }

    @Test fun otraHuellaNoRecibeNada() {
        empareja().getOrThrow()
        Otro("b").use { falso ->
            Desvio.a = falso.puerto
            try { assertEquals("HUELLA", motivo(genera())); assertEquals(emptyList<Int>(), falso.visto) } finally { Desvio.a = 0 }
        }
        // Y lo guardado sigue igual.
        assertTrue(servidor.estado().emparejado)
    }

    @Test fun codigosQueNoValen() {
        for ((c, por) in listOf("hola" to "NO_ES", "https://x.y" to "NO_ES", otro.codigo().replace("arkaservidor:1", "arkaservidor:2") to "OTRA_VERSION", otro.codigo().replace("m=w", "m=d") to "NO_ES",
            otro.codigo("8.8.8.8") to "NO_ES_DE_CASA", otro.codigo("casa.example") to "NO_ES_DE_CASA")) assertEquals(c, por, motivo(empareja(c)))
        assertEquals(0, otro.visto.size)
        hayWifi = false
        assertEquals("SIN_WIFI", motivo(empareja()))
    }

    // ——— directo, sin router ———

    private fun directo() = otro.codigo("192.168.49.1", red)

    @Test fun porLaRedDirecta() {
        hayWifi = false
        assertEquals(EstadoDelServidor(true, "El viejo", "Mentira 1B", 4096, true), empareja(directo()).getOrThrow())
        assertTrue(genera().isSuccess); assertEquals("192.168.49.1", Desvio.ultima)
        // Una sola petición para todo, y se suelta al rato sin uso.
        assertEquals(listOf(red), redes.pedidas.toList()); assertEquals(0, redes.sueltas.get())
        redes.todasSueltas()
        // Después se vuelve a pedir sin escanear nada; también en otro arranque de Arka.
        assertTrue(genera().isSuccess); assertEquals(2, redes.pedidas.size)
        val nuevo = Enlaces(redes, 50); val otra = TelefonoServidor(context, redes, nuevo)
        assertTrue(otra.mirar().directo); assertEquals(red, redes.pedidas.last())
        redes.todasSueltas()
        // Ni el token ni la clave de la red quedan a la vista.
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        assertTrue(dir.walk().filter(File::isFile).none { f -> f.readText().let { otro.token in it || red.clave in it } })
        assertFalse(red.clave in servidor.estado().toString())
    }

    /** De casa a directo y de vuelta, sin tocar nada en el otro teléfono y sin mezclar las redes. */
    @Test fun cambiaDeModoSinVolverAEmparejar() {
        empareja().getOrThrow(); assertEquals(0, redes.pedidas.size)
        otro.visto.clear(); val casa = redes.porCasa.get()
        assertTrue(empareja(directo()).getOrThrow().directo)
        assertEquals(listOf(Tramas.ENTRAR), otro.visto); assertEquals("en directo no se usa la de casa", casa, redes.porCasa.get())
        // Allí quitaron un teléfono y la red cambió de clave: se escanea y ya.
        val otraClave = RedDirecta.de(red.nombre, "otra-clave-1234")!!
        assertTrue(empareja(otro.codigo("192.168.49.1", otraClave)).isSuccess); assertEquals(otraClave, redes.pedidas.last())
        servidor.soltar(); assertTrue(genera().isSuccess); assertEquals(otraClave, redes.pedidas.last())
        assertFalse(empareja().getOrThrow().directo)
        assertFalse(Tramas.EMPAREJAR in otro.visto)
        val pedidas = redes.pedidas.size
        assertTrue(genera().isSuccess); assertEquals("192.168.1.41", Desvio.ultima); assertEquals(pedidas, redes.pedidas.size)
        assertEquals("de vuelta en casa, soltada", pedidas, redes.sueltas.get())
    }

    /** Se dijo que no, no aparece, o Android ni contesta: se dice, y lo que había sigue igual. */
    @Test fun siNoSeEntraEnLaRed() {
        empareja().getOrThrow()
        for (f in listOf<(Redes.Oye) -> Unit>({ it.perdida() }, { o -> Thread { Thread.sleep(50); o.perdida() }.start() }, {}, { throw SecurityException("clave-de-la-red-9") })) {
            redes.responde = f
            val r = empareja(directo())
            assertEquals("RED_DIRECTA", motivo(r)); assertFalse(red.clave in r.exceptionOrNull().toString())
        }
        // La última ni llegó a pedirse.
        assertEquals(redes.pedidas.size - 1, redes.sueltas.get())
        assertFalse(servidor.estado().directo); assertTrue(genera().isSuccess)
        // Android 8 y 9.
        redes.directo = false; val antes = redes.pedidas.size
        assertEquals("SIN_DIRECTO", motivo(empareja(directo()))); assertEquals(antes, redes.pedidas.size)
        assertTrue(genera().isSuccess)
    }

    @Test fun laRedSePierdeAMediaRespuestaYVuelve() {
        empareja(directo()).getOrThrow()
        otro.lento = true
        val empezo = CountDownLatch(1); val f = CompletableFuture<Result<String>>()
        servidor.generar("{}", { t, _ -> if (t == Tramas.TROZO) empezo.countDown() }, f::complete)
        assertTrue(empezo.await(10, TimeUnit.SECONDS))
        redes.oye!!.perdida()
        // En el acto, sin esperar al silencio.
        assertEquals("SE_CORTO", motivo(f.get(2, TimeUnit.SECONDS))); redes.todasSueltas()
        otro.lento = false
        assertTrue(genera().isSuccess); assertEquals(2, redes.pedidas.size)
        servidor.soltar(); redes.todasSueltas()
    }

    /** «Detener» mientras Android todavía pregunta. */
    @Test fun cortarMientrasSeEntra() {
        empareja(directo()).getOrThrow(); servidor.soltar()
        val pidiendo = CountDownLatch(1); redes.responde = { pidiendo.countDown() }
        val f = CompletableFuture<Result<String>>()
        servidor.generar("{}", { _, _ -> }, f::complete)
        assertTrue(pidiendo.await(5, TimeUnit.SECONDS)); servidor.cortar()
        assertEquals("CUT", motivo(f.get(1, TimeUnit.SECONDS))); redes.todasSueltas()
        // Cortar una respuesta no suelta la red; olvidar, sí, y borra su clave.
        redes.responde = null; assertTrue(genera().isSuccess); val sueltas = redes.sueltas.get()
        servidor.cortar(); assertEquals(sueltas, redes.sueltas.get())
        servidor.olvidar(); redes.todasSueltas()
        assertFalse(com.zirakusa.gatewayhub.data.KeystoreSecret(context, "telefono_servidor_red").present); assertFalse(servidor.estado().directo)
    }

    /** Sin la clave no se prueba otra red ni la de casa. */
    @Test fun sinLaClaveNoSeCambiaDeRed() {
        empareja(directo()).getOrThrow(); servidor.soltar()
        com.zirakusa.gatewayhub.data.KeystoreSecret(context, "telefono_servidor_red").clear()
        val casa = redes.porCasa.get()
        assertEquals("DIRECCION", motivo(genera())); assertEquals(casa, redes.porCasa.get()); assertEquals(1, redes.pedidas.size)
        assertTrue(empareja(directo()).isSuccess); assertTrue(genera().isSuccess)
    }

    /** Muchos a la vez, cayendo y volviendo: ninguna red se queda pedida. */
    @Test fun laRedSeSueltaSiempre() {
        val e = Enlaces(redes, ocioMs = 5, esperaMs = 500); val azar = java.util.Random(4)
        redes.responde = { o -> when (azar.nextInt(4)) { 0 -> o.perdida(); 1 -> Thread { Thread.sleep(3); o.lista(Desvio) }.start(); else -> o.lista(Desvio) } }
        val hilos = List(6) { n -> Thread { repeat(60) { i ->
            runCatching { e.con(red, { i % 7 != 0 }) { _, alCaer -> alCaer {}; Thread.sleep((i % 4).toLong()); if (i % 5 == 0) redes.oye?.perdida() } }
            if (n == 0 && i % 9 == 0) e.corta(); if (n == 1 && i % 11 == 0) e.suelta()
        } }.apply { start() } }
        hilos.forEach(Thread::join)
        redes.todasSueltas()
    }

    @Test fun cortarLoCorta() {
        empareja().getOrThrow()
        otro.lento = true
        val empezo = CountDownLatch(1); val f = CompletableFuture<Result<String>>()
        servidor.generar("{}", { t, _ -> if (t == Tramas.TROZO) empezo.countDown() }, f::complete)
        assertTrue(empezo.await(10, TimeUnit.SECONDS))
        servidor.cortar()
        assertEquals("CUT", motivo(f.get(5, TimeUnit.SECONDS)))
        otro.lento = false
        assertTrue(genera().isSuccess)
    }

    /** Lo que se guarda del otro teléfono es texto ajeno. */
    @Test fun elNombreVieneLimpio() {
        otro.nombre = "Malo\u202e\n<b>" + "x".repeat(200)
        val e = empareja().getOrThrow()
        assertTrue(e.nombre, e.nombre.length <= 40 && e.nombre.none { it.isISOControl() || it == '\u202e' })
    }

    /** Las dos copias de lo que hablan son la misma. */
    @Test fun laCopiaEsIgual() {
        for (f in listOf("Tramas.kt", "CodigoDeEmparejar.kt")) assertEquals(File("../../../servidor/app/src/main/java/com/zirakusa/telefonoservidor/$f").readText(), File("src/main/java/com/zirakusa/telefonoservidor/$f").readText())
    }

    /** Una dirección de casa que en realidad es este equipo. */
    private object Desvio : SocketFactory() {
        @Volatile var a = 0; @Volatile var ultima: String? = null
        override fun createSocket(): Socket = object : Socket() {
            override fun connect(d: SocketAddress, ms: Int) { d as InetSocketAddress; ultima = d.address.hostAddress; super.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), if (a != 0) a else d.port), ms) }
        }
        override fun createSocket(h: String?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: String?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
    }

    /** El otro teléfono, de mentira: habla el protocolo y nada más. */
    private class Otro(nombre: String) : AutoCloseable {
        val token: String = B64.escribe(ByteArray(32) { (it * 3 + nombre[0].code).toByte() })
        val visto = CopyOnWriteArrayList<Int>()
        @Volatile var conoce = true; @Volatile var lento = false; @Volatile var nombre = "El viejo"
        private val ks: KeyStore
        private val oye = ServerSocket(0, 20, InetAddress.getLoopbackAddress())
        val puerto get() = oye.localPort

        init {
            val f = File.createTempFile("otro", ".p12").apply { delete() }
            val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "a", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=$nombre",
                "-storetype", "PKCS12", "-keystore", f.path, "-storepass", "prueba").redirectErrorStream(true).start()
            val dijo = p.inputStream.bufferedReader().readText(); check(p.waitFor() == 0) { dijo }
            ks = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "prueba".toCharArray()) } }
            f.delete()
            val tls = SSLContext.getInstance("TLS").apply { init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "prueba".toCharArray()) }.keyManagers, null, null) }
            Thread {
                while (!oye.isClosed) runCatching { val s = oye.accept(); Thread { runCatching { atiende(tls.socketFactory.createSocket(s, null, 0, true) as SSLSocket) }; runCatching { s.close() } }.start() }
            }.apply { isDaemon = true }.start()
        }

        fun codigo(ip: String = "192.168.1.41", red: RedDirecta? = null) = CodigoDeEmparejar(ip, puerto, MessageDigest.getInstance("SHA-256").digest(ks.getCertificate("a").encoded), ByteArray(16) { 7 }, red).escrito()

        private fun atiende(s: SSLSocket) {
            s.useClientMode = false; s.startHandshake()
            val e = DataInputStream(s.inputStream)
            fun di(tipo: Int, j: JSONObject) = Tramas.escribe(s.outputStream, tipo, j.toString().toByteArray())
            val t = Tramas.lee(e, Tramas.MAX_PRIMERA) ?: return
            visto += t.tipo
            val j = JSONObject(String(t.datos))
            if (t.tipo == Tramas.EMPAREJAR) { conoce = true; di(Tramas.ESPERA, JSONObject()); return di(Tramas.EMPAREJADO, JSONObject().put("token", token).put("nombre", nombre)) }
            if (!conoce || j.getString("token") != token) return di(Tramas.ERROR, JSONObject().put("motivo", "NO_EMPAREJADO"))
            di(Tramas.ESTADO, JSONObject().put("nombre", nombre).put("modelo", "Mentira 1B").put("contexto", 4096))
            Tramas.lee(e, Tramas.MAX_PETICION) ?: return
            di(Tramas.TROZO, JSONObject().put("c", "hola "))
            if (lento) { Thread.sleep(3000); return }
            di(Tramas.TROZO, JSONObject().put("c", "mundo"))
            di(Tramas.FIN, JSONObject().put("content", "hola mundo").put("motivo", "fin"))
        }
        override fun close() = oye.close()
    }
}
