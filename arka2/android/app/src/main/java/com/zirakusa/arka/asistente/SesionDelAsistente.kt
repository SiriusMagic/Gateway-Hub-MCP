package com.zirakusa.arka.asistente

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.voice.VoiceInteractionSession
import android.view.View
import android.view.ViewTreeObserver
import androidx.core.content.ContextCompat
import com.zirakusa.arka.entradas.Entrada
import com.zirakusa.arka.entradas.Entradas
import com.zirakusa.gatewayhub.asistente.CandadoDelTelefono
import com.zirakusa.gatewayhub.asistente.Destino
import com.zirakusa.gatewayhub.asistente.ModeloPrestado
import com.zirakusa.gatewayhub.asistente.OidoDelTelefono
import com.zirakusa.gatewayhub.asistente.OrdenesDelPanel
import com.zirakusa.gatewayhub.asistente.Panel
import com.zirakusa.gatewayhub.asistente.QuienAbre
import com.zirakusa.gatewayhub.asistente.Toques
import com.zirakusa.gatewayhub.asistente.VistaDelPanel
import com.zirakusa.gatewayhub.voz.Voces

/** La ventana del asistente: une el gesto de Android con el [Panel]. Las reglas están en él. */
class SesionDelAsistente(context: Context) : VoiceInteractionSession(context), Toques {
    private val reloj = Handler(Looper.getMainLooper())
    private var vista: VistaDelPanel? = null
    private val oido = OidoDelTelefono.de(context, Voces(context))
    private val ordenes = OrdenesDelPanel(context) { panel.corrige(it) }
    private val panel: Panel = Panel(CandadoDelTelefono(context), ordenes, oido.first, ModeloPrestado(),
        enInterfaz = { reloj.post(it) }, pinta = { vista?.pinta(it) }, nivel = { vista?.nivel(it) },
        cierra = ::hide, abreArka = ::abreArka, luego = { ms, h -> reloj.postDelayed(h, ms) })
    private val sueltaLaVoz = Runnable { oido.second() }
    private var quien = QuienAbre.OTRA_APP
    internal val seVera get() = quien != QuienAbre.OTRA_APP
    private var empezo = 0L

    private val seApaga = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { panel.bloquea() } }
    private var atento = false

    override fun onCreate() {
        super.onCreate()
        setDisabledShowContext(ArkaAsistente.SIN_PANTALLA)
    }

    /** [args] los puede poner otra app: no se miran. */
    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(null, showFlags)
        empezo = SystemClock.elapsedRealtime()
        quien = QuienAbre.de(showFlags)
        setUiEnabled(seVera)
    }

    override fun onCreateContentView(): View = VistaDelPanel(context, this).also { vista = it; it.pinta(panel.vista) }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(null, showFlags)
        if (quien == QuienAbre.OTRA_APP || QuienAbre.de(showFlags) == QuienAbre.OTRA_APP) return hide()
        reloj.removeCallbacks(sueltaLaVoz)
        if (!atento) { ContextCompat.registerReceiver(context, seApaga, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED); atento = true }
        // La interfaz puede haber cambiado de idioma o de tema desde la última vez.
        setContentView(onCreateContentView())
        mide()
        AlAbrirse.avisa?.invoke()
        panel.abre(escuchar = quien == QuienAbre.LA_PERSONA)
    }

    private fun mide() {
        val v = vista ?: return
        v.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean { v.viewTreeObserver.removeOnPreDrawListener(this); AlAbrirse.tardo = SystemClock.elapsedRealtime() - empezo; return true }
        })
    }

    override fun onHide() {
        super.onHide()
        panel.cerrado()
        if (atento) { atento = false; context.unregisterReceiver(seApaga) }
        // Por si lo abre otra vez enseguida. Después no se queda ocupando memoria.
        reloj.removeCallbacks(sueltaLaVoz); reloj.postDelayed(sueltaLaVoz, SUELTA_MS)
    }

    override fun onLockscreenShown() { panel.bloquea(); super.onLockscreenShown() }

    override fun onDestroy() {
        panel.cerrado()
        if (atento) { atento = false; context.unregisterReceiver(seApaga) }
        reloj.removeCallbacks(sueltaLaVoz); oido.second()
        ordenes.cierra()
        super.onDestroy()
    }

    override fun microfono() = panel.tocaMicrofono()
    override fun si() = panel.toca(true)
    override fun no() = panel.toca(false)
    override fun seguir() = panel.tocaSeguir()
    override fun cerrar() = hide()
    override fun sinFoco() = panel.pierdeElFoco()

    /** Arka como la abre su icono; lo que lleva va por dentro ([Entradas]), nunca en el `Intent`. */
    private fun abreArka(d: Destino) {
        when (d) {
            Destino.Arka -> Unit
            is Destino.Dicho -> Entradas.pon(Entrada.Dicho(d.texto))
            is Destino.Pagina -> Entradas.pon(Entrada.Pagina(d.pagina))
        }
        runCatching { context.startActivity(Entradas.arka(context)) }
    }

    private companion object { const val SUELTA_MS = 30_000L }
}

/** Entre el panel y la interfaz de Arka, si está abierta. */
object AlAbrirse {
    /** Dos micrófonos a la vez harían la orden dos veces: el modo voz del chat se cierra. */
    @Volatile var avisa: (() -> Unit)? = null
    /** Desde que Android pide el panel hasta que se va a dibujar, la última vez. 0: ninguna. */
    @Volatile var tardo = 0L
}
