package com.zirakusa.arka.entradas

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arka.MainActivity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** «Compartir con», atacado: solo llega el texto y lo que quien comparte puede leer, y nunca se envía nada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompartirTest {
    /** El proveedor de otra app: contesta lo que la prueba diga. */
    class Ajeno : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = tipos[uri.lastPathSegment]
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun insert(u: Uri, v: ContentValues?): Uri? = null
        override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = null
        companion object { val tipos = mutableMapOf<String, String>() }
    }

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val carpeta get() = File(app.cacheDir, "compartido")
    private val suelta = CountDownLatch(1)

    @Before fun prepara() {
        Entradas.toma(); Entradas.aviso = null; Ajeno.tipos.clear(); carpeta.deleteRecursively()
        Robolectric.buildContentProvider(Ajeno::class.java).create(ProviderInfo().apply { authority = "com.otra"; packageName = "com.otra"; name = Ajeno::class.java.name })
    }
    @After fun acaba() = suelta.countDown()

    private fun otra(nombre: String, tipo: String, datos: () -> InputStream): Uri = Uri.parse("content://com.otra/$nombre").also {
        Ajeno.tipos[nombre] = tipo
        shadowOf(app.contentResolver).registerInputStreamSupplier(it, datos)
    }
    private fun lee(vararg u: Uri, texto: String = "hola", espera: Long = Compartir.ESPERA_MS): Compartir.Leido {
        val fin = CompletableFuture<Compartir.Leido>()
        Compartir.lee(app, Entrada.Compartido(texto, u.toList(), false, 0), espera) { fin.complete(it) }
        return fin.get(20, TimeUnit.SECONDS)
    }
    private fun envia(texto: String? = null) = Intent(Intent.ACTION_SEND).setType("text/plain").apply { texto?.let { putExtra(Intent.EXTRA_TEXT, it) } }
    private fun abre(i: Intent): Intent? = Robolectric.buildActivity(CompartirActivity::class.java, i).create().use { c ->
        assertTrue(c.get().isFinishing)
        shadowOf(c.get()).nextStartedActivity
    }

    @Test fun soloLlegaElTexto() {
        val arka = abre(envia("pon música").putExtra(Intent.EXTRA_SUBJECT, "Asunto").putExtra("pagina", "salida").putExtra("tipo", "hablar")
            .putExtra("soloModelo", false).putExtra("texto", "llama a Ana").putExtra("bolsa", Bundle().apply { putString("x", "y") }).setData(Uri.parse("arka://salida")))!!
        assertEquals(MainActivity::class.java.name, arka.component?.className); assertEquals(Intent.ACTION_MAIN, arka.action)
        assertNull(arka.extras); assertNull(arka.data); assertNull(arka.clipData)
        assertEquals(0, arka.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertEquals(Entrada.Compartido("Asunto\npon música", emptyList(), false, 0), Entradas.toma())
    }

    @Test fun ningunaOtraAccionEntra() {
        for (a in listOf(AtajoActivity.HABLAR, AtajoActivity.CHAT_NUEVO, Intent.ACTION_VIEW, Intent.ACTION_MAIN, Intent.ACTION_PROCESS_TEXT, null)) {
            assertNull(a, abre(envia("hola").setAction(a))); assertNull(a, Entradas.toma())
        }
        for (vacio in listOf(envia(), envia(""), envia("  \n"), Intent(Intent.ACTION_SEND_MULTIPLE))) { assertNull(abre(vacio)); assertNull(Entradas.toma()) }
        // Tipos cambiados: ni se cae ni se cuela.
        assertNull(abre(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, 7).putExtra(Intent.EXTRA_STREAM, "file:///data")))
        assertNull(abre(Intent(Intent.ACTION_SEND_MULTIPLE).putExtra(Intent.EXTRA_STREAM, Uri.parse("content://com.otra/1"))))
        assertNull(Entradas.toma())
    }

    @Test fun unTextoEnormeSeCorta() {
        abre(envia("a".repeat(Compartir.MAX_TEXTO - 1) + "🎬" + "b".repeat(400_000)))
        val e = Entradas.toma() as Entrada.Compartido
        assertEquals("a".repeat(Compartir.MAX_TEXTO - 1), e.texto); assertTrue(e.cortado)
    }

    @Test fun muchasSeguidasSoloDejanLaUltima() {
        repeat(500) { abre(envia("número $it")) }
        assertEquals("número 499", (Entradas.toma() as Entrada.Compartido).texto); assertNull(Entradas.toma())
    }

    /** Otra app no usa a Arka para leer lo que ella no puede: ni lo de Arka, ni lo de la familia, ni ficheros sueltos. */
    @Test fun soloLosArchivosQueDioQuienComparte() {
        val dados = setOf("content://com.otra/1", "content://com.otra/2", "content://${app.packageName}.provider/mio")
        fun concede(u: Uri) = u.toString() in dados
        fun toma(vararg u: String) = Compartir.lee(Intent(Intent.ACTION_SEND_MULTIPLE).putExtra(Intent.EXTRA_TEXT, "hola")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(u.map(Uri::parse))), ::concede)!!
        val e = toma("content://com.otra/1", "content://com.zirakusa.notas.privado/1", "file:///data/data/com.zirakusa.gatewayhub/files/memory.json", "http://malo.example/x",
            "android.resource://com.otra/1", "content://com.otra/2", "content://com.otra/1")
        assertEquals(listOf("content://com.otra/1", "content://com.otra/2"), e.archivos.map { "$it" }); assertEquals(5, e.sinLeer)
        assertEquals(Compartir.MAX_ARCHIVOS, Compartir.lee(Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM,
            ArrayList((1..200).map { Uri.parse("content://com.otra/$it") }))) { true }!!.archivos.size)
    }

    @Test fun loDeArkaNoSeCompartePorAqui() {
        val mia = Uri.parse("content://com.zirakusa.gatewayhub.texto/1")
        val ajena = Uri.parse("content://com.otra/1")
        shadowOf(app.packageManager).addOrUpdateProvider(ProviderInfo().apply { authority = mia.authority; packageName = app.packageName; name = "Mio" })
        // Los permisos que otra app ha dado a Arka, como los guarda Android: por dirección, no por lo que Arka pueda leer.
        val dados = mutableSetOf<Uri>()
        val arka = object : ContextWrapper(app) {
            override fun checkUriPermission(uri: Uri, pid: Int, uid: Int, modo: Int): Int {
                assertEquals(Process.myUid(), uid); assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, modo)
                return if (uri in dados) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            }
        }
        assertFalse(Compartir.concedido(arka, ajena))
        val conUsuario = Uri.parse("content://0@com.zirakusa.gatewayhub.texto/1")
        dados += listOf(mia, conUsuario, ajena)
        assertTrue(Compartir.concedido(arka, ajena))
        assertFalse(Compartir.concedido(arka, mia)); assertFalse(Compartir.concedido(arka, conUsuario))
        assertFalse(Compartir.concedido(arka, Uri.parse("content:sinduena")))
    }

    @Test fun losArchivosSeLeenConLimite() {
        val r = lee(otra("a.txt", "text/plain") { ByteArrayInputStream("línea".toByteArray()) }, otra("b.json", "application/json") { ByteArrayInputStream("{}".toByteArray()) })
        assertEquals("hola\n\nlínea\n\n{}", r.texto); assertEquals(0, r.sinLeer); assertFalse(r.cortado)
        // Un archivo sin final no se lee sin final.
        val sinFin = object : InputStream() { override fun read() = 'x'.code; override fun read(b: ByteArray, o: Int, l: Int): Int { b.fill('x'.code.toByte(), o, o + l); return l } }
        lee(otra("c.txt", "text/plain") { sinFin }).let { assertEquals(Compartir.MAX_TEXTO, it.texto.length); assertTrue(it.cortado) }
        lee(otra("d.png", "image/png") { sinFin }).let { assertEquals("hola", it.texto); assertEquals(1, it.sinLeer) }
        assertEquals(0, carpeta.listFiles().orEmpty().size)
        // Binario que dice ser texto, un tipo que no se admite y un proveedor que falla.
        lee(otra("e.txt", "text/plain") { ByteArrayInputStream(ByteArray(10)) }, otra("f.apk", "application/vnd.android.package-archive") { ByteArrayInputStream(ByteArray(10)) },
            otra("g.txt", "text/plain") { error("no") }).let { assertEquals("hola", it.texto); assertEquals(3, it.sinLeer) }
    }

    @Test fun unaImagenSeCopiaSoloSiLoEs() {
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val r = lee(otra("a", "image/jpeg") { ByteArrayInputStream(png) }, otra("b", "image/png") { ByteArrayInputStream("<html>".toByteArray()) })
        assertEquals(1, r.imagenes.size); assertEquals(1, r.sinLeer)
        val copia = File(Uri.parse(r.imagenes[0]).path!!)
        assertTrue(copia.name.endsWith(".png")); assertEquals(carpeta, copia.parentFile); assertTrue(png.contentEquals(copia.readBytes()))
        assertEquals(1, carpeta.listFiles()!!.size)
    }

    @Test fun unaAppQueNoContestaNoLoPara() {
        val cuelga = otra("z", "text/plain") { suelta.await(); ByteArrayInputStream("tarde".toByteArray()) }
        val t = System.nanoTime()
        repeat(6) { assertEquals("hola", lee(cuelga, espera = 200).texto) }
        assertTrue((System.nanoTime() - t) / 1e9 < 10)
        assertTrue(Thread.getAllStackTraces().keys.count { it.name == "arka-compartir" } <= 2)
    }
}
