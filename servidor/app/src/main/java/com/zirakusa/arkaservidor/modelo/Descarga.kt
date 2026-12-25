package com.zirakusa.arkaservidor.modelo

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * La única salida a internet de la app: un modelo que la persona pide, de Hugging Face, por https. Se puede dejar a medias
 * y seguir. Si lo que llega no es exactamente lo esperado, se borra.
 */
class Descarga(private val abre: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) {
    class Fallo(motivo: String) : IOException(motivo)

    fun baja(o: Ofrecido, parte: File, final: File, va: (Long) -> Unit, sigue: () -> Boolean) {
        if (parte.length() > o.bytes) parte.delete()
        if (o.bytes - parte.length() > (final.absoluteFile.parentFile?.usableSpace ?: 0) - Modelos.RESERVA) throw Fallo("SITIO")
        if (parte.length() < o.bytes) trae(o, parte, va, sigue)
        if (parte.length() != o.bytes || !resumen(parte, sigue).equals(o.sha256, ignoreCase = true)) { parte.delete(); throw Fallo("NO_COINCIDE") }
        final.delete()
        if (!parte.renameTo(final)) throw Fallo("SITIO")
    }

    private fun trae(o: Ofrecido, parte: File, va: (Long) -> Unit, sigue: () -> Boolean) {
        var c = pide(URL(o.url), parte.length())
        try {
            if (c.responseCode == 200 && parte.length() > 0) parte.delete()
            if (c.responseCode == 416) { parte.delete(); c.disconnect(); c = pide(URL(o.url), 0) }
            if (c.responseCode !in setOf(200, 206)) throw Fallo("RED")
            var van = parte.length()
            c.inputStream.use { de ->
                FileOutputStream(parte, true).use { a ->
                    val b = ByteArray(1 shl 16)
                    while (true) {
                        if (!sigue()) throw Fallo("DEJADA")
                        val n = de.read(b); if (n < 0) break
                        van += n
                        if (van > o.bytes) throw Fallo("NO_COINCIDE")
                        a.write(b, 0, n); va(van)
                    }
                }
            }
            if (van < o.bytes) throw Fallo("RED")
        } catch (e: Fallo) { throw e } catch (_: IOException) { throw Fallo("RED") } finally { c.disconnect() }
    }

    /** Las redirecciones se siguen a mano: solo a Hugging Face y solo por https. */
    private fun pide(de: URL, desde: Long): HttpURLConnection {
        var url = de
        repeat(5) {
            if (!permitida(url)) throw Fallo("RED")
            val c = abre(url).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("User-Agent", "ArkaServidor")
                setRequestProperty("Accept-Encoding", "identity")
                if (desde > 0) setRequestProperty("Range", "bytes=$desde-")
            }
            val codigo = c.responseCode
            if (codigo !in 300..399) return c
            val a = c.getHeaderField("Location"); c.disconnect()
            url = URL(url, a ?: throw Fallo("RED"))
        }
        throw Fallo("RED")
    }

    private fun resumen(f: File, sigue: () -> Boolean): String {
        val r = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { val b = ByteArray(1 shl 20); while (true) { if (!sigue()) throw Fallo("DEJADA"); val n = it.read(b); if (n < 0) break; r.update(b, 0, n) } }
        return r.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun permitida(u: URL) = u.protocol == "https" && u.userInfo == null && u.port in setOf(-1, 443) &&
            (u.host == "huggingface.co" || u.host.endsWith(".huggingface.co") || u.host.endsWith(".hf.co"))
    }
}
