package com.zirakusa.gatewayhub.codigo

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Por qué no se pudo. La pantalla lo dice en el idioma de la persona; el modelo lo lee en [Herramientas]. */
enum class No { NOMBRE, CHOCA, NO_EXISTE, NO_ES_TEXTO, ARCHIVO_GRANDE, PROYECTO_GRANDE, MUCHOS_ARCHIVOS, MUCHOS_PROYECTOS, VACIO, NO_ES_ZIP, NADA_QUE_DESHACER, SIN_SITIO, DANADO }
class NoSePuede(val no: No, val que: String = "") : Exception("$no $que".trim())

/**
 * Los proyectos de «Código». Cada uno es una carpeta con `proyecto.json` (los índices: nombre → huella) y `objetos/`
 * (los contenidos, por su huella). Lo guardado, el borrador y los puntos de retorno son índices: cambiar cualquiera es
 * sustituir un fichero, que queda como estaba o entero. Los nombres de los archivos no son rutas del teléfono en ningún
 * momento. Se usa desde un solo hilo.
 */
class Proyectos(private val raiz: File, private val reloj: () -> Long = System::currentTimeMillis) {
    internal data class Trozo(val huella: String, val bytes: Int)
    internal class Punto(val cuando: Long, val pide: String, val archivos: Map<String, Trozo>)
    data class Ficha(val id: String, val nombre: String, val tocado: Long, val archivos: Int, val sinGuardar: Boolean, val danado: Boolean = false)
    /** [antes] y [ahora]: tamaño, o null si no estaba o ya no está. */
    data class Cambiado(val nombre: String, val antes: Int?, val ahora: Int?)

    fun lista(): List<Ficha> = raiz.listFiles().orEmpty().filter { it.isDirectory && ID.matches(it.name) }.map { d ->
        try { abrir(d.name).ficha() } catch (_: NoSePuede) { Ficha(d.name, "", d.lastModified(), 0, false, danado = true) }
    }.sortedByDescending { it.tocado }

    fun crear(nombre: String): Proyecto = nuevo(nombre) {}

    fun abrir(id: String): Proyecto {
        if (!ID.matches(id)) throw NoSePuede(No.NO_EXISTE)
        val d = File(raiz, id)
        val f = File(d, INDICE)
        if (!f.isFile) throw NoSePuede(if (d.isDirectory) No.DANADO else No.NO_EXISTE)
        return try { Proyecto(id, d, JSONObject(f.readText())) } catch (_: org.json.JSONException) { throw NoSePuede(No.DANADO) }
    }

    fun borrar(id: String) { if (ID.matches(id)) File(raiz, id).deleteRecursively() }

    /** De un ZIP. [abre] puede llamarse dos veces: los nombres antiguos no van en UTF-8. */
    fun deZip(nombre: String, abre: () -> InputStream): Proyecto = nuevo(nombre) { p ->
        fun con(letras: Charset) = try { p.mete(true) { zip(abre(), letras, it) }; true } catch (_: IllegalArgumentException) { false } catch (_: IOException) { false }
        if (!con(Charsets.UTF_8) && !con(Charsets.ISO_8859_1)) throw NoSePuede(No.NO_ES_ZIP)
    }

    /** De una carpeta que ya recorrió Android: cada archivo, por su nombre dentro de ella. */
    fun deCarpeta(nombre: String, recorre: ((String, InputStream) -> Unit) -> Unit): Proyecto = nuevo(nombre) { p -> p.mete(false, recorre) }

    private fun nuevo(nombre: String, llena: (Proyecto) -> Unit): Proyecto {
        if (raiz.listFiles().orEmpty().count { ID.matches(it.name) } >= MAX_PROYECTOS) throw NoSePuede(No.MUCHOS_PROYECTOS)
        val id = UUID.randomUUID().toString().take(8)
        val d = File(raiz, id)
        try {
            if (!File(d, OBJETOS).mkdirs()) throw NoSePuede(No.SIN_SITIO)
            val p = Proyecto(id, d, JSONObject().put("nombre", titulo(nombre)))
            llena(p)
            p.escribe()
            return p
        } catch (e: Exception) { d.deleteRecursively(); throw e }
    }

    private fun zip(entra: InputStream, letras: Charset, da: (String, InputStream) -> Unit) = ZipInputStream(entra.buffered(), letras).use { z ->
        var vistas = 0
        val sobra = ByteArray(16 * 1024)
        val contado = object : java.io.FilterInputStream(z) {
            private var van = 0L
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { van += maxOf(it, 0); if (van > MAX_ABIERTO) throw NoSePuede(No.PROYECTO_GRANDE) }
        }
        while (true) {
            val e = z.nextEntry ?: break
            if (++vistas > MAX_VISTAS) throw NoSePuede(No.MUCHOS_ARCHIVOS)
            if (!e.isDirectory) da(e.name, contado)
            // Lo que no se quiso también hay que leerlo para llegar al siguiente: que no sea sin fin.
            while (contado.read(sobra) >= 0) Unit
        }
        if (vistas == 0) throw NoSePuede(No.NO_ES_ZIP)
    }

    inner class Proyecto internal constructor(val id: String, private val dir: File, j: JSONObject) {
        var nombre: String = j.optString("nombre"); private set
        private var tocado = j.optLong("tocado")
        private var guardado = indice(j.optJSONObject("guardado"))
        private var borrador = indice(j.optJSONObject("borrador"))
        private val puntos = ArrayDeque<Punto>()
        /** Lo que no entró al importar. */
        var saltados: List<String> = emptyList(); private set

        init { j.optJSONArray("puntos")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { puntos += Punto(it.optLong("cuando"), it.optString("pide"), indice(it.optJSONObject("archivos"))) } } }

        fun ficha() = Ficha(id, nombre, tocado, borrador.size, sinGuardar)
        val sinGuardar get() = borrador != guardado
        val archivos: Map<String, Int> get() = borrador.toSortedMap().mapValues { it.value.bytes }
        val sePuedeDeshacer get() = puntos.isNotEmpty()

        fun leer(nombre: String): ByteArray = contenido(borrador[Nombres.limpio(nombre) ?: throw NoSePuede(No.NOMBRE, nombre)] ?: throw NoSePuede(No.NO_EXISTE, nombre))
        fun texto(nombre: String): String = comoTexto(leer(nombre)) ?: throw NoSePuede(No.NO_ES_TEXTO, nombre)

        fun escribir(nombre: String, texto: String): String {
            val n = Nombres.limpio(nombre) ?: throw NoSePuede(No.NOMBRE, nombre)
            pon(n, texto.toByteArray())
            escribe()
            return n
        }

        fun quitar(nombre: String): String {
            val n = Nombres.limpio(nombre) ?: throw NoSePuede(No.NOMBRE, nombre)
            if (n !in borrador) throw NoSePuede(No.NO_EXISTE, nombre)
            borrador = borrador - n
            escribe()
            return n
        }

        /** Antes de cada petición: a donde vuelve «Deshacer». */
        fun punto(pide: String) { puntos += Punto(reloj(), pide.take(200), borrador); escribe() }

        /** Como antes de la última petición, aunque ya se guardara. Un punto en el que no cambió nada no cuenta. */
        fun deshacer() {
            while (puntos.lastOrNull()?.archivos == borrador) puntos.removeLast()
            borrador = (puntos.removeLastOrNull() ?: run { escribe(); throw NoSePuede(No.NADA_QUE_DESHACER) }).archivos
            escribe()
        }

        fun guardar() { guardado = borrador; escribe() }

        /** Vuelve a lo guardado. Se puede deshacer. */
        fun descartar(pide: String = "") { if (sinGuardar) { puntos += Punto(reloj(), pide, borrador); borrador = guardado; escribe() } }

        fun renombrar(nuevo: String) { nombre = titulo(nuevo); escribe() }

        /** Lo que cambió desde lo guardado, o desde el último punto si [desdeElPunto]. */
        fun cambiados(desdeElPunto: Boolean = false): List<Cambiado> {
            val antes = anterior(desdeElPunto)
            return (antes.keys + borrador.keys).toSortedSet().filter { antes[it] != borrador[it] }.map { Cambiado(it, antes[it]?.bytes, borrador[it]?.bytes) }
        }

        private fun anterior(desdeElPunto: Boolean) = if (desdeElPunto) puntos.lastOrNull()?.archivos ?: guardado else guardado

        /** Null: no es texto. */
        internal fun diferencia(nombre: String, desdeElPunto: Boolean = false): Diferencias.Cambio? {
            fun t(i: Map<String, Trozo>): String? = i[nombre]?.let { comoTexto(contenido(it)) ?: return null }.orEmpty()
            return Diferencias.de(t(anterior(desdeElPunto)) ?: return null, t(borrador) ?: return null)
        }

        /** Lo que se ve ahora, con los cambios sin guardar. */
        fun aZip(sale: OutputStream) = ZipOutputStream(sale.buffered()).use { z ->
            for ((n, t) in borrador.toSortedMap()) { z.putNextEntry(ZipEntry(n)); z.write(contenido(t)); z.closeEntry() }
        }

        private val fcharla get() = File(dir, CHARLA)
        /** La conversación, tal como la escribió la pantalla. */
        fun charla(): String = runCatching { fcharla.readText() }.getOrDefault("")
        fun ponerCharla(json: String) = atomico(fcharla, json.take(MAX_CHARLA).toByteArray())

        // ── Dentro ──

        internal fun mete(conCarpeta: Boolean, recorre: ((String, InputStream) -> Unit) -> Unit) {
            val fuera = ArrayList<String>()
            var leido = 0L
            borrador = emptyMap()
            recorre { crudo, entra ->
                if (Nombres.deMas(crudo)) return@recorre
                val bytes = leeHasta(entra, MAX_PROYECTO)
                leido += bytes?.size?.toLong() ?: MAX_PROYECTO
                if (leido > MAX_LEIDO) throw NoSePuede(No.PROYECTO_GRANDE)
                val n = Nombres.limpio(crudo)
                if (n == null || bytes == null || n in borrador) fuera += crudo.take(160)
                else try { pon(n, bytes) } catch (e: NoSePuede) {
                    // Que no quepa entero no se arregla quitando un trozo: mejor decirlo que dejar un proyecto roto.
                    if (e.no == No.PROYECTO_GRANDE || e.no == No.MUCHOS_ARCHIVOS || e.no == No.SIN_SITIO) throw e
                    fuera += n
                }
            }
            if (borrador.isEmpty()) throw NoSePuede(No.VACIO)
            // «mi-pagina/index.html», «mi-pagina/estilo.css»: la carpeta de fuera sobra.
            if (conCarpeta) borrador.keys.first().substringBefore('/', "").let { c -> if (c.isNotEmpty() && borrador.keys.all { it.startsWith("$c/") }) borrador = borrador.mapKeys { it.key.removePrefix("$c/") } }
            guardado = borrador
            saltados = fuera
        }

        private fun pon(n: String, b: ByteArray) {
            Nombres.choca(n, borrador.keys)?.let { throw NoSePuede(No.CHOCA, it) }
            if (b.size > MAX_TEXTO && comoTexto(b) != null) throw NoSePuede(No.ARCHIVO_GRANDE, n)
            if (n !in borrador && borrador.size >= MAX_ARCHIVOS) throw NoSePuede(No.MUCHOS_ARCHIVOS)
            if (borrador.entries.sumOf { if (it.key == n) 0L else it.value.bytes.toLong() } + b.size > MAX_PROYECTO) throw NoSePuede(No.PROYECTO_GRANDE)
            val h = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
            val f = File(File(dir, OBJETOS), h)
            if (f.length() != b.size.toLong() || !f.isFile) atomico(f, b)
            borrador = borrador + (n to Trozo(h, b.size))
        }

        private fun contenido(t: Trozo): ByteArray = try { File(File(dir, OBJETOS), t.huella).readBytes() } catch (_: IOException) { throw NoSePuede(No.DANADO) }

        internal fun escribe() {
            while (puntos.size > MAX_PUNTOS) puntos.removeFirst()
            while (puntos.isNotEmpty() && usados().values.sumOf { it.toLong() } > MAX_OBJETOS) puntos.removeFirst()
            tocado = reloj()
            val j = JSONObject().put("v", 1).put("nombre", nombre).put("tocado", tocado).put("guardado", deIndice(guardado)).put("borrador", deIndice(borrador))
                .put("puntos", JSONArray().also { a -> puntos.forEach { a.put(JSONObject().put("cuando", it.cuando).put("pide", it.pide).put("archivos", deIndice(it.archivos))) } })
            atomico(File(dir, INDICE), j.toString().toByteArray())
            // Con el índice ya escrito, lo que no nombra sobra.
            val u = usados()
            File(dir, OBJETOS).listFiles()?.forEach { if (it.name !in u) it.delete() }
        }

        private fun usados(): Map<String, Int> = (puntos.map { it.archivos } + guardado + borrador).flatMap { it.values }.associate { it.huella to it.bytes }
    }

    internal companion object {
        const val MAX_PROYECTOS = 50
        const val MAX_ARCHIVOS = 200
        const val MAX_TEXTO = 512 * 1024
        const val MAX_PROYECTO = 20L * 1024 * 1024
        /** Lo que se lee de un ZIP o una carpeta antes de rendirse: contado al leer, no lo que diga el ZIP. */
        const val MAX_LEIDO = 3 * MAX_PROYECTO
        /** Lo que puede ocupar abierto un ZIP entero, con lo que se salta. */
        const val MAX_ABIERTO = 400L * 1024 * 1024
        const val MAX_VISTAS = 5000
        const val MAX_PUNTOS = 20
        const val MAX_OBJETOS = 3 * MAX_PROYECTO
        private const val MAX_CHARLA = 512 * 1024
        private const val INDICE = "proyecto.json"
        private const val CHARLA = "charla.json"
        private const val OBJETOS = "objetos"
        private val ID = Regex("[0-9a-f]{8}")
        private val HUELLA = Regex("[0-9a-f]{64}")

        private fun titulo(s: String) = s.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim().take(60).ifEmpty { "Proyecto" }

        /** Null: no es texto en UTF-8. */
        fun comoTexto(b: ByteArray): String? = if (b.any { it == 0.toByte() }) null else
            try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString() } catch (_: CharacterCodingException) { null }

        /** Null si pasa de [tope]. */
        private fun leeHasta(entra: InputStream, tope: Long): ByteArray? {
            val sale = java.io.ByteArrayOutputStream()
            val b = ByteArray(16 * 1024)
            while (true) {
                val n = entra.read(b)
                if (n < 0) return sale.toByteArray()
                if (sale.size() + n > tope) return null
                sale.write(b, 0, n)
            }
        }

        private fun indice(j: JSONObject?): Map<String, Trozo> = j?.keys()?.asSequence()?.associate { n ->
            val a = j.getJSONArray(n)
            if (!HUELLA.matches(a.getString(0))) throw NoSePuede(No.DANADO)
            n to Trozo(a.getString(0), a.getInt(1))
        }.orEmpty()
        private fun deIndice(m: Map<String, Trozo>) = JSONObject().also { j -> m.forEach { (n, t) -> j.put(n, JSONArray().put(t.huella).put(t.bytes)) } }

        private fun atomico(f: File, b: ByteArray) {
            val t = File(f.parentFile, "${f.name}.tmp")
            try {
                FileOutputStream(t).use { it.write(b); it.fd.sync() }
                if (!t.renameTo(f)) throw IOException()
            } catch (_: IOException) { t.delete(); throw NoSePuede(No.SIN_SITIO) }
        }
    }
}
