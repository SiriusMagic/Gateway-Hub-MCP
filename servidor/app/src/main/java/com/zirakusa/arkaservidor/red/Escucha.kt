package com.zirakusa.arkaservidor.red

import com.zirakusa.arkaservidor.motor.FalloDelMotor
import com.zirakusa.arkaservidor.motor.Oyente
import com.zirakusa.arkaservidor.motor.Peticion
import com.zirakusa.telefonoservidor.Trama
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.Tramas.Motivo
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import org.json.JSONObject

/** Quien contesta: el modelo, o en las pruebas uno de mentira. */
interface Cerebro {
    /** `nombre`, `modelo`, `contexto`, `ritmo`. Nada más del teléfono sale de aquí. */
    fun estado(): JSONObject
    /** Por qué no se puede ahora, o null. */
    fun impide(): Motivo? = null
    /** [quien] es el teléfono emparejado que pregunta. */
    fun generar(quien: String, peticion: ByteArray, oyente: Oyente): ByteArray
    fun parar()
    /** Solo en un ayudante. Con esto no se contesta a Arka, y sin esto no se reparte nada. */
    val prestamo: Prestamo? get() = null
}

/** Memoria y procesador para el modelo de otro Arka Servidor. Por aquí pasan números, no texto. */
interface Prestamo {
    fun tubo(): Tubo
    /** Trabaja hasta que [tubo] se corta. */
    fun atiende(quien: String, tubo: Tubo)
    /** Lo que el principal cuenta en cada latido, y lo que se le contesta. */
    fun pulso(dice: JSONObject): JSONObject
}

/** Los topes, juntos: las pruebas los encogen para no esperar. */
class Limites(
    val conexiones: Int = 24,
    val sinPase: Int = 8,
    val sinPasePorDireccion: Int = 3,
    /** Saludo y primera trama, todo junto: ir despacio no alarga el plazo. */
    val primeraMs: Long = 10_000,
    val peticionMs: Long = 60_000,
    val preguntaMs: Long = 60_000,
    val atascoMs: Long = 20_000,
    val sinEntregar: Int = 2 * 1024 * 1024,
    val latidoMs: Long = Tramas.LATIDO_MS,
    val enCola: Int = 2,
    /** De un principal que no dice nada en este tiempo, ni un latido, se da por hecho que se fue. */
    val silencioMs: Int = Tramas.SILENCIO_MS,
)

/**
 * El único sitio de la app que abre un puerto. Existe mientras está encendido: crear uno escucha y [apagar] lo cierra con
 * todo lo que tenga abierto. Se ata a una dirección concreta y no atiende a nadie de fuera de [vecina].
 */
class Escucha(
    private val direccion: InetAddress,
    puerto: Int,
    private val tls: SSLContext,
    private val vecina: (InetAddress) -> Boolean,
    private val emparejados: Emparejados,
    private val puerta: Puerta,
    private val cerebro: Cerebro,
    /** Enseña «¿Dejar entrar a…?». Se cancela si el otro se va o pasa el tiempo. */
    private val pregunta: (String, CompletableFuture<Boolean>) -> Unit,
    private val cambio: () -> Unit = {},
    private val limites: Limites = Limites(),
    private val freno: Freno = Freno(),
    /** Los del otro papel de este teléfono: se les dice que ahora no, sin tomarlos por desconocidos. */
    private val delOtroPapel: Emparejados? = null,
) {
    private val apagada = AtomicBoolean()
    private val conexiones: MutableSet<Conexion> = ConcurrentHashMap.newKeySet()
    private val sinPase = HashMap<InetAddress, Int>()
    private val turnos = Turnos(limites.enCola)
    private val preguntando = AtomicBoolean()
    private val prestando = AtomicBoolean()
    private val reloj = Executors.newScheduledThreadPool(1) { hilo(it, "servidor-reloj") }
    private val manos = ThreadPoolExecutor(0, limites.conexiones * 3, 5, TimeUnit.SECONDS, SynchronousQueue()) { hilo(it, "servidor-conexion") }
    private val socket = ServerSocket()
    private val portero = hilo({ acepta() }, "servidor-puerta")

    val puerto: Int
    val ocupada get() = turnos.ocupado || prestando.get()

    init {
        require(!direccion.isAnyLocalAddress) { "TODAS" }
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(direccion, puerto), 16)
        } catch (e: IOException) { runCatching { socket.close() }; reloj.shutdownNow(); manos.shutdownNow(); throw e }
        this.puerto = socket.localPort
        portero.start()
    }

    private fun hilo(r: Runnable, nombre: String) = Thread(r, nombre).apply { isDaemon = true }

    private fun acepta() {
        while (!apagada.get()) {
            val s = try { socket.accept() } catch (_: IOException) { if (socket.isClosed) return else continue }
            val de = s.inetAddress
            if (!vecina(de) || freno.frenada(de) || !reserva(de)) { runCatching { s.close() }; continue }
            val c = Conexion(s, de)
            conexiones += c
            try { manos.execute(c) } catch (_: Exception) { c.suelta() }
        }
    }

    private fun reserva(de: InetAddress): Boolean = synchronized(sinPase) {
        val suyas = sinPase[de] ?: 0
        if (conexiones.size >= limites.conexiones || suyas >= limites.sinPasePorDireccion || sinPase.values.sum() >= limites.sinPase) return false
        sinPase[de] = suyas + 1
        true
    }

    private fun libera(de: InetAddress) = synchronized(sinPase) { val n = (sinPase[de] ?: 1) - 1; if (n > 0) sinPase[de] = n else sinPase.remove(de) }

    /** Quita un teléfono y corta lo que tenga abierto, aunque esté a media respuesta. */
    fun quitar(id: String) {
        emparejados.quitar(id)
        for (c in conexiones) if (c.quien == id) c.corta()
        cambio()
    }

    /** Cierra el puerto y todas las conexiones. Al volver ya no hay quien escuche. */
    fun apagar() {
        if (!apagada.compareAndSet(false, true)) return
        puerta.cerrar()
        runCatching { socket.close() }
        for (c in conexiones) c.corta()
        // Mientras ese hilo no salga de esperar, el sistema mantiene el puerto unos milisegundos más.
        portero.join(1_000)
        reloj.shutdownNow()
        manos.shutdown()
    }

    private inner class Conexion(private val cruda: Socket, private val de: InetAddress) : Runnable {
        @Volatile var quien: String? = null
        private val cortada = AtomicBoolean()
        private val conPase = AtomicBoolean()
        private val generando = AtomicBoolean()

        fun corta() {
            cortada.set(true)
            // La de dentro: cerrar TLS por las buenas puede quedarse esperando a quien no lee.
            runCatching { cruda.close() }
            para()
        }

        /** Con el candado, la orden de parar nunca cae sobre la respuesta del siguiente. */
        private fun para() = synchronized(generando) { if (generando.get()) cerebro.parar() }

        fun suelta() {
            corta()
            if (conexiones.remove(this) && conPase.compareAndSet(false, true)) libera(de)
        }

        private fun plazo(ms: Long): ScheduledFuture<*> = reloj.schedule({ corta() }, ms, TimeUnit.MILLISECONDS)

        override fun run() {
            try {
                if (apagada.get()) return
                cruda.tcpNoDelay = true
                val plazo = plazo(limites.primeraMs)
                val s = tls.socketFactory.createSocket(cruda, null, cruda.port, true) as SSLSocket
                s.useClientMode = false
                Tls.ajusta(s)
                val entrada: DataInputStream
                val trama = try {
                    s.startHandshake()
                    entrada = DataInputStream(s.inputStream)
                    Tramas.lee(entrada, Tramas.MAX_PRIMERA) ?: return
                } catch (e: IOException) { if (!apagada.get()) freno.fallo(de); throw e }
                plazo.cancel(false)
                val dice = runCatching { if (Tramas.honda(trama.datos, 4)) null else JSONObject(String(trama.datos)) }.getOrNull()
                when {
                    dice == null || trama.tipo != Tramas.EMPAREJAR && trama.tipo != Tramas.ENTRAR -> { freno.fallo(de); error(s, Motivo.PETICION) }
                    dice.optInt("v") != Tramas.VERSION -> error(s, Motivo.VERSION)
                    trama.tipo == Tramas.EMPAREJAR -> empareja(s, dice)
                    else -> entra(s, entrada, dice)
                }
            } catch (_: IOException) {
            } catch (_: RuntimeException) {
                // Lo que llega de fuera no puede tirar la app. No se anota nada: podría citar la conversación.
            } finally { suelta() }
        }

        private fun error(s: SSLSocket, m: Motivo) {
            val plazo = plazo(ADIOS_MS)
            Tramas.escribe(s.outputStream, Tramas.ERROR, JSONObject().put("motivo", m.name).toString().toByteArray())
            // Se espera a que el otro cierre: cerrar con algo suyo sin leer borraría el aviso por el camino.
            runCatching { val b = ByteArray(1024); var n = 0; while (n < 64 && s.inputStream.read(b) >= 0) n++ }
            plazo.cancel(false)
        }

        private fun empareja(s: SSLSocket, dice: JSONObject) {
            // El código de un ayudante es para otro Arka Servidor, y el de un servidor, para Arka.
            if ((dice.optString("para") == Puente.PARA) != (cerebro.prestamo != null)) return error(s, Motivo.PETICION)
            if (!puerta.gasta(dice.optString("codigo"))) { freno.fallo(de); return error(s, Motivo.CODIGO) }
            if (!preguntando.compareAndSet(false, true)) return error(s, Motivo.OCUPADO)
            val nombre = Tramas.nombre(dice.optString("nombre"), "Arka")
            val si = CompletableFuture<Boolean>()
            val dejado = try {
                pregunta(nombre, si)
                val fin = System.nanoTime() + limites.preguntaMs * 1_000_000
                var r = false
                while (true) {
                    // Cada latido comprueba también que el otro sigue ahí.
                    Tramas.escribe(s.outputStream, Tramas.ESPERA, NADA)
                    val queda = (fin - System.nanoTime()) / 1_000_000
                    if (queda <= 0 || apagada.get()) break
                    try { r = si.get(minOf(queda, limites.latidoMs), TimeUnit.MILLISECONDS); break } catch (_: TimeoutException) {}
                }
                r
            } finally { si.cancel(false); preguntando.set(false) }
            if (!dejado || apagada.get()) return error(s, Motivo.NO_DEJADO)
            val (e, token) = emparejados.nuevo(nombre, System.currentTimeMillis()) ?: return error(s, Motivo.OCUPADO)
            try {
                Tramas.escribe(s.outputStream, Tramas.EMPAREJADO, JSONObject().put("token", token).put("nombre", cerebro.estado().optString("nombre")).toString().toByteArray())
                freno.bien(de)
            } catch (x: IOException) { emparejados.quitar(e.id); throw x } finally { cambio() }
            // El token llegó o no llegó: si el otro no confirma cerrando, el teléfono queda en la lista y se puede quitar.
            val plazo = plazo(ADIOS_MS)
            runCatching { s.inputStream.read() }
            plazo.cancel(false)
        }

        private fun entra(s: SSLSocket, entrada: DataInputStream, dice: JSONObject) {
            val yo = emparejados.de(dice.optString("token"))
            if (yo == null && delOtroPapel?.de(dice.optString("token")) != null) return error(s, Motivo.APAGADO)
            if (yo == null) { freno.fallo(de); return error(s, Motivo.NO_EMPAREJADO) }
            quien = yo.id
            // Otra vez, ya apuntado: si lo quitaron entre medias, [quitar] no vio esta conexión.
            if (!emparejados.esta(yo.id)) return
            freno.bien(de)
            if (conPase.compareAndSet(false, true)) libera(de)
            Tramas.escribe(s.outputStream, Tramas.ESTADO, cerebro.estado().put("ocupado", ocupada).toString().toByteArray())
            val plazo = plazo(limites.peticionMs)
            val t = Tramas.lee(entrada, Tramas.MAX_PETICION)
            plazo.cancel(false)
            if (t == null) return
            val prestamo = cerebro.prestamo
            if (prestamo != null) return if (t.tipo == Tramas.REPARTIR) reparte(s, entrada, t, prestamo) else error(s, Motivo.PETICION)
            if (t.tipo != Tramas.GENERAR) return error(s, Motivo.PETICION)
            val limpia = try { Peticion.limpia(t.datos) } catch (_: Peticion.Mala) { return error(s, Motivo.PETICION) }
            cerebro.impide()?.let { return error(s, it) }
            genera(s, entrada, limpia)
        }

        private fun reparte(s: SSLSocket, entrada: DataInputStream, t: Trama, prestamo: Prestamo) {
            val version = if (Tramas.honda(t.datos, 4)) null else runCatching { JSONObject(String(t.datos)).optString("reparto") }.getOrNull()
            if (version != Puente.VERSION) return error(s, Motivo.VERSION)
            cerebro.impide()?.let { return error(s, it) }
            // Un principal a la vez.
            if (!prestando.compareAndSet(false, true)) return error(s, Motivo.OCUPADO)
            var tubo: Tubo? = null
            try {
                tubo = prestamo.tubo()
                Tramas.escribe(s.outputStream, Tramas.LISTO, NADA)
                s.soTimeout = limites.silencioMs
                val puente = Puente(tubo, entrada, s.outputStream, limites.latidoMs, ::corta)
                puente.empieza(manos, null) { _, dice -> prestamo.pulso(dice) }
                cambio()
                if (!cortada.get()) prestamo.atiende(quien.orEmpty(), tubo)
            } finally {
                tubo?.corta(); corta(); tubo?.suelta()
                prestando.set(false)
                cambio()
            }
        }

        private fun genera(s: SSLSocket, entrada: DataInputStream, peticion: ByteArray) {
            val dejado = AtomicBoolean()
            val seFue = CompletableFuture<Unit>()
            // Si el otro para, se va o dice cualquier otra cosa, se deja.
            manos.execute { runCatching { Tramas.lee(entrada, 16) }; dejado.set(true); para(); seFue.complete(Unit) }
            val salida = Salida(s, seFue)
            try {
                val turno = Any()
                val entro = turnos.entrar(turno, { dejado.get() || cortada.get() }) { salida.pon(Tramas.ESPERA, JSONObject().put("delante", it).toString().toByteArray()) }
                if (!entro) return if (dejado.get() || cortada.get()) Unit else salida.acaba(Motivo.OCUPADO)
                cambio()
                try {
                    generando.set(true)
                    val sigue = { if (dejado.get() || cortada.get() || apagada.get()) throw Dejado() }
                    val r = try {
                        sigue()
                        cerebro.generar(quien.orEmpty(), peticion, object : Oyente {
                            override fun trozo(nuevo: ByteArray) { sigue(); salida.pon(Tramas.TROZO, nuevo) }
                            override fun leido(van: Int, total: Int) { sigue(); if (total > 512) salida.pon(Tramas.ESPERA, JSONObject().put("van", van).put("total", total).toString().toByteArray()) }
                        })
                    } catch (e: FalloDelMotor) {
                        // «PARADO» sin que lo pidiera este teléfono: se apagó o hizo falta parar por calor.
                        return salida.acaba(when (e.message) { "CONTEXTO" -> Motivo.CONTEXTO; "PETICION" -> Motivo.PETICION; "PARADO" -> cerebro.impide() ?: Motivo.APAGADO; else -> Motivo.MOTOR })
                    }
                    salida.acaba(Tramas.FIN, r)
                } finally {
                    synchronized(generando) { generando.set(false) }
                    turnos.salir(turno)
                    cambio()
                }
            } catch (_: Dejado) {
            } finally { salida.cierra() }
        }

        /** Escribe por su cuenta: el modelo no espera a quien lee despacio, y a quien no lee se le corta. */
        private inner class Salida(private val s: SSLSocket, private val seFue: CompletableFuture<Unit>) {
            private val cola = LinkedBlockingQueue<Pair<Int, ByteArray>>()
            private val pendiente = AtomicInteger()
            private val empezo = AtomicLong(0)
            private val terminado = CompletableFuture<Unit>()
            private val vigia = reloj.scheduleWithFixedDelay({
                val e = empezo.get()
                if (e != 0L && System.nanoTime() - e > limites.atascoMs * 1_000_000) corta()
            }, 500.coerceAtMost(limites.atascoMs.toInt()).toLong(), 500.coerceAtMost(limites.atascoMs.toInt()).toLong(), TimeUnit.MILLISECONDS)

            init {
                manos.execute {
                    try {
                        while (true) {
                            val (tipo, datos) = cola.poll(limites.latidoMs, TimeUnit.MILLISECONDS) ?: (Tramas.ESPERA to NADA)
                            if (tipo == CERRAR) break
                            empezo.set(System.nanoTime())
                            Tramas.escribe(s.outputStream, tipo, datos)
                            empezo.set(0)
                            pendiente.addAndGet(-datos.size)
                        }
                    } catch (_: Exception) { corta() } finally { empezo.set(0); terminado.complete(Unit) }
                }
            }

            fun pon(tipo: Int, datos: ByteArray) {
                if (pendiente.addAndGet(datos.size) > limites.sinEntregar) { corta(); throw Dejado() }
                cola.put(tipo to datos)
            }

            fun acaba(m: Motivo) = acaba(Tramas.ERROR, JSONObject().put("motivo", m.name).toString().toByteArray())
            fun acaba(tipo: Int, datos: ByteArray) { cola.put(tipo to datos) }

            fun cierra() {
                cola.put(CERRAR to NADA)
                runCatching { terminado.get(limites.atascoMs + 1000, TimeUnit.MILLISECONDS) }
                vigia.cancel(false)
                // Lo último ya salió; se le deja un momento para leerlo y cerrar.
                if (!cortada.get()) runCatching { seFue.get(ADIOS_MS, TimeUnit.MILLISECONDS) }
            }
        }
    }

    /** La generación ya no la quiere nadie. */
    private class Dejado : RuntimeException() { override fun fillInStackTrace() = this }

    private companion object {
        val NADA = "{}".toByteArray()
        const val CERRAR = -1
        const val ADIOS_MS = 2_000L
    }
}
