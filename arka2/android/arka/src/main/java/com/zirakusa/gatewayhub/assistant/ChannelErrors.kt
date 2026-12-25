package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma.t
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
        "TOO_MANY" -> t("ya hay demasiadas propuestas esperándote en $app. No se hizo nada: acéptalas o recházalas ahí y prueba otra vez en unos minutos.", "there are already too many proposals waiting for you in $app. Nothing was done: accept or reject them there and try again in a few minutes.")
        "NOTIFICATIONS_OFF" -> t("sus notificaciones están apagadas y no puede pedirte permiso. No se hizo nada: actívalas para $app en los ajustes del teléfono.", "its notifications are off, so it can’t ask you. Nothing was done: turn them on for $app in the phone’s settings.")
        "IPC_OFF", "REDIRECT_OFF" -> t("su conexión con Arka está apagada. Enciéndela en $app › Ajustes › Conexión IPC con Gateway Hub.", "its connection with Arka is off. Turn it on in $app › Ajustes › Conexión IPC con Gateway Hub.")
        "NEEDS_PERSON" -> t("solo tú puedes encender su conexión con Arka, dentro de $app.", "only you can turn on its connection with Arka, inside $app.")
        "NO_SESSION", "BAD_NONCE", "BAD_MAC" -> t("no aceptó la sesión firmada de Arka. No se hizo nada: prueba otra vez y, si sigue igual, cierra y abre $app.", "it didn’t accept Arka’s signed session. Nothing was done: try again and, if it goes on, close and open $app.")
        "STALE" -> t("la hora de la petición no cuadra con la del teléfono. No se hizo nada: revisa la fecha y la hora y prueba otra vez.", "the time of the request doesn’t match the phone’s. Nothing was done: check the date and time and try again.")
        "REPLAY" -> t("esa petición ya le había llegado y no la repitió. Prueba otra vez.", "it had already received that request and didn’t repeat it. Try again.")
        "BUSY" -> t("está atendiendo demasiadas peticiones. No se hizo nada: espera un par de minutos.", "it is handling too many requests. Nothing was done: wait a couple of minutes.")
        "NOT_READY" -> t("todavía no está lista. Ábrela y prueba otra vez.", "it is not ready yet. Open it and try again.")
        IpcClient.UPDATE_APP -> t("actualízala: esta versión no sabe firmar y Arka no le habla sin firma.", "update it: this version can’t sign and Arka doesn’t talk to it unsigned.")
        IpcClient.UNSIGNED_ANSWER -> t("su respuesta llegó sin una firma válida y Arka la descartó. Mira en $app si llegó a hacerse antes de repetirlo.", "its answer came without a valid signature and Arka discarded it. Check in $app whether it was done before repeating it.")
        else -> null
    }

    /** For a model: the code, whether it was done (never «yes» here) and what to tell the person. [said]: the app's words. */
    fun forModel(app: String, code: String, said: String = ""): JSONObject = JSONObject().put("error", code.ifBlank { "FAILED" })
        .put("done", if (code == IpcClient.UNSIGNED_ANSWER) "unknown" else false)
        .apply { (text(app, code)?.let { "$app: $it" } ?: ChannelState.text(said, ChannelState.MAX_MESSAGE)).takeIf { it.isNotEmpty() }?.let { put("message", it) } }
}
