package com.zirakusa.gatewayhub.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process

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

    /**
     * Si [uri] es de [paquete], o una grabación del almacén de Android, y le dieron a Arka permiso para leer justo esa.
     * Así una app no usa a Arka para leer lo de otra, aunque Arka pudiera.
     */
    fun prestado(context: Context, uri: Uri, paquete: String): Boolean {
        val autoridad = uri.authority ?: return false
        val duena = context.packageManager.resolveContentProvider(autoridad, 0)?.packageName
        return uri.scheme == "content" && (duena == paquete || autoridad == "media") &&
            context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }
}
