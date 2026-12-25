package com.zirakusa.gatewayhub.chat

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.assistant.AndroidHands
import com.zirakusa.gatewayhub.assistant.Guardia
import com.zirakusa.gatewayhub.assistant.Hands
import com.zirakusa.gatewayhub.assistant.Memoria
import com.zirakusa.gatewayhub.assistant.Prefs
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Las órdenes del chat en su propio hilo, de una en una: la segunda espera a que acabe la primera. [corrige] recibe, más
 * tarde, la música que no empezó a sonar.
 */
class HiloDeArka internal constructor(context: Context, manos: Hands, tieneApp: (String) -> Boolean, guardia: Guardia? = null, private val corrige: (Respuesta) -> Unit) {
    private val app = context.applicationContext
    private val prefs = Prefs(app)
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-brain").apply { isDaemon = true } }
    private val ordenes by lazy { OrdenesDelChat(manos, Idioma.textos(app).resources, mcp = { prefs.localMcp }, tieneApp = tieneApp, frases = Frases.de(app), guardia = guardia) }

    /** «Permitir MCP local»: Arka puede usar las herramientas de las apps de la familia. Apagado de fábrica. */
    var mcpLocal: Boolean
        get() = prefs.localMcp
        set(v) { prefs.localMcp = v }

    /** El idioma elegido en Arka («es» o «en»): el de lo que contesta. Las órdenes se entienden en español. */
    fun idioma(codigo: String) = Idioma.poner(app, codigo)

    /** [hacer] en el hilo de Arka; [listo] recibe el resultado o el error. Tras [cerrar] no hace nada. */
    fun <T> en(hacer: (OrdenesDelChat) -> T, listo: (Result<T>) -> Unit = {}) {
        try {
            hilo.execute { listo(runCatching { hacer(ordenes.also { it.textos = Idioma.textos(app).resources }) }) }
        } catch (e: RejectedExecutionException) {
            listo(Result.failure(e))
        }
    }

    /** Hace la orden; si falta «Modificar ajustes del sistema», abre esa página: Android no deja pedirlo de otra manera. */
    fun atender(texto: String, porVoz: Boolean, chat: String, listo: (Result<List<Respuesta>>) -> Unit) = en({ o ->
        o.atender(texto, porVoz, chat).also { r -> if (r.any { it.pide == OrdenesDelChat.AJUSTE_BRILLO }) abreAjusteDeBrillo() }
    }, listo)

    private fun abreAjusteDeBrillo() {
        runCatching {
            app.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:${app.packageName}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    internal fun noSuena() = en({ it.noSuena() }) { r -> r.getOrNull()?.let(corrige) }

    fun cerrar() { hilo.shutdown() }

    companion object {
        fun crear(context: Context, guardia: Guardia? = null, corrige: (Respuesta) -> Unit): HiloDeArka {
            // «Recuerda que…»: lo dice la persona, y se guarda en este teléfono.
            val manos = AndroidHands(context, object : Memoria { override fun remember(fact: String) = AgentStore.get(context).remember(fact) })
            return HiloDeArka(context, manos, manos::hasApp, guardia, corrige).also { h -> manos.onSilent = h::noSuena }
        }
    }
}
