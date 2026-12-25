package com.zirakusa.gatewayhub.codigo

import android.content.Context
import android.net.Uri
import com.zirakusa.gatewayhub.assistant.ArkaOrders
import com.zirakusa.gatewayhub.assistant.ArkaOrders.Page
import com.zirakusa.gatewayhub.assistant.Parser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TallerTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val taller = Taller(app)
    private fun nuevo() = JSONObject(taller.crear("Taller")).getString("id")
    private fun usa(id: String, cual: String, vararg d: Pair<String, String>) = JSONObject(taller.usar(id, cual, JSONObject(d.toMap()).toString()))
    private fun JSONArray.todos(campo: String) = (0 until length()).map { getJSONObject(it).getString(campo) }
    private fun no(que: No, hacer: () -> Unit) { try { hacer(); fail("se pudo") } catch (e: NoSePuede) { assertEquals(que, e.no) } }

    @Test fun unaPeticionEntera() {
        val id = nuevo(); taller.punto(id, "haz una página")
        assertTrue(usa(id, "write_file", "path" to "index.html", "content" to "<h1>Hola</h1>\n<script src=\"app.js\"></script>").getBoolean("bien"))
        usa(id, "write_file", "path" to "app.js", "content" to "let a = 1;")
        var e = JSONObject(taller.estado(id)); assertEquals(listOf("app.js", "index.html"), e.getJSONArray("archivos").todos("nombre")); assertEquals("index.html", e.getJSONArray("paginas").getString(0)); assertTrue(e.getBoolean("sinGuardar"))
        assertEquals(listOf("nuevo", "nuevo"), JSONArray(taller.cambiados(id)).todos("que"))
        val p = JSONObject(taller.pagina(id, "index.html")); assertTrue("let a = 1;" in p.getString("html")); assertEquals(0, p.getJSONArray("faltan").length())
        val m = p.getJSONArray("mapa"); assertTrue((0 until m.length()).any { m.getJSONArray(it).getString(1) == "app.js" })
        taller.guardar(id); assertEquals("[]", taller.diferencias(id))
        taller.punto(id, "cambia"); usa(id, "edit_file", "path" to "app.js", "old_text" to "1", "new_text" to "2")
        val d = JSONArray(taller.diferencias(id)).getJSONObject(0); assertEquals("cambiado", d.getString("que")); assertEquals(listOf("-let a = 1;", "+let a = 2;"), (0 until d.getJSONArray("lineas").length()).map { d.getJSONArray("lineas").getString(it) })
        e = JSONObject(taller.deshacer(id)); assertFalse(e.getBoolean("sinGuardar")); assertEquals("let a = 1;", taller.leer(id, "app.js"))
    }

    /** El modelo no puede borrar ni salirse, escriba lo que escriba. */
    @Test fun loQueElModeloNoPuede() {
        val id = nuevo(); usa(id, "write_file", "path" to "a.txt", "content" to "x")
        for (cual in listOf("delete_file", "quitar", "exportar", "")) assertFalse(usa(id, cual, "path" to "a.txt").getBoolean("bien"))
        for (n in listOf("../../databases/x", "/data/data/x", "a/../../b", "..", ".git/config")) { assertFalse(n, usa(id, "write_file", "path" to n, "content" to "x").getBoolean("bien")); assertFalse(n, usa(id, "read_file", "path" to n).getBoolean("bien")) }
        assertFalse(JSONObject(taller.usar(id, "read_file", "[no")).getBoolean("bien")); assertFalse(JSONObject(taller.usar(id, "read_file", "{\"path\":3}")).getBoolean("bien"))
        assertEquals("x", taller.leer(id, "a.txt")); taller.quitar(id, "a.txt"); no(No.NO_EXISTE) { taller.leer(id, "a.txt") }
        no(No.NO_EXISTE) { taller.estado("../../x") }
    }

    @Test fun zipDeIdaYVuelta() {
        val b = ByteArrayOutputStream(); ZipOutputStream(b).use { z -> for ((n, t) in listOf("sitio/index.html" to "<p>ñ</p>", "sitio/../../malo.txt" to "x", "sitio/.git/config" to "x")) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        val uri = Uri.parse("content://algo/sitio.zip"); shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(b.toByteArray()) }
        val e = JSONObject(taller.importar(uri.toString(), false, "sitio"))
        assertEquals(listOf("index.html"), e.getJSONArray("archivos").todos("nombre")); assertEquals(1, e.getJSONArray("saltados").length()); assertFalse(e.getBoolean("sinGuardar"))
        val f = File(taller.exportar(e.getString("id"))); assertTrue(f.path.startsWith(app.cacheDir.path)); assertEquals("sitio.zip", f.name)
        ZipFile(f).use { z -> assertEquals(listOf("index.html"), z.entries().toList().map { it.name }) }
        no(No.VACIO) { taller.exportar(nuevo()) }
    }

    @Test fun soloLoQueDaElSelector() {
        for (u in listOf("file://${app.filesDir}/x.zip", "https://ejemplo.com/x.zip", "/data/x.zip", "")) no(No.NO_EXISTE) { taller.importar(u, false, "x") }
        assertEquals("[]", taller.lista())
    }

    @Test fun lasOrdenes() {
        fun p(t: String) = ArkaOrders.page(com.zirakusa.gatewayhub.assistant.Words.normalize(t))
        for (t in listOf("abre Código", "abre código", "código", "muéstrame mis proyectos de código")) assertEquals(t, Page.CODE, p(t))
        for (t in listOf("hazme una página web", "haz una página que calcule la pintura de una pared", "crea un sitio web para mi taller", "créame una app web de tareas", "programa una página con un reloj", "diséñame una página web de recetas")) assertEquals(t, Page.CODE_NEW, p(t))
        for (t in listOf("haz una página de resumen", "escribe una página sobre el mar", "qué es una página web", "abre la página", "busca una página web de recetas", "abre código de barras", "escanea un código", "pon una alarma a las 7", "haz una foto", "código postal de Quito", "¿cómo hago una página web?")) {
            assertEquals(t, null, p(t)?.takeIf { it == Page.CODE || it == Page.CODE_NEW }) }
        assertEquals("CODE_NEW", Parser.parse("hazme una página web que calcule pintura")["page"]); assertEquals("CODE", Parser.parse("abre código")["page"])
    }
}
