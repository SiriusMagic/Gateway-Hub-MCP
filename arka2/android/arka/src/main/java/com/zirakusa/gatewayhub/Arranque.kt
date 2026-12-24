package com.zirakusa.gatewayhub

import android.content.Context
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.NetGate

/** Lo primero de la aplicación, antes de que nada use la red. */
object Arranque {
    fun preparar(context: Context) {
        NetGate.preparar()
        CredentialWipe.ensure(context)
    }
}
