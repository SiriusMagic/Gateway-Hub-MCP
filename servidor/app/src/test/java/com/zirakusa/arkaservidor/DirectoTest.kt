package com.zirakusa.arkaservidor

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arkaservidor.motor.FalloDelMotor
import com.zirakusa.arkaservidor.motor.Maquina
import com.zirakusa.arkaservidor.motor.Oyente
import com.zirakusa.arkaservidor.red.Cofre
import com.zirakusa.arkaservidor.red.Grupo
import com.zirakusa.arkaservidor.red.GrupoDirecto
import com.zirakusa.arkaservidor.red.GrupoDirecto.Por
import com.zirakusa.arkaservidor.red.P2p
import com.zirakusa.arkaservidor.red.Sitio
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import java.io.File
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** «Directo, sin router»: el Wi-Fi Direct de Android es de mentira; el servidor, el cifrado y el cliente, los de verdad. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DirectoTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val rapido = GrupoDirecto.Tiempos(respuestaMs = 400, aparecerMs = 1500, pasoMs = 10, rondaMs = 50, otraVezMs = 10)

    /** Un Android con un solo grupo a la vez. [tarda]: lo que pasa entre aceptar y que el grupo exista. */
    private inner class Radio : P2p {
        @Volatile override var hay = true; @Volatile override var encendida = true; @Volatile override var elige = true
        @Volatile var ahora: Grupo? = null; @Volatile var tarda = 0L; @Volatile var avisa = true; @Volatile var mudo = false
        val fallos = ArrayDeque<P2p.Fallo>()
        val creados = ArrayList<RedDirecta?>(); var quitados = 0; @Volatile var abiertos = 0
        private var cambio: (() -> Unit)? = null
        val llego = CountDownLatch(1)

        override fun abre(cambio: () -> Unit): Boolean { this.cambio = cambio; abiertos++; return true }
        override fun grupo(dice: (Grupo?) -> Unit) = dice(ahora)
        override fun crea(red: RedDirecta?, dice: (P2p.Fallo?) -> Unit) {
            creados += red; llego.countDown()
            fallos.removeFirstOrNull()?.let { return dice(it) }
            if (ahora != null) return dice(P2p.Fallo.OCUPADO)
            val g = Grupo(red?.nombre ?: "DIRECT-zz-El viejo", red?.clave ?: "delsistema", "p2p0", true)
            if (tarda == 0L) pon(g) else thread { Thread.sleep(tarda); pon(g) }
            if (!mudo) dice(null)
        }
        override fun quita(dice: () -> Unit) { quitados++; ahora = null; dice() }
        override fun cierra() { abiertos--; cambio = null }
        fun pon(g: Grupo?) { ahora = g; if (avisa) cambio?.invoke() }
    }

    private class EnMemoria : Cofre { @Volatile var que: String? = null; override fun lee() = que; override fun guarda(que: String) { this.que = que }; override fun borra() { que = null } }
    private class Papel : GrupoDirecto.Marca { @Volatile override var nombre: String? = null }

    private val radio = Radio(); private val cofre = EnMemoria(); private val marca = Papel()
    @Volatile private var sitio: Sitio? = Sitio(InetAddress.getByName("192.168.49.1"), 24)
    @Volatile private var caidas = 0
    private fun grupo() = GrupoDirecto(radio, cofre, marca, { if (it == "p2p0") sitio else null }, rapido) { caidas++ }
    private fun falla(por: Por, sigue: () -> Boolean = { true }) { val g = grupo(); assertEquals(por, assertThrows(GrupoDirecto.Fallo::class.java) { g.empieza(sigue) }.por); g.acaba(); assertEquals(0, radio.abiertos) }

    // ——— el grupo ———

    @Test fun creaYQuita() {
        val g = grupo(); val (red, s) = g.empieza { true }
        assertEquals("192.168.49.1", s.direccion.hostAddress)
        assertTrue(red.nombre, Regex("DIRECT-[A-Za-z0-9]{2}-Arka[A-Za-z0-9]{6}").matches(red.nombre)); assertEquals(32, red.clave.length)
        assertEquals(red.nombre, marca.nombre)
        // Solo la gente de esa red.
        assertTrue(s.vecino(InetAddress.getByName("192.168.49.37")))
        for (no in listOf("192.168.1.41", "192.168.48.2", "192.168.49.1", "10.0.0.2", "8.8.8.8", "127.0.0.1")) assertFalse(no, s.vecino(InetAddress.getByName(no)))
        g.acaba()
        assertNull(radio.ahora); assertNull(marca.nombre); assertEquals(0, radio.abiertos); assertEquals(0, caidas)
        // Otra vez, la misma: Arka vuelve sin escanear. Al quitar un teléfono, otra.
        val otra = grupo(); assertEquals(red, otra.empieza { true }.first); otra.acaba()
        grupo().renueva()
        val nueva = grupo(); val r = nueva.empieza { true }.first; nueva.acaba()
        assertNotEquals(red.nombre, r.nombre); assertNotEquals(red.clave, r.clave)
    }

    /** Android 8 y 9: el nombre y la clave son los que da el sistema. */
    @Test fun lasDelSistema() {
        radio.elige = false
        val g = grupo(); val (red, _) = g.empieza { true }
        assertEquals(listOf<RedDirecta?>(null), radio.creados); assertEquals("DIRECT-zz-El viejo", red.nombre); assertEquals("delsistema", red.clave)
        g.acaba(); assertNull(radio.ahora); assertNull(cofre.que)
    }

    @Test fun elQueQuedoSeQuitaYElAjenoNo() {
        radio.ahora = Grupo("DIRECT-ab-Arka123456", "x", "p2p0", true); marca.nombre = "DIRECT-ab-Arka123456"
        grupo().limpia()
        assertNull(radio.ahora); assertNull(marca.nombre); assertEquals(0, radio.abiertos)
        // Al encender, lo mismo.
        radio.ahora = Grupo("DIRECT-ab-Arka123456", "x", "p2p0", true); marca.nombre = "DIRECT-ab-Arka123456"
        val g = grupo(); g.empieza { true }; g.acaba(); assertEquals(3, radio.quitados)

        for (ajeno in listOf(Grupo("DIRECT-tv-Salon", "x", "p2p0", true), Grupo("DIRECT-ab-Arka123456", "", "p2p0", false))) {
            radio.ahora = ajeno; marca.nombre = "DIRECT-ab-Arka123456"
            grupo().limpia(); assertEquals(ajeno, radio.ahora)
            marca.nombre = "DIRECT-ab-Arka123456"
            falla(Por.OCUPADO); assertEquals(ajeno, radio.ahora)
        }
        assertEquals(3, radio.quitados)
        // Sin nada apuntado ni se mira.
        marca.nombre = null; radio.ahora = null; val antes = radio.abiertos; grupo().limpia(); assertEquals(antes, radio.abiertos)
    }

    @Test fun porQueNoSePuede() {
        radio.hay = false; falla(Por.NO_TIENE); radio.hay = true
        radio.encendida = false; falla(Por.WIFI_APAGADA); radio.encendida = true
        assertTrue(radio.creados.isEmpty())
        radio.fallos += P2p.Fallo.NO_TIENE; falla(Por.NO_TIENE)
        radio.fallos += P2p.Fallo.PERMISO; falla(Por.PERMISO)
        radio.fallos += List(3) { P2p.Fallo.OCUPADO }; falla(Por.OCUPADO)
        radio.fallos += List(3) { P2p.Fallo.OTRO }; falla(Por.FALLO)
        assertNull(marca.nombre); assertEquals(0, radio.quitados)
        // Un tropiezo se vuelve a intentar.
        radio.fallos += P2p.Fallo.OCUPADO; val g = grupo(); g.empieza { true }; g.acaba(); assertNull(radio.ahora)
        // Creado, pero sin una dirección de casa.
        sitio = null; falla(Por.FALLO); assertNull(radio.ahora)
    }

    /** Se deja de querer mientras Android lo crea: aparece después, y se quita igual. */
    @Test fun apagarMientrasSeCrea() {
        radio.tarda = 150; var quiere = true
        thread { radio.llego.await(); quiere = false }
        falla(Por.DEJADO) { quiere }
        assertNull(radio.ahora); assertEquals(1, radio.quitados); assertNull(marca.nombre)
        // Y si Android ni contesta, también.
        radio.tarda = 0; radio.mudo = true
        falla(Por.FALLO); assertNull(radio.ahora); assertEquals(2, radio.quitados)
    }

    @Test fun seSabeCuandoSeVa() {
        for ((avisa, pasa) in listOf<Pair<Boolean, () -> Unit>>(true to { radio.pon(null) }, true to { radio.pon(Grupo("DIRECT-tv-Salon", "", "p2p0", true)) }, false to { radio.ahora = null }, false to { radio.encendida = false },
            false to { sitio = Sitio(InetAddress.getByName("192.168.49.2"), 24) })) {
            radio.ahora = null; radio.encendida = true; radio.avisa = avisa; caidas = 0; sitio = Sitio(InetAddress.getByName("192.168.49.1"), 24)
            val g = grupo(); g.empieza { true }
            Thread.sleep(150); assertEquals(0, caidas)
            pasa(); Casa.hasta("avisa") { caidas == 1 }
            Thread.sleep(120); assertEquals("una vez", 1, caidas)
            g.acaba()
        }
    }

    // ——— el servidor entero ———

    private val cerebro = CerebroDeMentira()
    private inner class DeMentira : Piezas(app) {
        var permiso = true; var falla: String? = null
        override fun permiso() = permiso
        override fun p2p() = radio
        override fun cofre(donde: SharedPreferences) = cofre
        override fun sitioDe(interfaz: String) = sitio
        override fun tiempos() = rapido
        override fun identidad() = Papeles.buenos.clave to Papeles.buenos.certificado
        override fun puerta(s: Sitio): Pair<InetAddress, (InetAddress) -> Boolean> = Casa.aqui to { it.isLoopbackAddress }
        override fun motor(ruta: String, contexto: Int, hilos: Int) = object : Maquina {
            init { falla?.let { throw FalloDelMotor(it) } }
            override val contexto = contexto
            override fun generar(quien: String, peticion: ByteArray, oyente: Oyente) = cerebro.generar(quien, peticion, oyente)
            override fun parar() = cerebro.parar()
            override fun ritmo(suave: Boolean) = Unit
            override fun soltar() = parar()
        }
    }
    private val piezas = DeMentira()
    private val modelo = File(app.noBackupFilesDir, "modelos").apply { mkdirs() }.resolve("propio.gguf").apply { writeText("GGUF") }
    private val s by lazy { Servidor(app, piezas).apply { modo(Modo.DIRECTO) } }
    private fun fase(f: Fase) = Casa.hasta("$f") { s.mira().value.fase == f }
    private fun enciende() { s.enciende(); fase(Fase.ENCENDIDO) }
    private fun escanea(): CodigoDeEmparejar { s.ensena(); return CodigoDeEmparejar.lee(s.mira().value.codigo) }
    private fun aqui(c: CodigoDeEmparejar) = Destino("127.0.0.1", c.puerto, c.huella)
    private fun empareja(c: CodigoDeEmparejar): String {
        val t = CompletableFuture<String>()
        thread { t.complete(Casa.llama().emparejar(CodigoDeEmparejar("127.0.0.1", c.puerto, c.huella, c.codigo), "Arka") {}.first) }
        Casa.hasta("pregunta") { s.mira().value.pregunta != null }
        s.mira().value.pregunta!!.contesta(true)
        return t.get(5, TimeUnit.SECONDS)
    }
    private fun cerrado(puerto: Int) = assertThrows(ConnectException::class.java) { Socket(Casa.aqui, puerto).close() }

    @After fun fin() { s.apaga(); fase(Fase.APAGADO); modelo.delete(); assertEquals("nada queda abierto", 0, radio.abiertos) }

    @Test fun enciendeEmparejaYApaga() {
        enciende(); s.enciende()
        assertEquals("encender dos veces no crea dos", 1, radio.creados.size)
        val c = escanea()
        assertEquals(radio.ahora!!.red, c.red?.nombre); assertEquals(radio.ahora!!.clave, c.red?.clave); assertEquals("192.168.49.1", c.direccion)
        val token = empareja(c)
        assertEquals("hola hola hola hola hola ", Casa.llama().generar(aqui(c), token, Casa.pide()) { _, _ -> }.getString("content"))
        // Con el servidor encendido no se cambia de modo.
        s.modo(Modo.CASA); assertEquals(Modo.DIRECTO, s.mira().value.modo)
        s.apaga(); cerrado(c.puerto); fase(Fase.APAGADO)
        assertNull(radio.ahora); assertNull(s.mira().value.aviso)
        // Otro encendido: misma red, mismo puerto y mismo token. Nada que escanear.
        enciende(); val otra = escanea()
        assertEquals(c.red, otra.red); assertEquals(c.puerto, otra.puerto)
        assertEquals(4, Casa.llama().estado(aqui(otra), token).length() - 1)
    }

    @Test fun laRedCaeAMediaRespuesta() {
        enciende(); val c = escanea(); val token = empareja(c)
        cerebro.palabras = 500; cerebro.pausaMs = 20
        val empezo = CountDownLatch(1); val r = CompletableFuture<Throwable?>()
        thread { r.complete(runCatching { Casa.llama().generar(aqui(c), token, Casa.pide()) { t, _ -> if (t == Tramas.TROZO) empezo.countDown() } }.exceptionOrNull()) }
        assertTrue(empezo.await(5, TimeUnit.SECONDS))
        radio.pon(null)
        assertEquals("SE_CORTO", (r.get(5, TimeUnit.SECONDS) as FalloDelServidor).motivo)
        fase(Fase.APAGADO); cerrado(c.puerto); assertEquals(Aviso.DIRECTO_YA, s.mira().value.aviso)
    }

    @Test fun apagarMientrasSeEnciende() {
        radio.tarda = 200
        s.enciende(); assertTrue(radio.llego.await(5, TimeUnit.SECONDS)); s.apaga()
        fase(Fase.APAGADO); Thread.sleep(250)
        assertNull(radio.ahora); assertNull(s.mira().value.aviso); assertEquals("", s.mira().value.sitio)
    }

    @Test fun loQueFallaSeDiceYNoDejaNada() {
        fun con(a: Aviso) { s.enciende(); Casa.hasta("$a") { s.mira().value.let { it.fase == Fase.APAGADO && it.aviso == a } }; assertNull(radio.ahora) }
        piezas.permiso = false; con(Aviso.PERMISO); assertTrue(radio.creados.isEmpty()); piezas.permiso = true
        radio.encendida = false; con(Aviso.WIFI_APAGADA); radio.encendida = true
        radio.fallos += P2p.Fallo.PERMISO; con(Aviso.PERMISO)
        radio.fallos += List(3) { P2p.Fallo.OCUPADO }; con(Aviso.DIRECTO_OCUPADO)
        // El modelo no abre: la red ya estaba creada y se quita.
        piezas.falla = "MODELO"; con(Aviso.MODELO); assertEquals(1, radio.quitados)
    }

    @Test fun cambiarDeModoGuardaLosTelefonos() {
        enciende(); empareja(escanea()); s.apaga(); fase(Fase.APAGADO)
        s.modo(Modo.CASA); assertEquals(1, s.mira().value.telefonos.size)
        // Se acuerda, y en la Wi-Fi de casa no se crea ninguna red.
        assertEquals(Modo.CASA, Servidor(app, piezas).mira().value.modo)
        s.enciende(); Casa.hasta("sin Wi-Fi") { s.mira().value.aviso == Aviso.SIN_WIFI }
        assertEquals(1, radio.creados.size)
    }

    @Test fun quitarUnTelefonoCambiaLaClave() {
        enciende(); val c = escanea(); empareja(c); Casa.hasta("sale en la lista") { s.mira().value.telefonos.isNotEmpty() }
        s.quitar(s.mira().value.telefonos.single().id); Casa.hasta("quitado") { s.mira().value.telefonos.isEmpty() }
        s.apaga(); fase(Fase.APAGADO); enciende()
        assertNotEquals(c.red, escanea().red)
    }

    /** Android mató la app con la red creada: al abrirla se quita, sin encender. */
    @Test fun alAbrirSeLimpia() {
        app.getSharedPreferences("servidor", 0).edit().putString("grupo", "DIRECT-ab-Arka123456").commit()
        radio.ahora = Grupo("DIRECT-ab-Arka123456", "x", "p2p0", true)
        s; Casa.hasta("limpia") { radio.ahora == null && radio.abiertos == 0 }
        assertEquals(Fase.APAGADO, s.mira().value.fase); assertTrue(radio.creados.isEmpty())
    }
}
