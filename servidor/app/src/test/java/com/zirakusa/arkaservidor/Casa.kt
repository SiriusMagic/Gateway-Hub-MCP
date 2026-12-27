package com.zirakusa.arkaservidor

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arkaservidor.motor.FalloDelMotor
import com.zirakusa.arkaservidor.motor.Oyente
import com.zirakusa.arkaservidor.red.Cerebro
import com.zirakusa.arkaservidor.red.Emparejados
import com.zirakusa.arkaservidor.red.Escucha
import com.zirakusa.arkaservidor.red.Freno
import com.zirakusa.arkaservidor.red.Limites
import com.zirakusa.arkaservidor.red.Puerta
import com.zirakusa.arkaservidor.red.Tls
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.Llamada
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import org.json.JSONArray
import org.json.JSONObject

/** Una clave y su certificado como los que crea el Keystore: EC P-256, autofirmado. */
class Papeles(nombre: String) {
    val clave: PrivateKey
    val certificado: X509Certificate
    val huella: ByteArray get() = MessageDigest.getInstance("SHA-256").digest(certificado.encoded)

    init {
        val f = File.createTempFile("papeles", ".p12").apply { delete() }
        val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "a", "-keyalg", "EC", "-groupname", "secp256r1",
            "-sigalg", "SHA256withECDSA", "-dname", "CN=$nombre", "-validity", "3650", "-storetype", "PKCS12", "-keystore", f.path, "-storepass", "prueba").redirectErrorStream(true).start()
        val dijo = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { dijo }
        val ks = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "prueba".toCharArray()) } }
        clave = ks.getKey("a", "prueba".toCharArray()) as PrivateKey
        certificado = ks.getCertificate("a") as X509Certificate
        f.delete()
    }

    companion object { val buenos by lazy { Papeles("servidor") }; val otros by lazy { Papeles("otro") } }
}

/** Un modelo de mentira que escribe tantas palabras como se le pida, al paso que se le pida. */
class CerebroDeMentira : Cerebro {
    val generadas = AtomicInteger(); val alaVez = AtomicInteger(); @Volatile var maximoALaVez = 0
    val peticiones = CopyOnWriteArrayList<JSONObject>()
    val quienes = CopyOnWriteArrayList<String>()
    private val parado = AtomicBoolean()
    @Volatile var palabras = 5; @Volatile var pausaMs = 0L; @Volatile var palabra = "hola "; @Volatile var falla: String? = null
    @Volatile var impedido: Tramas.Motivo? = null
    @Volatile var ultima = 0

    override fun estado() = JSONObject().put("nombre", "El viejo").put("modelo", "Mentira 1B").put("contexto", 4096).put("ritmo", "normal")
    override fun impide() = impedido
    override fun parar() { parado.set(true) }
    override fun generar(quien: String, peticion: ByteArray, oyente: Oyente): ByteArray {
        parado.set(false)
        maximoALaVez = maxOf(maximoALaVez, alaVez.incrementAndGet())
        try {
            generadas.incrementAndGet(); quienes += quien
            peticiones += JSONObject(String(peticion))
            falla?.let { throw FalloDelMotor(it) }
            oyente.leido(1000, 1000)
            val todo = StringBuilder()
            ultima = 0
            for (i in 1..palabras) {
                if (parado.get()) throw FalloDelMotor("PARADO")
                todo.append(palabra)
                oyente.trozo(JSONObject().put("c", palabra).toString().toByteArray())
                ultima = i
                if (pausaMs > 0) Thread.sleep(pausaMs)
            }
            return JSONObject().put("content", todo.toString()).put("motivo", "fin").toString().toByteArray()
        } finally { alaVez.decrementAndGet() }
    }
}

/** Un servidor de verdad en este equipo, y lo que hace falta para llamarlo. */
class Casa(val limites: Limites = Limites(), val vecina: (InetAddress) -> Boolean = { it.isLoopbackAddress }, papeles: Papeles = Papeles.buenos,
    val freno: Freno = Freno(), val puerta: Puerta = Puerta(), var contesta: (String) -> Boolean? = { true }) : AutoCloseable {
    val guardado: SharedPreferences = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("prueba" + System.nanoTime(), 0)
    val emparejados = Emparejados(guardado)
    val cerebro = CerebroDeMentira()
    val preguntas = CopyOnWriteArrayList<String>()
    val pendientes = CopyOnWriteArrayList<CompletableFuture<Boolean>>()
    val escucha = Escucha(aqui, 0, Tls.contexto(papeles.clave, papeles.certificado), vecina, emparejados, puerta, cerebro,
        { nombre, si -> preguntas += nombre; pendientes += si; contesta(nombre)?.let(si::complete) }, limites = limites, freno = freno)
    val destino = Destino("127.0.0.1", escucha.puerto, papeles.huella)

    fun codigo(c: ByteArray = puerta.nuevo(), huella: ByteArray = destino.huella) = CodigoDeEmparejar("127.0.0.1", escucha.puerto, huella, c)
    fun empareja(nombre: String = "Mi teléfono") = llama().emparejar(codigo(), nombre) {}.first
    fun crudo() = Socket(aqui, escucha.puerto)
    override fun close() = escucha.apagar()

    companion object {
        val aqui: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        init { Llamada.permitida = { it.isLoopbackAddress } }
        fun llama(silencioMs: Int = 5000, para: String = "") = Llamada(SocketFactory.getDefault(), silencioMs = silencioMs, para = para)
        fun pide(texto: String = "hola") = JSONObject().put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", texto))).toString().toByteArray()
        fun hasta(que: String, ms: Long = 5000, si: () -> Boolean) {
            val fin = System.nanoTime() + ms * 1_000_000
            while (!si()) { if (System.nanoTime() > fin) throw AssertionError("No pasó: $que"); Thread.sleep(10) }
        }
    }
}
