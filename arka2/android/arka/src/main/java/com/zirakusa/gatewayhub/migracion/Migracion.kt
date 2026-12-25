package com.zirakusa.gatewayhub.migracion

import android.content.Context
import com.zirakusa.gatewayhub.Idioma
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import org.json.JSONObject

/**
 * Lo que Arka 1.1.2 dejó en este teléfono y Arka 2 guarda de otra manera: los chats y los modelos. Una vez y por pasos;
 * cada paso se da por hecho solo cuando lo nuevo ya está guardado. En su hilo: comprobar un modelo grande tarda.
 */
class Migracion(context: Context) {
    private val app = context.applicationContext ?: context
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-migracion").apply { isDaemon = true } }
    private val prefs = app.getSharedPreferences(ModelosAntiguos.PREFS, Context.MODE_PRIVATE)
    private val modelos = ModelosAntiguos(app)
    private val chats = File(app.filesDir, ChatsAntiguos.FICHERO)

    fun <T> en(hacer: Migracion.() -> T, fin: (Result<T>) -> Unit) {
        try { hilo.execute { fin(runCatching { hacer() }) } } catch (e: RejectedExecutionException) { fin(Result.failure(e)) }
    }
    fun cerrar() = hilo.shutdown()

    /** Los chats que faltan por copiar, desde el número [desde]; sin `chats` si ya se hizo o no había nada. */
    fun chats(desde: Int): String =
        if (prefs.getBoolean("chats", false) || !chats.isFile) JSONObject().put("hecho", true).toString()
        else ChatsAntiguos.pagina(chats, desde, Idioma.textos(app).resources, System.currentTimeMillis()).put("hecho", false).toString()

    fun chatsHechos(copiados: Int, danados: Int): Boolean =
        prefs.edit().putBoolean("chats", true).putInt("copiados", copiados).putInt("danados", danados)
            .apply { if (copiados + danados > 0) putBoolean("aviso", true) }.commit()

    /** Solo con la copia terminada, y porque la persona lo pidió. Falso si sigue ahí. */
    fun borrarChats(): Boolean = prefs.getBoolean("chats", false) && (!chats.exists() || chats.delete())

    /** `antiguo`: lo que ocupa `chats.json`; 0 si no está o si la copia no ha terminado, y entonces no se puede borrar. `aviso`: hay algo que contar que la persona aún no ha visto. */
    fun estado(): String = modelos.estado().let { m ->
        m.put("chats", prefs.getInt("copiados", 0)).put("danados", prefs.getInt("danados", 0))
            .put("antiguo", if (prefs.getBoolean("chats", false)) chats.length() else 0L)
            .put("aviso", prefs.getBoolean("aviso", m.getJSONArray("sobran").length() > 0)).toString()
    }

    fun mover(id: String, versionDeVoz: Int): String = modelos.mover(id, versionDeVoz).toString()
    fun registrado(id: String): Boolean = modelos.registrado(id).also { if (it) prefs.edit().putBoolean("aviso", true).apply() }
    fun devolver(id: String): Boolean = modelos.devolver(id)
    fun reintentar(id: String): Boolean = modelos.reintentar(id)
    fun borrar(id: String): String { modelos.borrar(id); return estado() }
    fun avisoVisto(): Boolean = prefs.edit().putBoolean("aviso", false).commit()
}
