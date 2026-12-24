package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.local.ChannelState
import com.zirakusa.gatewayhub.assistant.local.IpcClient
import org.json.JSONObject

/**
 * Why an app's channel, or an app that only takes proposals (SMS), said no: in Spanish for the person and as data for a
 * model. Each says whether anything was done. Pure.
 */
internal object ChannelErrors {
    /** For the person; null for a code that is not the channel's. */
    fun text(app: String, code: String): String? = when (code) {
        "TOO_MANY" -> "ya hay demasiadas propuestas esperándote en $app. No se hizo nada: acéptalas o recházalas ahí y prueba otra vez en unos minutos."
        "NOTIFICATIONS_OFF" -> "sus notificaciones están apagadas y no puede pedirte permiso. No se hizo nada: actívalas para $app en los ajustes del teléfono."
        "IPC_OFF", "REDIRECT_OFF" -> "su conexión con Arka está apagada. Enciéndela en $app › Ajustes › Conexión IPC con Gateway Hub."
        "NEEDS_PERSON" -> "solo tú puedes encender su conexión con Arka, dentro de $app."
        "NO_SESSION", "BAD_NONCE", "BAD_MAC" -> "no aceptó la sesión firmada de Arka. No se hizo nada: prueba otra vez y, si sigue igual, cierra y abre $app."
        "STALE" -> "la hora de la petición no cuadra con la del teléfono. No se hizo nada: revisa la fecha y la hora y prueba otra vez."
        "REPLAY" -> "esa petición ya le había llegado y no la repitió. Prueba otra vez."
        "BUSY" -> "está atendiendo demasiadas peticiones. No se hizo nada: espera un par de minutos."
        "NOT_READY" -> "todavía no está lista. Ábrela y prueba otra vez."
        IpcClient.UPDATE_APP -> "actualízala: esta versión no sabe firmar y Arka no le habla sin firma."
        IpcClient.UNSIGNED_ANSWER -> "su respuesta llegó sin una firma válida y Arka la descartó. Mira en $app si llegó a hacerse antes de repetirlo."
        else -> null
    }

    /** For a model: the code, whether it was done (never «yes» here) and what to tell the person. [said]: the app's words. */
    fun forModel(app: String, code: String, said: String = ""): JSONObject = JSONObject().put("error", code.ifBlank { "FAILED" })
        .put("done", if (code == IpcClient.UNSIGNED_ANSWER) "unknown" else false)
        .apply { (text(app, code)?.let { "$app: $it" } ?: ChannelState.text(said, ChannelState.MAX_MESSAGE)).takeIf { it.isNotEmpty() }?.let { put("message", it) } }
}
