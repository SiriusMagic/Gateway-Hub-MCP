package com.zirakusa.gatewayhub.salida

import android.content.Context
import com.zirakusa.gatewayhub.assistant.ExitTest
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.ExitRules
import com.zirakusa.gatewayhub.data.InternetExit
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

/** Lo que la página «Salida a internet» puede saber. De la clave, solo si la hay. */
data class EstadoDeLaSalida(val encendida: Boolean, val configurada: Boolean, val direccion: String, val modelo: String, val servidor: String,
    val tieneClave: Boolean, val avisoDeBorrado: Boolean)

/**
 * La «Salida a internet» como la usa la interfaz: tu Workflow contesta en el chat cuando la persona lo elige. Lo que
 * contesta es texto y vuelve como texto: de aquí no va a Arka, y no puede pedir herramientas. Los fallos son solo un
 * nombre ([InternetExit.Failure], [ExitRules.Problem]): nunca la dirección, la clave ni lo que dijo el servidor.
 */
class Salida(context: Context) {
    private val app = context.applicationContext
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-salida").apply { isDaemon = true } }
    /** Sube con cada «Detener»: lo que se pidió antes ya no sale ni contesta. */
    private val cortes = AtomicInteger()

    /** Fuera del hilo de la interfaz: el Keystore y los ajustes son disco. */
    fun <T> en(hacer: Salida.() -> T, fin: (Result<T>) -> Unit) {
        hilo.execute { fin(runCatching { hacer() }) }
    }

    fun estado() = EstadoDeLaSalida(InternetExit.on(app), InternetExit.configured(app), InternetExit.address(app), InternetExit.model(app),
        InternetExit.origin(app), InternetExit.hasKey(app), CredentialWipe.notice(app))

    /** El motivo por el que no se guardó, o vacío. Otra dirección olvida la clave; la clave se pone aparte. */
    fun guardar(direccion: String, modelo: String): String = InternetExit.save(app, direccion, modelo, "")?.name.orEmpty()
    fun guardarClave(clave: String, servidor: String): String = InternetExit.saveKey(app, clave.trim(), servidor)?.name.orEmpty()
    fun olvidarClave() = InternetExit.forgetKey(app)
    fun borrarCredenciales(): Boolean { cortar(); return CredentialWipe.now(app) }
    fun avisoVisto() = CredentialWipe.noticeSeen(app)

    /** Se hace en el acto, desde cualquier hilo: apagar no espera a que acabe la respuesta que se está pidiendo. */
    fun encender(si: Boolean): Boolean { if (!si) cortes.incrementAndGet(); return InternetExit.set(app, si) }
    fun cortar() { cortes.incrementAndGet(); InternetExit.cut() }

    fun probar(fin: (Result<Unit>) -> Unit) = pide(fin) { cortado -> ExitTest.run { InternetExit.chat(app, it, cortado) } }

    /** Las [mensajes] de la conversación (JSON `[{role, content}]`) y, de vuelta, el texto de tu Workflow. */
    fun preguntar(mensajes: String, fin: (Result<String>) -> Unit) = pide(fin) { cortado ->
        ExitRules.content(InternetExit.chat(app, peticion(mensajes), cortado)) ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
    }

    private fun <T> pide(fin: (Result<T>) -> Unit, hacer: (() -> Boolean) -> T) {
        val turno = cortes.get()
        val cortado = { cortes.get() != turno }
        hilo.execute {
            val r = runCatching { if (cortado()) throw Cortada(); hacer(cortado) }
            fin(if (!cortado()) r else Result.failure(if (InternetExit.on(app)) Cortada() else InternetExit.Failed(InternetExit.Failure.OFF)))
        }
    }

    class Cortada : Exception("CUT")

    companion object {
        private val PAPELES = setOf("system", "user", "assistant")

        /** Solo quién habla y su texto: ni herramientas, ni imágenes, ni nada más que venga de la interfaz. */
        fun peticion(mensajes: String): String {
            val dentro = JSONArray(mensajes)
            val limpios = JSONArray()
            for (i in 0 until dentro.length()) {
                val m = dentro.optJSONObject(i) ?: continue
                val papel = m.opt("role") as? String
                val texto = (m.opt("content") as? String)?.takeIf(String::isNotBlank)
                if (papel in PAPELES && texto != null) limpios.put(JSONObject().put("role", papel).put("content", texto))
            }
            return JSONObject().put("messages", limpios).put("stream", false).toString()
        }

        /** El nombre del fallo, y nada más. */
        fun motivo(e: Throwable): String = when (e) {
            is InternetExit.Failed -> e.failure.name
            is Cortada -> "CUT"
            else -> "FORMAT"
        }
    }
}
