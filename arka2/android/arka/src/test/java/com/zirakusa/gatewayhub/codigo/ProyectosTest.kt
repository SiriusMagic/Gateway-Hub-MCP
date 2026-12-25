package com.zirakusa.gatewayhub.codigo

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProyectosTest {
    @get:Rule val tmp = TemporaryFolder()
    private var ahora = 1000L
    private val raiz by lazy { File(tmp.root, "files/codigo") }
    private val todos by lazy { Proyectos(raiz) { ahora++ } }
    private fun no(cual: No, hacer: () -> Unit) { try { hacer() } catch (e: NoSePuede) { assertEquals(cual, e.no); return }; fail("se pudo") }
    private fun zip(vararg f: Pair<String, ByteArray>) = ByteArrayOutputStream().also { s -> ZipOutputStream(s).use { z -> f.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun de(b: ByteArray, nombre: String = "z") = todos.deZip(nombre) { ByteArrayInputStream(b) }
    private fun b(s: String) = s.toByteArray()
    private fun ruido(n: Int, semilla: Long = 1) = ByteArray(n).also { java.util.Random(semilla).nextBytes(it) }
    private fun objetos(id: String) = File(raiz, "$id/objetos").list()!!.size

    @Test fun nombresQueNoValen() {
        for (n in listOf("", " ", "/", "/etc/passwd", "../x", "a/../../x", "a/..", "..", ".", "a//b", "a/", ".git/config", "css/.oculto", "C:\\x", "C:/x", "a\\b", "a:b", "a*", "a?", "a\"b", "<a>", "a|b",
            "a\u0000.js", "a\nb", "a\u202Egpj.js", "a.", "a /b", "nul", "CON.txt", "a/aux.js", "x".repeat(161), List(9) { "a" }.joinToString("/"))) assertNull("«$n»", Nombres.limpio(n))
        for (n in listOf("index.html", "css/estilo.css", "año nuevo.html", "a..b.js", "a-b_c (1).js", "consola.js")) assertEquals(n, Nombres.limpio(n))
        assertEquals("index.html", Nombres.limpio(" ././index.html")); assertEquals("\u00F1.js", Nombres.limpio("n\u0303.js"))
        val p = todos.crear("x")
        for (n in listOf("../../fuera.txt", "/data/x", "..")) { no(No.NOMBRE) { p.escribir(n, "a") }; no(No.NOMBRE) { p.leer(n) }; no(No.NOMBRE) { p.quitar(n) } }
        assertEquals(setOf("files"), tmp.root.list()!!.toSet()); assertEquals(listOf(p.id), raiz.list()!!.toList())
    }

    /** El nombre no llega al disco: solo la huella. */
    @Test fun enElDiscoNoHayNombres() {
        val p = todos.crear("x"); p.escribir("css/estilo.css", "a{}")
        assertEquals(setOf("proyecto.json", "objetos"), File(raiz, p.id).list()!!.toSet())
        assertTrue(File(raiz, "${p.id}/objetos").list()!!.all { Regex("[0-9a-f]{64}").matches(it) })
    }

    /** Aunque alguien cambie el índice, una huella no puede ser una ruta; y un enlace en lugar del proyecto no se abre por su nombre. */
    @Test fun unIndiceTocadoNoSacaNada() {
        val p = todos.crear("x"); p.escribir("a.txt", "hola")
        File(raiz, "${p.id}/proyecto.json").writeText("""{"nombre":"x","borrador":{"a.txt":["../../../secreto",3]}}""")
        no(No.DANADO) { todos.abrir(p.id) }; assertTrue(todos.lista().single().danado)
        File(raiz, "${p.id}/proyecto.json").writeText("{a medias"); no(No.DANADO) { todos.abrir(p.id) }
        for (id in listOf("..", "../x", "", "x/y", "ZZZZZZZZ", "00000000")) no(No.NO_EXISTE) { todos.abrir(id) }
        val fuera = tmp.newFolder("fuera"); File(fuera, "f").writeText("1"); todos.borrar("../../fuera"); assertTrue(File(fuera, "f").exists())
        java.nio.file.Files.createSymbolicLink(File(raiz, "enlace").toPath(), fuera.toPath()); assertEquals(1, todos.lista().size)
        todos.borrar(p.id); assertTrue(todos.lista().isEmpty())
    }

    @Test fun borradorGuardarDescartarYDeshacer() {
        val p = todos.crear("Mi  página\n"); assertEquals("Mi página", p.nombre); assertFalse(p.sinGuardar); no(No.NADA_QUE_DESHACER) { p.deshacer() }
        p.punto("crea"); p.escribir("index.html", "uno"); assertTrue(p.sinGuardar)
        assertEquals(listOf(Proyectos.Cambiado("index.html", null, 3)), p.cambiados())
        p.guardar(); assertFalse(p.sinGuardar)
        p.punto("cambia"); p.escribir("index.html", "dos!"); p.escribir("a.js", "1"); p.quitar("a.js"); p.escribir("b.js", "2")
        assertEquals(listOf("b.js", "index.html"), p.cambiados(true).map { it.nombre })
        // Todo sigue al cerrar y abrir.
        val q = todos.abrir(p.id); assertEquals("dos!", q.texto("index.html")); assertEquals(mapOf("b.js" to 1, "index.html" to 4), q.archivos); assertTrue(q.ficha().sinGuardar)
        q.descartar(); assertEquals("uno", q.texto("index.html")); assertFalse(q.sinGuardar)
        q.deshacer(); assertEquals("dos!", q.texto("index.html")); assertEquals("2", q.texto("b.js"))
        q.deshacer(); assertEquals("uno", q.texto("index.html")); no(No.NO_EXISTE) { q.leer("b.js") }
        q.deshacer(); assertTrue(q.archivos.isEmpty()); assertEquals(listOf(Proyectos.Cambiado("index.html", 3, null)), q.cambiados()); assertFalse(q.sePuedeDeshacer)
        // Una petición que no cambió nada no gasta un «Deshacer».
        q.punto("a"); q.escribir("z", "1"); q.punto("nada"); q.punto("nada"); q.deshacer(); assertTrue(q.archivos.isEmpty())
    }

    @Test fun lasSobrasSeBorranYLosPuntosTienenTope() {
        val p = todos.crear("x")
        repeat(Proyectos.MAX_PUNTOS + 10) { p.punto("$it"); p.escribir("a.txt", "v$it") }
        assertTrue(objetos(p.id) <= Proyectos.MAX_PUNTOS + 1)
        var n = 0; while (p.sePuedeDeshacer) { p.deshacer(); n++ }; assertEquals(Proyectos.MAX_PUNTOS, n)
        // Los puntos grandes se van antes: nunca más de tres proyectos enteros en disco.
        val q = todos.crear("y"); repeat(8) { q.punto("$it"); q.escribir("a.txt", "x"); val r = de(zip("g.bin" to ruido(100, it.toLong()))); todos.borrar(r.id) }
        assertTrue(objetos(q.id) == 1)
    }

    @Test fun topes() {
        val p = todos.crear("x")
        no(No.ARCHIVO_GRANDE) { p.escribir("a.txt", "a".repeat(Proyectos.MAX_TEXTO + 1)) }; p.escribir("a.txt", "a".repeat(Proyectos.MAX_TEXTO))
        repeat(Proyectos.MAX_ARCHIVOS - 1) { p.escribir("f$it", "x") }
        no(No.MUCHOS_ARCHIVOS) { p.escribir("uno-mas", "x") }; p.escribir("f1", "se puede cambiar")
        assertEquals(Proyectos.MAX_ARCHIVOS, p.archivos.size)
        no(No.CHOCA) { p.escribir("F1", "x") }; no(No.CHOCA) { p.escribir("f1/a", "x") }
        repeat(Proyectos.MAX_PROYECTOS - 1) { todos.crear("$it") }; no(No.MUCHOS_PROYECTOS) { todos.crear("otro") }
    }

    @Test fun unCorteAlEscribirLoDejaComoEstaba() {
        val p = todos.crear("x"); p.escribir("a.txt", "antes")
        val d = File(raiz, p.id)
        // El fichero nuevo no se puede escribir: donde iría hay una carpeta.
        File(d, "proyecto.json.tmp").mkdir()
        no(No.SIN_SITIO) { p.escribir("a.txt", "después") }
        File(d, "proyecto.json.tmp").delete()
        assertEquals("antes", todos.abrir(p.id).texto("a.txt"))
        // Un contenido a medias de una vez anterior no vale: se escribe de nuevo.
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(b("nuevo")).joinToString("") { "%02x".format(it) }
        File(d, "objetos/$h").writeText("nu"); todos.abrir(p.id).escribir("a.txt", "nuevo"); assertEquals("nuevo", todos.abrir(p.id).texto("a.txt"))
    }

    @Test fun zipDeIdaYVuelta() {
        val foto = ruido(5000)
        val p = de(zip("web/index.html" to b("<h1>ñ</h1>"), "web/img/foto.png" to foto, "web/.git/HEAD" to b("x"), "web/node_modules/a.js" to b("x"), "__MACOSX/web/._a" to b("x"), "web/.DS_Store" to b("x")), "Mi web")
        assertEquals(mapOf("img/foto.png" to 5000, "index.html" to 11), p.archivos); assertTrue(p.saltados.isEmpty()); assertFalse(p.sinGuardar); assertArrayEquals(foto, p.leer("img/foto.png")); no(No.NO_ES_TEXTO) { p.texto("img/foto.png") }
        p.escribir("index.html", "nuevo")
        val s = ByteArrayOutputStream(); p.aZip(s)
        val sale = HashMap<String, ByteArray>(); ZipInputStream(ByteArrayInputStream(s.toByteArray())).use { z -> while (true) { val e = z.nextEntry ?: break; sale[e.name] = z.readBytes() } }
        assertEquals(setOf("index.html", "img/foto.png"), sale.keys); assertEquals("nuevo", sale["index.html"]!!.toString(Charsets.UTF_8)); assertArrayEquals(foto, sale["img/foto.png"])
    }

    @Test fun zipConTrampa() {
        val p = de(zip("../../fuera.txt" to b("1"), "/etc/x" to b("2"), "a/../../b" to b("3"), "C:\\x" to b("4"), "bien.txt" to b("5"), "BIEN.txt" to b("6")))
        assertEquals(setOf("bien.txt"), p.archivos.keys); assertEquals(listOf("../../fuera.txt", "/etc/x", "a/../../b", "C:\\x", "BIEN.txt"), p.saltados)
        assertEquals(setOf("files"), tmp.root.list()!!.toSet())
        no(No.NO_ES_ZIP) { de(b("no soy un zip")) }; no(No.NO_ES_ZIP) { de(ByteArray(0)) }; no(No.VACIO) { de(zip(".git/x" to b("1"))) }
        no(No.NO_ES_ZIP) { de(zip("a.txt" to ruido(9000)).copyOf(4000)) }
        no(No.MUCHOS_ARCHIVOS) { de(zip(*Array(201) { "f$it" to b("x") })) }
        assertEquals(1, raiz.list()!!.size)   // de lo que falló no queda nada
    }

    /** Un enlace simbólico dentro de un ZIP es un texto con su destino: entra como ese texto y no lleva a ningún sitio. */
    @Test fun zipConEnlace() {
        val z = zip("enlace" to b("/data/data/com.zirakusa.gatewayhub/files/memory.json"), "enlace2/x" to b("1"))
        // Atributos de Unix en el directorio central: 0120777, enlace.
        var i = 0; while (i < z.size - 4) { if (z[i] == 0x50.toByte() && z[i + 1] == 0x4b.toByte() && z[i + 2] == 1.toByte() && z[i + 3] == 2.toByte()) { z[i + 5] = 3; z[i + 40] = 0xff.toByte(); z[i + 41] = 0xa1.toByte() }; i++ }
        val p = de(z); assertEquals("/data/data/com.zirakusa.gatewayhub/files/memory.json", p.texto("enlace"))
        raiz.walkTopDown().forEach { assertFalse(java.nio.file.Files.isSymbolicLink(it.toPath())) }
    }

    /** Lo que ocupa se cuenta al abrirlo. 60 MB de ceros en unos KB. */
    @Test fun zipBomba() {
        val ceros = ByteArray(15 * 1024 * 1024).also { it[0] = 0 }
        val z = zip("a.bin" to ceros, "b.bin" to ceros); assertTrue(z.size < 100_000); no(No.PROYECTO_GRANDE) { de(z) }
        // Uno solo que no cabe se salta y se dice; escondido donde no se mira, también tiene fin.
        val p = de(zip("video.bin" to ByteArray(21 * 1024 * 1024), "a.txt" to b("1"))); assertEquals(listOf("video.bin"), p.saltados)
        val s = ByteArrayOutputStream(); ZipOutputStream(s).use { o -> o.putNextEntry(ZipEntry(".git/x")); val m = ByteArray(1024 * 1024); repeat(410) { o.write(m) }; o.closeEntry() }
        no(No.PROYECTO_GRANDE) { de(s.toByteArray()) }
    }

    @Test fun zipConNombresAntiguos() {
        val s = ByteArrayOutputStream(); ZipOutputStream(s, Charsets.ISO_8859_1).use { it.putNextEntry(ZipEntry("año.txt")); it.write(1 + 48); it.closeEntry() }
        assertEquals(setOf("año.txt"), de(s.toByteArray()).archivos.keys)
    }

    @Test fun laCharla() {
        val p = todos.crear("x"); assertEquals("", p.charla()); p.ponerCharla("[1]"); assertEquals("[1]", todos.abrir(p.id).charla())
        p.renombrar("Otra"); assertEquals("Otra", todos.lista().single().nombre)
    }

    @Test fun diferencias() {
        fun d(a: String, b: String) = Diferencias.de(a, b).let { c -> "+${c.mas} -${c.menos} " + c.lineas.joinToString("|") { "${it.signo}${it.texto}" } }
        assertEquals("+0 -0 ", d("a\nb\n", "a\nb\n")); assertEquals("+2 -0 +a|+b", d("", "a\nb\n")); assertEquals("+0 -1 -a", d("a", ""))
        assertEquals("+1 -1 …| 3| 4| 5|-6|+x| 7| 8| 9|…", d("1\n2\n3\n4\n5\n6\n7\n8\n9\n10\n11", "1\n2\n3\n4\n5\nx\n7\n8\n9\n10\n11"))
        assertEquals("+1 -1 -a| b| c|+d", d("a\nb\nc", "b\nc\nd")); assertEquals("+0 -0 ", d("a\r\nb", "a\nb"))
        val largo = Diferencias.de("", List(5000) { "l" }.joinToString("\n")); assertEquals(5000, largo.mas); assertEquals(Diferencias.MAX_LINEAS + 1, largo.lineas.size)
        val todo = Diferencias.de(List(3000) { "a$it" }.joinToString("\n"), List(3000) { "b$it" }.joinToString("\n")); assertEquals(3000, todo.mas); assertEquals(3000, todo.menos)
        val p = todos.crear("x"); p.escribir("a", "1"); assertEquals(1, p.diferencia("a")!!.mas)
        val q = de(zip("f.png" to ruido(10))); q.quitar("f.png"); assertNull(q.diferencia("f.png")); assertNotNull(q.diferencia("no-esta"))
    }

    @Test fun lasHerramientas() {
        val p = todos.crear("x"); p.escribir("a.js", "uno\ndos\nuno\n")
        fun u(n: String, vararg a: Pair<String, Any?>) = Herramientas.usar(p, n, JSONObject(mapOf(*a))).let { (if (it.bien) "" else "no ") + it.texto }
        assertEquals("uno\ndos\nuno\n", u("read_file", "path" to "./a.js"))
        assertEquals("no ERROR: no existe b.js. Archivos: a.js", u("read_file", "path" to "b.js"))
        assertEquals("OK", u("edit_file", "path" to "a.js", "old_text" to "dos", "new_text" to "\$1 tres")); assertEquals("uno\n\$1 tres\nuno\n", p.texto("a.js"))
        assertEquals("no ERROR: old_text aparece 2 veces; cópialo exacto del archivo", u("edit_file", "path" to "a.js", "old_text" to "uno", "new_text" to "x"))
        // Lo que no cambia nada no se da por hecho; lo que ya estaba, no es un fallo.
        assertTrue(u("edit_file", "path" to "a.js", "old_text" to "uno", "new_text" to "uno").startsWith("no ERROR: old_text y new_text son iguales"))
        assertEquals("no ERROR: falta new_text", u("edit_file", "path" to "a.js", "old_text" to "uno"))
        for (v in listOf("", "nada")) assertEquals("no ERROR: old_text aparece 0 veces; cópialo exacto del archivo", u("edit_file", "path" to "a.js", "old_text" to v, "new_text" to "x"))
        assertEquals("OK", u("edit_file", "path" to "a.js", "old_text" to "\$1 tres\n", "new_text" to "")); assertEquals("uno\nuno\n", p.texto("a.js"))
        assertEquals("OK", u("write_file", "path" to "css/b.css", "content" to "a{}"))
        assertEquals("no ERROR: falta content", u("write_file", "path" to "c", "content" to "")); assertEquals("no ERROR: falta path", u("write_file", "content" to "x")); assertEquals("no ERROR: falta path", u("read_file", "path" to 3))
        assertTrue(u("write_file", "path" to "../x", "content" to "x").startsWith("no ERROR: ese nombre no vale")); assertEquals("no ERROR: ya existe a.js", u("write_file", "path" to "A.js", "content" to "x"))
        // Borrar lo hace la persona: aquí no existe.
        for (n in listOf("delete_file", "shell", "")) assertEquals("no ERROR: no existe esa herramienta", u(n, "path" to "a.js"))
        assertEquals(setOf("a.js", "css/b.css"), p.archivos.keys)
        p.escribir("w.txt", "a\r\nb\r\n"); assertEquals("a\nb\n", u("read_file", "path" to "w.txt")); assertEquals("OK", u("edit_file", "path" to "w.txt", "old_text" to "a\nb", "new_text" to "c")); assertEquals("c\n", p.texto("w.txt"))
        p.escribir("l.txt", "a".repeat(30_000)); assertTrue(u("read_file", "path" to "l.txt").endsWith("\n[Sigue: solo se enseñan 24000 de 30000 caracteres]"))
    }
}
