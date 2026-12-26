package com.zirakusa.arkaservidor.red

import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.RedDirecta
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * La red que crea este teléfono cuando no hay router. Solo toca el grupo que lleva el nombre que se apuntó en [marca]: uno
 * de otra app o de otro uso de Wi-Fi Direct no se quita nunca. [empieza] y [acaba] esperan; no son para el hilo de la pantalla.
 */
class GrupoDirecto(
    private val p2p: P2p,
    /** Nombre y clave, para que Arka vuelva a entrar sin escanear cada vez. */
    private val cofre: Cofre,
    private val marca: Marca,
    private val sitio: (String) -> Sitio?,
    private val tiempos: Tiempos = Tiempos(),
    /** La red se fue o cambió de dirección. */
    private val seFue: () -> Unit,
) {
    enum class Por { NO_TIENE, WIFI_APAGADA, OCUPADO, PERMISO, FALLO, DEJADO }
    class Fallo(val por: Por) : Exception(por.name)

    /** El nombre del grupo que creó esta app; sobrevive a que Android mate el proceso. */
    interface Marca { var nombre: String? }

    class Tiempos(val respuestaMs: Long = 5_000, val aparecerMs: Long = 15_000, val pasoMs: Long = 250, val rondaMs: Long = 5_000, val otraVezMs: Long = 1_000)

    private var abierto = false
    /** Android aceptó crear el grupo, o puede que sí: hay que comprobar que no quede. */
    @Volatile private var pedido = 0L
    @Volatile private var visto = false
    private class Aqui(val nombre: String, val sitio: Sitio, val interfaz: String)
    @Volatile private var aqui: Aqui? = null
    private var ronda: ScheduledExecutorService? = null

    /** Vuelve con la red creada y la dirección de este teléfono en ella. [sigue] falso: ya no se quiere. */
    fun empieza(sigue: () -> Boolean): Pair<RedDirecta, Sitio> {
        if (!p2p.hay) throw Fallo(Por.NO_TIENE)
        if (!p2p.encendida) throw Fallo(Por.WIFI_APAGADA)
        if (!p2p.abre(::mira)) throw Fallo(Por.NO_TIENE)
        abierto = true
        // Uno nuestro de una vez en que Android mató la app: fuera. Uno ajeno: se deja en paz y se dice.
        if (!despeja()) throw Fallo(Por.OCUPADO)
        val quiero = if (p2p.elige) credenciales() else null
        crea(quiero, sigue)
        val fin = ahora() + tiempos.aparecerMs
        while (true) {
            if (!sigue()) throw Fallo(Por.DEJADO)
            val g = grupo()
            if (g != null && g.esDeAqui && g.red.isNotEmpty() && (quiero == null || g.red == quiero.nombre)) {
                visto = true
                marca.nombre = g.red
                val s = sitio(g.interfaz)
                val red = quiero ?: RedDirecta.de(g.red, g.clave)
                if (s != null && red != null) {
                    aqui = Aqui(g.red, s, g.interfaz)
                    ronda = Executors.newSingleThreadScheduledExecutor { Thread(it, "servidor-red").apply { isDaemon = true } }
                        // Por si Android no avisa: algunos no lo hacen con la ubicación apagada.
                        .also { r -> r.scheduleWithFixedDelay({ runCatching { mira() } }, tiempos.rondaMs, tiempos.rondaMs, TimeUnit.MILLISECONDS) }
                    return red to s
                }
            }
            if (ahora() > fin) throw Fallo(Por.FALLO)
            Thread.sleep(tiempos.pasoMs)
        }
    }

    private fun crea(red: RedDirecta?, sigue: () -> Boolean) {
        repeat(INTENTOS) { vez ->
            if (!sigue()) throw Fallo(Por.DEJADO)
            // Antes de pedirlo: si Android mata la app entre medias, la próxima vez se reconoce.
            if (red != null) marca.nombre = red.nombre
            pedido = ahora()
            // Sin respuesta puede que lo cree igual: [pedido] se queda puesto.
            val r = espera<P2p.Fallo?> { p2p.crea(red, it) } ?: throw Fallo(Por.FALLO)
            val por = r.que ?: return
            pedido = 0
            if (por == P2p.Fallo.NO_TIENE) throw Fallo(Por.NO_TIENE)
            if (por == P2p.Fallo.PERMISO) throw Fallo(Por.PERMISO)
            if (vez == INTENTOS - 1) throw Fallo(if (por == P2p.Fallo.OCUPADO) Por.OCUPADO else Por.FALLO)
            Thread.sleep(tiempos.otraVezMs)
        }
    }

    /**
     * El mismo nombre y la misma clave cada vez, hasta [renueva]. Si fueran nuevos en cada encendido, habría que escanear
     * cada vez, y quien ya está emparejado no gana ni pierde nada: lo que protege es la huella y el token.
     */
    private fun credenciales(): RedDirecta {
        cofre.lee()?.split('\n')?.takeIf { it.size == 2 }?.let { (n, c) -> RedDirecta.de(n, c) }?.let { return it }
        // B64 trae «-» y «_»; tras «DIRECT-» van dos letras o números.
        val azar = B64.escribe(Emparejados.azar(24)).filter(Char::isLetterOrDigit)
        val nueva = checkNotNull(RedDirecta.de("DIRECT-${azar.take(2)}-Arka${azar.substring(2, 8)}", B64.escribe(Emparejados.azar(CLAVE_BYTES))))
        cofre.guarda("${nueva.nombre}\n${nueva.clave}")
        return nueva
    }

    /** Algo cambió: si la red ya no es la que se creó, se avisa. */
    private fun mira() {
        val a = aqui ?: return
        if (!p2p.encendida || sitio(a.interfaz) != a.sitio) return cae()
        p2p.grupo { g -> if (g == null || !g.esDeAqui || g.red != a.nombre) cae() }
    }

    @Synchronized private fun cae() { if (aqui != null) { aqui = null; seFue() } }

    /** Quita el grupo, también si Android todavía lo estaba creando, y deja de escuchar. */
    fun acaba() {
        synchronized(this) { aqui = null }
        ronda?.shutdownNow()
        if (!abierto) return
        abierto = false
        try {
            if (pedido != 0L) {
                val fin = ahora() + tiempos.aparecerMs
                while (ahora() < fin) {
                    val g = espera(p2p::grupo)
                    if (g?.que == null) { if (g != null && (visto || ahora() - pedido > tiempos.respuestaMs)) { marca.nombre = null; break } }
                    // Antes de Android 10 el nombre lo pone el sistema: si no había ninguno y se pidió, es este.
                    else if (nuestro(g.que) || !p2p.elige && !visto && g.que.esDeAqui) { visto = true; marca.nombre = g.que.red; espera<Unit> { d -> p2p.quita { d(Unit) } } }
                    else { marca.nombre = null; break }
                    Thread.sleep(tiempos.pasoMs)
                }
            } else marca.nombre = null
        } finally { p2p.cierra() }
    }

    private fun nuestro(g: Grupo) = g.esDeAqui && g.red.isNotEmpty() && g.red == marca.nombre

    /** Quita uno nuestro si lo hay. Falso si queda otro. */
    private fun despeja(): Boolean {
        val fin = ahora() + tiempos.respuestaMs
        while (true) {
            val g = grupo() ?: return true
            if (!nuestro(g) || ahora() > fin) return false
            espera<Unit> { d -> p2p.quita { d(Unit) } }
            Thread.sleep(tiempos.pasoMs)
        }
    }

    /** Al abrir la app: si Android la mató con la red creada, se quita sin esperar a que se encienda otra vez. */
    fun limpia() {
        if (marca.nombre == null || !p2p.hay || !p2p.encendida || !p2p.abre {}) return
        try { despeja(); marca.nombre = null } catch (_: Fallo) {} finally { p2p.cierra() }
    }

    /** Otro nombre y otra clave la próxima vez: al quitar un teléfono, el suyo deja de abrir la red. */
    fun renueva() = cofre.borra()

    private fun grupo(): Grupo? = (espera(p2p::grupo) ?: throw Fallo(Por.FALLO)).que

    private class Dicho<T>(val que: T)
    /** Null si Android no contesta. */
    private fun <T> espera(pide: ((T) -> Unit) -> Unit): Dicho<T>? {
        val f = CompletableFuture<Dicho<T>>()
        pide { f.complete(Dicho(it)) }
        return try { f.get(tiempos.respuestaMs, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) { null }
    }

    private fun ahora() = System.nanoTime() / 1_000_000

    private companion object { const val INTENTOS = 3; const val CLAVE_BYTES = 24 }
}
