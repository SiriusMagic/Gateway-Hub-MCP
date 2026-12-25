package com.zirakusa.arka.entradas

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import com.zirakusa.arka.MainActivity

/** A qué se puede llegar desde fuera de la interfaz. No hay más destinos, y ninguno hace una orden. */
sealed interface Entrada {
    /** El modo voz, con el micrófono. Solo desde el botón rápido o el atajo del icono. */
    data object Hablar : Entrada
    data object ChatNuevo : Entrada
    /** Lo que la persona le dijo al panel del asistente: a la caja del chat, sin enviar. */
    data class Dicho(val texto: String) : Entrada
    /** Una página de Arka. Solo desde el panel del asistente. */
    data class Pagina(val pagina: String) : Entrada
    /** Lo compartido desde otra app. [cortado]: no cabía entero; [sinLeer]: archivos que no se tomaron. */
    data class Compartido(val texto: String, val archivos: List<Uri>, val cortado: Boolean, val sinLeer: Int) : Entrada
}

/**
 * Lo que la persona pidió fuera de la interfaz, hasta que la interfaz lo recoge. Vive en la memoria de Arka y no en el
 * `Intent` de [MainActivity], que cualquier app puede enviar: esa actividad no lee nada de quien la abre.
 */
object Entradas {
    /** Tanto como tarda en abrirse Arka: un micrófono pedido hace rato no se enciende. */
    const val CADUCA_MS = 60_000L
    /** Lo compartido no hace nada por sí solo: espera más, por si es la primera vez que se abre Arka. */
    const val COMPARTIDO_CADUCA_MS = 600_000L

    private var pendiente: Pair<Entrada, Long>? = null
    /** La interfaz, si está abierta. */
    @Volatile var aviso: (() -> Unit)? = null

    /** Solo se recuerda lo último. */
    fun pon(e: Entrada) {
        synchronized(this) { pendiente = e to SystemClock.elapsedRealtime() }
        aviso?.invoke()
    }

    /** Lo entrega una vez. */
    fun toma(): Entrada? = synchronized(this) {
        val (e, cuando) = pendiente ?: return null
        pendiente = null
        e.takeIf { SystemClock.elapsedRealtime() - cuando <= if (e is Entrada.Compartido) COMPARTIDO_CADUCA_MS else CADUCA_MS }
    }

    /** Arka como la abre su icono: la que ya hay, sin nada dentro. */
    fun arka(context: Context): Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/**
 * Los atajos del icono y el botón rápido pasan por aquí. No está exportada: solo la abren Arka y el sistema en su nombre,
 * así que ninguna otra app puede encender el micrófono. Sin ventana ni sitio en Recientes, y con su propia tarea vacía,
 * porque Android abre los atajos borrando la tarea a la que apuntan.
 */
class AtajoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            HABLAR -> Entrada.Hablar
            CHAT_NUEVO -> Entrada.ChatNuevo
            else -> null
        }?.let {
            Entradas.pon(it)
            startActivity(Entradas.arka(this))
        }
        finish()
    }

    companion object {
        const val HABLAR = "com.zirakusa.gatewayhub.action.HABLAR"
        const val CHAT_NUEVO = "com.zirakusa.gatewayhub.action.CHAT_NUEVO"
        fun hablar(context: Context): Intent = Intent(HABLAR).setClass(context, AtajoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
