package com.zirakusa.arka.red

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

class RedCerradaException(motivo: String) : IOException("Red cerrada: $motivo")

/** A qué direcciones se puede ir. La de prueba se cambia solo desde las pruebas. */
fun interface Destinos {
    fun permite(url: HttpUrl): Boolean

    companion object {
        /** Hugging Face y sus servidores de descarga, por HTTPS. Igual que `src/net/puerta.ts`. */
        val HUGGING_FACE = Destinos { url ->
            url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
                (url.host == "huggingface.co" || url.host == "hf.co" ||
                    url.host.endsWith(".huggingface.co") || url.host.endsWith(".hf.co"))
        }
    }
}

/**
 * La única puerta de red nativa.
 *
 * Comprueba el destino al salir y en cada redirección, y solo deja leer (GET o
 * HEAD). Lo que llega de JavaScript o de bibliotecas exige además que la
 * persona haya pedido algo de internet ([abierta]); las descargas de modelos
 * no, porque siguen en segundo plano después del toque que las empezó.
 */
object NetGate {
    @Volatile
    var abierta: Boolean = false

    private const val MAX_SALTOS = 5
    private val METODOS = setOf("GET", "HEAD")
    private val REDIRECCIONES = setOf(301, 302, 303, 307, 308)

    fun exigirAbierta() {
        if (!abierta) throw RedCerradaException("la persona no ha pedido nada de internet")
    }

    fun comprobar(url: HttpUrl?, metodo: String, destinos: Destinos = Destinos.HUGGING_FACE): HttpUrl {
        if (url == null || !destinos.permite(url)) throw RedCerradaException("destino no permitido")
        if (metodo.uppercase() !in METODOS) throw RedCerradaException("solo se permite leer")
        return url
    }

    /** Para las descargas de modelos que la persona ya ha pedido. */
    fun clienteDescargas(destinos: Destinos = Destinos.HUGGING_FACE): OkHttpClient =
        proteger(OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS), destinos) {}

    /** Para React Native y las bibliotecas que usan su cliente. */
    fun cliente(base: OkHttpClient.Builder, destinos: Destinos = Destinos.HUGGING_FACE): OkHttpClient =
        proteger(base, destinos, ::exigirAbierta)

    private fun proteger(base: OkHttpClient.Builder, destinos: Destinos, permiso: () -> Unit) =
        base.followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(puerta(destinos, permiso))
            .build()

    private fun puerta(destinos: Destinos, permiso: () -> Unit) = Interceptor { cadena ->
        var peticion = cadena.request()
        var anterior: Response? = null
        var respuesta: Response
        var saltos = 0
        while (true) {
            permiso()
            comprobar(peticion.url, peticion.method, destinos)
            if (peticion.header("Upgrade") != null) throw RedCerradaException("sin WebSocket")
            respuesta = cadena.proceed(peticion).newBuilder().priorResponse(anterior).build()
            val siguiente = siguiente(respuesta) ?: break
            respuesta.close()
            if (++saltos > MAX_SALTOS) throw IOException("Demasiadas redirecciones")
            anterior = respuesta.newBuilder().body(null).build()
            peticion = siguiente
        }
        respuesta
    }

    private fun siguiente(respuesta: Response): Request? {
        if (respuesta.code !in REDIRECCIONES) return null
        val origen = respuesta.request
        val ubicacion = respuesta.header("Location") ?: return null
        val destino = origen.url.resolve(ubicacion) ?: throw RedCerradaException("redirección no válida")
        return origen.newBuilder().url(destino).apply {
            // La clave de Hugging Face no acompaña a otro servidor.
            if (destino.host != origen.url.host || destino.port != origen.url.port) {
                removeHeader("Authorization")
                removeHeader("Cookie")
            }
        }.build()
    }

    internal fun leerUrl(url: String): HttpUrl? = url.toHttpUrlOrNull()
}
