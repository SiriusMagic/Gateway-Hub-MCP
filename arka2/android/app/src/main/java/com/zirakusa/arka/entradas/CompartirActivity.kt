package com.zirakusa.arka.entradas

import android.app.Activity
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.core.content.IntentCompat
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * «Compartir con» Arka: la única actividad que otra app puede abrir, además del icono. Copia el texto y la dirección de los
 * archivos, abre Arka y se va; todo lo demás que venga se ignora. Va a la caja de un chat nuevo: no se envía nada hasta que
 * la persona toca «Enviar», y entonces va al modelo, nunca como una orden (`soloModelo`).
 */
class CompartirActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Un `Intent` hecho para romper al leerlo no abre nada.
        runCatching { intent?.let { Compartir.lee(it) { uri -> Compartir.concedido(this, uri) } } }.getOrNull()?.let { e ->
            Entradas.pon(e)
            val arka = Entradas.arka(this)
            if (e.archivos.isEmpty()) startActivity(arka) else {
                // Arka conserva el permiso para leerlos mientras siga abierta; si Android no deja pasarlo, va solo el texto.
                val conPermiso = Intent(arka).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {
                    clipData = ClipData.newRawUri(null, e.archivos.first()).apply { e.archivos.drop(1).forEach { addItem(ClipData.Item(it)) } }
                }
                runCatching { startActivity(conPermiso) }.onFailure { startActivity(arka) }
            }
        }
        finish()
    }
}

internal object Compartir {
    /** Más no cabe en una caja ni en un modelo del teléfono. */
    const val MAX_TEXTO = 20_000
    const val MAX_ARCHIVOS = 5
    const val MAX_IMAGEN = 20L * 1024 * 1024
    private const val MAX_LADO = 16_000
    /** Una app puede no contestar nunca al pedirle el archivo. */
    const val ESPERA_MS = 10_000L
    private const val MAX_CARPETA = 200L * 1024 * 1024

    /** Lo que se toma de [de], o null si no es algo que se comparte. */
    fun lee(de: Intent, concedido: (Uri) -> Boolean): Entrada.Compartido? {
        val varios = de.action == Intent.ACTION_SEND_MULTIPLE
        if (de.action != Intent.ACTION_SEND && !varios) return null
        val dicho = listOfNotNull(de.getStringExtra(Intent.EXTRA_SUBJECT), de.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            .map { it.replace("\u0000", "").trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
        val todos = if (varios) IntentCompat.getParcelableArrayListExtra(de, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            else listOfNotNull(IntentCompat.getParcelableExtra(de, Intent.EXTRA_STREAM, Uri::class.java))
        val archivos = todos.asSequence().distinct().filter { it.scheme == ContentResolver.SCHEME_CONTENT }.filter(concedido).take(MAX_ARCHIVOS).toList()
        if (dicho.isEmpty() && todos.isEmpty()) return null
        return Entrada.Compartido(recorta(dicho), archivos, cortado = dicho.length > MAX_TEXTO, sinLeer = todos.size - archivos.size)
    }

    /** Sin partir un emoji por la mitad. */
    fun recorta(t: String, max: Int = MAX_TEXTO): String = if (t.length <= max) t else t.take(if (t[max - 1].isHighSurrogate()) max - 1 else max)

    /**
     * Si quien comparte le dio permiso a Arka para leer justo ese archivo. Lo que Arka podría leer por ser quien es (lo suyo,
     * o lo de la familia con su permiso) no vale: otra app no lo tiene y lo estaría pidiendo a través de ella.
     */
    fun concedido(context: Context, uri: Uri): Boolean {
        val duena = uri.authority?.substringAfterLast('@')?.let { context.packageManager.resolveContentProvider(it, 0)?.packageName }
        return duena != context.packageName &&
            context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }

    class Leido(val texto: String, val imagenes: List<String>, val cortado: Boolean, val sinLeer: Int)

    /** Pocos hilos: una app que no contesta no puede dejar muchos esperando. */
    private val lectores = ThreadPoolExecutor(0, 2, 5, TimeUnit.SECONDS, SynchronousQueue()) { Thread(it, "arka-compartir").apply { isDaemon = true } }

    /** Lee los archivos fuera del hilo de la interfaz. Pase lo que pase con ellos, el texto llega. */
    fun lee(context: Context, e: Entrada.Compartido, esperaMs: Long = ESPERA_MS, listo: (Leido) -> Unit) {
        val soloTexto = Leido(e.texto, emptyList(), e.cortado, e.sinLeer + e.archivos.size)
        if (e.archivos.isEmpty()) return listo(soloTexto)
        Thread({
            val leido = runCatching {
                val tarea = lectores.submit<Leido> { archivos(context, e) }
                try { tarea.get(esperaMs, TimeUnit.MILLISECONDS) } finally { tarea.cancel(true) }
            }.getOrDefault(soloTexto)
            listo(leido)
        }, "arka-compartir-espera").start()
    }

    private fun archivos(context: Context, e: Entrada.Compartido): Leido {
        val partes = mutableListOf(e.texto)
        val imagenes = mutableListOf<String>()
        var cortado = e.cortado
        var sinLeer = e.sinLeer
        for (uri in e.archivos) {
            val tipo = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
            val bien = runCatching {
                if (tipo.startsWith("image/")) imagen(context, uri)?.let { imagenes += it } != null
                else if (tipo.startsWith("text/") || tipo == "application/json") {
                    texto(context, uri)?.let { (t, corto) -> partes += t; cortado = cortado || corto } != null
                } else false
            }.getOrDefault(false)
            if (!bien) sinLeer++
        }
        val junto = partes.filter { it.isNotBlank() }.joinToString("\n\n")
        return Leido(recorta(junto), imagenes, cortado || junto.length > MAX_TEXTO, sinLeer)
    }

    private fun texto(context: Context, uri: Uri): Pair<String, Boolean>? {
        val max = MAX_TEXTO * 4
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.hasta(max + 1) } ?: return null
        val t = bytes.copyOf(minOf(bytes.size, max)).toString(Charsets.UTF_8).removePrefix("\uFEFF").trimEnd('\uFFFD')
        if ('\u0000' in t) return null
        return recorta(t) to (bytes.size > max || t.length > MAX_TEXTO)
    }

    private fun InputStream.hasta(max: Int): ByteArray {
        val todo = java.io.ByteArrayOutputStream()
        val trozo = ByteArray(8 * 1024)
        while (todo.size() < max) {
            val n = read(trozo, 0, minOf(trozo.size, max - todo.size()))
            if (n < 0) break
            todo.write(trozo, 0, n)
        }
        return todo.toByteArray()
    }

    /** Una copia propia: el permiso para leer la original se acaba. Solo si de verdad es una imagen de un tamaño razonable. */
    private fun imagen(context: Context, uri: Uri): String? {
        val carpeta = File(context.cacheDir, "compartido").apply { mkdirs() }
        hazSitio(carpeta)
        val copia = File(carpeta, UUID.randomUUID().toString())
        try {
            var total = 0L
            val entrada = context.contentResolver.openInputStream(uri) ?: return null
            entrada.use { de ->
                copia.outputStream().use { a ->
                    val trozo = ByteArray(64 * 1024)
                    while (true) {
                        val n = de.read(trozo)
                        if (n < 0) break
                        total += n
                        if (total > MAX_IMAGEN || Thread.interrupted()) return null
                        a.write(trozo, 0, n)
                    }
                }
            }
            val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(copia.path, medidas)
            val tipo = TIPOS[medidas.outMimeType] ?: return null
            if (medidas.outWidth !in 1..MAX_LADO || medidas.outHeight !in 1..MAX_LADO) return null
            val buena = File(carpeta, "${copia.name}.$tipo")
            return if (copia.renameTo(buena)) Uri.fromFile(buena).toString() else null
        } finally {
            copia.delete()
        }
    }

    private val TIPOS = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp", "image/gif" to "gif", "image/heif" to "heif", "image/heic" to "heic")

    /** Nadie llena el teléfono compartiendo: se van las más antiguas. */
    private fun hazSitio(carpeta: File) {
        val hay = carpeta.listFiles().orEmpty().sortedBy { it.lastModified() }.toMutableList()
        var suma = hay.sumOf { it.length() }
        while (suma > MAX_CARPETA && hay.isNotEmpty()) hay.removeAt(0).let { suma -= it.length(); it.delete() }
    }
}
