package com.zirakusa.gatewayhub.servidor

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.SocketFactory

/** Las redes por las que se llega al otro teléfono. En las pruebas, de mentira. */
interface Redes {
    /** La Wi-Fi de casa, y solo ella. Null si no hay. */
    fun casa(): SocketFactory?
    /** Este Android sabe entrar en la red directa (10 o posterior). */
    val directo: Boolean
    /** Pide entrar en [red], solo para Arka; Android le pregunta a la persona. Lo que devuelve la suelta. */
    fun pide(red: RedDirecta, oye: Oye): AutoCloseable

    interface Oye {
        fun lista(por: SocketFactory)
        /** No se encontró, se dijo que no, o se perdió. */
        fun perdida()
    }
}

/**
 * Mantiene la red directa mientras se usa y un rato después, y la suelta siempre: entre un mensaje y el siguiente no hay que
 * volver a entrar, y el teléfono no se queda enganchado a una red sin internet.
 */
class Enlaces(private val redes: Redes, private val ocioMs: Long = 120_000, private val esperaMs: Long = 60_000) {
    private inner class Enlace(val red: RedDirecta) : Redes.Oye {
        val por = CompletableFuture<SocketFactory>()
        val alCaer = LinkedHashSet<() -> Unit>()
        var pedida: AutoCloseable? = null
        var usos = 0; var soltada = false; var ocio: ScheduledFuture<*>? = null
        override fun lista(por: SocketFactory) { this.por.complete(por) }
        override fun perdida() = suelta(this, "RED_DIRECTA")
    }
    private val reloj = Executors.newSingleThreadScheduledExecutor { Thread(it, "arka-servidor-red").apply { isDaemon = true } }
    private var ahora: Enlace? = null

    /** [vale] falso: lo cortaron antes de empezar. Lo que se añada con [hacer] a `alCaer` se llama si la red se pierde. */
    fun <T> con(red: RedDirecta, vale: () -> Boolean, hacer: (SocketFactory, (() -> Unit) -> Unit) -> T): T {
        if (!redes.directo) throw FalloDelServidor("SIN_DIRECTO")
        // Otro servidor, o el mismo con otra clave: la de antes ya no sirve.
        synchronized(this) { ahora }?.takeIf { it.red != red }?.let { suelta(it, "RED_DIRECTA") }
        var nuevo = false
        val e = synchronized(this) { (ahora ?: Enlace(red).also { ahora = it; nuevo = true }).also { it.usos++; it.ocio?.cancel(false) } }
        val mias = ArrayList<() -> Unit>()
        try {
            if (!vale()) { if (nuevo) suelta(e, "CUT"); throw FalloDelServidor("CUT") }
            if (nuevo) {
                val p = try { redes.pide(red, e) } catch (_: RuntimeException) { suelta(e, "RED_DIRECTA"); throw FalloDelServidor("RED_DIRECTA") }
                // Pudo perderse mientras se pedía: entonces nadie más la soltaría.
                if (synchronized(this) { e.pedida = p; e.soltada }) p.close()
            }
            val por = try { e.por.get(esperaMs, TimeUnit.MILLISECONDS) }
                catch (_: TimeoutException) { suelta(e, "RED_DIRECTA"); throw FalloDelServidor("RED_DIRECTA") }
                catch (x: ExecutionException) { throw x.cause as? FalloDelServidor ?: FalloDelServidor("RED_DIRECTA") }
            return hacer(por) { cae -> if (synchronized(this) { if (!e.soltada) { e.alCaer += cae; mias += cae }; e.soltada }) cae() }
        } finally {
            synchronized(this) {
                e.alCaer.removeAll(mias.toSet())
                if (--e.usos == 0 && !e.soltada) e.ocio = reloj.schedule({ suelta(e, "RED_DIRECTA", soloSiNadie = true) }, ocioMs, TimeUnit.MILLISECONDS)
            }
        }
    }

    /** Quien esté esperando a entrar deja de esperar. Si ya se entró, se queda para el siguiente mensaje. */
    fun corta() { synchronized(this) { ahora }?.takeIf { !it.por.isDone }?.let { suelta(it, "CUT") } }

    /** Ya no se va a usar. */
    fun suelta() { synchronized(this) { ahora }?.let { suelta(it, "CUT") } }

    private fun suelta(e: Enlace, motivo: String, soloSiNadie: Boolean = false) {
        val caen = synchronized(this) {
            if (e.soltada || soloSiNadie && e.usos > 0) return
            e.soltada = true; e.ocio?.cancel(false)
            if (ahora === e) ahora = null
            e.alCaer.toList()
        }
        e.por.completeExceptionally(FalloDelServidor(motivo))
        runCatching { e.pedida?.close() }
        caen.forEach { it() }
    }
}

class RedesDeAndroid(context: Context) : Redes {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    /** La que se pidió: no es la Wi-Fi de casa. */
    @Volatile private var directa: Network? = null

    /** Ni datos móviles, ni VPN, ni la red directa. */
    @SuppressLint("MissingPermission") // ACCESS_NETWORK_STATE está en el manifiesto de `:app`
    override fun casa(): SocketFactory? {
        @Suppress("DEPRECATION") // La otra manera es quedarse escuchando los cambios de red todo el tiempo.
        return cm.allNetworks.firstOrNull { n ->
            n != directa && cm.getNetworkCapabilities(n)?.let { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) } == true
        }?.socketFactory
    }

    @get:ChecksSdkIntAtLeast(api = 29)
    override val directo get() = Build.VERSION.SDK_INT >= 29

    /** Solo para Arka y sin internet: Android no la usa para nada más, y el resto del teléfono sigue como estaba. */
    @RequiresApi(29)
    @SuppressLint("MissingPermission") // CHANGE_NETWORK_STATE está en el manifiesto de `:app`
    override fun pide(red: RedDirecta, oye: Redes.Oye): AutoCloseable {
        val peticion = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(WifiNetworkSpecifier.Builder().setSsid(red.nombre).setWpa2Passphrase(red.clave).build()).build()
        val vigia = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { directa = n; oye.lista(n.socketFactory) }
            override fun onLost(n: Network) { oye.perdida() }
            override fun onUnavailable() { oye.perdida() }
        }
        cm.requestNetwork(peticion, vigia)
        return AutoCloseable { runCatching { cm.unregisterNetworkCallback(vigia) } }
    }
}
