package com.zirakusa.telefonoservidor

import java.net.InetAddress

/**
 * Lo que lleva el QR. `m=w`: la Wi-Fi de casa. `m=d` queda guardado para Wi-Fi Direct, con el nombre de la red en `r` y su
 * clave en `k`: esta versión lo reconoce y no lo usa. Una clave que no se conoce se ignora.
 */
class CodigoDeEmparejar(val direccion: String, val puerto: Int, val huella: ByteArray, val codigo: ByteArray) {
    override fun toString() = "$INICIO$VERSION?m=w&d=$direccion&p=$puerto&h=${B64.escribe(huella)}&c=${B64.escribe(codigo)}"

    enum class Problema { NO_ES, OTRA_VERSION, WIFI_DIRECT, NO_ES_DE_CASA }
    class Malo(val problema: Problema) : Exception(problema.name)

    companion object {
        const val INICIO = "arkaservidor:"
        const val VERSION = 1
        const val MAX = 512

        fun lee(escrito: String): CodigoDeEmparejar {
            val texto = escrito.trim()
            if (texto.length > MAX || !texto.startsWith(INICIO)) throw Malo(Problema.NO_ES)
            val version = texto.substring(INICIO.length).substringBefore('?')
            if (version != "$VERSION") throw Malo(if (version.isNotEmpty() && version.all(Char::isDigit)) Problema.OTRA_VERSION else Problema.NO_ES)
            val claves = texto.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            if (claves["m"] == "d") throw Malo(Problema.WIFI_DIRECT)
            if (claves["m"] != "w") throw Malo(Problema.OTRA_VERSION)
            val direccion = claves["d"].orEmpty()
            val puerto = claves["p"]?.toIntOrNull() ?: 0
            val huella = B64.lee(claves["h"].orEmpty())
            val codigo = B64.lee(claves["c"].orEmpty())
            if (puerto !in 1024..65535 || huella?.size != 32 || codigo == null || codigo.size !in 16..32) throw Malo(Problema.NO_ES)
            if (ip(direccion)?.let(Tramas::deCasa) != true) throw Malo(Problema.NO_ES_DE_CASA)
            return CodigoDeEmparejar(direccion, puerto, huella, codigo)
        }

        /** Solo una IPv4 escrita con números: un nombre habría que preguntárselo a alguien. */
        fun ip(escrita: String): InetAddress? {
            val b = escrita.split('.')
            if (b.size != 4 || b.any { x -> x.isEmpty() || x.length > 3 || x.any { it !in '0'..'9' } || x.toInt() > 255 || x.length > 1 && x[0] == '0' }) return null
            return InetAddress.getByAddress(b.map { it.toInt().toByte() }.toByteArray())
        }
    }
}

/** Base64 para direcciones, sin relleno. */
object B64 {
    fun escribe(b: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun lee(s: String): ByteArray? = try { java.util.Base64.getUrlDecoder().decode(s) } catch (_: IllegalArgumentException) { null }
}
