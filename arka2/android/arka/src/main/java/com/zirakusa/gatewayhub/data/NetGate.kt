package com.zirakusa.gatewayhub.data

import android.content.Context
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/** Lo que la persona puede escribir y a dónde se puede conectar: nunca al propio teléfono ni a una red privada. Puro. */
internal object Direcciones {
    private val LOCALES = listOf("localhost", "local", "internal", "lan", "home", "home.arpa", "intranet", "corp", "private", "test", "invalid", "localdomain")

    /** Un nombre de internet, por cómo está escrito. A qué dirección lleva lo mira [publica] al conectar. */
    fun nombrePublico(host: String): Boolean {
        val h = host.lowercase()
        if ('.' !in h || LOCALES.any { h == it || h.endsWith(".$it") }) return false
        if (h.any { !it.isDigit() && it != '.' }) return true
        val b = h.split('.').map { it.toIntOrNull() ?: return false }
        return b.size == 4 && b.all { it in 0..255 } && publica(b.map(Int::toByte).toByteArray())
    }

    fun publica(a: InetAddress) = !(a.isLoopbackAddress || a.isAnyLocalAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) && publica(a.address)

    private fun publica(raw: ByteArray): Boolean {
        val b = raw.map { it.toInt() and 0xff }
        if (b.size == 4) return !(b[0] == 0 || b[0] == 10 || b[0] == 127 || b[0] >= 224 || b[0] == 100 && b[1] in 64..127 || b[0] == 169 && b[1] == 254 ||
            b[0] == 172 && b[1] in 16..31 || b[0] == 192 && b[1] == 168 || b[0] == 192 && b[1] == 0 && b[2] in setOf(0, 2) || b[0] == 198 && b[1] in 18..19 ||
            b[0] == 198 && b[1] == 51 && b[2] == 100 || b[0] == 203 && b[1] == 0 && b[2] == 113)
        // Una IPv4 dentro de una IPv6 (traducida por la red móvil, 6to4 o escrita así) vale lo que valga la IPv4.
        val dentro = when {
            b.take(12) == listOf(0, 0x64, 0xff, 0x9b, 0, 0, 0, 0, 0, 0, 0, 0) -> raw.copyOfRange(12, 16)
            b.take(12) == List(10) { 0 } + listOf(0xff, 0xff) || b.take(12).all { it == 0 } -> raw.copyOfRange(12, 16)
            b[0] == 0x20 && b[1] == 0x02 -> raw.copyOfRange(2, 6)
            else -> null
        }
        if (dentro != null) return publica(dentro)
        // Solo 2000::/3 es internet; dentro, 2001:db8::/32 es de ejemplos y 2001::/32 (Teredo) lleva a cualquier sitio.
        return b[0] in 0x20..0x3f && !(b[0] == 0x20 && b[1] == 1 && (b[2] == 0x0d && b[3] == 0xb8 || b[2] == 0 && b[3] == 0))
    }
}

/**
 * Una conexión TLS. Antes de saludar mira a qué dirección ha llegado el teléfono: un nombre público puede llevar a una
 * dirección privada. Una por petición, así ninguna conexión anterior se reutiliza sin mirarla, y [cortar] la cierra.
 */
internal class ConexionPublica(private val tls: SSLSocketFactory, private val permitida: (InetAddress) -> Boolean) : SSLSocketFactory() {
    @Volatile private var abierta: Socket? = null
    @Volatile private var cortada = false

    fun cortar() { cortada = true; runCatching { abierta?.close() } }

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
        val a = s.inetAddress
        if (a == null || !permitida(a)) { runCatching { s.close() }; throw IOException("PRIVATE_ADDRESS") }
        abierta = s
        if (cortada) { cortar(); throw IOException("CUT") }
        return tls.createSocket(s, host, port, autoClose)
    }

    // Solo se admite lo de arriba, sobre una conexión ya hecha: las demás formas no dejarían mirar antes.
    override fun createSocket(host: String, port: Int): Socket = throw IOException("UNSUPPORTED")
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = throw IOException("UNSUPPORTED")
    override fun createSocket(host: InetAddress, port: Int): Socket = throw IOException("UNSUPPORTED")
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = throw IOException("UNSUPPORTED")
    override fun getDefaultCipherSuites(): Array<String> = tls.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = tls.supportedCipherSuites
}

/**
 * La única puerta de la «Salida a internet» y la única de `:arka` a internet; la otra, [com.zirakusa.gatewayhub.servidor], solo
 * llega al teléfono servidor por la Wi-Fi (lo comprueba una prueba). Una petición POST
 * por https a la dirección de la persona. No abre nada con la salida apagada ni antes de borrar las credenciales antiguas,
 * y nunca sigue una redirección. Las descargas de Hugging Face van por la otra puerta, la de `:app`.
 */
internal object NetGate {
    /**
     * Creada antes de que `:app` ponga su puerta a `java.net.URL` ([com.zirakusa.gatewayhub.Arranque]): conserva la forma de
     * conectar de Android. Si se creara después, esa puerta rechazaría la salida: falla cerrada.
     */
    private val plantilla = URL("https://huggingface.co/")
    /** Toca el objeto para que [plantilla] exista. */
    fun preparar() = Unit

    /** Todo lo que puede durar una petición, conteste el servidor como conteste. */
    internal var limiteMs = 240_000L
    internal var permitida: (InetAddress) -> Boolean = Direcciones::publica
    internal var tls: () -> SSLSocketFactory = { HttpsURLConnection.getDefaultSSLSocketFactory() }

    /** Cómo se hace la conexión; las pruebas cuentan y contestan aquí. Sin proxy: la clave va directa a su servidor. */
    internal var connect: (URL) -> URLConnection = ::directa
    internal fun directa(url: URL): URLConnection = URL(plantilla, url.toExternalForm()).openConnection(Proxy.NO_PROXY).also {
        (it as? HttpsURLConnection)?.sslSocketFactory = ConexionPublica(tls(), permitida)
    }

    private val active: MutableSet<HttpsURLConnection> = ConcurrentHashMap.newKeySet()
    private val reloj by lazy { Executors.newSingleThreadScheduledExecutor { Thread(it, "arka-salida-limite").apply { isDaemon = true } } }

    private fun open(url: URL): HttpsURLConnection {
        if (url.protocol != "https" || url.userInfo != null) throw IOException("NOT_HTTPS")
        return (connect(url) as? HttpsURLConnection ?: throw IOException("NOT_HTTPS")).apply { instanceFollowRedirects = false }
    }

    private fun corta(c: HttpsURLConnection) {
        (c.sslSocketFactory as? ConexionPublica)?.cortar()
        runCatching { c.disconnect() }
    }

    /**
     * One request of the exit. [prepare] sets it up (times, headers: never the person's words), [read] reads the answer.
     * What is written is only an [ExitBody], which only exists filtered; the switch is looked at again after connecting,
     * before anything is written, and so is [cortado] («Detener» while it was still connecting).
     */
    fun <T> exit(context: Context, url: URL, body: ExitBody, cortado: () -> Boolean = { false }, prepare: (HttpsURLConnection) -> Unit, read: (HttpsURLConnection) -> T): T {
        if (!InternetExit.on(context)) throw InternetExit.Failed(InternetExit.Failure.OFF)
        val connection = open(url)
        active += connection
        val tarde = AtomicBoolean()
        val limite = reloj.schedule({ tarde.set(true); corta(connection) }, limiteMs, TimeUnit.MILLISECONDS)
        try {
            prepare(connection)
            connection.requestMethod = "POST"
            connection.useCaches = false
            connection.doOutput = true
            // Con el tamaño dicho, la plataforma no repite la petición por su cuenta.
            connection.setFixedLengthStreamingMode(body.bytes.size)
            connection.connect()
            if (!InternetExit.on(context)) throw InternetExit.Failed(InternetExit.Failure.OFF)
            if (cortado()) throw IOException("CUT")
            connection.outputStream.use { it.write(body.bytes) }
            return read(connection)
        } catch (e: IOException) {
            throw if (tarde.get() && e !is InternetExit.Failed) InternetExit.Failed(InternetExit.Failure.SLOW) else e
        } finally {
            limite.cancel(false)
            active -= connection
            connection.disconnect()
        }
    }

    /** «Apagar»: what was under way is cut (off the main thread: closing a socket is network too). */
    fun cutExit() {
        val open = active.toList()
        if (open.isNotEmpty()) Thread { open.forEach(::corta) }.start()
    }
}
