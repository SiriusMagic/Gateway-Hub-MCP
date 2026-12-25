package com.zirakusa.gatewayhub.data

import android.content.Context
import android.content.pm.PackageManager

/** Quién llama a Arka desde fuera. Android no comprueba nada en `call()` ni en cada mensaje: se comprueba siempre aquí. */
object Familia {
    const val ACT = "com.zirakusa.family.permission.ACT"

    /** [paquete] es de verdad quien llama ([uid]), tiene el permiso de la familia y lleva la misma firma que Arka. */
    fun es(context: Context, paquete: String?, pid: Int, uid: Int): Boolean {
        val pm = context.packageManager
        return paquete != null && paquete != context.packageName && pm.getPackagesForUid(uid)?.contains(paquete) == true &&
            context.checkPermission(ACT, pid, uid) == PackageManager.PERMISSION_GRANTED &&
            pm.checkSignatures(context.packageName, paquete) == PackageManager.SIGNATURE_MATCH
    }
}
