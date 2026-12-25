package com.zirakusa.gatewayhub

import android.content.Context
import com.zirakusa.gatewayhub.assistant.agent.TaskAlarm
import com.zirakusa.gatewayhub.assistant.security.CrashLog
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.NetGate

/** Lo primero de la aplicación, antes de que nada use la red. */
object Arranque {
    fun preparar(context: Context) {
        // Los cierres se anotan solo en el teléfono y los enseña «Seguridad».
        CrashLog.install(context)
        Idioma.preparar(context)
        NetGate.preparar()
        CredentialWipe.ensure(context)
        // Forzar la detención borra la alarma de las tareas: se vuelve a poner al abrir.
        Thread({ runCatching { TaskAlarm.check(context) } }, "arka-alarma").start()
    }
}
