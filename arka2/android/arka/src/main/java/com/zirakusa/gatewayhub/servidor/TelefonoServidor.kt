package com.zirakusa.gatewayhub.servidor

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.KeystoreSecret
import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import com.zirakusa.telefonoservidor.cliente.Llamada
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory
import org.json.JSONObject

/** Lo que la interfaz puede saber. Ni el token, ni la huella, ni la dirección, ni la red. [directo]: por Wi-Fi Direct, sin router. */
data class EstadoDelServidor(val emparejado: Boolean, val nombre: String, val modelo: String, val contexto: Int, val directo: Boolean = false)

/**
 * El otro teléfono de la persona, con Arka Servidor, visto desde aquí. Arka solo llama: a la dirección y a la huella del QR,
 * y siempre por la Wi-Fi de casa o por la red directa de ese teléfono, aunque el resto de internet vaya por datos o por una VPN.
 * El token y la clave de esa red están cerrados en el Keystore: el token solo sale hacia ese teléfono, y la clave, hacia Android. Lo que contesta es texto: de aquí no va a las órdenes de Arka.
 *
 * Esta es la segunda y última puerta de `:arka` a la red; la otra es la «Salida a internet». Aquí no se ocultan códigos ni
 * claves como allí: el otro teléfono es de la persona, lo eligió con un toque en cada uno, y va cifrado hasta él.
 */
class TelefonoServidor internal constructor(context: Context, private val redes: Redes, private val enlaces: Enlaces = Enlaces(redes)) {
    constructor(context: Context) : this(context, RedesDeAndroid(context))

    private val app = context.applicationContext
    private val token = KeystoreSecret(app, "telefono_servidor")
    /** La de la red directa; el nombre de la red no es secreto y va con los datos. */
    private val clave = KeystoreSecret(app, "telefono_servidor_red")
    private val datos = app.getSharedPreferences("telefono_servidor", Context.MODE_PRIVATE)
    private val hilo = uno("arka-servidor")
    /** Preguntar cómo está no espera a que acabe de escribir. */
    private val mirador = uno("arka-servidor-estado")
    /** Sube con cada «Detener»: lo que se pidió antes ya no sale ni contesta. */
    private val cortes = AtomicInteger()
    private val ahora = AtomicReference<Llamada?>()

    fun <T> en(hacer: TelefonoServidor.() -> T, fin: (Result<T>) -> Unit) = mirador.execute { fin(runCatching { hacer() }) }

    // Un token que no se pudo guardar, o que se borró con «Borrar todas las credenciales», es no tener ninguno.
    fun estado() = if (destino() == null || !token.present) EstadoDelServidor(false, "", "", 0)
        else EstadoDelServidor(true, datos.getString("nombre", "").orEmpty(), datos.getString("modelo", "").orEmpty(), datos.getInt("contexto", 0), datos.contains("red"))

    private fun destino(): Destino? {
        val huella = B64.lee(datos.getString("huella", "").orEmpty())?.takeIf { it.size == 32 } ?: return null
        return Destino(datos.getString("direccion", null) ?: return null, datos.getInt("puerto", 0), huella)
    }

    /** Null: por la Wi-Fi de casa. */
    private fun red(): RedDirecta? = datos.getString("red", null)?.let { n -> clave.load()?.let { RedDirecta.de(n, it) } ?: throw FalloDelServidor("DIRECCION") }

    /** Se conecta solo para saber si está y qué modelo tiene. */
    fun mirar(): EstadoDelServidor {
        val (a, t) = guardado()
        por(red(), null) { llamada -> apunta(llamada().estado(a, t)) }
        return estado()
    }

    /**
     * Con lo que se leyó del QR o se pegó. [espera]: falta tocar «Dejar entrar» en el otro teléfono. Si ya era este y solo
     * cambió de dirección, no hay que tocar nada allí.
     */
    fun emparejar(leido: String, espera: () -> Unit, fin: (Result<EstadoDelServidor>) -> Unit) = pide(fin) { turno ->
        val c = try { CodigoDeEmparejar.lee(leido) } catch (e: CodigoDeEmparejar.Malo) { throw FalloDelServidor(e.problema.name) }
        CredentialWipe.ensure(app)
        val nuevo = Destino(c.direccion, c.puerto, c.huella)
        try { por(c.red, turno) { llamada ->
            if (!yaEra(nuevo, c.red, llamada)) {
                val (suyo, nombre) = llamada().emparejar(c, Tramas.nombre(Build.MODEL.orEmpty(), "Android"), espera)
                olvida()
                if (!token.save(suyo)) { olvida(); throw FalloDelServidor("KEYSTORE") }
                pon(nuevo, c.red, nombre)
                // Para saber ya qué modelo tiene; si no contesta, se sabrá al usarlo.
                runCatching { apunta(llamada().estado(nuevo, suyo)) }
            }
        } } catch (e: FalloDelServidor) {
            // No quedó: en esa red no hay nada que hacer.
            if (datos.getString("red", null) != c.red?.nombre) enlaces.suelta()
            throw e
        }
        // De vuelta en la Wi-Fi de casa: la directa ya no hace falta.
        if (c.red == null) enlaces.suelta()
        estado()
    }

    /** El mismo teléfono (misma huella) que nos sigue conociendo, en otra dirección o por el otro modo. Los dos pasos siguen: huella y token. */
    private fun yaEra(nuevo: Destino, red: RedDirecta?, llamada: () -> Llamada): Boolean {
        val antes = destino()?.takeIf { it.huella.contentEquals(nuevo.huella) } ?: return false
        val suyo = token.load() ?: return false
        val dice = try { llamada().estado(nuevo, suyo) } catch (e: FalloDelServidor) { if (e.motivo == "NO_EMPAREJADO") return false; throw e }
        val era = try { red() } catch (_: FalloDelServidor) { null }
        if (antes.direccion != nuevo.direccion || antes.puerto != nuevo.puerto || era != red || (red == null) == datos.contains("red")) pon(nuevo, red, datos.getString("nombre", "").orEmpty())
        apunta(dice)
        return true
    }

    private fun pon(d: Destino, red: RedDirecta?, nombre: String) {
        if (red == null) clave.clear() else if (!clave.save(red.clave)) { olvida(); throw FalloDelServidor("KEYSTORE") }
        datos.edit(commit = true) {
            putString("nombre", nombre); putString("direccion", d.direccion); putInt("puerto", d.puerto); putString("huella", B64.escribe(d.huella))
            if (red == null) remove("red") else putString("red", red.nombre)
        }
    }

    /** Lo que dice de sí mismo es texto ajeno: recortado y sin caracteres raros. */
    private fun apunta(dice: JSONObject) = datos.edit {
        putString("nombre", Tramas.nombre(dice.optString("nombre"), "Arka Servidor"))
        putString("modelo", Tramas.nombre(dice.optString("modelo"), "GGUF"))
        putInt("contexto", dice.optInt("contexto").coerceIn(0, 1_000_000))
    }

    /** Este teléfono deja de poder usarlo. En el otro sigue en la lista hasta que se quite allí. */
    fun olvidar() { cortar(); olvida(); enlaces.suelta() }
    private fun olvida() { token.clear(); clave.clear(); datos.edit(commit = true) { clear() } }

    /** Desde cualquier hilo menos el de la pantalla. */
    fun cortar() { cortes.incrementAndGet(); enlaces.corta(); ahora.get()?.cortar() }

    /** El chat deja de usarlo: la red directa se suelta ya, sin esperar al rato. */
    fun soltar() = enlaces.suelta()

    /** [oye] recibe el tipo ([Tramas.TROZO] o [Tramas.ESPERA]) y lo que dice; el resultado es la respuesta entera, en JSON. */
    fun generar(peticion: String, oye: (Int, JSONObject) -> Unit, fin: (Result<String>) -> Unit) = pide(fin) { turno ->
        val (a, t) = guardado()
        por(red(), turno) { llamada -> llamada().generar(a, t, peticion.toByteArray(), ::apunta, oye).toString() }
    }

    private fun guardado(): Pair<Destino, String> = (destino() ?: throw FalloDelServidor("NO_EMPAREJADO")) to (token.load() ?: throw FalloDelServidor("NO_EMPAREJADO"))

    /** Las llamadas van por la red que toca y solo por ella. En la directa, si se pierde, se cortan en el acto. */
    private fun <T> por(red: RedDirecta?, turno: Int?, hacer: (() -> Llamada) -> T): T {
        // Sin turno solo se pregunta cómo está: no es lo que «Detener» corta.
        val vale = { turno == null || cortes.get() == turno }
        fun nueva(por: SocketFactory) = Llamada(por).also { if (turno != null) ahora.set(it); if (!vale()) throw FalloDelServidor(CORTADA) }
        return if (red == null) hacer { nueva(redes.casa() ?: throw FalloDelServidor("SIN_WIFI")) }
            else enlaces.con(red, vale) { por, alCaer -> hacer { nueva(por).also { l -> alCaer(l::caida) } } }
    }

    private fun <T> pide(fin: (Result<T>) -> Unit, hacer: (Int) -> T) {
        val turno = cortes.get()
        hilo.execute {
            val r = runCatching { hacer(turno) }
            ahora.set(null)
            fin(if (cortes.get() == turno) r else Result.failure(FalloDelServidor(CORTADA)))
        }
    }

    companion object {
        const val CORTADA = "CUT"

        /** El nombre del fallo, y nada más. */
        fun motivo(e: Throwable) = (e as? FalloDelServidor)?.motivo ?: "RESPUESTA"

        private fun uno(nombre: String): ExecutorService = Executors.newSingleThreadExecutor { Thread(it, nombre).apply { isDaemon = true } }
    }
}
