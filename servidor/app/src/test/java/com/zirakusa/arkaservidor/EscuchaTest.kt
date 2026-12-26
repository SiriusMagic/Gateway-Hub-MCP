package com.zirakusa.arkaservidor

import com.zirakusa.arkaservidor.red.Freno
import com.zirakusa.arkaservidor.red.Limites
import com.zirakusa.arkaservidor.red.Puerta
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import java.io.DataInputStream
import java.net.ConnectException
import java.net.InetAddress
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.Random
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** El cliente de Arka y este servidor hablando de verdad, por un puerto y con el TLS de Android (Conscrypt). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class EscuchaTest {
    private fun falla(motivo: String, hacer: () -> Unit) = assertEquals(motivo, assertThrows(FalloDelServidor::class.java) { hacer() }.motivo)

    /** Un cliente que acepta cualquier certificado: para atacar. */
    private fun atacante(c: Casa, protocolo: String? = null): SSLSocket = (SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(a: Array<out X509Certificate>?, b: String?) = Unit
            override fun checkServerTrusted(a: Array<out X509Certificate>?, b: String?) = Unit
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }), null)
    }.socketFactory.createSocket(c.crudo(), "127.0.0.1", c.escucha.puerto, true) as SSLSocket).apply { useClientMode = true; soTimeout = 5000; protocolo?.let { enabledProtocols = arrayOf(it) }; startHandshake() }

    private fun SSLSocket.manda(tipo: Int, json: String) = Tramas.escribe(outputStream, tipo, json.toByteArray())
    private fun SSLSocket.oye() = Tramas.lee(DataInputStream(inputStream), 1 shl 20)

    // ——— lo normal ———

    @Test fun emparejarYHablar() = Casa().use { c ->
        var espero = 0
        val (token, nombre) = Casa.llama().emparejar(c.codigo(), "Infinix de casa") { espero++ }
        assertEquals("El viejo", nombre)
        assertTrue(espero > 0)
        assertEquals(listOf("Infinix de casa"), c.preguntas.toList())
        val e = Casa.llama().estado(c.destino, token)
        assertEquals("Mentira 1B", e.getString("modelo"))
        assertEquals(4096, e.getInt("contexto"))
        val oido = StringBuilder()
        val fin = Casa.llama().generar(c.destino, token, Casa.pide("¿qué tal? 🙂")) { t, j -> if (t == Tramas.TROZO) oido.append(j.getString("c")) }
        assertEquals("hola hola hola hola hola ", fin.getString("content"))
        assertEquals(fin.getString("content"), oido.toString())
        assertEquals("¿qué tal? 🙂", c.cerebro.peticiones.single().getJSONArray("messages").getJSONObject(0).getString("content"))
    }

    @Test fun esTls13() = Casa().use { c -> atacante(c).use { assertEquals("TLSv1.3", it.session.protocol) } }

    /** Un Arka en Android 8 o 9 solo tiene 1.2; más abajo, nada. */
    @Test fun tls12SoloConCifrasBuenasYNadaPeor() = Casa().use { c ->
        atacante(c, "TLSv1.2").use { assertEquals("TLSv1.2", it.session.protocol); assertTrue(it.session.cipherSuite, it.session.cipherSuite.startsWith("TLS_ECDHE_ECDSA")) }
        for (viejo in listOf("TLSv1.1", "TLSv1")) assertThrows(viejo, Exception::class.java) { atacante(c, viejo).close() }
    }

    // ——— quién es el servidor ———

    @Test fun conOtraHuellaNoSaleNiUnByte() = Casa(papeles = Papeles.otros).use { c ->
        // El de verdad tenía otra huella: alguien se ha puesto en su dirección.
        falla("HUELLA") { Casa.llama().emparejar(c.codigo(huella = Papeles.buenos.huella), "yo") {} }
        falla("HUELLA") { Casa.llama().generar(Destino("127.0.0.1", c.escucha.puerto, Papeles.buenos.huella), "x".repeat(43), Casa.pide("secreto")) { _, _ -> } }
        assertTrue(c.preguntas.isEmpty())
        assertEquals(0, c.cerebro.generadas.get())
    }

    // ——— quién llama ———

    @Test fun tokenMalo() = Casa().use { c ->
        c.empareja()
        falla("NO_EMPAREJADO") { Casa.llama().estado(c.destino, "A".repeat(43)) }
        falla("NO_EMPAREJADO") { Casa.llama().generar(c.destino, "", Casa.pide()) { _, _ -> } }
        assertEquals(0, c.cerebro.generadas.get())
    }

    @Test fun elCodigoValeUnaVez() = Casa().use { c ->
        val codigo = c.codigo()
        Casa.llama().emparejar(codigo, "uno") {}
        falla("CODIGO") { Casa.llama().emparejar(codigo, "dos") {} }
        assertEquals(1, c.emparejados.lista().size)
    }

    @Test fun elCodigoSeGastaAunqueNoSeDejeEntrar() = Casa(contesta = { false }).use { c ->
        val codigo = c.codigo()
        falla("NO_DEJADO") { Casa.llama().emparejar(codigo, "uno") {} }
        falla("CODIGO") { Casa.llama().emparejar(codigo, "uno") {} }
        assertTrue(c.emparejados.lista().isEmpty())
    }

    @Test fun elCodigoCaduca() {
        val ahora = AtomicLong(1)
        Casa(puerta = Puerta(ahora::get)).use { c ->
            val codigo = c.codigo()
            ahora.addAndGet(Puerta.DURA_MS * 1_000_000)
            falla("CODIGO") { Casa.llama().emparejar(codigo, "tarde") {} }
            assertTrue(c.preguntas.isEmpty())
        }
    }

    @Test fun elCodigoNuevoAnulaElAnterior() = Casa().use { c ->
        val viejo = c.codigo(); c.codigo()
        falla("CODIGO") { Casa.llama().emparejar(viejo, "x") {} }
    }

    @Test fun sinTocarNoEntra() = Casa(Limites(preguntaMs = 400, latidoMs = 100), contesta = { null }).use { c ->
        falla("NO_DEJADO") { Casa.llama().emparejar(c.codigo(), "x") {} }
        assertTrue(c.emparejados.lista().isEmpty())
        assertTrue(c.pendientes.single().isDone)
    }

    @Test fun siElOtroSeVaLaPreguntaSeQuita() = Casa(Limites(latidoMs = 50), contesta = { null }).use { c ->
        val llamada = Casa.llama()
        thread { runCatching { llamada.emparejar(c.codigo(), "x") {} } }
        Casa.hasta("pregunta") { c.pendientes.isNotEmpty() }
        llamada.cortar()
        Casa.hasta("se quita") { c.pendientes.single().isDone }
        assertTrue(c.emparejados.lista().isEmpty())
    }

    @Test fun soloUnaPreguntaALaVez() = Casa(contesta = { null }).use { c ->
        val a = c.codigo()
        val hilo = thread { runCatching { Casa.llama().emparejar(a, "uno") {} } }
        Casa.hasta("pregunta") { c.pendientes.isNotEmpty() }
        falla("OCUPADO") { Casa.llama().emparejar(c.codigo(), "dos") {} }
        c.pendientes.single().complete(true)
        hilo.join(5000)
        assertEquals("uno", c.emparejados.lista().single().nombre)
    }

    @Test fun elNombreAjenoSeLimpia() = Casa().use { c ->
        Casa.llama().emparejar(c.codigo(), "\u202Eodarraj\n\u0000 ¿Dejar?" + "x".repeat(40)) {}
        val n = c.preguntas.single()
        assertTrue(n, n.length <= 32 && n.none { it.isISOControl() || it == '\u202E' })
        assertEquals("Arka", Tramas.nombre("\u200B\n ", "Arka"))
    }

    @Test fun elTokenNoSeGuarda() = Casa().use { c ->
        val token = c.empareja()
        val todo = c.guardado.all.toString()
        assertFalse(todo.contains(token))
        // Y lo guardado, usado como token, no abre.
        val resumen = org.json.JSONArray(c.guardado.getString("telefonos", null)).getJSONObject(0).getString("resumen")
        falla("NO_EMPAREJADO") { Casa.llama().estado(c.destino, resumen) }
        assertEquals("Mi teléfono", com.zirakusa.arkaservidor.red.Emparejados(c.guardado).de(token)?.nombre)
    }

    // ——— quitar, apagar, parar ———

    /** Empieza una respuesta larga y espera a que haya palabras. */
    private fun larga(c: Casa, token: String, silencioMs: Int = 5000): Triple<Thread, com.zirakusa.telefonoservidor.cliente.Llamada, Array<String?>> {
        c.cerebro.palabras = 100_000; c.cerebro.pausaMs = 5
        val llamada = Casa.llama(silencioMs)
        val motivo = arrayOfNulls<String>(1)
        var oidas = 0
        val h = thread { try { llamada.generar(c.destino, token, Casa.pide()) { t, _ -> if (t == Tramas.TROZO) oidas++ }; motivo[0] = "acabó" } catch (e: FalloDelServidor) { motivo[0] = e.motivo } }
        Casa.hasta("palabras") { oidas > 3 }
        return Triple(h, llamada, motivo)
    }

    @Test fun quitarEnMitadDeUnaRespuesta() = Casa().use { c ->
        val token = c.empareja(); val otro = c.empareja("Otro")
        val (h, _, motivo) = larga(c, token)
        c.escucha.quitar(c.emparejados.lista().first().id)
        h.join(2000)
        assertEquals("SE_CORTO", motivo[0])
        Casa.hasta("el modelo para") { c.cerebro.alaVez.get() == 0 }
        falla("NO_EMPAREJADO") { Casa.llama().estado(c.destino, token) }
        assertEquals(4096, Casa.llama().estado(c.destino, otro).getInt("contexto"))
    }

    @Test fun apagarEnMitadCierraElPuerto() {
        val c = Casa()
        val token = c.empareja()
        val (h, _, motivo) = larga(c, token)
        c.escucha.apagar()
        assertThrows(ConnectException::class.java) { c.crudo().close() }
        h.join(2000)
        assertEquals("SE_CORTO", motivo[0])
        Casa.hasta("el modelo para") { c.cerebro.alaVez.get() == 0 }
        falla("NO_ESTA") { Casa.llama().estado(c.destino, token) }
        c.escucha.apagar()
    }

    /** Con el procesador ocupado, el sistema tardaba en soltar el puerto después de volver. */
    @Test fun alVolverDeApagarElPuertoYaNoExiste() {
        val sigue = java.util.concurrent.atomic.AtomicBoolean(true)
        val ruido = List(Runtime.getRuntime().availableProcessors() * 2) { Thread { while (sigue.get()) Math.random() }.apply { isDaemon = true; start() } }
        try {
            repeat(150) {
                val c = Casa()
                c.escucha.apagar()
                assertThrows(ConnectException::class.java) { c.crudo().close() }
            }
        } finally { sigue.set(false); ruido.forEach(Thread::join) }
    }

    @Test fun apagarCortaTambienALosQueNoHanEntrado() {
        val c = Casa()
        val s = c.crudo().apply { soTimeout = 3000 }
        Thread.sleep(50)
        c.escucha.apagar()
        assertTrue(runCatching { s.getInputStream().read() }.getOrDefault(-1) == -1)
    }

    @Test fun pararDesdeArka() = Casa().use { c ->
        val token = c.empareja()
        val (h, llamada, motivo) = larga(c, token)
        llamada.cortar(); h.join(2000)
        assertEquals("CUT", motivo[0])
        Casa.hasta("el modelo para") { c.cerebro.alaVez.get() == 0 }
        c.cerebro.palabras = 2
        assertEquals("fin", Casa.llama().generar(c.destino, token, Casa.pide()) { _, _ -> }.getString("motivo"))
    }

    @Test fun lasQueEsperanVanEnOrdenYElRestoOcupado() = Casa(Limites(enCola = 1)).use { c ->
        val token = c.empareja()
        val (h, primera, _) = larga(c, token)
        var delante = -1
        val segunda = thread { Casa.llama().generar(c.destino, token, Casa.pide("dos")) { t, j -> if (t == Tramas.ESPERA && j.has("delante")) delante = j.getInt("delante") } }
        Casa.hasta("espera") { delante == 1 }
        falla("OCUPADO") { Casa.llama().generar(c.destino, token, Casa.pide("tres")) { _, _ -> } }
        c.cerebro.palabras = 3
        primera.cortar(); h.join(2000); segunda.join(5000)
        assertEquals(listOf("hola", "dos"), c.cerebro.peticiones.map { it.getJSONArray("messages").getJSONObject(0).getString("content") })
        assertEquals(1, c.cerebro.maximoALaVez)
    }

    @Test fun losFallosDelMotorVanPorSuNombre() = Casa().use { c ->
        val token = c.empareja()
        for ((motor, dice) in listOf("CONTEXTO" to "CONTEXTO", "PETICION" to "PETICION", "MEMORIA" to "MOTOR", "PARADO" to "APAGADO")) {
            c.cerebro.falla = motor
            falla(dice) { Casa.llama().generar(c.destino, token, Casa.pide()) { _, _ -> } }
        }
        c.cerebro.falla = null; c.cerebro.impedido = Tramas.Motivo.CALOR
        val antes = c.cerebro.generadas.get()
        falla("CALOR") { Casa.llama().generar(c.destino, token, Casa.pide()) { _, _ -> } }
        assertEquals(antes, c.cerebro.generadas.get())
    }

    // ——— ataques ———

    /** Va soltando un byte cada poco: el plazo es para todo, no por byte. */
    @Test fun clienteLentoAlEntrar() = Casa(Limites(primeraMs = 700)).use { c ->
        val s = atacante(c)
        val t = System.nanoTime()
        val trama = byteArrayOf(2, 0, 0, 1, 0)
        val cortado = runCatching { for (b in trama) { s.outputStream.write(b.toInt()); s.outputStream.flush(); Thread.sleep(100) }; repeat(100) { s.outputStream.write(32); s.outputStream.flush(); Thread.sleep(50) } }.isFailure
        assertTrue(cortado)
        assertTrue((System.nanoTime() - t) / 1_000_000 < 3000)
        // Y el que ni siquiera saluda.
        c.crudo().use { it.soTimeout = 3000; assertEquals(-1, runCatching { it.getInputStream().read() }.getOrDefault(-1)) }
    }

    /** Pide y no lee: la respuesta no se amontona sin fin ni ocupa el modelo para siempre. */
    @Test fun clienteQueNoLee() = Casa(Limites(atascoMs = 700, sinEntregar = 1 shl 20)).use { c ->
        val token = c.empareja()
        c.cerebro.palabras = 1_000_000; c.cerebro.palabra = "x".repeat(20_000)
        val s = atacante(c)
        s.manda(Tramas.ENTRAR, """{"v":1,"token":"$token"}"""); s.oye()
        s.manda(Tramas.GENERAR, String(Casa.pide()))
        Casa.hasta("empieza") { c.cerebro.generadas.get() == 1 }
        Casa.hasta("se le corta") { c.cerebro.alaVez.get() == 0 }
        assertTrue("${c.cerebro.ultima}", c.cerebro.ultima < 2000)
        c.cerebro.palabras = 1; c.cerebro.palabra = "sigo"
        assertEquals("sigo", Casa.llama().generar(c.destino, token, Casa.pide()) { _, _ -> }.getString("content"))
        s.close()
    }

    @Test fun cuerpoEnorme() = Casa().use { c ->
        // Sin token: más de 1 KB, ni se lee.
        atacante(c).use { s -> s.outputStream.write(byteArrayOf(2, 0x7f, -1, -1, -1)); s.outputStream.flush(); assertTrue(runCatching { s.oye() }.getOrNull() == null) }
        atacante(c).use { s -> s.outputStream.write(byteArrayOf(1, -1, -1, -1, -1)); s.outputStream.flush(); assertTrue(runCatching { s.oye() }.getOrNull() == null) }
        val token = c.empareja()
        falla("CONTEXTO") { Casa.llama().generar(c.destino, token, ByteArray(Tramas.MAX_PETICION + 1)) { _, _ -> } }
        // Con token pero sin respetar el tope: se corta.
        atacante(c).use { s ->
            s.manda(Tramas.ENTRAR, """{"v":1,"token":"$token"}"""); s.oye()
            s.outputStream.write(byteArrayOf(4, 0x40, 0, 0, 0)); s.outputStream.flush()
            assertTrue(runCatching { s.oye() }.getOrNull() == null)
        }
        // Hondo: leerlo tiraría la pila.
        val hondo = """{"messages":""" + "[".repeat(200_000) + "]".repeat(200_000) + "}"
        falla("PETICION") { Casa.llama().generar(c.destino, token, hondo.toByteArray()) { _, _ -> } }
        assertEquals(0, c.cerebro.generadas.get())
    }

    @Test fun basura() = Casa(Limites(primeraMs = 300), freno = AtomicLong().let { t -> Freno { t.addAndGet(1_000_000_000_000) } }).use { c ->
        val azar = Random(7)
        val token = c.empareja()
        repeat(40) { runCatching { c.crudo().use { s -> s.getOutputStream().write(ByteArray(azar.nextInt(3000)).also(azar::nextBytes)); s.getOutputStream().flush() } } }
        repeat(40) {
            runCatching { atacante(c).use { s ->
                if (it % 2 == 0) { s.manda(Tramas.ENTRAR, """{"v":1,"token":"$token"}"""); s.oye() }
                s.outputStream.write(ByteArray(azar.nextInt(3000)).also(azar::nextBytes)); s.outputStream.flush()
            } }
        }
        Casa.hasta("sigue vivo", 10_000) { runCatching { Casa.llama().estado(c.destino, token) }.isSuccess }
        assertEquals(0, c.cerebro.generadas.get())
        assertEquals(1, c.emparejados.lista().size)
    }

    /** Aquí todos vienen de la misma dirección: con el freno de verdad, los que molestan frenarían también al bueno. Eso lo mira [quienFallaMuchoEspera]. */
    @Test fun muchasConexionesNoLoTumbanNiDejanFueraAlQueYaEntro() = Casa(Limites(primeraMs = 1500, sinPasePorDireccion = 3), freno = AtomicLong().let { t -> Freno { t.addAndGet(1_000_000_000_000) } }).use { c ->
        val token = c.empareja()
        val (h, llamada, _) = larga(c, token)
        val abiertas = (1..200).mapNotNull { runCatching { c.crudo() }.getOrNull() }
        Thread.sleep(300)
        val hilos = Thread.getAllStackTraces().keys.count { it.name == "servidor-conexion" }
        assertTrue("$hilos", hilos <= 12)
        val antes = c.cerebro.ultima
        Casa.hasta("la respuesta sigue") { c.cerebro.ultima > antes + 20 }
        abiertas.forEach { runCatching { it.close() } }
        Casa.hasta("vuelve a dejar entrar") { runCatching { Casa.llama().estado(c.destino, token) }.isSuccess }
        llamada.cortar(); h.join(2000)
    }

    @Test fun quienFallaMuchoEspera() {
        val ahora = AtomicLong(1)
        Casa(freno = Freno(ahora::get)).use { c ->
            val token = c.empareja()
            repeat(Freno.LIBRES) { falla("NO_EMPAREJADO") { Casa.llama().estado(c.destino, "B".repeat(43)) } }
            // Ni el token bueno: no se llega a saludar.
            falla("NO_ESTA") { Casa.llama().estado(c.destino, token) }
            ahora.addAndGet(1_100_000_000)
            assertEquals(4096, Casa.llama().estado(c.destino, token).getInt("contexto"))
        }
        val f = Freno(ahora::get); val a = InetAddress.getByName("192.168.1.9"); val b = InetAddress.getByName("192.168.1.10")
        repeat(40) { f.fallo(a) }
        assertTrue(f.frenada(a)); assertFalse(f.frenada(b))
        ahora.addAndGet(Freno.MAX_S * 1_000_000_000); assertFalse(f.frenada(a))
    }

    @Test fun deFueraDeLaSubredNoSeAtiende() = Casa(vecina = { false }).use { c ->
        c.crudo().use { it.soTimeout = 3000; assertEquals(-1, runCatching { it.getInputStream().read() }.getOrDefault(-1)) }
        falla("NO_ESTA") { Casa.llama().emparejar(c.codigo(), "x") {} }
    }

    /** Lo que no es de la lista no existe: el servidor solo empareja, cuenta su estado y escribe. */
    @Test fun nadaMasQueGenerar() = Casa().use { c ->
        val token = c.empareja()
        for (tipo in listOf(0, 1, 2, 3, 5, 6, 16, 99, 255)) atacante(c).use { s ->
            s.manda(Tramas.ENTRAR, """{"v":1,"token":"$token"}"""); assertEquals(Tramas.ESTADO, s.oye()!!.tipo)
            s.manda(tipo, """{"ruta":"/etc/passwd"}""")
            assertEquals("""{"motivo":"PETICION"}""", s.oye()!!.let { String(it.datos) })
        }
        atacante(c).use { s -> s.manda(Tramas.GENERAR, String(Casa.pide())); assertEquals(Tramas.ERROR, s.oye()!!.tipo) }
        atacante(c).use { s -> s.manda(Tramas.ENTRAR, """{"v":2,"token":"$token"}"""); assertEquals("""{"motivo":"VERSION"}""", String(s.oye()!!.datos)) }
        // Una página web que lo intente solo encuentra una puerta cerrada.
        atacante(c).use { s -> s.outputStream.write("POST / HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray()); s.outputStream.flush(); assertNull(runCatching { s.oye() }.getOrNull()) }
        assertEquals(0, c.cerebro.generadas.get())
    }

    @Test fun elClienteSoloLlamaACasa() {
        val antes = com.zirakusa.telefonoservidor.cliente.Llamada.permitida
        com.zirakusa.telefonoservidor.cliente.Llamada.permitida = Tramas::deCasa
        try { for (d in listOf("8.8.8.8", "127.0.0.1", "169.254.1.1", "100.64.0.1", "224.0.0.1", "0.0.0.0", "ejemplo.com", "")) falla("DIRECCION") { Casa.llama().estado(Destino(d, 4000, ByteArray(32)), "x") } }
        finally { com.zirakusa.telefonoservidor.cliente.Llamada.permitida = antes }
    }

    /** Un servidor que se ha vuelto malo tampoco puede con Arka. */
    @Test fun laRespuestaTambienTieneTopes() = Casa().use { c ->
        val token = c.empareja()
        c.cerebro.palabras = 6; c.cerebro.palabra = "y".repeat(5 * 1024 * 1024)
        val r = assertThrows(FalloDelServidor::class.java) { Casa.llama().generar(c.destino, token, Casa.pide()) { _, _ -> } }
        assertTrue(r.motivo, r.motivo in setOf("SE_CORTO", "RESPUESTA"))
    }

    @Test fun variosALaVezConsuPropiaRespuesta() = Casa().use { c ->
        val tokens = (1..3).map { c.empareja("T$it") }
        c.cerebro.palabras = 20; c.cerebro.pausaMs = 2
        val bien = java.util.concurrent.atomic.AtomicInteger()
        tokens.map { t -> thread { repeat(5) { val r = Casa.llama().generar(c.destino, t, Casa.pide(t)) { _, _ -> }; if (r.getString("content") == "hola ".repeat(20)) bien.incrementAndGet() } } }.forEach { it.join(20_000) }
        assertEquals(15, bien.get())
        assertEquals(1, c.cerebro.maximoALaVez)
        // El final llega a Arka un instante antes de que el servidor suelte el turno.
        Casa.hasta("queda libre") { !c.escucha.ocupada }
    }

    /** El motor aprovecha lo leído solo para el mismo teléfono: tiene que saber cuál es, y no lo dice quien pregunta. */
    @Test fun elMotorSabeDeQuienEsCadaPregunta() = Casa().use { c ->
        val a = c.empareja("A"); val b = c.empareja("B")
        for (t in listOf(a, b, a)) Casa.llama().generar(c.destino, t, Casa.pide()) { _, _ -> }
        val (x, y, z) = c.cerebro.quienes
        assertEquals(x, z); assertTrue(x != y && x.isNotEmpty() && y.isNotEmpty())
        assertEquals(c.emparejados.lista().map { it.id }, listOf(x, y))
    }

    /** Diez con el mismo código a la vez: entra uno, y la persona ve una sola pregunta. */
    @Test fun elMismoCodigoAlaVez() = Casa(Limites(sinPase = 20, sinPasePorDireccion = 20)).use { c ->
        val codigo = c.codigo(); val salen = java.util.concurrent.CopyOnWriteArrayList<String>()
        val todos = (1..10).map { n -> kotlin.concurrent.thread { salen += try { Casa.llama().emparejar(codigo, "n$n") {}; "ENTRA" } catch (e: FalloDelServidor) { e.motivo } } }
        todos.forEach { it.join(15_000) }
        assertEquals(10, salen.size)
        assertEquals(1, salen.count { it == "ENTRA" }); assertEquals(1, c.preguntas.size); assertEquals(1, c.emparejados.lista().size)
    }

    /** Ya entró pero aún no ha pedido nada: al quitarlo, lo que pida después no llega al modelo. */
    @Test fun quitadoAntesDePedir() = Casa().use { c ->
        val token = c.empareja()
        atacante(c).use { s ->
            s.manda(Tramas.ENTRAR, """{"v":1,"token":"$token"}"""); assertEquals(Tramas.ESTADO, s.oye()!!.tipo)
            c.escucha.quitar(c.emparejados.lista().single().id)
            runCatching { s.manda(Tramas.GENERAR, String(Casa.pide())) }
            assertTrue(runCatching { s.oye() }.getOrNull() == null)
        }
        assertEquals(0, c.cerebro.generadas.get())
        falla("NO_EMPAREJADO") { Casa.llama().estado(c.destino, token) }
    }

    @Test fun jamasATodasLasDirecciones() {
        val p = Papeles.buenos
        Casa().use { c -> assertThrows(IllegalArgumentException::class.java) {
            com.zirakusa.arkaservidor.red.Escucha(InetAddress.getByName("0.0.0.0"), 0, com.zirakusa.arkaservidor.red.Tls.contexto(p.clave, p.certificado), { true }, c.emparejados, c.puerta, c.cerebro, { _, _ -> })
        } }
        assertArrayEquals(byteArrayOf(127, 0, 0, 1), Casa.aqui.address)
    }
}
