package com.zirakusa.gatewayhub.revisar

import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Lo leído de una app: de un APK, de un paquete con varios (APKS, APKM, XAPK) o de una instalada. */
internal class Revision {
    /** Lo que no se pudo leer, o solo en parte. */
    enum class Falta { ARCHIVO, MANIFIESTO, NOMBRE, FIRMA, CLASES, DIRECCIONES, PARTES }
    class Archivo(val nombre: String, val bytes: Long)

    var manifiesto: Manifiesto? = null
    var nombre = ""
    var firma: Firma? = null
    val permisos = LinkedHashMap<String, Manifiesto.Permiso>()
    val componentes = LinkedHashMap<String, Manifiesto.Componente>()
    val archivos = ArrayList<Archivo>()
    val clases = LinkedHashSet<String>()
    var cuantasClases = 0
    val rastro = Rastro()
    val rarezas = LinkedHashSet<Zip.Rareza>()
    val faltan = LinkedHashSet<Falta>()
    /** Los APK de los que consta, si son más de uno. */
    val partes = ArrayList<String>()
    /** Otras apps guardadas dentro. */
    val dentro = ArrayList<String>()
    /** La parte principal, en un archivo de verdad, para que Android la mire. */
    var base: File? = null
    /** Lo que decía ser la parte principal cuando hay varias con otro paquete. */
    val ajenas = ArrayList<String>()

    val abis get() = bibliotecas.map { it.first }.distinct()
    /** «arm64-v8a» → «libx.so». */
    val bibliotecas: List<Pair<String, String>> by lazy {
        archivos.mapNotNull { a -> a.nombre.substringAfterLast(" › ").split('/').takeIf { it.size == 3 && it[0] == "lib" && it[2].endsWith(".so") }?.let { it[1] to it[2] } }.distinct()
    }
    fun pon(m: Manifiesto) {
        for (p in m.permisos) permisos.merge(p.nombre, p) { a, b -> if (a.hasta == null || b.hasta != null && a.hasta >= b.hasta) a else b }
        // Sin la tabla de recursos, el nombre puede venir por número: ya vendrá.
        for (c in m.componentes) if (c.nombre.isNotEmpty()) componentes.putIfAbsent("${c.tipo} ${c.nombre}", c)
        if (m.cortado) faltan += Falta.MANIFIESTO
    }
}

/**
 * Lee una app sin abrirla ni ejecutar nada suyo. Cada parte va por su lado: lo que esté roto se apunta en
 * [Revision.faltan] y lo demás se enseña. Bloquea: fuera del hilo principal.
 */
internal class Lector(private val taller: File, private val idioma: String, private val parado: AtomicBoolean = AtomicBoolean(),
    /** Lo más que se trae a la memoria de una vez. */
    private val tope: Int = libre()) {

    private val r = Revision()
    private val delDex = Gasto(SEGUNDOS_DEX, 24L shl 20, parado)
    private val delRastro = Gasto(SEGUNDOS_RASTRO, parado = parado)
    private val alLeer = Gasto(SEGUNDOS_LEER, parado = parado)
    private var trozosDeTexto = 0L
    private var letrasDeNombres = 12 shl 20

    /** Un archivo elegido: un APK, o un paquete con varios. */
    fun archivo(f: File): Revision {
        if (abre(f) { z ->
            if (z["AndroidManifest.xml"] != null) uno(z, f, "") else paquete(z)
        } == null) r.faltan += Revision.Falta.ARCHIVO
        return r
    }

    /** Una app instalada: su APK principal y sus partes. */
    fun instalada(base: File, partes: List<File>): Revision {
        if (abre(base) { uno(it, base, "") } == null) r.faltan += Revision.Falta.ARCHIVO
        if (partes.isNotEmpty()) r.partes += base.name
        partes.take(MAX_PARTES).forEach { f -> val n = limpio(f.name, 120); r.partes += n; if (abre(f) { parte(it, n) } == null) r.faltan += Revision.Falta.PARTES }
        if (partes.size > MAX_PARTES) r.faltan += Revision.Falta.PARTES
        return r
    }

    private fun <T : Any> abre(f: File, hacer: (Zip) -> T): T? = intenta { Fuente(f).use { s -> hacer(zip(s)) } }
    private fun zip(s: Fuente) = Zip(s, Gasto(SEGUNDOS, parado = parado), alLeer)

    /** Null si no se pudo. Solo «parar» pasa de largo. */
    private fun <T : Any> intenta(hacer: () -> T): T? = try { hacer() } catch (p: Parado) { throw p } catch (_: Roto) { null } catch (_: Basta) { null }
        catch (_: java.io.IOException) { null } catch (_: OutOfMemoryError) { null }

    private fun uno(z: Zip, enDisco: File?, de: String) {
        r.base = enDisco
        declara(z)
        r.firma = intenta { Firma.de(z, Gasto(SEGUNDOS, parado = parado)) }
        if (r.firma == null) r.faltan += Revision.Falta.FIRMA
        contenido(z, de)
    }

    /** El manifiesto y el nombre. Aparte, para soltar la tabla de recursos, que puede ser enorme, antes de seguir. */
    private fun declara(z: Zip) {
        val xml = z["AndroidManifest.xml"]?.let { intenta { z.lee(it, minOf(tope, MANIFIESTO)) } }
        fun lee(con: Recursos?) = xml?.let { intenta { Manifiesto.de(it, Gasto(SEGUNDOS, parado = parado), con) } }
        val solo = lee(null)
        // La tabla de recursos solo da el nombre y lo que el manifiesto deje escrito por número.
        val tabla = z["resources.arsc"]?.let { t -> intenta { z.lee(t, tope) }.also { if (it == null) r.faltan += Revision.Falta.NOMBRE } }
        val recursos = tabla?.let { t -> intenta { Recursos(Bytes(t), Gasto(SEGUNDOS, parado = parado), idioma) } }
        val m = recursos?.let(::lee) ?: solo
        r.manifiesto = m
        if (m == null) r.faltan += Revision.Falta.MANIFIESTO
        else {
            // Lo que solo se vea sin la tabla no se pierde: la tabla puede estar rota a propósito.
            solo?.let(r::pon)
            m.componentes.forEach { r.componentes["${it.tipo} ${it.nombre}"] = it }
            r.pon(m)
            r.nombre = limpio(m.nombre?.texto ?: intenta { recursos?.texto(m.nombre).orEmpty() } ?: "", 80)
            if (r.nombre.isEmpty() && m.nombre != null) r.faltan += Revision.Falta.NOMBRE
        }
        tabla?.let { rastrea(it) }
    }

    /** Otra parte de la misma app: puede traer permisos, componentes, clases y bibliotecas. */
    private fun parte(z: Zip, de: String) {
        val m = z["AndroidManifest.xml"]?.let { e -> intenta { Manifiesto.de(z.lee(e, minOf(tope, MANIFIESTO)), Gasto(SEGUNDOS, parado = parado), null) } }
        if (m == null) r.faltan += Revision.Falta.PARTES
        else if (m.paquete == r.manifiesto?.paquete) r.pon(m) else r.ajenas += "$de (${m.paquete})"
        contenido(z, "$de › ")
    }

    private fun contenido(z: Zip, de: String) {
        r.rarezas += z.rarezas
        for (e in z.entradas) {
            if (e.carpeta) continue
            if (r.archivos.size >= MAX_ARCHIVOS || letrasDeNombres < 0) { r.faltan += Revision.Falta.ARCHIVO; break }
            val n = de + limpio(e.nombre)
            letrasDeNombres -= n.length
            r.archivos += Revision.Archivo(n, e.suelto)
            if (r.dentro.size < 20 && e.nombre.lowercase().let { it.endsWith(".apk") || it.endsWith(".apks") || it.endsWith(".xapk") }) r.dentro += n
        }
        val dex = z.entradas.filter { '/' !in it.nombre && it.nombre.endsWith(".dex") }
        if (dex.size > MAX_DEX) r.faltan += Revision.Falta.CLASES
        // Varias entradas sobre los mismos bytes: basta una.
        val vistos = HashSet<Long>()
        for (e in dex.take(MAX_DEX)) {
            if (!vistos.add(e.donde)) { r.rarezas += Zip.Rareza.REPETIDOS; continue }
            val b = intenta { z.lee(e, tope) }
            if (b == null) { r.faltan += Revision.Falta.CLASES; r.faltan += Revision.Falta.DIRECCIONES; continue }
            val antes = r.clases.size
            val n = intenta { delDex.corre { Dex.clases(Bytes(b), delDex) { if (r.clases.size < MAX_CLASES) r.clases += limpio(it, 300) } } }
            if (n == null || r.clases.size >= MAX_CLASES) r.faltan += Revision.Falta.CLASES
            r.cuantasClases += n ?: (r.clases.size - antes)
            rastrea(b)
        }
        for (e in z.entradas) {
            if (!e.nombre.startsWith("assets/") || e.nombre.substringAfterLast('.').lowercase() !in DE_TEXTO || e.suelto < 8) continue
            if (!vistos.add(e.donde)) { r.rarezas += Zip.Rareza.REPETIDOS; continue }
            if (e.suelto > UN_TEXTO || trozosDeTexto + e.suelto > TODOS_LOS_TEXTOS) { r.faltan += Revision.Falta.DIRECCIONES; continue }
            val b = intenta { z.lee(e, minOf(tope, UN_TEXTO)) }
            trozosDeTexto += b?.size ?: UN_TEXTO
            if (b == null) r.faltan += Revision.Falta.DIRECCIONES
            // El JavaScript ya compilado (Hermes) guarda los textos pegados unos a otros: no se distinguen.
            else if (b.size > 4 && b[0] == 0xc6.toByte() && b[1] == 0x1f.toByte() && b[2] == 0xbc.toByte()) r.faltan += Revision.Falta.DIRECCIONES
            else rastrea(b)
        }
    }

    private fun rastrea(b: ByteArray) { if (intenta { delRastro.corre { r.rastro.mira(b, 0, b.size, delRastro) } } == null || r.rastro.hayMas) r.faltan += Revision.Falta.DIRECCIONES }

    /** APKS, APKM o XAPK: un ZIP con la app en varios APK. La principal es la que no dice ser una parte. */
    private fun paquete(z: Zip) {
        r.rarezas += z.rarezas
        val apks = z.entradas.filter { it.nombre.lowercase().endsWith(".apk") }
            .sortedWith(compareBy<Zip.Entrada>({ !it.nombre.endsWith("base.apk") && !it.nombre.endsWith("base-master.apk") }, { "config." in it.nombre || "split" in it.nombre }).thenByDescending { it.suelto })
            .distinctBy { it.donde }
        if (apks.isEmpty()) { r.faltan += Revision.Falta.MANIFIESTO; contenido(z, ""); return }
        val vistas = apks.take(MAX_PARTES)
        if (apks.size > MAX_PARTES) r.faltan += Revision.Falta.PARTES
        var principal: Zip.Entrada? = null
        for (e in vistas) if (con(z, e, false) { b, _ -> b["AndroidManifest.xml"]?.let { m -> Manifiesto.de(b.lee(m, minOf(tope, MANIFIESTO)), Gasto(SEGUNDOS, parado = parado), null).parte == null } ?: false } == true) { principal = e; break }
        if (principal == null) r.faltan += Revision.Falta.MANIFIESTO
        else {
            r.partes += limpio(principal.nombre, 120)
            if (con(z, principal, true) { b, f -> uno(b, f, limpio(principal.nombre, 120) + " › ") } == null) r.faltan += Revision.Falta.PARTES
        }
        for (e in vistas) if (e !== principal) {
            val n = limpio(e.nombre, 120)
            r.partes += n
            if (con(z, e, false) { b, _ -> parte(b, n) } == null) r.faltan += Revision.Falta.PARTES
        }
        // Lo que va suelto en el paquete (datos, iconos), sin los APK, que ya se han contado por dentro.
        for (e in z.entradas) if (!e.carpeta && e !in vistas && r.archivos.size < MAX_ARCHIVOS) r.archivos += Revision.Archivo(limpio(e.nombre), e.suelto)
    }

    /** Un APK que va dentro de otro archivo: en su sitio si no está comprimido, o sacado a [taller]. */
    private fun <T : Any> con(z: Zip, e: Zip.Entrada, guarda: Boolean, hacer: (Zip, File?) -> T): T? = intenta {
        val dentro = if (guarda) null else z.enSuSitio(e)
        if (dentro != null) return@intenta hacer(zip(dentro), null)
        val f = File.createTempFile("parte", ".apk", taller)
        try {
            FileOutputStream(f).use { z.saca(e, it, minOf(MAX_PARTE, taller.usableSpace - RESERVA)) }
            Fuente(f).use { hacer(zip(it), f) }
        } finally { if (!guarda) f.delete() }
    }

    companion object {
        /** Lo que hay que dejar libre en el teléfono. */
        const val RESERVA = 200L shl 20
        private const val MAX_PARTE = 2L shl 30
        const val SEGUNDOS = 3.0
        const val SEGUNDOS_DEX = 8.0
        const val SEGUNDOS_RASTRO = 10.0
        /** Descomprimir, todo junto. */
        const val SEGUNDOS_LEER = 30.0
        private const val MANIFIESTO = 8 shl 20
        const val MAX_PARTES = 80
        const val MAX_DEX = 100
        const val MAX_ARCHIVOS = 100_000
        const val MAX_CLASES = 200_000
        private const val UN_TEXTO = 8 shl 20
        private const val TODOS_LOS_TEXTOS = 32L shl 20
        private val DE_TEXTO = setOf("js", "json", "html", "htm", "txt", "xml", "properties", "cfg", "ini", "bundle", "env", "yaml", "yml")

        fun libre(): Int { val m = Runtime.getRuntime(); return ((m.maxMemory() - m.totalMemory() + m.freeMemory()) / 3).coerceIn(8L shl 20, 64L shl 20).toInt() }
    }
}
