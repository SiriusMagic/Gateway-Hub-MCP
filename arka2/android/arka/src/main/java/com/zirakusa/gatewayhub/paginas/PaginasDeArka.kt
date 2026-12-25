package com.zirakusa.gatewayhub.paginas

import android.content.Context
import com.zirakusa.gatewayhub.assistant.ToolChoices
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import com.zirakusa.gatewayhub.assistant.agent.MemoryRules
import com.zirakusa.gatewayhub.chat.Frases
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import org.json.JSONArray
import org.json.JSONObject

/** Lo que enseñan las páginas de Arka en Ajustes, en un hilo suyo: preguntar a una app puede tardar. Todo sale como JSON. */
class PaginasDeArka(context: Context) {
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-paginas").apply { isDaemon = true } }
    private val app = context.applicationContext
    /** Mirar todos los puertos tarda: en su hilo, y se deja a medias al salir. */
    private val hiloDePuertos = Executors.newSingleThreadExecutor { Thread(it, "arka-puertos").apply { isDaemon = true } }
    private var mirando: Future<*>? = null
    private val conectadas by lazy { AppsConectadas(app) }
    private val seguridad by lazy { Seguridad(app) }

    fun <T> en(hacer: PaginasDeArka.() -> T, fin: (Result<T>) -> Unit) {
        try { hilo.execute { fin(runCatching { hacer() }) } } catch (e: RejectedExecutionException) { fin(Result.failure(e)) }
    }
    fun cerrar() { hilo.shutdown(); hiloDePuertos.shutdownNow() }

    /** Mirar otra vez deja a medias lo anterior. */
    @Synchronized fun puertos(completo: Boolean, fin: (Result<String>) -> Unit) {
        dejarDeMirar()
        try { mirando = hiloDePuertos.submit { fin(runCatching { Seguridad(app).puertos(completo).toString() }) } } catch (e: RejectedExecutionException) { fin(Result.failure(e)) }
    }
    @Synchronized fun dejarDeMirar() { mirando?.cancel(true); mirando = null }
    fun seguridad(): String = seguridad.resumen().toString()
    fun borrarCierres(): Boolean { seguridad.borrarCierres(); return true }

    fun apps(): String = conectadas.lista().toString()
    fun conectar(paquete: String, si: Boolean): String = conectadas.conectar(paquete, si)?.toString() ?: "{}"
    fun conectarTodas(si: Boolean): String = conectadas.conectarTodas(si).toString()
    fun abrir(paquete: String, conexion: Boolean): Boolean = conectadas.abrir(paquete, conexion)

    fun memoria(problema: String = ""): String = AgentStore.get(app).let { a ->
        JSONObject().put("encendida", a.memoryOn).put("problema", problema)
            .put("datos", JSONArray(a.facts.map { JSONObject().put("id", it.id.toString()).put("texto", it.text) })).toString()
    }
    fun encenderMemoria(si: Boolean): String { AgentStore.get(app).switchMemory(si); return memoria() }
    /** [id] vacío: uno nuevo. */
    fun guardarRecuerdo(id: String, texto: String): String = AgentStore.get(app).let { a ->
        when (if (id.isEmpty()) a.remember(texto) else a.editFact(id.toLong(), texto)) {
            is MemoryRules.Change.Done -> memoria()
            MemoryRules.Change.Full -> memoria("LLENA")
            MemoryRules.Change.Empty -> memoria("VACIO")
            MemoryRules.Change.Same -> memoria("YA_ESTA")
        }
    }
    /** [id] vacío: todos. */
    fun olvidarRecuerdo(id: String): String { AgentStore.get(app).run { if (id.isEmpty()) forgetAll() else forget(id.toLong()) }; return memoria() }
    /** Lo que se le cuenta al modelo del teléfono; vacío si está apagada. */
    fun memoriaParaElModelo(): String = AgentStore.get(app).let { MemoryRules.prompt(it.facts, it.memoryOn) }

    fun frases(problema: String? = null): String = Frases.de(app).json().put("problema", problema.orEmpty()).toString()
    fun ordenes(): String = JSONArray(ToolChoices.all.map { JSONObject().put("intento", it.intent).put("nombre", it.label).put("app", it.app) }).toString()
    fun ensenar(texto: String, intento: String): String = frases(Frases.de(app).ensenar(texto, intento))
    fun noEsOrden(texto: String): String = frases(Frases.de(app).noEsOrden(texto))
    /** [intento] vacío: era una de «esto no es una orden». */
    fun olvidarFrase(intento: String, texto: String): String =
        frases(Frases.de(app).run { if (intento.isEmpty()) olvidarCharla(texto) else olvidar(intento, texto) })
}
