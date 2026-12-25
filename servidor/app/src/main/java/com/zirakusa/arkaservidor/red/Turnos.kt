package com.zirakusa.arkaservidor.red

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** El modelo escribe para uno; unos pocos esperan en orden y a los demás se les dice que está ocupado. */
class Turnos(private val esperan: Int) {
    private val llave = ReentrantLock()
    private val cambio = llave.newCondition()
    private val cola = ArrayDeque<Any>()

    val ocupado get() = llave.withLock { cola.isNotEmpty() }

    /** False si no cabe o si se deja de esperar. [cuantos] van delante se cuenta al llegar y cada vez que cambia. */
    fun entrar(quien: Any, dejado: () -> Boolean, cuantos: (Int) -> Unit): Boolean = llave.withLock {
        if (cola.size > esperan) return false
        cola.addLast(quien)
        var antes = -1
        try {
            while (cola.first() !== quien) {
                if (dejado()) { cola.remove(quien); cambio.signalAll(); return false }
                val delante = cola.indexOfFirst { it === quien }
                if (delante != antes) { antes = delante; cuantos(delante) }
                cambio.await(200, TimeUnit.MILLISECONDS)
            }
            true
        } catch (e: Exception) {
            cola.remove(quien); cambio.signalAll(); throw e
        }
    }

    fun salir(quien: Any) = llave.withLock { cola.remove(quien); cambio.signalAll() }
}
