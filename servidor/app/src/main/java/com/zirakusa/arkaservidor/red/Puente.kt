package com.zirakusa.arkaservidor.red

import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import com.zirakusa.telefonoservidor.cliente.Llamada
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.locks.ReentrantLock
import javax.net.SocketFactory
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import org.json.JSONException
import org.json.JSONObject

/** Un lado del motor repartido: los bytes que quiere mandar al otro teléfono y los que llegan de él. En las pruebas, uno de mentira. */
interface Tubo {
    /** Cuántos dejó en [a]; 0 si en [ms] no hubo nada; -1 si se cortó. */
    fun saca(a: ByteArray, ms: Int): Int
    /** Espera si el motor va con retraso. Falso si se cortó. */
    fun mete(de: ByteArray, cuanto: Int): Boolean
    /** El motor lo nota enseguida, esté donde esté. */
    fun corta()
    fun suelta()
    /** Bytes de pesos ya puestos en el otro teléfono, y el total. */
    fun avance(): Pair<Long, Long> = 0L to 0L
    fun ritmo(suave: Boolean, hilos: Int) = Unit
}

/**
 * Lleva los bytes entre el motor y la conexión ya cifrada, en los dos sentidos. Quien llama da un latido cada poco y el otro
 * lo contesta: así se sabe que el otro sigue ahí aunque esté calculando, y cuánto tarda la red.
 */
class Puente(private val tubo: Tubo, private val entrada: DataInputStream, private val salida: OutputStream, private val latidoMs: Long, private val cierra: () -> Unit) {
    private val turno = ReentrantLock()

    /** [pulso]: lo que se cuenta en cada latido, o null si aquí solo se contestan. [oye] recibe (tipo, lo que dice) y devuelve la respuesta a un latido. */
    fun empieza(manos: Executor, pulso: (() -> JSONObject)?, oye: (Int, JSONObject) -> JSONObject?) {
        manos.execute { hasta { manda(pulso) } }
        manos.execute { hasta { recibe(oye) } }
    }

    private fun hasta(hace: () -> Unit) {
        try { hace() } catch (_: IOException) {} catch (_: RuntimeException) {
            // Lo que llega de fuera no puede tirar la app; se corta y ya.
        } finally { tubo.corta(); cierra() }
    }

    private fun manda(pulso: (() -> JSONObject)?) {
        val b = ByteArray(TROZO)
        var ultimo = System.nanoTime() - latidoMs * 1_000_000
        while (true) {
            if (pulso != null && System.nanoTime() - ultimo >= latidoMs * 1_000_000) {
                ultimo = System.nanoTime()
                val dice = pulso().put("t", ultimo).toString().toByteArray()
                turno.withLock { Tramas.escribe(salida, Tramas.PULSO, dice) }
            }
            val n = tubo.saca(b, latidoMs.toInt())
            if (n < 0) return
            if (n > 0) turno.withLock { Tramas.escribe(salida, Tramas.DATOS, b.copyOf(n)) }
        }
    }

    private fun recibe(oye: (Int, JSONObject) -> JSONObject?) {
        val b = ByteArray(TROZO)
        while (true) {
            val tipo = entrada.read()
            if (tipo < 0) return
            val largo = entrada.readInt()
            if (tipo == Tramas.DATOS) {
                if (largo !in 1..Tramas.MAX_DATOS) throw Tramas.Mala("LARGA")
                var faltan = largo
                while (faltan > 0) {
                    val n = entrada.read(b, 0, minOf(b.size, faltan))
                    if (n < 0) throw EOFException()
                    if (!tubo.mete(b, n)) return
                    faltan -= n
                }
                continue
            }
            if (tipo != Tramas.PULSO && tipo != Tramas.ECO || largo !in 0..Tramas.MAX_PRIMERA) throw Tramas.Mala("TIPO")
            val cuerpo = ByteArray(largo).also(entrada::readFully)
            if (Tramas.honda(cuerpo, 4)) throw Tramas.Mala("HONDA")
            val dice = try { JSONObject(String(cuerpo)) } catch (_: JSONException) { throw Tramas.Mala("JSON") }
            val contesta = oye(tipo, dice) ?: continue
            if (tipo != Tramas.PULSO) continue
            // Si se está mandando algo no se espera: eso mismo ya dice que se sigue aquí.
            if (turno.tryLock()) try { Tramas.escribe(salida, Tramas.ECO, contesta.put("t", dice.optLong("t")).toString().toByteArray()) } finally { turno.unlock() }
        }
    }

    companion object {
        /** Los dos teléfonos tienen que llevar el mismo motor: el protocolo de ggml y el commit de llama.cpp (lo comprueba una prueba). */
        const val VERSION = "12.0.0-e922afc6eaaf"
        const val PARA = "repartir"
        /** Con la cabecera, cabe en un registro de TLS. */
        const val TROZO = 16_000
    }
}

/** El código que enseña un ayudante. Empieza distinto que el de un servidor: así Arka dice que ese código no es para ella. */
object CodigoDeAyudante {
    private const val INICIO = "arkaayudante:"
    fun escribe(c: CodigoDeEmparejar) = INICIO + c.escrito().removePrefix(CodigoDeEmparejar.INICIO)

    /** NO_ES, DE_SERVIDOR, OTRA_VERSION o NO_ES_DE_CASA. */
    fun lee(escrito: String): CodigoDeEmparejar {
        val t = escrito.trim()
        if (t.startsWith(CodigoDeEmparejar.INICIO)) throw FalloDelServidor("DE_SERVIDOR")
        if (!t.startsWith(INICIO)) throw FalloDelServidor("NO_ES")
        val c = try { CodigoDeEmparejar.lee(CodigoDeEmparejar.INICIO + t.removePrefix(INICIO)) } catch (e: CodigoDeEmparejar.Malo) { throw FalloDelServidor(e.problema.name) }
        // El reparto va solo por la Wi-Fi de casa.
        if (c.red != null) throw FalloDelServidor("OTRA_VERSION")
        return c
    }
}

/** El ayudante de este teléfono: dónde está y con qué se entra. Va entero en el [Cofre]. */
class Ayudante(val nombre: String, val destino: Destino, val token: String) {
    fun escrito() = JSONObject().put("nombre", nombre).put("direccion", destino.direccion).put("puerto", destino.puerto).put("huella", B64.escribe(destino.huella)).put("token", token).toString()
    override fun toString() = "Ayudante"

    companion object {
        fun lee(escrito: String?): Ayudante? = runCatching { JSONObject(escrito!!).let { Ayudante(it.getString("nombre"), Destino(it.getString("direccion"), it.getInt("puerto"), B64.lee(it.getString("huella"))!!), it.getString("token")) } }.getOrNull()

        fun empareja(codigo: CodigoDeEmparejar, yo: String, enchufes: SocketFactory, espera: () -> Unit): Ayudante {
            val (token, nombre) = Llamada(enchufes, para = Puente.PARA).emparejar(codigo, yo, espera)
            return Ayudante(nombre, Destino(codigo.direccion, codigo.puerto, codigo.huella), token)
        }
    }
}

/** La conexión del principal con su ayudante. Existe mientras el modelo está abierto; al acabarse, por lo que sea, lo dice una vez. */
class Socio(ayudante: Ayudante, enchufes: SocketFactory, private val tubo: Tubo, latidoMs: Long, silencioMs: Int, pulso: () -> JSONObject, eco: (Int, JSONObject) -> Unit, private val seFue: () -> Unit) {
    private val llamada = Llamada(enchufes, silencioMs = silencioMs)
    private val dentro = CompletableFuture<Long>()
    @Volatile var acabado = false
        private set

    init {
        thread(isDaemon = true, name = "servidor-ayudante") {
            try {
                var presta = 0L
                llamada.repartir(ayudante.destino, ayudante.token, Puente.VERSION, { dice ->
                    if (dice.optString("papel") != "ayudante") throw FalloDelServidor("ES_SERVIDOR")
                    if (dice.optBoolean("ocupado")) throw FalloDelServidor("OCUPADO")
                    presta = dice.optLong("presta")
                }) { entrada, salida ->
                    val fin = CompletableFuture<Unit>()
                    Puente(tubo, entrada, salida, latidoMs) { llamada.caida(); fin.complete(Unit) }.empieza({ thread(isDaemon = true, name = "servidor-puente", block = it::run) }, pulso) { tipo, dice ->
                        if (tipo == Tramas.ECO) eco(((System.nanoTime() - dice.optLong("t")) / 1_000_000).coerceIn(0, 60_000).toInt(), dice)
                        null
                    }
                    dentro.complete(presta)
                    fin.get()
                }
            } catch (e: FalloDelServidor) { dentro.completeExceptionally(e) } finally {
                tubo.corta()
                dentro.completeExceptionally(FalloDelServidor("SE_CORTO"))
                acabado = true
                seFue()
            }
        }
    }

    /** La memoria que presta, cuando ya está dentro. */
    fun espera(): Long = try { dentro.get() } catch (e: ExecutionException) { throw e.cause as? FalloDelServidor ?: FalloDelServidor("SE_CORTO") }

    fun corta() { tubo.corta(); llamada.cortar() }
}
