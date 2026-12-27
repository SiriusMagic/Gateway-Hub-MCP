package com.zirakusa.arkaservidor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * El aviso fijo mientras el servidor está encendido o baja un modelo, con su botón. Solo lo arranca la pantalla: ni el
 * teléfono al encenderse, ni otra app, ni Android por su cuenta si lo cierra.
 */
class Servicio : Service() {
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val servidor by lazy { Servidor.de(this) }
    private val avisos by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        avisos.createNotificationChannel(NotificationChannel(CANAL, getString(R.string.canal), NotificationManager.IMPORTANCE_LOW))
        ambito.launch {
            servidor.mira().map { Visto(it.fase, it.ritmo, it.pregunta?.nombre, it.bajada?.let { b -> b.que to if (b.total > 0) (b.van * 100 / b.total).toInt() else -1 }, it.contesta, it.papel == Papel.AYUDANTE, it.envio != null) }
                .distinctUntilChanged().collect { if (empezado) if (it.nada) termina() else avisos.notify(AVISO, aviso(it)) }
        }
    }

    private var empezado = false
    private data class Visto(val fase: Fase, val ritmo: Ritmo, val pregunta: String?, val bajada: Pair<String, Int>?, val contesta: Boolean, val ayuda: Boolean, val envia: Boolean = false) { val nada get() = fase == Fase.APAGADO && bajada == null }

    override fun onStartCommand(i: Intent?, banderas: Int, id: Int): Int {
        if (i?.action == APAGAR) { servidor.apaga(); servidor.dejaDeBajar(); if (!empezado) stopSelf(); return START_NOT_STICKY }
        val e = servidor.mira().value
        val v = Visto(e.fase, e.ritmo, null, e.bajada?.let { it.que to 0 }, false, e.papel == Papel.AYUDANTE)
        val a = aviso(v)
        if (Build.VERSION.SDK_INT >= 34) startForeground(AVISO, a, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(AVISO, a)
        empezado = true
        // Acabó antes de que esto llegara.
        if (v.nada) termina()
        return START_NOT_STICKY
    }

    private fun termina() { empezado = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() {
        ambito.cancel()
        // Si Android para el servicio, no queda un puerto abierto sin aviso.
        servidor.apaga(); servidor.dejaDeBajar()
        super.onDestroy()
    }

    private fun aviso(v: Visto): Notification {
        val abrir = PendingIntent.getActivity(this, 0, Intent(this, Pantalla::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val apagar = PendingIntent.getService(this, 1, Intent(this, Servicio::class.java).setAction(APAGAR), PendingIntent.FLAG_IMMUTABLE)
        val (titulo, texto) = when {
            v.pregunta != null -> getString(R.string.aviso_pregunta, v.pregunta) to getString(R.string.aviso_toca)
            v.fase == Fase.ENCENDIENDO -> getString(R.string.encendiendo) to if (v.ayuda) "" else getString(if (v.envia) R.string.aviso_envio else R.string.aviso_modelo)
            v.fase == Fase.ENCENDIDO -> getString(R.string.encendido) to getString(if (v.ritmo == Ritmo.SUAVE) R.string.aviso_suave else if (v.contesta) if (v.ayuda) R.string.ayudando else R.string.contestando else if (v.ayuda) R.string.aviso_espera_ayuda else R.string.aviso_espera)
            v.bajada?.first?.isNotEmpty() == true -> getString(R.string.bajando, v.bajada.first) to if (v.bajada.second >= 0) "${v.bajada.second} %" else ""
            else -> getString(R.string.copiando) to ""
        }
        return Notification.Builder(this, CANAL).setSmallIcon(R.drawable.ic_aviso).setContentTitle(titulo).setContentText(texto).setContentIntent(abrir)
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PRIVATE)
            .apply { v.bajada?.takeIf { v.fase == Fase.APAGADO }?.let { setProgress(100, it.second.coerceAtLeast(0), it.second < 0) } }
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_aviso), getString(if (v.fase == Fase.APAGADO) R.string.dejar else R.string.apagar), apagar).build())
            .build()
    }

    companion object {
        const val APAGAR = "apagar"
        private const val CANAL = "servidor"
        private const val AVISO = 1
        /** Con la pantalla delante: Android no deja empezar un aviso fijo desde atrás. */
        fun empieza(c: Context) = c.startForegroundService(Intent(c, Servicio::class.java))
    }
}
