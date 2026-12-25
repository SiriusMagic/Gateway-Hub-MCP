package com.zirakusa.gatewayhub.servidor

import android.content.Context
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.FakeKeystore
import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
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
    private val servidor by lazy { TelefonoServidor(context) { if (hayWifi) Desvio else null } }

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
        assertEquals("El viejo", TelefonoServidor(context) { Desvio }.estado().nombre)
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
        for ((c, por) in listOf("hola" to "NO_ES", "https://x.y" to "NO_ES", otro.codigo().replace("arkaservidor:1", "arkaservidor:2") to "OTRA_VERSION", otro.codigo().replace("m=w", "m=d") to "WIFI_DIRECT",
            otro.codigo("8.8.8.8") to "NO_ES_DE_CASA", otro.codigo("casa.example") to "NO_ES_DE_CASA")) assertEquals(c, por, motivo(empareja(c)))
        assertEquals(0, otro.visto.size)
        hayWifi = false
        assertEquals("SIN_WIFI", motivo(empareja()))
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

        fun codigo(ip: String = "192.168.1.41") = CodigoDeEmparejar(ip, puerto, MessageDigest.getInstance("SHA-256").digest(ks.getCertificate("a").encoded), ByteArray(16) { 7 }).toString()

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
