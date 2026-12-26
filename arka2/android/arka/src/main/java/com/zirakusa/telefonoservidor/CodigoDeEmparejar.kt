package com.zirakusa.telefonoservidor

import java.net.InetAddress

/** La red que crea el servidor cuando no hay router. La clave no sale en [toString] ni en ningún error. */
class RedDirecta private constructor(val nombre: String, val clave: String) {
    override fun toString() = "RedDirecta"
    override fun equals(other: Any?) = other is RedDirecta && other.nombre == nombre && other.clave == clave
    override fun hashCode() = nombre.hashCode()

    companion object {
        /** Null si no es una red de Wi-Fi Direct con una clave WPA2: así un QR no puede meter el teléfono en otra Wi-Fi. */
        fun de(nombre: String, clave: String): RedDirecta? =
            if (nombre.startsWith("DIRECT-") && nombre.toByteArray().size <= 32 && nombre.none { it.isISOControl() || it == '\uFFFD' } && clave.length in 8..63 && clave.all { it in ' '..'~' }) RedDirecta(nombre, clave) else null
    }
}

/**
 * Lo que lleva el QR. `m=w`: la Wi-Fi de casa. `m=d`: Wi-Fi Direct, con el nombre de la red en `r` y su clave en `k`, los dos
 * en Base64 porque pueden llevar cualquier signo. Una clave que no se conoce se ignora.
 */
class CodigoDeEmparejar(val direccion: String, val puerto: Int, val huella: ByteArray, val codigo: ByteArray, val red: RedDirecta? = null) {
    /** Lo que se enseña y se copia. Es secreto: con esto se puede pedir entrar. */
    fun escrito() = "$INICIO$VERSION?m=${if (red == null) "w" else "d"}&d=$direccion&p=$puerto&h=${B64.escribe(huella)}&c=${B64.escribe(codigo)}" +
        red?.let { "&r=${B64.escribe(it.nombre.toByteArray())}&k=${B64.escribe(it.clave.toByteArray())}" }.orEmpty()
    override fun toString() = "CodigoDeEmparejar"

    enum class Problema { NO_ES, OTRA_VERSION, NO_ES_DE_CASA }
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
            if (claves["m"] != "w" && claves["m"] != "d") throw Malo(Problema.OTRA_VERSION)
            val direccion = claves["d"].orEmpty()
            val puerto = claves["p"]?.toIntOrNull() ?: 0
            val huella = B64.lee(claves["h"].orEmpty())
            val codigo = B64.lee(claves["c"].orEmpty())
            if (puerto !in 1024..65535 || huella?.size != 32 || codigo == null || codigo.size !in 16..32) throw Malo(Problema.NO_ES)
            val red = if (claves["m"] == "w") null else {
                fun texto(k: String) = B64.lee(claves[k].orEmpty())?.let { String(it) }.orEmpty()
                RedDirecta.de(texto("r"), texto("k")) ?: throw Malo(Problema.NO_ES)
            }
            if (ip(direccion)?.let(Tramas::deCasa) != true) throw Malo(Problema.NO_ES_DE_CASA)
            return CodigoDeEmparejar(direccion, puerto, huella, codigo, red)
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
