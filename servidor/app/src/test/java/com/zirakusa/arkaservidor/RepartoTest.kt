package com.zirakusa.arkaservidor

import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arkaservidor.motor.FalloDelMotor
import com.zirakusa.arkaservidor.motor.Maquina
import com.zirakusa.arkaservidor.motor.Oyente
import com.zirakusa.arkaservidor.red.Cofre
import com.zirakusa.arkaservidor.red.CodigoDeAyudante
import com.zirakusa.arkaservidor.red.Puente
import com.zirakusa.arkaservidor.red.RedLocal
import com.zirakusa.arkaservidor.red.Sitio
import com.zirakusa.arkaservidor.red.Tubo
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import com.zirakusa.telefonoservidor.cliente.Llamada
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.concurrent.thread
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

/** Dos Arka Servidor enteros, con su puerto, su TLS y su cliente. Lo único de mentira es el motor: el «ayudante» devuelve cada byte más uno. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RepartoTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    private class TuboDeMentira : Tubo {
        private val van = LinkedBlockingQueue<ByteArray>(); private val vienen = LinkedBlockingQueue<ByteArray>()
        private val fin = CountDownLatch(1)
        val cortado get() = fin.count == 0L
        @Volatile var suelto = false; @Volatile var suave = false
        override fun saca(a: ByteArray, ms: Int): Int {
            if (cortado) return -1
            val b = van.poll(minOf(ms, 20).toLong(), TimeUnit.MILLISECONDS) ?: return if (cortado) -1 else 0
            b.copyInto(a); return b.size
        }
        override fun mete(de: ByteArray, cuanto: Int): Boolean { vienen.put(de.copyOf(cuanto)); return !cortado }
        override fun corta() = fin.countDown()
        override fun suelta() { suelto = true }
        override fun ritmo(suave: Boolean, hilos: Int) { this.suave = suave }
        override fun avance() = 5L to 10L
        // El lado del motor.
        fun manda(b: ByteArray) { van.put(b) }
        fun oye(): ByteArray { while (true) { vienen.poll(10, TimeUnit.MILLISECONDS)?.let { return it }; if (cortado) throw FalloDelMotor("AYUDANTE") } }
    }

    private class EnMemoria : Cofre { @Volatile var que: String? = null; override fun lee() = que; override fun guarda(que: String) { this.que = que }; override fun borra() { que = null } }

    /** El código lleva la dirección de la Wi-Fi; aquí las llamadas van a este mismo equipo. */
    private object Desviada : SocketFactory() {
        override fun createSocket() = object : Socket() { override fun connect(a: SocketAddress, ms: Int) = super.connect(InetSocketAddress(Casa.aqui, (a as InetSocketAddress).port), ms) }
        override fun createSocket(h: String?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: String?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
    }

    /** Cada teléfono con sus ajustes y sus archivos. */
    private inner class Telefono(val nombre: String, val papeles: Papeles) {
        val cerebro = CerebroDeMentira()
        val tubos = ArrayList<TuboDeMentira>()
        val cofre = EnMemoria()
        @Volatile var falla: String? = null
        @Volatile var abiertosSolo = 0
        @Volatile var aMedias: CountDownLatch? = null
        private val suyo = object : ContextWrapper(app) {
            override fun getSharedPreferences(n: String, modo: Int): SharedPreferences = app.getSharedPreferences("$nombre-$n", modo)
            override fun getNoBackupFilesDir() = File(app.noBackupFilesDir, nombre).apply { mkdirs() }
            override fun getApplicationContext(): Context = this
        }
        val pesos = File(suyo.noBackupFilesDir, "reparto")
        private val piezas = object : Piezas(suyo) {
            override fun cofre(donde: SharedPreferences) = EnMemoria()
            override fun cofreDelAyudante(donde: SharedPreferences) = cofre
            override fun enchufes(red: RedLocal): SocketFactory? = Desviada
            override fun identidad() = papeles.clave to papeles.certificado
            override fun puerta(s: Sitio): Pair<InetAddress, (InetAddress) -> Boolean> = Casa.aqui to { it.isLoopbackAddress }
            override fun tubo() = TuboDeMentira().also { tubos += it }
            override fun ayuda(tubo: Tubo, hilos: Int, tope: Long, carpeta: File) {
                carpeta.resolve("0123456789abcdef").writeText("pesos")
                val t = tubo as TuboDeMentira
                try { while (true) t.manda(t.oye().map { (it + 1).toByte() }.toByteArray()) } catch (_: FalloDelMotor) {}
            }
            override fun motor(ruta: String, contexto: Int, hilos: Int) = maquina(contexto) {}.also { abiertosSolo++ }
            override fun repartido(ruta: String, contexto: Int, hilos: Int, tubo: Tubo, prestado: Long, aqui: Long): Maquina {
                falla?.let { throw FalloDelMotor(it) }
                val t = tubo as TuboDeMentira
                fun vuelta(b: ByteArray) { t.manda(b); var n = 0; while (n < b.size) { val r = t.oye(); r.forEachIndexed { i, x -> assertEquals((b[n + i] + 1).toByte(), x) }; n += r.size } }
                repeat(20) { vuelta(ByteArray(Puente.TROZO) { it.toByte() }) }
                aMedias?.let { it.countDown(); while (true) vuelta(byteArrayOf(1)) }
                return maquina(contexto) { vuelta(byteArrayOf(7)) }
            }
            private fun maquina(c: Int, paso: () -> Unit) = object : Maquina {
                override val contexto = c
                override fun generar(quien: String, peticion: ByteArray, oyente: Oyente) = cerebro.generar(quien, peticion, object : Oyente by oyente { override fun trozo(nuevo: ByteArray) { paso(); oyente.trozo(nuevo) } })
                override fun parar() = cerebro.parar()
                override fun ritmo(suave: Boolean) = Unit
                override fun soltar() = parar()
            }
        }
        init { File(suyo.noBackupFilesDir, "modelos").apply { mkdirs() }.resolve("propio.gguf").writeText("GGUF") }
        val s = Servidor(suyo, piezas)
        val e get() = s.mira().value

        fun fase(f: Fase) = try { Casa.hasta("$nombre $f", 8000) { e.fase == f } } catch (x: AssertionError) { throw AssertionError("${x.message}, y está ${e.fase} ${e.aviso}") }
        fun empieza() { val antes = redes().size; s.enciende(); wifi(antes) }
        fun enciende(luego: Fase = Fase.ENCENDIDO) { empieza(); fase(luego) }
        fun codigo(): String { s.ensena(); return e.codigo }
        fun deja(si: Boolean = true) { Casa.hasta("$nombre pregunta") { e.pregunta != null }; e.pregunta!!.contesta(si) }
        fun apaga() { s.apaga(); fase(Fase.APAGADO) }
    }

    private val cm = app.getSystemService(ConnectivityManager::class.java)
    private fun redes() = shadowOf(cm).networkCallbacks.filterIsInstance<RedLocal>()
    private fun wifi(antes: Int) {
        Casa.hasta("mira la Wi-Fi") { redes().size > antes }
        val l = LinkProperties().apply { setLinkAddresses(listOf(LinkAddress::class.java.getConstructor(InetAddress::class.java, Int::class.javaPrimitiveType).newInstance(InetAddress.getByName("192.168.1.7"), 24))) }
        redes().forEach { it.onLinkPropertiesChanged(ShadowNetwork.newInstance(7), l) }
    }

    @Before fun deCasaTambien() { Casa.aqui; Llamada.permitida = { it.isLoopbackAddress || Tramas.deCasa(it) } }
    private val viejo = Telefono("viejo", Papeles.buenos); private val nuevo = Telefono("nuevo", Papeles.otros)
    @After fun fin() { Llamada.permitida = { it.isLoopbackAddress }; for (t in listOf(nuevo, viejo)) { t.apaga(); Casa.hasta("todos los enlaces se sueltan") { t.tubos.all { it.suelto && it.cortado } } }; assertTrue(redes().isEmpty()) }

    private fun pon(codigo: String) { val antes = redes().size; nuevo.s.ponAyudante(codigo); if (nuevo.e.buscando != Buscando.NO) runCatching { wifi(antes) } }
    private fun listos() {
        viejo.s.papel(Papel.AYUDANTE); viejo.enciende()
        pon(viejo.codigo())
        Casa.hasta("falta tocar allí") { nuevo.e.buscando == Buscando.PREGUNTA }
        viejo.deja(); Casa.hasta("emparejado, ${nuevo.e.falloDeAyudante}") { nuevo.e.buscando == Buscando.NO && nuevo.e.reparte }
    }
    private fun arka(t: Telefono): Pair<Destino, String> {
        val c = CodigoDeEmparejar.lee(t.codigo()); val a = Destino("127.0.0.1", c.puerto, c.huella)
        val r = CompletableFuture<String>()
        thread { r.complete(Casa.llama().emparejar(CodigoDeEmparejar("127.0.0.1", c.puerto, c.huella, c.codigo), "Arka") {}.first) }
        t.deja(); return a to r.get(5, TimeUnit.SECONDS)
    }

    @Test fun repartirDePrincipioAFin() {
        listos(); assertTrue(nuevo.e.ayudante.isNotEmpty())
        nuevo.enciende(); assertTrue(nuevo.e.repartido); assertEquals(0, nuevo.abiertosSolo)
        Casa.hasta("el ayudante dice a quién ayuda") { viejo.e.ayudaA.isNotEmpty() && viejo.e.contesta }
        val (a, token) = arka(nuevo)
        assertEquals("hola hola hola hola hola ", Casa.llama().generar(a, token, Casa.pide()) { _, _ -> }.getString("content"))
        Casa.hasta("se mide la red", 8000) { nuevo.e.retraso in 0..5000 }
        // Se apaga el principal: el ayudante queda libre, con lo guardado, y se puede volver.
        nuevo.apaga(); Casa.hasta("libre") { !viejo.e.contesta && viejo.e.ayudaA.isEmpty() }
        assertEquals(5L, viejo.e.guardado)
        viejo.s.borraPesos(); assertEquals("encendido no se borra", 5L, viejo.e.guardado)
        nuevo.enciende(); assertTrue(nuevo.e.repartido); nuevo.apaga(); viejo.apaga()
        viejo.s.borraPesos(); assertEquals(0L, viejo.e.guardado); assertEquals(0, viejo.pesos.listFiles()!!.size)
    }

    private fun memoria(b: Long) = shadowOf(app.getSystemService(ActivityManager::class.java)).setMemoryInfo(ActivityManager.MemoryInfo().apply { totalMem = b; availMem = b })

    @Test fun elAyudanteSeVaAMediaRespuestaYElModeloCabe() {
        memoria(8L shl 30); val (a, token) = seVaAMediaRespuesta()
        // Este modelo cabe solo: se sigue aquí, y se dice.
        Casa.hasta("sigue solo") { nuevo.e.aviso == Aviso.AYUDANTE_SOLO }
        assertEquals(Fase.ENCENDIDO, nuevo.e.fase); assertFalse(nuevo.e.repartido); assertEquals(1, nuevo.abiertosSolo)
        nuevo.cerebro.palabras = 2; nuevo.cerebro.pausaMs = 0
        assertEquals("hola hola ", Casa.llama().generar(a, token, Casa.pide()) { _, _ -> }.getString("content"))
    }

    @Test fun elAyudanteSeVaAMediaRespuestaYElModeloNoCabe() {
        memoria(400L shl 20); val (a, token) = seVaAMediaRespuesta()
        nuevo.fase(Fase.APAGADO); assertEquals(Aviso.AYUDANTE, nuevo.e.aviso); assertEquals(0, nuevo.abiertosSolo)
        assertEquals("NO_ESTA", falla { Casa.llama().estado(a, token) })
    }

    private fun seVaAMediaRespuesta(): Pair<Destino, String> {
        listos(); nuevo.enciende(); val (a, token) = arka(nuevo)
        nuevo.cerebro.palabras = 500; nuevo.cerebro.pausaMs = 20
        val empezo = CountDownLatch(1); val r = CompletableFuture<Throwable?>()
        thread { r.complete(runCatching { Casa.llama().generar(a, token, Casa.pide()) { t, _ -> if (t == Tramas.TROZO) empezo.countDown() } }.exceptionOrNull()) }
        assertTrue(empezo.await(5, TimeUnit.SECONDS))
        viejo.s.apaga()
        // Arka oye un motivo que ya conoce, y nunca una respuesta entera.
        assertEquals("MOTOR", (r.get(5, TimeUnit.SECONDS) as FalloDelServidor).motivo)
        return a to token
    }

    @Test fun seVaMientrasSeAbre() {
        listos(); nuevo.aMedias = CountDownLatch(1)
        nuevo.empieza(); assertTrue(nuevo.aMedias!!.await(5, TimeUnit.SECONDS))
        Casa.hasta("se ve lo que lleva") { nuevo.e.envio?.van == 5L }
        viejo.s.apaga(); nuevo.fase(Fase.APAGADO)
        assertEquals(Aviso.AYUDANTE, nuevo.e.aviso); assertNull(nuevo.e.envio)
        // Y apagar aquí mientras manda no espera a que acabe.
        viejo.fase(Fase.APAGADO); viejo.enciende(); nuevo.aMedias = CountDownLatch(1)
        nuevo.empieza(); assertTrue(nuevo.aMedias!!.await(5, TimeUnit.SECONDS))
        nuevo.apaga(); assertNull(nuevo.e.aviso); Casa.hasta("libre") { !viejo.e.contesta }
    }

    @Test fun loQueFallaSeDice() {
        listos()
        nuevo.falla = "MEMORIA"; nuevo.enciende(Fase.APAGADO); Casa.hasta("no cabe") { nuevo.e.aviso == Aviso.AYUDANTE_NO_CABE }; nuevo.falla = null
        viejo.apaga(); nuevo.empieza(); Casa.hasta("no contesta", 8000) { nuevo.e.aviso == Aviso.AYUDANTE_NO }
        // El viejo vuelve, pero de servidor: conoce a este teléfono y le dice que ahora no.
        viejo.s.papel(Papel.SERVIDOR); viejo.enciende()
        nuevo.empieza(); Casa.hasta("ahora no") { nuevo.e.fase == Fase.APAGADO && nuevo.e.aviso == Aviso.AYUDANTE_NO }
        viejo.apaga(); viejo.s.papel(Papel.AYUDANTE); viejo.enciende()
        viejo.s.quitar(viejo.e.telefonos.single().id); Casa.hasta("quitado") { viejo.e.telefonos.isEmpty() }
        nuevo.empieza(); Casa.hasta("ya no lo conoce") { nuevo.e.fase == Fase.APAGADO && nuevo.e.aviso == Aviso.AYUDANTE_QUITADO }
        nuevo.s.quitaAyudante(); assertNull(nuevo.cofre.que); assertFalse(nuevo.e.reparte); assertEquals("", nuevo.e.ayudante)
    }

    // ——— cada código, para lo suyo ———

    @Test fun elCodigoDeUnServidorNoValeDeAyudante() {
        viejo.enciende()
        fun falla(codigo: String, por: String) { pon(codigo); Casa.hasta(por) { nuevo.e.buscando == Buscando.NO && nuevo.e.falloDeAyudante == por }; assertFalse(nuevo.e.reparte); assertNull(nuevo.cofre.que) }
        val deArka = viejo.codigo()
        falla(deArka, "DE_SERVIDOR"); falla("hola", "NO_ES"); falla("", "NO_ES")
        // Aunque alguien le cambie el principio, el servidor no lo empareja para eso, ni pregunta.
        falla("arkaayudante:" + deArka.removePrefix("arkaservidor:").replace("192.168.1.7", "8.8.8.8"), "NO_ES_DE_CASA")
        val c = CodigoDeEmparejar.lee(viejo.codigo()).let { CodigoDeEmparejar("127.0.0.1", it.puerto, it.huella, it.codigo) }
        assertEquals("PETICION", assertThrows(FalloDelServidor::class.java) { Casa.llama(para = Puente.PARA).emparejar(c, "x") {} }.motivo); assertNull(viejo.e.pregunta)
    }

    @Test fun arkaNoEntraEnUnAyudante() {
        viejo.s.papel(Papel.AYUDANTE); viejo.enciende()
        val codigo = viejo.codigo()
        // Arka 2.3.0 dice «Ese código no es de Arka Servidor».
        assertEquals("NO_ES", assertThrows(CodigoDeEmparejar.Malo::class.java) { CodigoDeEmparejar.lee(codigo) }.problema.name)
        val c = CodigoDeAyudante.lee(codigo).let { CodigoDeEmparejar("127.0.0.1", it.puerto, it.huella, it.codigo) }
        assertEquals("PETICION", assertThrows(FalloDelServidor::class.java) { Casa.llama().emparejar(c, "Arka") {} }.motivo)
        assertNull(viejo.e.pregunta); assertTrue(viejo.e.telefonos.isEmpty())
    }

    @Test fun losPapelesNoSeMezclan() {
        viejo.enciende(); val (a, token) = arka(viejo)
        // El token de Arka no sirve para usar la memoria.
        assertEquals("PETICION", falla { repartir(a, token) })
        viejo.apaga(); viejo.s.papel(Papel.AYUDANTE); assertTrue(viejo.e.telefonos.isEmpty()); viejo.enciende()
        assertEquals("APAGADO", falla { repartir(a, token) }); assertEquals("APAGADO", falla { Casa.llama().generar(a, token, Casa.pide()) { _, _ -> } })
        assertEquals("NO_EMPAREJADO", falla { repartir(a, "A".repeat(43)) })
        assertTrue(viejo.tubos.isEmpty())
        // Ni el de un principal para generar.
        val c = CodigoDeAyudante.lee(viejo.codigo()); val r = CompletableFuture<String>()
        thread { r.complete(Casa.llama(para = Puente.PARA).emparejar(CodigoDeEmparejar("127.0.0.1", c.puerto, c.huella, c.codigo), "nuevo") {}.first) }
        viejo.deja(); val suyo = r.get(5, TimeUnit.SECONDS)
        assertEquals("PETICION", falla { Casa.llama().generar(a, suyo, Casa.pide()) { _, _ -> } }); assertEquals(0, viejo.cerebro.generadas.get())
        assertEquals("VERSION", falla { repartir(a, suyo, "12.0.0-otro") }); assertTrue(viejo.tubos.isEmpty())
        // Uno a la vez, y al irse queda libre. Lo que no es del protocolo corta.
        val dentro = CountDownLatch(1); val sale = CountDownLatch(1)
        val uno = thread { runCatching { repartir(a, suyo) { dentro.countDown(); sale.await() } } }
        assertTrue(dentro.await(5, TimeUnit.SECONDS)); assertEquals("OCUPADO", falla { repartir(a, suyo) })
        sale.countDown(); uno.join(); Casa.hasta("libre") { !viejo.e.contesta }
        for (mala in listOf<(java.io.OutputStream) -> Unit>({ Tramas.escribe(it, Tramas.GENERAR, Casa.pide()) }, { Tramas.escribe(it, Tramas.PULSO, "[".repeat(50).toByteArray()) }, { it.write(byteArrayOf(Tramas.DATOS.toByte(), 0x7f, -1, -1, -1)); it.flush() }, { Tramas.escribe(it, Tramas.DATOS, ByteArray(0)) })) {
            falla { repartir(a, suyo) { salida -> mala(salida) ; Casa.hasta("corta") { viejo.tubos.last().cortado } ; throw FalloDelServidor("bien") } }
            Casa.hasta("libre") { !viejo.e.contesta }
        }
    }

    private fun falla(hace: () -> Unit) = assertThrows(FalloDelServidor::class.java) { hace() }.motivo
    private fun repartir(a: Destino, token: String, version: String = Puente.VERSION, hace: (java.io.OutputStream) -> Unit = {}) = Casa.llama().repartir(a, token, version, {}) { _, salida -> hace(salida) }

    @Test fun elPapelSeRecuerdaYVaPorCasa() {
        viejo.s.modo(Modo.DIRECTO); viejo.s.papel(Papel.AYUDANTE); assertEquals(Modo.CASA, viejo.e.modo)
        viejo.s.modo(Modo.DIRECTO); assertEquals(Modo.CASA, viejo.e.modo)
        assertEquals(Papel.AYUDANTE, Telefono("viejo", Papeles.buenos).e.papel)
        nuevo.s.reparte(true); assertFalse("sin ayudante no se reparte", nuevo.e.reparte)
    }
}
