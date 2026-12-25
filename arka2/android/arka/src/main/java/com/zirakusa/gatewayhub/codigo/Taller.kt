package com.zirakusa.gatewayhub.codigo

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import org.json.JSONArray
import org.json.JSONObject

/** [Proyectos] para la pantalla de «Código», en un hilo suyo y uno detrás de otro. Todo sale como JSON. */
class Taller internal constructor(private val archivos: File, private val sueltos: File, private val lector: ContentResolver?) {
    constructor(context: Context) : this(File(context.filesDir, "codigo"), File(context.cacheDir, "codigo"), context.contentResolver)

    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-codigo").apply { isDaemon = true } }
    private val proyectos = Proyectos(archivos)
    /** El último abierto, para no leer su índice en cada paso. */
    private var abierto: Proyectos.Proyecto? = null

    fun <T> en(hacer: Taller.() -> T, fin: (Result<T>) -> Unit) {
        try { hilo.execute { fin(runCatching { hacer() }) } } catch (e: RejectedExecutionException) { fin(Result.failure(e)) }
    }
    fun cerrar() { hilo.shutdown() }

    private fun el(id: String) = abierto?.takeIf { it.id == id } ?: proyectos.abrir(id).also { abierto = it }

    fun lista(): String = JSONArray().also { a -> proyectos.lista().forEach { f ->
        a.put(JSONObject().put("id", f.id).put("nombre", f.nombre).put("tocado", f.tocado).put("archivos", f.archivos).put("sinGuardar", f.sinGuardar).put("danado", f.danado)) } }.toString()

    fun crear(nombre: String): String = proyectos.crear(nombre).also { abierto = it }.let { estado(it.id) }
    fun renombrar(id: String, nombre: String): String { el(id).renombrar(nombre); return estado(id) }
    fun borrar(id: String): Boolean { if (abierto?.id == id) abierto = null; proyectos.borrar(id); return true }

    fun estado(id: String): String = el(id).let { p ->
        val nombres = p.archivos
        JSONObject().put("id", id).put("nombre", p.nombre).put("sinGuardar", p.sinGuardar).put("sePuedeDeshacer", p.sePuedeDeshacer)
            .put("archivos", JSONArray().also { a -> nombres.forEach { (n, b) -> a.put(JSONObject().put("nombre", n).put("bytes", b)) } })
            .put("paginas", JSONArray(Pagina.entradas(nombres.keys))).put("saltados", JSONArray(p.saltados.take(20))).toString()
    }
    fun charla(id: String): String = el(id).charla()
    fun ponerCharla(id: String, json: String): Boolean { el(id).ponerCharla(json); return true }

    fun leer(id: String, nombre: String): String = el(id).texto(nombre)

    /** Lo que pide el modelo: leer, escribir o cambiar un trozo. */
    fun usar(id: String, cual: String, datos: String): String {
        val a = try { JSONObject(datos) } catch (_: org.json.JSONException) { return JSONObject().put("bien", false).put("texto", "ERROR: argumentos mal escritos").toString() }
        return Herramientas.usar(el(id), cual, a).let { JSONObject().put("bien", it.bien).put("texto", it.texto) }.toString()
    }

    /** Solo lo pide la persona, al decir que sí. */
    fun quitar(id: String, nombre: String): String { el(id).quitar(nombre); return estado(id) }

    fun punto(id: String, pide: String): Boolean { el(id).punto(pide); return true }
    fun deshacer(id: String): String { el(id).deshacer(); return estado(id) }
    fun guardar(id: String): String { el(id).guardar(); return estado(id) }
    fun descartar(id: String): String { el(id).descartar(); return estado(id) }

    /** Lo que de verdad es distinto: desde la última petición, o desde lo guardado. */
    fun cambiados(id: String): String = cambios(id, true)
    fun diferencias(id: String): String = cambios(id, false)

    private fun cambios(id: String, desdeElPunto: Boolean) = el(id).let { p ->
        JSONArray().also { a -> p.cambiados(desdeElPunto).forEach { c ->
            val d = p.diferencia(c.nombre, desdeElPunto)
            a.put(cambiado(c).put("mas", d?.mas ?: 0).put("menos", d?.menos ?: 0).put("texto", d != null)
                .put("lineas", JSONArray().also { l -> d?.lineas?.forEach { l.put(it.signo + it.texto) } }))
        } }.toString()
    }
    private fun cambiado(c: Proyectos.Cambiado) = JSONObject().put("nombre", c.nombre).put("que", if (c.antes == null) "nuevo" else if (c.ahora == null) "borrado" else "cambiado")

    fun pagina(id: String, entrada: String): String = el(id).let { p ->
        val j = Pagina.de(entrada) { n -> if (n in p.archivos) p.leer(n) else null } ?: throw NoSePuede(No.NO_EXISTE, entrada)
        JSONObject().put("html", j.html).put("faltan", JSONArray(j.faltan))
            .put("mapa", JSONArray().also { a -> j.mapa.forEach { a.put(JSONArray().put(it.desde).put(it.archivo).put(it.linea)) } }).toString()
    }

    /** Un ZIP en la carpeta temporal, para guardarlo o compartirlo. Solo queda el último. */
    fun exportar(id: String): String {
        val p = el(id)
        if (p.archivos.isEmpty()) throw NoSePuede(No.VACIO)
        sueltos.deleteRecursively()
        if (!sueltos.mkdirs()) throw NoSePuede(No.SIN_SITIO)
        val f = File(sueltos, Nombres.deArchivo(p.nombre) + ".zip")
        try { f.outputStream().use { p.aZip(it) } } catch (_: IOException) { f.delete(); throw NoSePuede(No.SIN_SITIO) }
        return f.path
    }

    /** Lo que la persona eligió en el selector de Android. Siempre un proyecto nuevo, con una copia: lo suyo no se toca. */
    fun importar(uri: String, carpeta: Boolean, nombre: String): String {
        val u = Uri.parse(uri)
        val r = lector
        // Solo lo que da el selector: ni archivos de Arka ni direcciones.
        if (u.scheme != ContentResolver.SCHEME_CONTENT || r == null) throw NoSePuede(No.NO_EXISTE)
        try {
            val p = if (carpeta) proyectos.deCarpeta(nombre) { da -> recorre(r, u, da) }
            else proyectos.deZip(nombre) { r.openInputStream(u) ?: throw NoSePuede(No.NO_EXISTE) }
            abierto = p
            return estado(p.id)
        } catch (_: SecurityException) { throw NoSePuede(No.NO_EXISTE) } catch (_: FileNotFoundException) { throw NoSePuede(No.NO_EXISTE) }
    }

    private fun recorre(r: ContentResolver, arbol: Uri, da: (String, InputStream) -> Unit) {
        var vistos = 0
        fun mira(doc: String, delante: String, hondo: Int) {
            val hijos = DocumentsContract.buildChildDocumentsUriUsingTree(arbol, doc)
            val todos = r.query(hijos, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                buildList { while (c.moveToNext()) { if (++vistos > Proyectos.MAX_VISTAS) throw NoSePuede(No.MUCHOS_ARCHIVOS); add(Triple(c.getString(0), c.getString(1).orEmpty(), c.getString(2))) } }
            }.orEmpty()
            for ((id, n, tipo) in todos.sortedBy { it.second }) {
                val ruta = delante + n
                // Un nombre con «/» no es de una carpeta: que no se haga pasar por otra ruta.
                if (Nombres.deMas(ruta) || '/' in n) continue
                if (tipo == Document.MIME_TYPE_DIR) { if (hondo < HONDO) mira(id, "$ruta/", hondo + 1) }
                else r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(arbol, id))?.use { da(ruta, it) }
            }
        }
        mira(DocumentsContract.getTreeDocumentId(arbol), "", 0)
    }

    private companion object { const val HONDO = 12 }
}
