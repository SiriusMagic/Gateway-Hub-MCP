package com.zirakusa.gatewayhub.revisar

import java.io.OutputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * El índice de un ZIP y sus entradas, leídos como los lee Android, que en lo raro no es como los demás: un método que no
 * conoce es «sin comprimir» y la marca de cifrado no cuenta. Hay apps que ponen esas trampas para que las
 * herramientas no las abran; aquí se abren y se dice. [g]: lo que puede costar el índice; [alLeer], sacar las entradas.
 */
internal class Zip(val fuente: Fuente, g: Gasto, private val alLeer: Gasto) {
    class Entrada(val nombre: String, val metodo: Int, val marcas: Int, val junto: Long, val suelto: Long, val donde: Long) {
        val comprimida get() = metodo == 8
        val carpeta get() = nombre.endsWith("/")
    }

    val entradas: List<Entrada>
    /** Dónde empieza el índice: justo antes va la firma v2 o v3. */
    val indice: Long
    val rarezas = LinkedHashSet<Rareza>()
    private val porNombre: Map<String, Entrada>

    init {
        val cola = minOf(fuente.largo, FIN + 65_535L).toInt()
        if (cola < FIN) throw Roto("no es un ZIP")
        val c = Bytes(fuente.lee(fuente.largo - cola, cola))
        var p = cola - FIN
        while (p >= 0 && !(c.i32(p) == 0x06054b50 && c.u16(p + 20) <= cola - p - FIN)) p--
        if (p < 0) throw Roto("no es un ZIP")
        val cuantas = c.u16(p + 10)
        val largo = c.i32(p + 12).toLong() and 0xffffffffL
        indice = c.i32(p + 16).toLong() and 0xffffffffL
        if (largo > MAX_INDICE) throw Roto("índice demasiado grande")
        if (indice + largo > fuente.largo) throw Roto("índice fuera de sitio")
        val b = Bytes(fuente.lee(indice, largo.toInt()))
        val lista = ArrayList<Entrada>(cuantas)
        val mapa = HashMap<String, Entrada>()
        var i = 0
        try {
            while (lista.size < cuantas) {
                g.paso()
                if (b.i32(i) != 0x02014b50) throw Roto("índice")
                val n = b.u16(i + 28)
                val nombre = String(b.copia(i + 46, n), Charsets.UTF_8)
                val e = Entrada(nombre, b.u16(i + 10), b.u16(i + 8), b.i32(i + 20).toLong() and 0xffffffffL, b.i32(i + 24).toLong() and 0xffffffffL, b.i32(i + 42).toLong() and 0xffffffffL)
                if (mapa.putIfAbsent(nombre, e) != null) rarezas += Rareza.REPETIDOS
                if (e.marcas and 1 != 0) rarezas += Rareza.FALSO_CIFRADO
                if (e.metodo != 0 && e.metodo != 8) rarezas += Rareza.METODO
                if (nombre.startsWith("/") || '\\' in nombre || '\u0000' in nombre || nombre.split('/').any { it == ".." }) rarezas += Rareza.NOMBRES
                lista += e
                i += 46 + n + b.u16(i + 30) + b.u16(i + 32)
            }
        } catch (r: Roto) { if (lista.isEmpty() && cuantas > 0) throw r; rarezas += Rareza.INDICE }
        entradas = lista; porNombre = mapa
    }

    operator fun get(nombre: String): Entrada? = porNombre[nombre]

    /** Dónde empiezan sus bytes. */
    private fun datos(e: Entrada): Long {
        val l = Bytes(fuente.lee(e.donde, 30))
        if (l.i32(0) != 0x04034b50) throw Roto("entrada")
        val d = e.donde + 30 + l.u16(26) + l.u16(28)
        if (d + guardado(e) > fuente.largo) throw Roto("entrada fuera de sitio")
        return d
    }
    /** Sin comprimir, el tamaño que manda es el del archivo suelto. */
    private fun guardado(e: Entrada) = if (e.comprimida) e.junto else e.suelto

    /** Si va sin comprimir, se puede leer en su sitio. */
    fun enSuSitio(e: Entrada): Fuente? = if (e.comprimida) null else fuente.trozo(datos(e), guardado(e))

    /** Entera y en memoria. Con más de [tope], [Roto]: nunca a medias sin decirlo. */
    fun lee(e: Entrada, tope: Int): ByteArray {
        if (!e.comprimida) { if (e.suelto > tope) throw Roto("demasiado grande"); return fuente.lee(datos(e), e.suelto.toInt()) }
        // Lo que dice que ocupa solo sirve para reservar, y sin pasarse de lo que cabe en lo comprimido.
        var b = ByteArray(minOf(e.suelto, e.junto * 1032 + 64, tope.toLong()).toInt().coerceAtLeast(64))
        var n = 0
        saca(e) { t, k ->
            if (n + k > tope) throw Roto("demasiado grande")
            if (n + k > b.size) b = b.copyOf(minOf(tope.toLong(), maxOf(b.size * 2L, (n + k).toLong())).toInt())
            System.arraycopy(t, 0, b, n, k); n += k
        }
        return if (n == b.size) b else b.copyOf(n)
    }

    /** A un archivo. [tope] en bytes. */
    fun saca(e: Entrada, sale: OutputStream, tope: Long) {
        var n = 0L
        saca(e) { t, k -> n += k; if (n > tope) throw Roto("demasiado grande"); sale.write(t, 0, k) }
    }

    private fun saca(e: Entrada, da: (ByteArray, Int) -> Unit) = alLeer.corre { suelta(e, da) }
    private fun suelta(e: Entrada, da: (ByteArray, Int) -> Unit) {
        var pos = datos(e)
        var queda = guardado(e)
        val entra = ByteArray(TROZO)
        if (!e.comprimida) {
            while (queda > 0) { alLeer.mira(); val k = minOf(queda, TROZO.toLong()).toInt(); fuente.llena(pos, entra, k); da(entra, k); pos += k; queda -= k }
            return
        }
        val sale = ByteArray(TROZO)
        val z = Inflater(true)
        try {
            while (!z.finished()) {
                alLeer.mira()
                if (z.needsInput()) {
                    // Un byte de más al final: algunos Inflater lo piden para acabar.
                    if (queda < 0) throw Roto("cortado")
                    val k = minOf(queda, TROZO.toLong()).toInt()
                    if (k == 0) { entra[0] = 0; z.setInput(entra, 0, 1); queda = -1 } else { fuente.llena(pos, entra, k); z.setInput(entra, 0, k); pos += k; queda -= k }
                }
                val k = z.inflate(sale)
                if (k > 0) da(sale, k) else if (z.needsDictionary()) throw Roto("comprimido")
            }
        } catch (_: DataFormatException) { throw Roto("comprimido") } finally { z.end() }
    }

    enum class Rareza { REPETIDOS, FALSO_CIFRADO, METODO, NOMBRES, INDICE, /** Android lee otra cosa que Arka. */ DISTINTO }
    private companion object { const val FIN = 22; const val MAX_INDICE = 24L shl 20; const val TROZO = 1 shl 16 }
}
