package com.zirakusa.gatewayhub.paginas

import android.content.Context
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Lo que enseñan las páginas de Arka en Ajustes, en un hilo suyo: preguntar a una app puede tardar. Todo sale como JSON. */
class PaginasDeArka(context: Context) {
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-paginas").apply { isDaemon = true } }
    private val conectadas by lazy { AppsConectadas(context.applicationContext) }

    fun <T> en(hacer: PaginasDeArka.() -> T, fin: (Result<T>) -> Unit) {
        try { hilo.execute { fin(runCatching { hacer() }) } } catch (e: RejectedExecutionException) { fin(Result.failure(e)) }
    }
    fun cerrar() { hilo.shutdown() }

    fun apps(): String = conectadas.lista().toString()
    fun conectar(paquete: String, si: Boolean): String = conectadas.conectar(paquete, si)?.toString() ?: "{}"
    fun conectarTodas(si: Boolean): String = conectadas.conectarTodas(si).toString()
    fun abrir(paquete: String, conexion: Boolean): Boolean = conectadas.abrir(paquete, conexion)
}
