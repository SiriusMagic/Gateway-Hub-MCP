package com.zirakusa.gatewayhub.revisar

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import android.provider.Telephony
import androidx.core.app.NotificationManagerCompat
import com.zirakusa.gatewayhub.Idioma.t
import com.zirakusa.gatewayhub.assistant.ArkaOrders
import com.zirakusa.gatewayhub.assistant.InstalledApps
import com.zirakusa.gatewayhub.assistant.Intents
import com.zirakusa.gatewayhub.assistant.Parser
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/** No se pudo, y por qué. */
class NoSeRevisa(val motivo: Motivo) : Exception(motivo.name) { enum class Motivo { NO_SE_ABRE, SIN_SITIO, GRANDE, NO_ESTA, OTRA } }

/**
 * «Revisar una app», en un hilo suyo y una detrás de otra. Solo lee: ni instala, ni cambia, ni ejecuta nada de la app, y nada
 * sale del teléfono. Lo elegido se copia a la memoria temporal, para que nadie lo cambie a mitad, y se borra al acabar.
 */
class Revisor internal constructor(private val context: Context, private val taller: File, private val sdk: Int) {
    constructor(context: Context) : this(context, File(context.cacheDir, "revisar"), Build.VERSION.SDK_INT)

    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-revisar").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val pm: PackageManager = context.packageManager
    @Volatile private var parado = AtomicBoolean()
    private var informe: Informe? = null
    private var cual = 0

    init { en({ taller.deleteRecursively() }) {} }

    fun <T> en(hacer: Revisor.() -> T, fin: (Result<T>) -> Unit) {
        try { hilo.execute { fin(runCatching { hacer() }) } } catch (e: RejectedExecutionException) { fin(Result.failure(e)) }
    }
    /** Deja la revisión que esté en marcha. Desde cualquier hilo. */
    fun parar() { parado.set(true) }
    fun cerrar() { parar(); hilo.shutdown() }
    /** Al pedirla, no al empezar: así «parar» vale también para la que espera su turno. */
    fun turno(): AtomicBoolean = AtomicBoolean().also { parado.set(true); parado = it }

    /** Las que Android deja ver: las que tienen icono en la pantalla de inicio y las de la familia. */
    fun apps(): String = JSONArray().also { a -> visibles().forEach { a.put(JSONObject().put("nombre", limpio(it.label, 80)).put("paquete", it.pkg)) } }.toString()
    private fun visibles(): List<InstalledApps.Entry> = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { InstalledApps.Entry(it.activityInfo.applicationInfo.loadLabel(pm).toString(), it.activityInfo.packageName) }.distinctBy { it.pkg }.sortedBy { InstalledApps.key(it.label) }
    /** «Qué puede hacer la app WhatsApp», o solo su nombre → su paquete, o vacío. */
    fun busca(dicho: String): String {
        val apps = visibles()
        // «Enciende la linterna y analiza la app…»: la orden puede no ser lo primero.
        val nombres = Intents.split(dicho, Parser::parse).firstNotNullOfOrNull { p -> ArkaOrders.reviewed(p).takeIf { it.isNotEmpty() } } ?: listOf(dicho)
        return nombres.firstNotNullOfOrNull { InstalledApps.best(it, apps) }?.pkg.orEmpty()
    }

    /** Quién manda en el teléfono ahora mismo. `sabe`: false si Android no lo dijo. */
    fun activas(): String = JSONArray().also { a -> Papel.entries.forEach { p ->
        val quien = quienes(p)
        a.put(JSONObject().put("id", p.name).put("papel", papel(p)).put("sabe", quien != null).put("apps", JSONArray().also { x -> quien?.forEach { q -> x.put(JSONObject().put("paquete", q).put("nombre", nombre(q))) } }))
    } }.toString()

    private enum class Papel { ACCESIBILIDAD, AVISOS, ADMINISTRADOR, TECLADO, SMS }
    private fun papel(p: Papel) = when (p) {
        Papel.ACCESIBILIDAD -> t("Accesibilidad: lee la pantalla y toca por ti", "Accessibility: reads the screen and taps for you")
        Papel.AVISOS -> t("Lee tus notificaciones", "Reads your notifications")
        Papel.ADMINISTRADOR -> t("Administra el teléfono", "Administers the phone")
        Papel.TECLADO -> t("Tu teclado", "Your keyboard")
        Papel.SMS -> t("Tu app de SMS", "Your SMS app")
    }
    /** Lo que Android deja leer a cualquier app; null: no se pudo saber. */
    private fun quienes(p: Papel): List<String>? = try { when (p) {
        Papel.ACCESIBILIDAD -> if (Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 0) emptyList()
            else paquetes(Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES))
        Papel.AVISOS -> NotificationManagerCompat.getEnabledListenerPackages(context).toList()
        Papel.ADMINISTRADOR -> context.getSystemService(DevicePolicyManager::class.java).activeAdmins.orEmpty().map { it.packageName }
        Papel.TECLADO -> paquetes(Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD))
        Papel.SMS -> listOfNotNull(Telephony.Sms.getDefaultSmsPackage(context))
    }.distinct().sorted() } catch (_: Exception) { null }
    private fun paquetes(lista: String?) = lista.orEmpty().split(':').mapNotNull { ComponentName.unflattenFromString(it)?.packageName }
    private fun nombre(paquete: String): String = try { limpio(pm.getApplicationInfo(paquete, 0).loadLabel(pm).toString(), 80) } catch (_: PackageManager.NameNotFoundException) { paquete }

    /** Un archivo que la persona eligió en el selector del sistema. */
    fun archivo(uri: Uri, vez: AtomicBoolean): String = limpiando {
        informe = null
        if (uri.scheme != "content") throw NoSeRevisa(NoSeRevisa.Motivo.NO_SE_ABRE)
        taller.mkdirs()
        val f = File(taller, "app.apk")
        val (bytes, sha) = copia(uri, f, vez)
        val r = Lector(taller, idioma(), vez).archivo(f)
        fin(r, comoArchivo(r), nombreDe(uri), bytes, sha)
    }

    /** Una app instalada, leída donde está. */
    fun instalada(paquete: String, vez: AtomicBoolean): String = limpiando {
        informe = null
        val app = try { pm.getApplicationInfo(paquete, 0) } catch (_: PackageManager.NameNotFoundException) { throw NoSeRevisa(NoSeRevisa.Motivo.NO_ESTA) }
        val base = File(app.publicSourceDir ?: throw NoSeRevisa(NoSeRevisa.Motivo.NO_SE_ABRE))
        taller.mkdirs()
        val r = Lector(taller, idioma(), vez).instalada(base, app.splitPublicSourceDirs.orEmpty().map(::File))
        r.nombre = nombre(paquete)
        // Con miles de componentes, Android puede no poder darlo todo de una vez: los permisos, por lo menos.
        val info = info(FLAGS) { pm.getPackageInfo(paquete, it) } ?: info(PackageManager.GET_PERMISSIONS) { pm.getPackageInfo(paquete, it) }
        info?.let { une(r, it, null) }
        val con = info?.requestedPermissions.orEmpty().filterIndexed { i, _ -> info!!.requestedPermissionsFlags!![i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }.toSet()
        val firmas = info(FIRMAS) { pm.getPackageInfo(paquete, it) }?.let(::firmas).orEmpty()
        if (firmas.isNotEmpty()) r.firma = Firma(r.firma?.esquemas.orEmpty(), firmas)
        fin(r, SegunAndroid(true, if (firmas.isEmpty()) null else true, null, null, origen(paquete), con, papeles(paquete)), base.name, base.length(), sha(base, vez))
    }

    private fun fin(r: Revision, a: SegunAndroid, archivo: String, bytes: Long, sha: String): String {
        val i = Informe(r, a, archivo, bytes, sha, sdk)
        informe = i
        return i.json().put("id", ++cual).toString()
    }
    /** Pase lo que pase, en la memoria temporal no queda nada. */
    private inline fun <T> limpiando(hacer: () -> T): T = try { hacer() } finally { taller.deleteRecursively() }

    private fun el(id: Int) = informe?.takeIf { id == cual } ?: throw NoSeRevisa(NoSeRevisa.Motivo.OTRA)
    fun lista(id: Int, cual: String, texto: String, desde: Int): String = el(id).busca(cual, texto, desde).toString()
    fun texto(id: Int): String = el(id).texto()
    fun olvida(): Boolean { informe = null; return true }

    private fun idioma() = if (com.zirakusa.gatewayhub.Idioma.ingles) "en" else "es"

    private fun copia(uri: Uri, f: File, vez: AtomicBoolean): Pair<Long, String> {
        val entra = try { context.contentResolver.openInputStream(uri) } catch (_: Exception) { null } ?: throw NoSeRevisa(NoSeRevisa.Motivo.NO_SE_ABRE)
        val h = MessageDigest.getInstance("SHA-256")
        var n = 0L
        val b = ByteArray(1 shl 17)
        try { entra.use { e -> FileOutputStream(f).use { s ->
            while (true) {
                if (vez.get()) throw Parado()
                val k = e.read(b); if (k < 0) break
                n += k
                if (n > MAX) throw NoSeRevisa(NoSeRevisa.Motivo.GRANDE)
                if (taller.usableSpace < Lector.RESERVA) throw NoSeRevisa(NoSeRevisa.Motivo.SIN_SITIO)
                h.update(b, 0, k); s.write(b, 0, k)
            }
        } } } catch (_: java.io.IOException) { throw NoSeRevisa(NoSeRevisa.Motivo.NO_SE_ABRE) } catch (_: SecurityException) { throw NoSeRevisa(NoSeRevisa.Motivo.NO_SE_ABRE) }
        return n to Firma.hex(h.digest())
    }
    private fun sha(f: File, vez: AtomicBoolean): String = try { f.inputStream().use { e ->
        val h = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 17)
        while (true) { if (vez.get()) throw Parado(); val k = e.read(b); if (k < 0) break; h.update(b, 0, k) }
        Firma.hex(h.digest())
    } } catch (_: java.io.IOException) { "" }
    private fun nombreDe(uri: Uri): String = limpio(try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (_: Exception) { null }, 120).ifEmpty { "APK" }

    /** Lo que Android entiende de ese APK, y si la firma es buena: eso solo lo comprueba él. */
    private fun comoArchivo(r: Revision): SegunAndroid {
        val f = r.base ?: return SegunAndroid(false, null)
        val info = info(FLAGS) { pm.getPackageArchiveInfo(f.path, it) } ?: return SegunAndroid(false, null)
        val antes = r.manifiesto?.paquete
        une(r, info, antes)
        // Sin respuesta, Android la rechaza. Si falla él, o contesta sin decir quién firmó, no se sabe.
        var fallo = false
        val dada = info(FIRMAS, { fallo = true }) { pm.getPackageArchiveInfo(f.path, it) }
        val firmas = dada?.let(::firmas).orEmpty()
        // Lo que trae escrito el archivo se puede copiar de otra app; lo que vale es lo que comprobó Android.
        if (firmas.isNotEmpty()) r.firma = Firma(r.firma?.esquemas.orEmpty(), firmas)
        val puesta = info(FIRMAS) { pm.getPackageInfo(info.packageName, it) }
        val suyas = puesta?.let(::firmas).orEmpty().map { it.huella }
        return SegunAndroid(true, firmaBuena(fallo, dada != null, firmas.size), puesta?.let { limpio(it.versionName, 80) }, mismaFirma(firmas.map { it.huella }, suyas),
            activa = if (puesta == null) emptyList() else papeles(info.packageName))
    }

    /** Lo que Android vea y Arka no, se añade: que un truco del archivo no esconda nada. */
    private fun une(r: Revision, i: PackageInfo, paquete: String?) {
        if (paquete != null && paquete != i.packageName) r.rarezas += Zip.Rareza.DISTINTO
        i.requestedPermissions.orEmpty().forEach { n -> r.permisos.putIfAbsent(limpio(n), Manifiesto.Permiso(limpio(n), null)) }
        fun pon(tipo: Manifiesto.Tipo, c: android.content.pm.ComponentInfo, permiso: String?) {
            val n = limpio(c.name, 300)
            r.componentes.putIfAbsent("$tipo $n", Manifiesto.Componente(tipo, n, permiso?.let { limpio(it) }, c.exported, emptyList(), emptyList(), (c as? android.content.pm.ServiceInfo)?.let { if (Build.VERSION.SDK_INT >= 29) it.foregroundServiceType else 0 } ?: 0, !c.enabled))
        }
        i.activities.orEmpty().forEach { pon(Manifiesto.Tipo.ACTIVIDAD, it, it.permission) }
        i.services.orEmpty().forEach { pon(Manifiesto.Tipo.SERVICIO, it, it.permission) }
        i.receivers.orEmpty().forEach { pon(Manifiesto.Tipo.RECEPTOR, it, it.permission) }
        i.providers.orEmpty().forEach { pon(Manifiesto.Tipo.PROVEEDOR, it, it.readPermission ?: it.writePermission) }
    }
    private fun firmas(i: PackageInfo): List<Firma.Certificado> {
        val s = (if (Build.VERSION.SDK_INT >= 28) i.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }?.reversedArray() else null)
            ?: @Suppress("DEPRECATION") i.signatures
        return s.orEmpty().map { Firma.certificado(it.toByteArray()) }
    }
    /** El archivo es hostil también para el lector de Android: lo que falle ahí no cierra Arka. */
    private fun info(marcas: Int, fallo: () -> Unit = {}, da: (Int) -> PackageInfo?): PackageInfo? = try { da(marcas) } catch (_: Throwable) { fallo(); null }

    private fun papeles(paquete: String) = Papel.entries.filter { paquete in quienes(it).orEmpty() }.map(::papel)
    private fun origen(paquete: String): String {
        val de = try { if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(paquete).installingPackageName else @Suppress("DEPRECATION") pm.getInstallerPackageName(paquete) } catch (_: Exception) { null } ?: return ""
        return if (de == "com.android.vending") "Google Play" else nombre(de).let { if (it == de) de else "$it ($de)" }
    }

    companion object {
        /** Solo es «mala» si Android entendió el archivo y, al pedirle la firma, ya no lo dio. */
        internal fun firmaBuena(fallo: Boolean, contesto: Boolean, cuantas: Int): Boolean? = if (fallo) null else if (!contesto) false else if (cuantas > 0) true else null
        /** [comprobadas]: las que Android dio por buenas en el archivo. Sin ellas no se afirma nada, ni que sí ni que no. */
        internal fun mismaFirma(comprobadas: List<String>, instalada: List<String>): Boolean? = if (comprobadas.isEmpty() || instalada.isEmpty()) null else comprobadas.any { it in instalada }
        /** El archivo más grande que se revisa. */
        const val MAX = 4L shl 30
        private const val FLAGS = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS
        /** Las dos marcas: Android 9 no mira la firma de un archivo si solo se le pide la nueva. */
        @Suppress("DEPRECATION") private val FIRMAS = PackageManager.GET_SIGNATURES or if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
    }
}
