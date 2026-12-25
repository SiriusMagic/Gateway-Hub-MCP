package com.zirakusa.gatewayhub.servidor

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.edit
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.KeystoreSecret
import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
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

/** Lo que la interfaz puede saber. Ni el token, ni la huella, ni la dirección. */
data class EstadoDelServidor(val emparejado: Boolean, val nombre: String, val modelo: String, val contexto: Int)

/**
 * El otro teléfono de la persona, con Arka Servidor, visto desde aquí. Arka solo llama: a la dirección y a la huella del QR,
 * y siempre por la Wi-Fi, aunque el resto de internet vaya por datos o por una VPN. El token está cerrado en el Keystore y
 * no sale de esta clase más que hacia ese teléfono. Lo que contesta es texto: de aquí no va a las órdenes de Arka.
 *
 * Esta es la segunda y última puerta de `:arka` a la red; la otra es la «Salida a internet». Aquí no se ocultan códigos ni
 * claves como allí: el otro teléfono es de la persona, lo eligió con un toque en cada uno, y va cifrado hasta él.
 */
class TelefonoServidor internal constructor(context: Context, private val wifi: (Context) -> SocketFactory?) {
    constructor(context: Context) : this(context, ::porLaWifi)

    private val app = context.applicationContext
    private val token = KeystoreSecret(app, "telefono_servidor")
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
        else EstadoDelServidor(true, datos.getString("nombre", "").orEmpty(), datos.getString("modelo", "").orEmpty(), datos.getInt("contexto", 0))

    private fun destino(): Destino? {
        val huella = B64.lee(datos.getString("huella", "").orEmpty())?.takeIf { it.size == 32 } ?: return null
        return Destino(datos.getString("direccion", null) ?: return null, datos.getInt("puerto", 0), huella)
    }

    /** Se conecta solo para saber si está y qué modelo tiene. */
    fun mirar(): EstadoDelServidor { val (a, t) = guardado(); apunta(Llamada(red()).estado(a, t)); return estado() }

    /**
     * Con lo que se leyó del QR o se pegó. [espera]: falta tocar «Dejar entrar» en el otro teléfono. Si ya era este y solo
     * cambió de dirección, no hay que tocar nada allí.
     */
    fun emparejar(leido: String, espera: () -> Unit, fin: (Result<EstadoDelServidor>) -> Unit) = pide(fin) { llamada ->
        val c = try { CodigoDeEmparejar.lee(leido) } catch (e: CodigoDeEmparejar.Malo) { throw FalloDelServidor(e.problema.name) }
        CredentialWipe.ensure(app)
        val nuevo = Destino(c.direccion, c.puerto, c.huella)
        if (!yaEra(nuevo)) {
            val (suyo, nombre) = llamada().emparejar(c, Tramas.nombre(Build.MODEL.orEmpty(), "Android"), espera)
            olvida()
            if (!token.save(suyo)) { olvida(); throw FalloDelServidor("KEYSTORE") }
            datos.edit(commit = true) { putString("nombre", nombre); pon(nuevo) }
            // Para saber ya qué modelo tiene; si no contesta, se sabrá al usarlo.
            runCatching { apunta(llamada().estado(nuevo, suyo)) }
        }
        estado()
    }

    /** El mismo teléfono (misma huella) que nos sigue conociendo, en otra dirección. */
    private fun yaEra(nuevo: Destino): Boolean {
        val antes = destino()?.takeIf { it.huella.contentEquals(nuevo.huella) } ?: return false
        val suyo = token.load() ?: return false
        val dice = try { Llamada(red()).estado(nuevo, suyo) } catch (e: FalloDelServidor) { if (e.motivo == "NO_EMPAREJADO") return false; throw e }
        if (antes.direccion != nuevo.direccion || antes.puerto != nuevo.puerto) datos.edit(commit = true) { pon(nuevo) }
        apunta(dice)
        return true
    }

    private fun android.content.SharedPreferences.Editor.pon(d: Destino) { putString("direccion", d.direccion); putInt("puerto", d.puerto); putString("huella", B64.escribe(d.huella)) }

    /** Lo que dice de sí mismo es texto ajeno: recortado y sin caracteres raros. */
    private fun apunta(dice: JSONObject) = datos.edit {
        putString("nombre", Tramas.nombre(dice.optString("nombre"), "Arka Servidor"))
        putString("modelo", Tramas.nombre(dice.optString("modelo"), "GGUF"))
        putInt("contexto", dice.optInt("contexto").coerceIn(0, 1_000_000))
    }

    /** Este teléfono deja de poder usarlo. En el otro sigue en la lista hasta que se quite allí. */
    fun olvidar() { cortar(); olvida() }
    private fun olvida() { token.clear(); datos.edit(commit = true) { clear() } }

    /** Desde cualquier hilo menos el de la pantalla. */
    fun cortar() { cortes.incrementAndGet(); ahora.get()?.cortar() }

    /** [oye] recibe el tipo ([Tramas.TROZO] o [Tramas.ESPERA]) y lo que dice; el resultado es la respuesta entera, en JSON. */
    fun generar(peticion: String, oye: (Int, JSONObject) -> Unit, fin: (Result<String>) -> Unit) = pide(fin) { llamada ->
        val (a, t) = guardado()
        llamada().generar(a, t, peticion.toByteArray(), ::apunta, oye).toString()
    }

    private fun guardado(): Pair<Destino, String> = (destino() ?: throw FalloDelServidor("NO_EMPAREJADO")) to (token.load() ?: throw FalloDelServidor("NO_EMPAREJADO"))
    private fun red() = wifi(app) ?: throw FalloDelServidor("SIN_WIFI")

    private fun <T> pide(fin: (Result<T>) -> Unit, hacer: (() -> Llamada) -> T) {
        val turno = cortes.get()
        hilo.execute {
            val r = runCatching {
                hacer {
                    Llamada(red()).also { ahora.set(it); if (cortes.get() != turno) throw FalloDelServidor(CORTADA) }
                }
            }
            ahora.set(null)
            fin(if (cortes.get() == turno) r else Result.failure(FalloDelServidor(CORTADA)))
        }
    }

    companion object {
        const val CORTADA = "CUT"

        /** El nombre del fallo, y nada más. */
        fun motivo(e: Throwable) = (e as? FalloDelServidor)?.motivo ?: "RESPUESTA"

        private fun uno(nombre: String): ExecutorService = Executors.newSingleThreadExecutor { Thread(it, nombre).apply { isDaemon = true } }

        /** La Wi-Fi y solo la Wi-Fi: ni datos móviles ni VPN. Null si no hay. */
        @SuppressLint("MissingPermission") // ACCESS_NETWORK_STATE está en el manifiesto de `:app`
        private fun porLaWifi(c: Context): SocketFactory? {
            val cm = c.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION") // La otra manera es quedarse escuchando los cambios de red todo el tiempo.
            return cm.allNetworks.firstOrNull { n ->
                cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) } == true
            }?.socketFactory
        }
    }
}
