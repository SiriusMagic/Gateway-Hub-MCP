package com.zirakusa.telefonoservidor.cliente

import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.Tramas
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import org.json.JSONObject

/** Por qué no se pudo: un nombre, nunca lo que dijo el otro lado ni una dirección. */
class FalloDelServidor(val motivo: String) : Exception(motivo)

/** Dónde está y quién es. Con otra huella no se habla. */
class Destino(val direccion: String, val puerto: Int, val huella: ByteArray)

/**
 * Una petición a Arka Servidor. Solo llama, a una dirección de casa y a la huella que vino en el QR: hasta que el otro
 * lado demuestra que es él, por aquí no sale nada. Una por conexión, y [cortar] la deja en cualquier momento.
 * [para]: vacío si quien llama es Arka; otro Arka Servidor dice para qué se empareja.
 */
class Llamada(private val red: SocketFactory, private val conectarMs: Int = 6_000, private val silencioMs: Int = Tramas.SILENCIO_MS, private val para: String = "") {
    private val cortada = AtomicBoolean()
    @Volatile private var cruda: Socket? = null

    /** Cierra sin despedirse; el servidor lo nota y deja de escribir. Se puede llamar desde cualquier hilo menos el de la pantalla. */
    fun cortar() { cortada.set(true); runCatching { cruda?.close() } }

    /** La red por la que iba se perdió: se cierra ya, sin esperar a que se note, y se dice que se cortó. */
    fun caida() { runCatching { cruda?.close() } }

    /** El token y el nombre del servidor. [espera] avisa de que falta tocar «Dejar entrar» allí. */
    fun emparejar(codigo: CodigoDeEmparejar, nombre: String, espera: () -> Unit): Pair<String, String> = con(Destino(codigo.direccion, codigo.puerto, codigo.huella)) { s, entrada ->
        manda(s, Tramas.EMPAREJAR, JSONObject().put("v", Tramas.VERSION).put("codigo", B64.escribe(codigo.codigo)).put("nombre", nombre.take(64)).apply { if (para.isNotEmpty()) put("para", para) })
        while (true) {
            val (tipo, dice) = recibe(entrada, Tramas.MAX_PRIMERA)
            when (tipo) {
                Tramas.ESPERA -> espera()
                Tramas.EMPAREJADO -> {
                    val token = dice.optString("token")
                    if (B64.lee(token)?.size != 32) throw FalloDelServidor("RESPUESTA")
                    return@con token to Tramas.nombre(dice.optString("nombre"), "Arka Servidor")
                }
                else -> throw FalloDelServidor("RESPUESTA")
            }
        }
        @Suppress("UNREACHABLE_CODE") error("")
    }

    /** Lo que cuenta de sí mismo: `nombre`, `modelo`, `contexto`, `ocupado`, `ritmo`. */
    fun estado(a: Destino, token: String): JSONObject = con(a) { s, entrada -> entra(s, entrada, token) }

    /** [oye] recibe (tipo, lo que dice) de cada trozo y de cada espera; vuelve con el final. */
    fun generar(a: Destino, token: String, peticion: ByteArray, alEntrar: (JSONObject) -> Unit = {}, oye: (Int, JSONObject) -> Unit): JSONObject = con(a) { s, entrada ->
        if (peticion.size > Tramas.MAX_PETICION) throw FalloDelServidor("CONTEXTO")
        alEntrar(entra(s, entrada, token))
        if (cortada.get()) throw IOException()
        Tramas.escribe(s.outputStream, Tramas.GENERAR, peticion)
        var recibido = 0L
        while (true) {
            val (tipo, dice, largo) = recibe(entrada, Tramas.MAX_RESPUESTA)
            recibido += largo
            if (recibido > 4L * Tramas.MAX_RESPUESTA) throw FalloDelServidor("RESPUESTA")
            when (tipo) {
                Tramas.FIN -> return@con dice
                Tramas.TROZO, Tramas.ESPERA -> oye(tipo, dice)
                else -> throw FalloDelServidor("RESPUESTA")
            }
        }
        @Suppress("UNREACHABLE_CODE") error("")
    }

    /** De un Arka Servidor a otro: tras [Tramas.LISTO], [hacer] se queda con la conexión. [vale] mira lo que el otro dice de sí. */
    fun <T> repartir(a: Destino, token: String, version: String, vale: (JSONObject) -> Unit, hacer: (DataInputStream, OutputStream) -> T): T = con(a) { s, entrada ->
        vale(entra(s, entrada, token))
        manda(s, Tramas.REPARTIR, JSONObject().put("reparto", version))
        if (recibe(entrada, Tramas.MAX_PRIMERA).first != Tramas.LISTO) throw FalloDelServidor("RESPUESTA")
        hacer(entrada, s.outputStream)
    }

    private fun entra(s: SSLSocket, entrada: DataInputStream, token: String): JSONObject {
        manda(s, Tramas.ENTRAR, JSONObject().put("v", Tramas.VERSION).put("token", token))
        val (tipo, dice) = recibe(entrada, 4096)
        if (tipo != Tramas.ESTADO) throw FalloDelServidor("RESPUESTA")
        return dice
    }

    private fun manda(s: SSLSocket, tipo: Int, que: JSONObject) = Tramas.escribe(s.outputStream, tipo, que.toString().toByteArray())

    private fun recibe(entrada: DataInputStream, maximo: Int): Triple<Int, JSONObject, Int> {
        val t = Tramas.lee(entrada, maximo) ?: throw IOException()
        if (Tramas.honda(t.datos, 32)) throw FalloDelServidor("RESPUESTA")
        val dice = try { JSONObject(String(t.datos)) } catch (_: org.json.JSONException) { throw FalloDelServidor("RESPUESTA") }
        if (t.tipo == Tramas.ERROR) throw FalloDelServidor(Tramas.Motivo.entries.find { it.name == dice.optString("motivo") }?.name ?: "RESPUESTA")
        return Triple(t.tipo, dice, t.datos.size)
    }

    private fun <T> con(a: Destino, hacer: (SSLSocket, DataInputStream) -> T): T {
        val ip = CodigoDeEmparejar.ip(a.direccion)?.takeIf(permitida) ?: throw FalloDelServidor("DIRECCION")
        val fijada = Fijada(a.huella)
        var dentro = false
        try {
            val c = red.createSocket()
            cruda = c
            if (cortada.get()) throw IOException()
            c.connect(InetSocketAddress(ip, a.puerto), conectarMs)
            c.tcpNoDelay = true
            c.soTimeout = silencioMs
            // Un contexto por llamada: nada de sesiones guardadas que se salten mirar la huella.
            val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(fijada), null) }
            val s = tls.socketFactory.createSocket(c, null, a.puerto, true) as SSLSocket
            s.useClientMode = true
            ajusta(s)
            s.startHandshake()
            // Otra vez, y no solo en el saludo: sin mirar la huella no hay conversación.
            if (!fijada.vista || !MessageDigest.isEqual(resumen(s.session.peerCertificates[0].encoded), a.huella)) throw FalloDelServidor("HUELLA")
            dentro = true
            return hacer(s, DataInputStream(s.inputStream))
        } catch (e: FalloDelServidor) {
            throw e
        } catch (e: Exception) {
            throw FalloDelServidor(when { cortada.get() -> "CUT"; fijada.otra -> "HUELLA"; !dentro -> "NO_ESTA"; else -> "SE_CORTO" })
        } finally { runCatching { cruda?.close() } }
    }

    /** Solo vale el certificado que tiene la huella del QR. Quién lo firma y qué nombre lleva no importa: es de uno mismo. */
    @Suppress("CustomX509TrustManager") // es más estricto que el de Android: un solo certificado
    private class Fijada(private val huella: ByteArray) : X509TrustManager {
        @Volatile var vista = false
        @Volatile var otra = false
        override fun checkServerTrusted(cadena: Array<out X509Certificate>?, tipo: String?) {
            val suya = cadena?.firstOrNull()?.encoded
            if (suya == null || huella.size != 32 || !MessageDigest.isEqual(resumen(suya), huella)) { otra = true; throw CertificateException("HUELLA") }
            vista = true
        }
        override fun checkClientTrusted(cadena: Array<out X509Certificate>?, tipo: String?): Unit = throw CertificateException()
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        /** Solo las pruebas la cambian, para hablar con este mismo equipo. */
        internal var permitida: (java.net.InetAddress) -> Boolean = Tramas::deCasa

        private fun resumen(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)

        private fun ajusta(s: SSLSocket) {
            val sabe = s.supportedProtocols
            s.enabledProtocols = listOf("TLSv1.3", "TLSv1.2").filter { it in sabe }.toTypedArray()
            s.enabledCipherSuites = s.supportedCipherSuites.filter { it.startsWith("TLS_AES") || it.startsWith("TLS_CHACHA20") || it.startsWith("TLS_ECDHE_ECDSA") && ("GCM" in it || "CHACHA20" in it) }.toTypedArray()
        }
    }
}
