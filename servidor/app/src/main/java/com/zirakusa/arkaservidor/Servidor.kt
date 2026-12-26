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
import com.zirakusa.arkaservidor.red.Cerebro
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
import com.zirakusa.arkaservidor.red.Puerta
import com.zirakusa.arkaservidor.red.RedLocal
import com.zirakusa.arkaservidor.red.Sitio
import com.zirakusa.arkaservidor.red.Tls
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.Tramas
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

enum class Fase { APAGADO, ENCENDIENDO, ENCENDIDO }

/** Por qué no se encendió o por qué se apagó solo. */
enum class Aviso { SIN_WIFI, SIN_WIFI_YA, CALOR, BATERIA, MODELO, MEMORIA, PLANTILLA, PUERTO, FALLO, WIFI_APAGADA, DIRECTO_NO, DIRECTO_OCUPADO, DIRECTO_FALLO, DIRECTO_YA, PERMISO }

/** Por dónde entra Arka: la Wi-Fi que da el router, o una red que crea este teléfono. */
enum class Modo { CASA, DIRECTO }

class Pregunta(val nombre: String, private val si: CompletableFuture<Boolean>) { fun contesta(entra: Boolean) { si.complete(entra) } }

/** [van] de [total] bytes; [que] es el modelo, o vacío si es un archivo que se copia. */
data class Bajada(val que: String, val van: Long, val total: Long)

data class Estado(
    val fase: Fase = Fase.APAGADO,
    val modo: Modo = Modo.CASA,
    val sitio: String = "",
    val aviso: Aviso? = null,
    val salud: Salud = Salud(),
    val ritmo: Ritmo = Ritmo.NORMAL,
    val contesta: Boolean = false,
    val respuestas: Int = 0,
    /** Palabras del modelo por segundo en la última respuesta. */
    val velocidad: Double = 0.0,
    val telefonos: List<Emparejado> = emptyList(),
    val modelos: List<Modelo> = emptyList(),
    val elegido: String = "",
    val contexto: Int = 0,
    val pregunta: Pregunta? = null,
    /** Lo que lleva el QR; vacío si no se está enseñando. */
    val codigo: String = "",
    val bajada: Bajada? = null,
    val falloDeBajada: String? = null,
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
    /** Dónde se ata el puerto y a quién se atiende. */
    open fun puerta(s: Sitio): Pair<InetAddress, (InetAddress) -> Boolean> = s.direccion to s::vecino
}

/** Todo lo que pasa en la app. El puerto solo existe entre [enciende] y [apaga], y los dos los toca la persona. */
class Servidor internal constructor(private val app: Context, private val piezas: Piezas = Piezas(app)) {
    private val modelos = Modelos(app)
    private val emparejados = Emparejados(app.getSharedPreferences("telefonos", Context.MODE_PRIVATE))
    private val ajustes = app.getSharedPreferences("servidor", Context.MODE_PRIVATE)
    private val puerta = Puerta()
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "servidor").apply { isDaemon = true } }
    private val cargas = Executors.newSingleThreadExecutor { Thread(it, "servidor-modelos").apply { isDaemon = true } }
    private val estado = MutableStateFlow(Estado(telefonos = emparejados.lista(), modelos = modelos.lista(), elegido = modelos.elegido, modo = Modo.entries.find { it.name == ajustes.getString("modo", null) } ?: Modo.CASA))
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
            val m = modelos.lista().find { it.id == modelos.elegido }
            val a = Abierto()
            try {
                if (m == null) throw NoSePuede(Aviso.MODELO)
                abierto = a
                a.abre(m)
                if (!quiere.get()) throw NoSePuede(null)
                estado.update { it.copy(fase = Fase.ENCENDIDO, sitio = a.sitio, contexto = a.contexto) }
                a.revisa()
            } catch (e: Exception) {
                cierra(a, if (!quiere.get()) null else when (e) {
                    is NoSePuede -> e.aviso
                    is GrupoDirecto.Fallo -> when (e.por) {
                        GrupoDirecto.Por.NO_TIENE -> Aviso.DIRECTO_NO; GrupoDirecto.Por.WIFI_APAGADA -> Aviso.WIFI_APAGADA; GrupoDirecto.Por.OCUPADO -> Aviso.DIRECTO_OCUPADO
                        GrupoDirecto.Por.PERMISO -> Aviso.PERMISO; GrupoDirecto.Por.FALLO -> Aviso.DIRECTO_FALLO; GrupoDirecto.Por.DEJADO -> null
                    }
                    is FalloDelMotor -> when (e.message) { "MEMORIA" -> Aviso.MEMORIA; "PLANTILLA" -> Aviso.PLANTILLA; else -> Aviso.MODELO }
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
        hilo.execute { cierra(a, porque) }
    }

    private fun cierra(a: Abierto?, porque: Aviso?) {
        quiere.set(false)
        a?.cierra()
        abierto = null
        estado.update { it.copy(fase = Fase.APAGADO, aviso = porque, codigo = "", pregunta = null, contesta = false, sitio = "", contexto = 0, ritmo = Ritmo.NORMAL) }
    }

    private class NoSePuede(val aviso: Aviso?) : Exception()

    private inner class Abierto : Cerebro {
        val escucha = AtomicReference<Escucha?>()
        private val cierres = ArrayDeque<() -> Unit>()
        @Volatile private var motor: Maquina? = null
        @Volatile private var ritmo = Ritmo.NORMAL
        private var llamado = ""; private var modelo = ""
        var contexto = 0; var sitio = ""
        lateinit var huella: ByteArray
        /** La que se creó, en modo directo. */
        var red: RedDirecta? = null

        fun abre(m: Modelo) {
            val vigia = Vigia(app, ::salud)
            vigia.empieza(); cierres += vigia::acaba
            if (ritmo == Ritmo.CALOR) throw NoSePuede(Aviso.CALOR)
            if (ritmo == Ritmo.BATERIA) throw NoSePuede(Aviso.BATERIA)

            val donde = AtomicReference<Sitio?>(); val atado = AtomicReference<Sitio?>()
            if (estado.value.modo == Modo.DIRECTO) creaRed(donde) else buscaRed(donde, atado)

            despierto()
            val memoria = Modelos.memoria(app)
            contexto = Modelos.contexto(memoria, m.archivo.length())
            motor = piezas.motor(m.archivo.path, contexto, Modelos.hilos()).also { contexto = it.contexto }
            motor?.ritmo(ritmo == Ritmo.SUAVE)
            llamado = nombre; modelo = m.nombre

            val (clave, certificado) = piezas.identidad()
            // Lo que Arka comprueba antes de decir nada.
            huella = MessageDigest.getInstance("SHA-256").digest(certificado.encoded)
            val s = donde.get() ?: throw NoSePuede(if (red == null) Aviso.SIN_WIFI else Aviso.DIRECTO_YA)
            atado.set(s)
            val tls = Tls.contexto(clave, certificado)
            val (direccion, vecina) = piezas.puerta(s)
            // Si otra app tiene ese puerto, otro la próxima vez: Arka lo aprende escaneando de nuevo, sin volver a emparejar.
            val e = try { Escucha(direccion, puerto(), tls, vecina, emparejados, puerta, this, ::pregunta, ::cambio) }
                catch (x: java.io.IOException) { ajustes.edit { remove("puerto") }; throw x }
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
            red.empieza(); cierres += red::acaba
            if (!hay.await(4, TimeUnit.SECONDS)) throw NoSePuede(Aviso.SIN_WIFI)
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
            motor?.soltar()
            while (cierres.isNotEmpty()) runCatching { cierres.removeLast()() }
        }

        private fun salud(s: Salud) {
            val r = s.ritmo(ritmo)
            ritmo = r
            motor?.ritmo(r == Ritmo.SUAVE)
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

        private fun cambio() = estado.update { it.copy(contesta = escucha.get()?.ocupada == true, telefonos = emparejados.lista()) }

        override fun estado() = JSONObject().put("nombre", llamado).put("modelo", modelo).put("contexto", contexto).put("ritmo", if (ritmo == Ritmo.SUAVE) "suave" else "normal")
        override fun impide() = when { ritmo == Ritmo.CALOR || ritmo == Ritmo.BATERIA -> Tramas.Motivo.CALOR; !quiere.get() -> Tramas.Motivo.APAGADO; else -> null }
        override fun parar() { motor?.parar() }
        override fun generar(quien: String, peticion: ByteArray, oyente: Oyente): ByteArray {
            val r = (motor ?: throw FalloDelMotor("PARADO")).generar(quien, peticion, oyente)
            runCatching { JSONObject(String(r)) }.getOrNull()?.let { j -> estado.update { it.copy(respuestas = it.respuestas + 1, velocidad = j.optInt("escritos") * 1000 / j.optDouble("escribir_ms", 1.0).coerceAtLeast(1.0)) } }
            return r
        }
    }

    // ——— emparejar ———

    /** Un código nuevo; el anterior deja de valer. */
    fun ensena() {
        val a = abierto ?: return
        val e = a.escucha.get() ?: return
        if (estado.value.fase != Fase.ENCENDIDO || estado.value.pregunta != null) return
        estado.update { it.copy(codigo = CodigoDeEmparejar(a.sitio.substringBefore(':'), e.puerto, a.huella, puerta.nuevo(), a.red).escrito()) }
    }

    fun esconde() { puerta.cerrar(); estado.update { it.copy(codigo = "") } }

    fun quitar(id: String) {
        val e = abierto?.escucha?.get()
        hilo.execute { if (e != null) e.quitar(id) else emparejados.quitar(id); directo().renueva(); estado.update { it.copy(telefonos = emparejados.lista()) } }
    }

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
