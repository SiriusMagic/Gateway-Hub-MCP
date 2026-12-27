package com.zirakusa.arkaservidor.motor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arkaservidor.Casa
import com.zirakusa.arkaservidor.Papeles
import com.zirakusa.arkaservidor.red.Ayudante
import com.zirakusa.arkaservidor.red.Cerebro
import com.zirakusa.arkaservidor.red.Emparejados
import com.zirakusa.arkaservidor.red.Escucha
import com.zirakusa.arkaservidor.red.Prestamo
import com.zirakusa.arkaservidor.red.Puente
import com.zirakusa.arkaservidor.red.Puerta
import com.zirakusa.arkaservidor.red.Socio
import com.zirakusa.arkaservidor.red.Tls
import com.zirakusa.arkaservidor.red.Tubo
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Un modelo de verdad entre dos motores, con el puerto, el TLS y el cliente de verdad por medio. Los dos, en este proceso. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RepartoDeVerdadTest {
    private val ruta = System.getProperty("motor.modelo")!!
    private val carpeta = File(ApplicationProvider.getApplicationContext<Context>().noBackupFilesDir, "reparto").apply { mkdirs() }
    @Volatile private var tope = 3L shl 30; @Volatile private var disco = 1L shl 30; @Volatile private var anuncia = 3L shl 30
    @Volatile private var suyo: TuboDelMotor? = null
    private val sirviendo = AtomicInteger()

    private val cerebro = object : Cerebro {
        override fun estado() = JSONObject().put("nombre", "El viejo").put("papel", "ayudante").put("presta", anuncia)
        override fun generar(quien: String, peticion: ByteArray, oyente: Oyente) = throw FalloDelMotor("PETICION")
        override fun parar() = Unit
        override val prestamo = object : Prestamo {
            override fun tubo() = TuboDelMotor().also { suyo = it }
            override fun atiende(quien: String, tubo: Tubo) { sirviendo.incrementAndGet(); try { Motor.ayudar(tubo as TuboDelMotor, 2, tope, carpeta.path, disco) } finally { sirviendo.decrementAndGet() } }
            override fun pulso(dice: JSONObject) = JSONObject().put("grados", 30)
        }
    }
    private lateinit var escucha: Escucha; private lateinit var ayudante: Ayudante
    @Volatile private var cable: Socket? = null
    private val enchufes = object : SocketFactory() {
        override fun createSocket() = Socket().also { cable = it }
        override fun createSocket(h: String?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: String?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int) = throw UnsupportedOperationException()
        override fun createSocket(h: InetAddress?, p: Int, l: InetAddress?, lp: Int) = throw UnsupportedOperationException()
    }

    @Before fun empieza() {
        val dir = File(System.getProperty("motor.x86")!!)
        Motor.preparar({ System.load(File(dir, "libarka_motor.so").path) }, arrayOf(File(dir, "bin/libggml-cpu-icelake.so").path))
        val p = Papeles.buenos; val puerta = Puerta()
        escucha = Escucha(Casa.aqui, 0, Tls.contexto(p.clave, p.certificado), { it.isLoopbackAddress }, Emparejados(ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("reparto", 0)), puerta, cerebro, { _, si -> si.complete(true) })
        val token = Casa.llama(para = Puente.PARA).emparejar(CodigoDeEmparejar("127.0.0.1", escucha.puerto, p.huella, puerta.nuevo()), "nuevo") {}.first
        ayudante = Ayudante("El viejo", Destino("127.0.0.1", escucha.puerto, p.huella), token)
    }
    @After fun acaba() { escucha.apagar(); Casa.hasta("el ayudante deja de trabajar") { sirviendo.get() == 0 } }

    private inner class Entre2 : AutoCloseable {
        val tubo = TuboDelMotor(); val socio: Socio; var motor: Motor? = null; val ecos = AtomicInteger()
        init { Casa.hasta("el ayudante queda libre", 20_000) { !escucha.ocupada }; suyo = null; socio = Socio(ayudante, enchufes, tubo, 200, 30_000, { JSONObject() }, { _, _ -> ecos.incrementAndGet() }) {} }
        fun abre(): Entre2 { val presta = try { socio.espera() } catch (e: FalloDelServidor) { throw FalloDelMotor(if (e.motivo == "SE_CORTO" || e.motivo == "CUT") "AYUDANTE" else e.motivo) }; motor = Motor.abrirRepartido(ruta, 2048, 2, tubo, presta, 8L shl 30); return this }
        override fun close() { socio.corta(); motor?.soltar(); tubo.suelta() }
    }

    private fun pide(que: String, n: Int = 40) = """{"temperature":0,"n_predict":$n,"enable_thinking":false,"messages":[{"role":"user","content":"$que"}]}""".toByteArray()
    private class Oye(val cada: () -> Unit = {}) : Oyente { override fun trozo(nuevo: ByteArray) = cada(); override fun leido(van: Int, total: Int) = Unit }
    /** Con lo que piense: hay modelos que piensan siempre. */
    private fun Motor.di(que: String, n: Int = 40) = JSONObject(String(generar("a", pide(que, n), Oye()))).let { it.optString("reasoning_content") + it.getString("content") }
    private val francia = "¿Cuál es la capital de Francia? Contesta con una frase."

    @Test fun repartidoContestaComoEntero() {
        val preguntas = listOf(francia, "Escribe tres frutas separadas por comas.", "¿Cuánto es 2 más 2?")
        val entero = Motor.abrir(ruta, 2048, 2).let { m -> try { preguntas.map { m.di(it) } } finally { m.soltar() } }
        val t0 = System.nanoTime()
        Entre2().use { e ->
            e.abre(); println("  abrir la primera vez: ${(System.nanoTime() - t0) / 1_000_000} ms, ${e.tubo.avance()}")
            val r = preguntas.map { e.motor!!.di(it) }
            println("  iguales: ${r.indices.count { r[it] == entero[it] }} de ${r.size}\n  $entero\n  $r")
            assertTrue(r[0].contains("Par")); assertTrue(r[2].contains("2")); assertTrue(e.ecos.get() > 0)
            // Parar a media respuesta no deja el enlace a medias.
            repeat(8) { i ->
                val salen = AtomicInteger()
                val fin = try { JSONObject(String(e.motor!!.generar("a", pide("Cuenta del 1 al 300 separado por comas.", 400), Oye { if (salen.incrementAndGet() == 1 + i * 2) thread { e.motor!!.parar() } }))).getString("motivo") } catch (x: FalloDelMotor) { x.message }
                assertTrue("$fin", fin == "parado" || fin == "PARADO")
                assertTrue(e.motor!!.di(francia).contains("Par"))
            }
        }
        // La segunda vez, de lo guardado: aunque un archivo esté estropeado.
        val guardado = carpeta.listFiles()!!; assertTrue(guardado.all { Regex("[0-9a-f]{16}").matches(it.name) })
        // ggml solo guarda lo que pasa de 10 MB: en un modelo pequeño no hay nada así.
        if (File(ruta).length() < 2_000_000_000) return assertEquals(0, guardado.size)
        val malo = guardado.first(); val bien = malo.readBytes(); malo.writeBytes(bien.copyOf().also { it[bien.size / 2] = (it[bien.size / 2] + 1).toByte() })
        val t1 = System.nanoTime()
        Entre2().use { e -> e.abre(); println("  y la segunda: ${(System.nanoTime() - t1) / 1_000_000} ms, ${guardado.size} archivos"); assertTrue(e.motor!!.di(francia).contains("Par")) }
        assertTrue("lo estropeado se vuelve a pedir", malo.readBytes().contentEquals(bien))
    }

    @Test fun losTopesSonDeVerdad() {
        // Anuncia mucho y tiene poco: no pasa de lo que tiene.
        tope = 60L shl 20
        Entre2().use { e -> try { e.abre(); fail() } catch (x: FalloDelMotor) { println("  sin memoria allí: ${x.message}"); assertTrue(x.message in setOf("MEMORIA", "AYUDANTE")) } }
        // Y si no presta ni para una capa, se sabe antes de mandar nada.
        anuncia = 100L shl 20
        Entre2().use { e -> assertEquals("MEMORIA", runCatching { e.abre() }.exceptionOrNull()?.message) }
        anuncia = 3L shl 30; tope = anuncia; carpeta.listFiles()?.forEach(File::delete); disco = 200L shl 20
        Entre2().use { e -> assertTrue(e.abre().motor!!.di(francia).contains("Par")) }
        val ocupa = carpeta.listFiles()!!.sumOf { it.length() }; println("  en disco: $ocupa de $disco"); assertTrue(ocupa <= disco); assertTrue(File(ruta).length() < 2_000_000_000 || ocupa > 0)
    }

    /** Se corta de cuatro maneras, cuando toque. El proceso sigue, se dice AYUDANTE y nunca sale una respuesta entera hecha con el enlace roto. */
    @Test fun cortarEnCualquierMomento() {
        val azar = Random(11); var cargando = 0; var escribiendo = 0; var antes = 0; var peor = 0L; val bien = HashMap<Int, String>()
        val veces = 60
        repeat(veces) { i ->
            val e = Entre2(); val cortado = AtomicBoolean(); val fin = CountDownLatch(1); var cuando = 0L
            val espera = azar.nextInt(if (i % 3 == 0) 400 else 2500).toLong(); val como = azar.nextInt(4)
            val hilo = thread {
                if (!fin.await(espera, TimeUnit.MILLISECONDS)) {
                    cuando = System.nanoTime(); cortado.set(true)
                    when (como) { 0 -> cable?.close(); 1 -> suyo?.corta() ?: e.socio.corta(); 2 -> e.socio.corta(); else -> e.tubo.corta() }
                }
            }
            var abierto = false
            try {
                e.abre(); abierto = true
                while (true) { assertTrue("vez $i: el corte de la manera $como no llegó", cuando == 0L || System.nanoTime() - cuando < 20_000_000_000); val r = e.motor!!.di("Cuenta del 1 al 300 separado por comas.", 60); assertEquals(r, bien.getOrPut(0) { r }, r) }
            } catch (x: FalloDelMotor) {
                assertEquals("vez $i, manera $como", "AYUDANTE", x.message); assertTrue(cortado.get())
                peor = maxOf(peor, System.nanoTime() - cuando)
                if (abierto) { escribiendo++; assertEquals("AYUDANTE", runCatching { e.motor!!.di("hola") }.exceptionOrNull()?.message) } else if (e.motor == null) cargando++ else antes++
            } finally { fin.countDown(); hilo.join(); e.close() }
        }
        println("  $veces cortes: $cargando abriendo, $escribiendo leyendo o escribiendo; en notarlo, ${peor / 1_000_000} ms como mucho")
        assertEquals(0, antes); assertTrue(cargando > 3 && escribiendo > 3)
        Entre2().use { e -> assertTrue(e.abre().motor!!.di(francia).contains("Par")) }
        assertFalse(carpeta.listFiles()!!.any { !Regex("[0-9a-f]{16}|parte").matches(it.name) })
    }
}
