package com.zirakusa.arkaservidor.red

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import com.zirakusa.telefonoservidor.RedDirecta
import java.net.NetworkInterface

/** Un grupo de Wi-Fi Direct tal como lo cuenta Android. [clave] solo la sabe quien lo creó. */
class Grupo(val red: String, val clave: String, val interfaz: String, val esDeAqui: Boolean)

/** Lo que Android sabe hacer con Wi-Fi Direct, y nada más: las decisiones están en [GrupoDirecto]. */
interface P2p {
    enum class Fallo { OCUPADO, NO_TIENE, PERMISO, OTRO }

    /** Este teléfono tiene Wi-Fi Direct. */
    val hay: Boolean
    /** Encender la Wi-Fi solo puede hacerlo la persona. */
    val encendida: Boolean
    /** Se puede elegir el nombre y la clave (Android 10). Antes los pone el sistema. */
    val elige: Boolean

    /** [cambio]: algo pasó con el grupo o con la Wi-Fi; hay que mirar. Falso si no se pudo. */
    fun abre(cambio: () -> Unit): Boolean
    fun grupo(dice: (Grupo?) -> Unit)
    /** Null si Android aceptó; el grupo aparece después. */
    fun crea(red: RedDirecta?, dice: (Fallo?) -> Unit)
    fun quita(dice: () -> Unit)
    fun cierra()
}

/** Los permisos que hay que preguntar para crear la red directa, según el Android. */
object PermisosDelDirecto {
    fun faltan(c: Context): Array<String> = pide(Build.VERSION.SDK_INT).filter { c.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()

    /** De Android 10 a 12 no hay otro que la ubicación exacta, y el 12 solo la pregunta junto a la aproximada. Antes del 10, ninguno. */
    @SuppressLint("InlinedApi") // Se mira [sdk].
    fun pide(sdk: Int): List<String> = when {
        sdk >= 33 -> listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        sdk >= 29 -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        else -> emptyList()
    }

    /** Con la ubicación solo aproximada, Android no deja crear el grupo. */
    fun hay(c: Context) = pide(Build.VERSION.SDK_INT).take(1).all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
}

@SuppressLint("MissingPermission") // Se piden al tocar «Encender»; si faltan, Android lanza y aquí se dice.
class P2pDeAndroid(private val app: Context) : P2p {
    private val m = app.getSystemService(WifiP2pManager::class.java)
    @Volatile private var canal: WifiP2pManager.Channel? = null
    private var oyente: BroadcastReceiver? = null

    override val hay get() = m != null && app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)
    override val encendida get() = app.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
    override val elige get() = Build.VERSION.SDK_INT >= 29

    override fun abre(cambio: () -> Unit): Boolean {
        val c = runCatching { m?.initialize(app, Looper.getMainLooper()) { cambio() } }.getOrNull() ?: return false
        canal = c
        val o = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) = cambio() }
        val que = IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION).apply { addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION) }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(o, que, Context.RECEIVER_NOT_EXPORTED) else @SuppressLint("UnspecifiedRegisterReceiverFlag") app.registerReceiver(o, que)
        oyente = o
        return true
    }

    override fun grupo(dice: (Grupo?) -> Unit) {
        val c = canal ?: return dice(null)
        try { m!!.requestGroupInfo(c) { g -> dice(g?.let { Grupo(it.networkName.orEmpty(), it.passphrase.orEmpty(), it.`interface`.orEmpty(), it.isGroupOwner) }) } } catch (_: SecurityException) { dice(null) }
    }

    override fun crea(red: RedDirecta?, dice: (P2p.Fallo?) -> Unit) {
        val c = canal ?: return dice(P2p.Fallo.OTRO)
        val fin = object : WifiP2pManager.ActionListener {
            override fun onSuccess() = dice(null)
            override fun onFailure(por: Int) = dice(when (por) { WifiP2pManager.BUSY -> P2p.Fallo.OCUPADO; WifiP2pManager.P2P_UNSUPPORTED -> P2p.Fallo.NO_TIENE; SIN_PERMISO -> P2p.Fallo.PERMISO; else -> P2p.Fallo.OTRO })
        }
        try {
            if (Build.VERSION.SDK_INT >= 29 && red != null) m!!.createGroup(c, WifiP2pConfig.Builder().setNetworkName(red.nombre).setPassphrase(red.clave).build(), fin)
            else m!!.createGroup(c, fin)
        } catch (_: SecurityException) { dice(P2p.Fallo.PERMISO) } catch (_: RuntimeException) { dice(P2p.Fallo.OTRO) }
    }

    override fun quita(dice: () -> Unit): Unit = m!!.removeGroup(canal ?: return dice(), object : WifiP2pManager.ActionListener {
        override fun onSuccess() = dice()
        override fun onFailure(por: Int) = dice()
    })

    override fun cierra() {
        oyente?.let { runCatching { app.unregisterReceiver(it) } }; oyente = null
        if (Build.VERSION.SDK_INT >= 27) runCatching { canal?.close() }
        canal = null
    }

    companion object {
        /** `WifiP2pManager.NO_PERMISSION`, de Android 16. */
        private const val SIN_PERMISO = 4

        /** La dirección de este teléfono en la red que creó. */
        fun sitio(interfaz: String): Sitio? = runCatching { NetworkInterface.getByName(interfaz)?.interfaceAddresses?.firstNotNullOfOrNull { Sitio.de(it.address, it.networkPrefixLength.toInt()) } }.getOrNull()
    }
}
