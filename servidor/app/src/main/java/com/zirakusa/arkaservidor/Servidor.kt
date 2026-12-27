package com.zirakusa.arkaservidor

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.edit
import com.zirakusa.arkaservidor.modelo.Descarga
import com.zirakusa.arkaservidor.modelo.Modelo
import com.zirakusa.arkaservidor.modelo.Modelos
import com.zirakusa.arkaservidor.modelo.Ofrecido
import com.zirakusa.arkaservidor.motor.FalloDelMotor
import com.zirakusa.arkaservidor.motor.Maquina
import com.zirakusa.arkaservidor.motor.Motor
import com.zirakusa.arkaservidor.motor.Oyente
import com.zirakusa.arkaservidor.motor.TuboDelMotor
import com.zirakusa.arkaservidor.red.Ayudante
import com.zirakusa.arkaservidor.red.Cerebro
import com.zirakusa.arkaservidor.red.CodigoDeAyudante
import com.zirakusa.arkaservidor.red.Cofre
import com.zirakusa.arkaservidor.red.CofreDelKeystore
import com.zirakusa.arkaservidor.red.Emparejado
import com.zirakusa.arkaservidor.red.Emparejados
import com.zirakusa.arkaservidor.red.Escucha
import com.zirakusa.arkaservidor.red.GrupoDirecto
import com.zirakusa.arkaservidor.red.Identidad
import com.zirakusa.arkaservidor.red.P2p
import com.zirakusa.arkaservidor.red.P2pDeAndroid
import com.zirakusa.arkaservidor.red.PermisosDelDirecto
import com.zirakusa.arkaservidor.red.Prestamo
import com.zirakusa.arkaservidor.red.Puente
import com.zirakusa.arkaservidor.red.Puerta
import com.zirakusa.arkaservidor.red.RedLocal
import com.zirakusa.arkaservidor.red.Sitio
import com.zirakusa.arkaservidor.red.Socio
import com.zirakusa.arkaservidor.red.Tls
import com.zirakusa.arkaservidor.red.Tubo
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

enum class Fase { APAGADO, ENCENDIENDO, ENCENDIDO }

/** Por qué no se encendió o por qué se apagó solo. */
enum class Aviso { SIN_WIFI, SIN_WIFI_YA, CALOR, BATERIA, MODELO, MEMORIA, PLANTILLA, PUERTO, FALLO, WIFI_APAGADA, DIRECTO_NO, DIRECTO_OCUPADO, DIRECTO_FALLO, DIRECTO_YA, PERMISO,
    /** Del ayudante: se cortó; se cortó y se sigue sin él; no contesta; está con otro; ya no nos conoce; lleva otra versión; ni entre los dos cabe. */
    AYUDANTE, AYUDANTE_SOLO, AYUDANTE_NO, AYUDANTE_OCUPADO, AYUDANTE_QUITADO, AYUDANTE_VERSION, AYUDANTE_NO_CABE }

/** Por dónde entra Arka: la Wi-Fi que da el router, o una red que crea este teléfono. */
enum class Modo { CASA, DIRECTO }

/** Qué hace este teléfono: contestar a Arka con su modelo, o prestar memoria y procesador al modelo de otro. */
enum class Papel { SERVIDOR, AYUDANTE }

class Pregunta(val nombre: String, private val si: CompletableFuture<Boolean>) { fun contesta(entra: Boolean) { si.complete(entra) } }

/** [van] de [total] bytes; [que] es el modelo, o vacío si es un archivo que se copia. */
data class Bajada(val que: String, val van: Long, val total: Long)

/** De la última respuesta, en palabras del modelo por segundo. */
data class Medidas(val leer: Double = 0.0, val escribir: Double = 0.0)

/** Emparejar un ayudante: [pregunta] mientras falta tocar «Dejar entrar» allí. */
enum class Buscando { NO, LLAMA, PREGUNTA }

data class Estado(
    val fase: Fase = Fase.APAGADO,
    val modo: Modo = Modo.CASA,
    val sitio: String = "",
    val aviso: Aviso? = null,
    val salud: Salud = Salud(),
    val ritmo: Ritmo = Ritmo.NORMAL,
    val contesta: Boolean = false,
    val respuestas: Int = 0,
    val medidas: Medidas = Medidas(),
    val telefonos: List<Emparejado> = emptyList(),
    val modelos: List<Modelo> = emptyList(),
    val elegido: String = "",
    val contexto: Int = 0,
    val pregunta: Pregunta? = null,
    /** Lo que lleva el QR; vacío si no se está enseñando. */
    val codigo: String = "",
    val bajada: Bajada? = null,
    val falloDeBajada: String? = null,
    val papel: Papel = Papel.SERVIDOR,
    /** El nombre del ayudante de este teléfono, o vacío. */
    val ayudante: String = "",
    /** El modelo, repartido con él. */
    val reparte: Boolean = false,
    val buscando: Buscando = Buscando.NO,
    val falloDeAyudante: String? = null,
    /** Los pesos que se están mandando al ayudante. */
    val envio: Bajada? = null,
    /** Está repartido ahora mismo. */
    val repartido: Boolean = false,
    /** Lo que tarda la red en ir y volver, y la temperatura de allí; -1 si no se sabe. */
    val retraso: Int = -1,
    val gradosDeAlli: Float = -1f,
    /** En un ayudante: a quién ayuda, lo que presta y lo que tiene guardado de otras veces. */
    val ayudaA: String = "",
    val presta: Long = 0,
    val guardado: Long = 0,
) {
    /** Sin el código: lleva la clave de la red y lo que hace falta para pedir entrar. */
    override fun toString() = "Estado($fase, $modo, $aviso)"
}

/** Lo que solo existe en un teléfono. Las pruebas ponen lo suyo. */
internal open class Piezas(private val app: Context) {
    open fun permiso() = PermisosDelDirecto.hay(app)
    open fun p2p(): P2p = P2pDeAndroid(app)
    open fun cofre(donde: android.content.SharedPreferences): Cofre = CofreDelKeystore(donde, "red")
    open fun sitioDe(interfaz: String): Sitio? = P2pDeAndroid.sitio(interfaz)
    open fun tiempos() = GrupoDirecto.Tiempos()
    open fun motor(ruta: String, contexto: Int, hilos: Int): Maquina = Motor.abrir(ruta, contexto, hilos)
    open fun identidad(): Pair<PrivateKey, X509Certificate> = Identidad.abre().let { it.clave to it.certificado }
    open fun cofreDelAyudante(donde: android.content.SharedPreferences): Cofre = CofreDelKeystore(donde, "ayudante")
    open fun enchufes(red: RedLocal): SocketFactory? = red.enchufes
    open fun tubo(): Tubo = TuboDelMotor()
    open fun repartido(ruta: String, contexto: Int, hilos: Int, tubo: Tubo, prestado: Long, aqui: Long): Maquina = Motor.abrirRepartido(ruta, contexto, hilos, tubo as TuboDelMotor, prestado, aqui)
    open fun ayuda(tubo: Tubo, hilos: Int, tope: Long, carpeta: File) = Motor.ayudar(tubo as TuboDelMotor, hilos, tope, carpeta.path, tope)
    /** Dónde se ata el puerto y a quién se atiende. */
    open fun puerta(s: Sitio): Pair<InetAddress, (InetAddress) -> Boolean> = s.direccion to s::vecino
}

/** Todo lo que pasa en la app. El puerto solo existe entre [enciende] y [apaga], y los dos los toca la persona. */
class Servidor internal constructor(private val app: Context, private val piezas: Piezas = Piezas(app)) {
    private val modelos = Modelos(app)
    private val emparejados = Emparejados(app.getSharedPreferences("telefonos", Context.MODE_PRIVATE))
    private val ajustes = app.getSharedPreferences("servidor", Context.MODE_PRIVATE)
    /** Los principales a los que ayuda van aparte: quien usa el modelo desde Arka no puede usar la memoria, ni al revés. */
    private val principales = Emparejados(app.getSharedPreferences("principales", Context.MODE_PRIVATE))
    private val delAyudante by lazy { piezas.cofreDelAyudante(app.getSharedPreferences("ayudante", Context.MODE_PRIVATE)) }
    private val pesos = File(app.noBackupFilesDir, "reparto")
    private val puerta = Puerta()
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "servidor").apply { isDaemon = true } }
    private val cargas = Executors.newSingleThreadExecutor { Thread(it, "servidor-modelos").apply { isDaemon = true } }
    private val estado = MutableStateFlow(Estado(modelos = modelos.lista(), elegido = modelos.elegido, modo = Modo.entries.find { it.name == ajustes.getString("modo", null) } ?: Modo.CASA,
        papel = Papel.entries.find { it.name == ajustes.getString("papel", null) } ?: Papel.SERVIDOR, ayudante = ajustes.getString("ayudante", "").orEmpty(), reparte = ajustes.getBoolean("reparte", false), guardado = ocupan()).let { it.copy(telefonos = lista(it.papel)) })
    private val quiere = AtomicBoolean()
    private val bajando = AtomicBoolean()
    @Volatile private var abierto: Abierto? = null

    fun mira(): StateFlow<Estado> = estado
    val nombre: String get() = ajustes.getString("nombre", null) ?: Tramas.nombre(Build.MODEL.orEmpty(), "Android")
    fun llamar(nombre: String) = ajustes.edit { putString("nombre", Tramas.nombre(nombre, Build.MODEL.orEmpty().ifEmpty { "Android" })) }

    /** Nombre del grupo que creó esta app: no es secreto, se ve en el aire. */
    private val marca = object : GrupoDirecto.Marca {
        override var nombre: String?
            get() = ajustes.getString("grupo", null)
            // En el acto: tiene que sobrevivir a que Android mate la app justo después.
            set(v) = ajustes.edit(commit = true) { if (v == null) remove("grupo") else putString("grupo", v) }
    }
    private fun directo(seFue: () -> Unit = {}) = GrupoDirecto(piezas.p2p(), piezas.cofre(ajustes), marca, piezas::sitioDe, piezas.tiempos(), seFue)

    init { if (marca.nombre != null) hilo.execute { if (piezas.permiso()) directo().limpia() } }

    // ——— encender y apagar ———

    /** Solo apagado. Quien ya está emparejado lo sigue estando en los dos modos; solo tiene que escanear otra vez. */
    fun modo(m: Modo) {
        if (estado.value.fase != Fase.APAGADO) return
        // Entre los dos teléfonos del reparto se va por la Wi-Fi de casa: con una red propia no se vería al otro.
        if (m == Modo.DIRECTO && (estado.value.papel == Papel.AYUDANTE || estado.value.reparte)) return
        ajustes.edit { putString("modo", m.name) }
        estado.update { it.copy(modo = m, aviso = null) }
    }

    fun avisa(a: Aviso) = estado.update { if (it.fase == Fase.APAGADO) it.copy(aviso = a) else it }

    /** Vuelve en el acto; lo demás se ve en [mira]. */
    fun enciende() {
        // Mientras acaba de apagarse tampoco: el puerto y la red de antes se están yendo.
        if (estado.value.fase != Fase.APAGADO || !quiere.compareAndSet(false, true)) return
        estado.update { it.copy(fase = Fase.ENCENDIENDO, aviso = null) }
        hilo.execute {
            val papel = estado.value.papel
            val m = modelos.lista().find { it.id == modelos.elegido }
            val a = Abierto(papel)
            try {
                if (m == null && papel == Papel.SERVIDOR) throw NoSePuede(Aviso.MODELO)
                abierto = a
                a.abre(m)
                if (!quiere.get()) throw NoSePuede(null)
                estado.update { it.copy(fase = Fase.ENCENDIDO, sitio = a.sitio, contexto = a.contexto, repartido = a.repartido, envio = null, presta = if (a.prestamo != null) a.presta else 0) }
                a.revisa()
            } catch (e: Exception) {
                cierra(a, if (!quiere.get()) null else when (e) {
                    is NoSePuede -> e.aviso
                    is GrupoDirecto.Fallo -> when (e.por) {
                        GrupoDirecto.Por.NO_TIENE -> Aviso.DIRECTO_NO; GrupoDirecto.Por.WIFI_APAGADA -> Aviso.WIFI_APAGADA; GrupoDirecto.Por.OCUPADO -> Aviso.DIRECTO_OCUPADO
                        GrupoDirecto.Por.PERMISO -> Aviso.PERMISO; GrupoDirecto.Por.FALLO -> Aviso.DIRECTO_FALLO; GrupoDirecto.Por.DEJADO -> null
                    }
                    is FalloDelServidor -> when (e.motivo) { "NO_ESTA", "APAGADO", "CALOR", "DIRECCION" -> Aviso.AYUDANTE_NO; "OCUPADO" -> Aviso.AYUDANTE_OCUPADO; "VERSION" -> Aviso.AYUDANTE_VERSION
                        "NO_EMPAREJADO", "HUELLA", "ES_SERVIDOR" -> Aviso.AYUDANTE_QUITADO; else -> Aviso.AYUDANTE }
                    is FalloDelMotor -> when (e.message) { "AYUDANTE" -> Aviso.AYUDANTE; "MEMORIA" -> if (estado.value.reparte && papel == Papel.SERVIDOR) Aviso.AYUDANTE_NO_CABE else Aviso.MEMORIA; "PLANTILLA" -> Aviso.PLANTILLA; else -> Aviso.MODELO }
                    is java.io.IOException -> Aviso.PUERTO
                    else -> Aviso.FALLO
                })
            }
        }
    }

    /** El puerto se cierra aquí mismo, sin esperar a nadie; soltar el modelo viene después. */
    fun apaga(porque: Aviso? = null) {
        if (!quiere.compareAndSet(true, false)) return
        val a = abierto
        a?.escucha?.get()?.apagar()
        // Si está mandando pesos, no hay que esperar a que acabe.
        a?.socio?.corta()
        hilo.execute { cierra(a, porque) }
    }

    private fun cierra(a: Abierto?, porque: Aviso?) {
        quiere.set(false)
        a?.cierra()
        abierto = null
        estado.update { it.copy(fase = Fase.APAGADO, aviso = porque, codigo = "", pregunta = null, contesta = false, sitio = "", contexto = 0, ritmo = Ritmo.NORMAL,
            repartido = false, envio = null, retraso = -1, gradosDeAlli = -1f, ayudaA = "", guardado = ocupan()) }
    }

    private class NoSePuede(val aviso: Aviso?) : Exception()

    private inner class Abierto(private val papel: Papel) : Cerebro {
        val escucha = AtomicReference<Escucha?>()
        private val cierres = ArrayDeque<() -> Unit>()
        @Volatile private var motor: Maquina? = null
        @Volatile private var ritmo = Ritmo.NORMAL
        /** La conexión con el ayudante, si el modelo está repartido. */
        @Volatile var socio: Socio? = null
        @Volatile var repartido = false
        /** Se fue el ayudante y se está abriendo el modelo entero aquí. */
        @Volatile private var cambiando = false
        private lateinit var archivo: Modelo
        private var wifi: RedLocal? = null
        private var prestado: Tubo? = null
        private val quienes = if (papel == Papel.AYUDANTE) principales else emparejados
        private var llamado = ""; private var modelo = ""
        var contexto = 0; var sitio = ""
        lateinit var huella: ByteArray
        /** La que se creó, en modo directo. */
        var red: RedDirecta? = null

        fun abre(m: Modelo?) {
            val vigia = Vigia(app, ::salud)
            vigia.empieza(); cierres += vigia::acaba
            if (ritmo == Ritmo.CALOR) throw NoSePuede(Aviso.CALOR)
            if (ritmo == Ritmo.BATERIA) throw NoSePuede(Aviso.BATERIA)

            val donde = AtomicReference<Sitio?>(); val atado = AtomicReference<Sitio?>()
            if (estado.value.modo == Modo.DIRECTO) creaRed(donde) else buscaRed(donde, atado)

            despierto()
            llamado = nombre
            if (papel == Papel.SERVIDOR && m != null) { archivo = m; modelo = m.nombre; if (estado.value.reparte) entreDos() else yoSolo() }

            val (clave, certificado) = piezas.identidad()
            // Lo que Arka comprueba antes de decir nada.
            huella = MessageDigest.getInstance("SHA-256").digest(certificado.encoded)
            val s = donde.get() ?: throw NoSePuede(if (red == null) Aviso.SIN_WIFI else Aviso.DIRECTO_YA)
            atado.set(s)
            val tls = Tls.contexto(clave, certificado)
            val (direccion, vecina) = piezas.puerta(s)
            // Si otra app tiene ese puerto, otro la próxima vez: Arka lo aprende escaneando de nuevo, sin volver a emparejar.
            fun ata() = Escucha(direccion, puerto(), tls, vecina, quienes, puerta, this, ::pregunta, ::cambio, delOtroPapel = if (papel == Papel.AYUDANTE) emparejados else principales)
            val e = try { ata() } catch (x: java.io.IOException) {
                val elegido = ajustes.contains("puerto")
                ajustes.edit { remove("puerto") }
                // La primera vez, al azar, y dio con uno ocupado: otro. Aún no lo sabe nadie.
                if (elegido) throw x else ata()
            }
            escucha.set(e)
            // Cambió mientras se ataba, o tocaron «Apagar»: no se queda abierto.
            if (donde.get() != s) throw NoSePuede(if (red == null) Aviso.SIN_WIFI_YA else Aviso.DIRECTO_YA)
            if (!quiere.get()) throw NoSePuede(null)
            ajustes.edit { putInt("puerto", e.puerto) }
            sitio = "${s.direccion.hostAddress}:${e.puerto}"
        }

        private fun buscaRed(donde: AtomicReference<Sitio?>, atado: AtomicReference<Sitio?>) {
            val hay = CountDownLatch(1)
            val red = RedLocal(app.getSystemService(ConnectivityManager::class.java)) { s ->
                donde.set(s); if (s != null) hay.countDown()
                atado.get()?.let { if (it != s) apaga(Aviso.SIN_WIFI_YA) }
            }
            wifi = red
            red.empieza(); cierres += red::acaba
            if (!hay.await(4, TimeUnit.SECONDS)) throw NoSePuede(Aviso.SIN_WIFI)
        }

        private fun yoSolo() {
            contexto = Modelos.contexto(Modelos.memoria(app), archivo.archivo.length())
            motor = piezas.motor(archivo.archivo.path, contexto, Modelos.hilos()).also { contexto = it.contexto }
            motor?.ritmo(ritmo == Ritmo.SUAVE)
        }

        private fun entreDos() {
            val ayudante = Ayudante.lee(delAyudante.lee()) ?: throw FalloDelServidor("NO_EMPAREJADO")
            val enchufes = wifi?.let(piezas::enchufes) ?: throw NoSePuede(Aviso.SIN_WIFI_YA)
            val tubo = piezas.tubo(); cierres += tubo::suelta
            val s = Socio(ayudante, enchufes, tubo, Tramas.LATIDO_MS, Tramas.SILENCIO_MS, ::cuenta, ::deAlli) { if (repartido) hilo.execute(::sinAyudante) }
            socio = s
            if (!quiere.get()) s.corta()
            val presta = s.espera()
            // Se está mandando medio modelo: que se vea.
            val abriendo = AtomicBoolean(true)
            thread(isDaemon = true, name = "servidor-envio") {
                while (abriendo.get()) { val (van, total) = tubo.avance(); if (total > 0) estado.update { it.copy(envio = Bajada("", van, total)) }; Thread.sleep(300) }
                estado.update { it.copy(envio = null) }
            }
            try {
                motor = piezas.repartido(archivo.archivo.path, 4096, Modelos.hilos(), tubo, presta, Modelos.caben(Modelos.memoria(app))).also { contexto = it.contexto }
            } finally { abriendo.set(false) }
            motor?.ritmo(ritmo == Ritmo.SUAVE)
            repartido = true
            // Se fue justo al acabar de abrir: quien avisa de eso miró [repartido] antes de tiempo.
            if (s.acabado) throw FalloDelServidor("SE_CORTO")
        }

        /** El ayudante se fue. Lo que estuviera escribiendo ya falló; si el modelo cabe aquí, se abre entero y se sigue. */
        private fun sinAyudante() {
            if (!repartido || !quiere.get() || abierto !== this) return
            repartido = false; cambiando = true
            socio?.corta(); motor?.soltar(); motor = null
            estado.update { it.copy(repartido = false, retraso = -1, gradosDeAlli = -1f) }
            if (!cabe(archivo.archivo.length())) {
                // Que a Arka le llegue el porqué antes de cerrar el puerto.
                val fin = System.nanoTime() + 2_000_000_000
                while (escucha.get()?.ocupada == true && System.nanoTime() < fin) Thread.sleep(20)
                return apaga(Aviso.AYUDANTE)
            }
            try { yoSolo() } catch (_: FalloDelMotor) { return apaga(Aviso.AYUDANTE) }
            cambiando = false
            estado.update { if (it.fase == Fase.ENCENDIDO) it.copy(aviso = Aviso.AYUDANTE_SOLO, contexto = contexto) else it }
        }

        private fun cuenta() = estado.value.medidas.let { JSONObject().put("leer", it.leer).put("escribir", it.escribir) }
        private fun deAlli(tarda: Int, dice: JSONObject) = estado.update { it.copy(retraso = tarda, gradosDeAlli = dice.optDouble("grados", -1.0).toFloat()) }

        /** Lo que presta un ayudante. */
        val presta = Modelos.presta(Modelos.memoria(app))
        override val prestamo: Prestamo? = if (papel == Papel.SERVIDOR) null else object : Prestamo {
            override fun tubo() = piezas.tubo().also { prestado = it; it.ritmo(ritmo == Ritmo.SUAVE, Modelos.hilos()) }
            override fun atiende(quien: String, tubo: Tubo) {
                estado.update { it.copy(ayudaA = quienes.lista().find { t -> t.id == quien }?.nombre.orEmpty()) }
                pesos.mkdirs()
                try { piezas.ayuda(tubo, Modelos.hilos(), presta, pesos) } finally { prestado = null; estado.update { it.copy(ayudaA = "", guardado = ocupan()) } }
            }
            override fun pulso(dice: JSONObject): JSONObject {
                fun n(k: String) = dice.optDouble(k, 0.0).let { if (it.isFinite()) it.coerceIn(0.0, 100_000.0) else 0.0 }
                estado.update { it.copy(medidas = Medidas(n("leer"), n("escribir"))) }
                return JSONObject().put("grados", estado.value.salud.grados.toDouble())
            }
        }

        private fun creaRed(donde: AtomicReference<Sitio?>) {
            if (!piezas.permiso()) throw NoSePuede(Aviso.PERMISO)
            val g = directo { donde.set(null); apaga(Aviso.DIRECTO_YA) }
            cierres += g::acaba
            val (r, s) = g.empieza(quiere::get)
            red = r; donde.set(s)
        }

        /** Siempre el mismo, para no emparejar de nuevo cada vez; elegido al azar la primera. */
        private fun puerto() = ajustes.getInt("puerto", 0).takeIf { it in 20_000..60_000 } ?: (20_000 + SecureRandom().nextInt(40_000))

        /** Con la pantalla apagada, Android dormiría el procesador y la Wi-Fi a media respuesta. */
        @SuppressLint("WakelockTimeout")
        private fun despierto() {
            val p = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ArkaServidor:encendido")
            p.setReferenceCounted(false); p.acquire(); cierres += { p.release() }
            @Suppress("DEPRECATION")
            val w = app.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ArkaServidor:encendido")
            w.setReferenceCounted(false); w.acquire(); cierres += { w.release() }
        }

        fun cierra() {
            escucha.get()?.apagar()
            // Antes que el motor: si está esperando al ayudante, no esperaría por nada.
            repartido = false
            socio?.corta()
            motor?.soltar()
            while (cierres.isNotEmpty()) runCatching { cierres.removeLast()() }
        }

        private fun salud(s: Salud) {
            val r = s.ritmo(ritmo)
            ritmo = r
            motor?.ritmo(r == Ritmo.SUAVE)
            prestado?.ritmo(r == Ritmo.SUAVE, Modelos.hilos())
            estado.update { it.copy(salud = s, ritmo = r) }
            revisa()
        }

        /** También al acabar de encender: pudo calentarse mientras abría el modelo. */
        fun revisa() {
            if (estado.value.fase == Fase.ENCENDIDO) when (ritmo) { Ritmo.CALOR -> apaga(Aviso.CALOR); Ritmo.BATERIA -> apaga(Aviso.BATERIA); else -> {} }
        }

        private fun pregunta(quien: String, si: CompletableFuture<Boolean>) {
            val p = Pregunta(quien, si)
            estado.update { it.copy(pregunta = p, codigo = "") }
            si.whenComplete { _, _ -> estado.update { if (it.pregunta === p) it.copy(pregunta = null) else it } }
        }

        private fun cambio() = estado.update { it.copy(contesta = escucha.get()?.ocupada == true, telefonos = quienes.lista()) }

        override fun estado() = if (papel == Papel.AYUDANTE) JSONObject().put("nombre", llamado).put("papel", "ayudante").put("presta", presta) else JSONObject().put("nombre", llamado).put("modelo", modelo).put("contexto", contexto).put("ritmo", if (ritmo == Ritmo.SUAVE) "suave" else "normal")
        override fun impide() = when { ritmo == Ritmo.CALOR || ritmo == Ritmo.BATERIA -> Tramas.Motivo.CALOR; !quiere.get() -> Tramas.Motivo.APAGADO; cambiando -> Tramas.Motivo.OCUPADO; else -> null }
        override fun parar() { motor?.parar() }
        override fun generar(quien: String, peticion: ByteArray, oyente: Oyente): ByteArray {
            val con = motor
            val r = try { con?.generar(quien, peticion, oyente) } catch (e: FalloDelMotor) { if (e.message == "PARADO") null else throw e }
            // Lo paró [sinAyudante], no la persona: tampoco vale lo que llevara escrito.
            if (cambiando || motor !== con) throw FalloDelMotor("AYUDANTE")
            if (r == null) throw FalloDelMotor("PARADO")
            runCatching { JSONObject(String(r)) }.getOrNull()?.let { j -> estado.update { it.copy(respuestas = it.respuestas + 1, medidas = Medidas(porSegundo(j, "leidos", "leer_ms"), porSegundo(j, "escritos", "escribir_ms"))) } }
            return r
        }
        private fun porSegundo(j: JSONObject, n: String, t: String) = j.optInt(n) * 1000 / j.optDouble(t, 1.0).coerceAtLeast(1.0)
    }

    // ——— emparejar ———

    /** Un código nuevo; el anterior deja de valer. */
    fun ensena() {
        val a = abierto ?: return
        val e = a.escucha.get() ?: return
        if (estado.value.fase != Fase.ENCENDIDO || estado.value.pregunta != null) return
        val c = CodigoDeEmparejar(a.sitio.substringBefore(':'), e.puerto, a.huella, puerta.nuevo(), a.red)
        estado.update { it.copy(codigo = if (it.papel == Papel.AYUDANTE) CodigoDeAyudante.escribe(c) else c.escrito()) }
    }

    fun esconde() { puerta.cerrar(); estado.update { it.copy(codigo = "") } }

    fun quitar(id: String) {
        val e = abierto?.escucha?.get()
        val papel = estado.value.papel
        hilo.execute {
            if (e != null) e.quitar(id) else (if (papel == Papel.AYUDANTE) principales else emparejados).quitar(id)
            if (papel == Papel.SERVIDOR) directo().renueva()
            estado.update { it.copy(telefonos = lista(it.papel)) }
        }
    }
    private fun lista(p: Papel) = if (p == Papel.AYUDANTE) principales.lista() else emparejados.lista()

    // ——— repartir un modelo entre dos teléfonos ———

    /** Solo apagado. Un ayudante va por la Wi-Fi de casa. */
    fun papel(p: Papel) {
        if (estado.value.fase != Fase.APAGADO) return
        ajustes.edit { putString("papel", p.name); if (p == Papel.AYUDANTE) putString("modo", Modo.CASA.name) }
        estado.update { it.copy(papel = p, modo = if (p == Papel.AYUDANTE) Modo.CASA else it.modo, aviso = null, telefonos = lista(p), medidas = Medidas(), respuestas = 0, guardado = ocupan()) }
    }

    /** Con el código que enseña el ayudante. Allí hay que tocar «Dejar entrar». */
    fun ponAyudante(codigo: String) {
        if (estado.value.fase != Fase.APAGADO || estado.value.buscando != Buscando.NO) return
        estado.update { it.copy(buscando = Buscando.LLAMA, falloDeAyudante = null) }
        hilo.execute {
            val hay = CountDownLatch(1)
            val red = RedLocal(app.getSystemService(ConnectivityManager::class.java)) { if (it != null) hay.countDown() }
            val fallo = try {
                val c = CodigoDeAyudante.lee(codigo)
                red.empieza()
                val enchufes = (if (hay.await(4, TimeUnit.SECONDS)) piezas.enchufes(red) else null) ?: throw FalloDelServidor("SIN_WIFI")
                val a = Ayudante.empareja(c, nombre, enchufes) { estado.update { it.copy(buscando = Buscando.PREGUNTA) } }
                delAyudante.guarda(a.escrito())
                if (Ayudante.lee(delAyudante.lee()) == null) throw FalloDelServidor("KEYSTORE")
                ajustes.edit { putString("ayudante", a.nombre) }
                null
            } catch (e: FalloDelServidor) { e.motivo } finally { red.acaba() }
            estado.update { it.copy(buscando = Buscando.NO, falloDeAyudante = fallo, ayudante = ajustes.getString("ayudante", "").orEmpty()) }
            if (fallo == null) reparte(true)
        }
    }

    fun quitaAyudante() {
        if (estado.value.fase != Fase.APAGADO) return
        reparte(false); delAyudante.borra(); ajustes.edit { remove("ayudante") }
        estado.update { it.copy(ayudante = "", falloDeAyudante = null) }
    }

    fun reparte(si: Boolean) {
        if (estado.value.fase != Fase.APAGADO || si && estado.value.ayudante.isEmpty()) return
        ajustes.edit { putBoolean("reparte", si); if (si) putString("modo", Modo.CASA.name) }
        estado.update { it.copy(reparte = si, modo = if (si) Modo.CASA else it.modo, aviso = null) }
    }

    /** Los pesos que guarda un ayudante para no recibirlos cada vez. */
    fun borraPesos() { if (estado.value.fase == Fase.APAGADO) { pesos.listFiles()?.forEach(File::delete); estado.update { it.copy(guardado = ocupan()) } } }
    private fun ocupan() = pesos.listFiles()?.sumOf(File::length) ?: 0L

    // ——— modelos ———

    fun elegir(id: String) { modelos.elegido = id; refresca() }
    fun borrar(id: String) { if (estado.value.fase == Fase.APAGADO) { modelos.borrar(id); refresca() } }
    fun cabe(bytes: Long) = Modelos.cabe(Modelos.memoria(app), bytes)
    fun aMedias(o: Ofrecido) = modelos.parte(o).length()
    private fun refresca() = estado.update { it.copy(modelos = modelos.lista(), elegido = modelos.elegido) }

    fun baja(o: Ofrecido) = trae(o.nombre, o.bytes) { va -> Descarga().baja(o, modelos.parte(o), modelos.archivo(o), va, bajando::get); modelos.elegido = o.id }
    fun copia(uri: Uri) = trae("", -1) { _ -> modelos.copiar(uri, app.contentResolver, { van, total -> estado.update { it.copy(bajada = Bajada("", van, total)) } }, bajando::get) }
    fun dejaDeBajar() { bajando.set(false) }

    private fun trae(que: String, total: Long, hacer: ((Long) -> Unit) -> Unit) {
        if (!bajando.compareAndSet(false, true)) return
        estado.update { it.copy(bajada = Bajada(que, 0, total), falloDeBajada = null) }
        cargas.execute {
            var visto = 0L
            val r = runCatching { hacer { van -> val t = SystemClock.elapsedRealtime(); if (t - visto > 250) { visto = t; estado.update { it.copy(bajada = Bajada(que, van, total)) } } } }
            bajando.set(false)
            val motivo = r.exceptionOrNull()?.let { it.message?.takeIf { m -> m in setOf("SITIO", "RED", "NO_COINCIDE", "NO_ES", "DEJADA", "LEER") } ?: "LEER" }
            estado.update { it.copy(bajada = null, falloDeBajada = motivo?.takeIf { m -> m != "DEJADA" }, modelos = modelos.lista(), elegido = modelos.elegido) }
        }
    }

    companion object {
        @SuppressLint("StaticFieldLeak") // Es el contexto de la aplicación.
        @Volatile private var uno: Servidor? = null
        fun de(c: Context): Servidor = uno ?: synchronized(this) { uno ?: Servidor(c.applicationContext).also { uno = it } }
    }
}
