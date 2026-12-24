package com.zirakusa.arka.red

import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.net.URLStreamHandlerFactory

/**
 * La misma puerta para lo que usa `java.net.URL`: react-native-fs y cualquier
 * biblioteca. No sigue redirecciones por su cuenta: quien las siga vuelve a
 * pasar por aquí con la dirección nueva.
 */
internal class PuertaUrl(
    private val esquema: String,
    /** Creada antes de instalar la puerta: conserva el lector de Android. */
    private val plantilla: URL,
    private val destinos: Destinos = Destinos.HUGGING_FACE,
) : URLStreamHandler() {
    override fun getDefaultPort() = if (esquema == "https") 443 else 80

    override fun openConnection(url: URL): URLConnection = abrir(url) { it.openConnection() }

    override fun openConnection(url: URL, proxy: Proxy): URLConnection = abrir(url) { it.openConnection(proxy) }

    private fun abrir(url: URL, conectar: (URL) -> URLConnection): URLConnection {
        NetGate.exigirAbierta()
        val direccion = url.toExternalForm()
        NetGate.comprobar(NetGate.leerUrl(direccion), "GET", destinos)
        val conexion = conectar(URL(plantilla, direccion)) as? HttpURLConnection
            ?: throw IOException("Conexión no válida")
        conexion.instanceFollowRedirects = false
        return conexion
    }

    companion object {
        private var instalada = false

        /** Una sola vez por proceso, lo primero de la aplicación. */
        @Synchronized
        fun instalar() {
            if (instalada) return
            instalada = true
            val puertas = listOf("http", "https").associateWith { PuertaUrl(it, URL("$it://huggingface.co/")) }
            URL.setURLStreamHandlerFactory(URLStreamHandlerFactory { puertas[it] })
        }
    }
}
