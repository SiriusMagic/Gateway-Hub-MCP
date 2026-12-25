package com.zirakusa.arka.motor

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper

/**
 * Dice cuándo soltar un modelo que se quedó cargado: al pasar el tiempo, o antes si Android avisa de
 * que falta memoria. Va aquí y no en la interfaz porque sus relojes se paran al salir. Sin servicio ni permiso: si
 * Android congela o cierra Arka antes, no hay aviso; cerrada, ya no ocupa nada.
 */
internal class SoltarLuego(private val context: Context, private val avisa: (String) -> Unit) : ComponentCallbacks2 {
    private val reloj = Handler(Looper.getMainLooper())
    private val alPasar = Runnable { suelta(TIEMPO) }
    private var esperando = false

    @Synchronized fun empieza(ms: Long) {
        reloj.removeCallbacks(alPasar)
        if (!esperando) context.registerComponentCallbacks(this)
        esperando = true
        reloj.postDelayed(alPasar, ms)
    }

    @Synchronized fun deja() {
        reloj.removeCallbacks(alPasar)
        if (esperando) context.unregisterComponentCallbacks(this)
        esperando = false
    }

    @Synchronized private fun suelta(motivo: String) { if (esperando) { deja(); avisa(motivo) } }

    override fun onTrimMemory(level: Int) {
        when {
            // «Ya no se ve» llega siempre al salir: no es falta de memoria.
            level <= POCA || level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> Unit
            // Desde Android 14 este también llega al rato de salir, sobre memoria o no: se mira.
            level == ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> if (faltaMemoria()) suelta(MEMORIA)
            else -> suelta(MEMORIA)
        }
    }
    private fun faltaMemoria() = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }.lowMemory

    @Deprecated("Lo pide la interfaz de Android") override fun onLowMemory() = suelta(MEMORIA)
    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    companion object {
        const val TIEMPO = "TIEMPO"
        const val MEMORIA = "MEMORIA"
        /** TRIM_MEMORY_RUNNING_MODERATE: el único aviso que aún no pide soltar nada. */
        private const val POCA = 5
    }
}
