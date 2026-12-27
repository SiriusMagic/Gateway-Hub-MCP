package com.zirakusa.arkaservidor.red

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.zirakusa.telefonoservidor.Tramas
import java.net.Inet4Address
import java.net.InetAddress
import javax.net.SocketFactory

/** La dirección de este teléfono en la Wi-Fi y quién es vecino suyo. */
class Sitio(val direccion: InetAddress, val prefijo: Int) {
    fun vecino(a: InetAddress): Boolean {
        val x = a.address; val yo = direccion.address
        if (x.size != 4 || !Tramas.deCasa(a) || a == direccion) return false
        return (0 until prefijo).all { b -> (x[b / 8].toInt() xor yo[b / 8].toInt()) and (0x80 ushr (b % 8)) == 0 }
    }

    override fun equals(other: Any?) = other is Sitio && other.direccion == direccion && other.prefijo == prefijo
    override fun hashCode() = direccion.hashCode()

    companion object {
        /** Solo una IPv4 de casa. Una Wi-Fi que dé otra cosa no es de casa. */
        fun de(l: LinkProperties?): Sitio? = l?.linkAddresses?.firstNotNullOfOrNull { de(it.address, it.prefixLength) }
        fun de(a: InetAddress?, prefijo: Int): Sitio? = if (a is Inet4Address && Tramas.deCasa(a) && prefijo in 8..30) Sitio(a, prefijo) else null
    }
}

/** Vigila la Wi-Fi, y solo la Wi-Fi: ni datos móviles ni VPN. [cambia] dice dónde está el teléfono ahora, o null si ya no hay. */
class RedLocal(private val cm: ConnectivityManager, private val cambia: (Sitio?) -> Unit) : ConnectivityManager.NetworkCallback() {
    private val sitios = LinkedHashMap<Network, Sitio>()

    /** Para llamar solo por esa Wi-Fi, aunque Android prefiera otra red para internet. */
    val enchufes: SocketFactory? get() = synchronized(sitios) { sitios.keys.firstOrNull() }?.socketFactory

    fun empieza() = cm.registerNetworkCallback(PETICION, this)
    fun acaba() { runCatching { cm.unregisterNetworkCallback(this) } }

    override fun onLinkPropertiesChanged(red: Network, l: LinkProperties) = pon(red, Sitio.de(l))
    override fun onLost(red: Network) = pon(red, null)

    private fun pon(red: Network, s: Sitio?) {
        val ahora = synchronized(sitios) { if (s == null) sitios.remove(red) else sitios[red] = s; sitios.values.firstOrNull() }
        cambia(ahora)
    }

    companion object {
        val PETICION: NetworkRequest = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
    }
}
