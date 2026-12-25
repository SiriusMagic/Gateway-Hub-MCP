package com.zirakusa.arkaservidor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

enum class Ritmo { NORMAL, SUAVE, CALOR, BATERIA }

/** Cómo está el teléfono. [grados] y [carga] en -1 si Android no lo dice. */
data class Salud(val grados: Float = -1f, val carga: Int = -1, val cargando: Boolean = false, val termico: Int = 0) {
    /** Baja el ritmo con el teléfono templado y se para antes de que queme o se quede sin batería. */
    fun ritmo(antes: Ritmo): Ritmo = when {
        grados >= 46f || termico >= PowerManager.THERMAL_STATUS_SEVERE -> Ritmo.CALOR
        carga in 0 until 15 && !cargando -> Ritmo.BATERIA
        // Para volver a ir deprisa tiene que haberse enfriado un poco más: si no, iría y vendría.
        grados >= (if (antes == Ritmo.SUAVE) 40f else 42f) || termico >= PowerManager.THERMAL_STATUS_MODERATE -> Ritmo.SUAVE
        else -> Ritmo.NORMAL
    }
}

class Vigia(private val app: Context, private val dice: (Salud) -> Unit) : BroadcastReceiver() {
    private val energia = app.getSystemService(PowerManager::class.java)
    private var salud = Salud()
    private var oyente: Any? = null

    fun empieza() {
        app.registerReceiver(this, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { onReceive(app, it) }
        if (Build.VERSION.SDK_INT >= 29) oyente = PowerManager.OnThermalStatusChangedListener { pon(salud.copy(termico = it)) }.also(energia::addThermalStatusListener)
    }

    fun acaba() {
        runCatching { app.unregisterReceiver(this) }
        if (Build.VERSION.SDK_INT >= 29) (oyente as? PowerManager.OnThermalStatusChangedListener)?.let(energia::removeThermalStatusListener)
    }

    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BATTERY_CHANGED) return
        val decimas = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -10)
        val de = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val nivel = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        pon(salud.copy(grados = decimas / 10f, carga = if (nivel < 0) -1 else nivel * 100 / de, cargando = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0))
    }

    @Synchronized private fun pon(s: Salud) { salud = s; dice(s) }
}
