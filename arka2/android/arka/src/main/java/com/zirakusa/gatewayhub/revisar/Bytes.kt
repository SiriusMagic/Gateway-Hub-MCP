package com.zirakusa.gatewayhub.revisar

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean

/** Lo que se lee no tiene la forma que debería. */
internal class Roto(que: String) : Exception(que)
/** Se acabó lo que se podía gastar en esta parte: lo leído hasta aquí vale. */
internal class Basta : Exception()
/** La persona lo paró. */
class Parado : Exception()

/**
 * Lo que puede costar leer una parte de un APK, que es material hostil: tiempo y letras copiadas. Los tamaños que dice el
 * archivo nunca mandan; con índices que se repiten o se solapan, unos pocos megas pueden pedir horas y gigas.
 */
internal class Gasto(segundos: Double, private var letras: Long = 64L shl 20, private val parado: AtomicBoolean = AtomicBoolean()) {
    private var queda = (segundos * 1e9).toLong()
    private var fin = System.nanoTime() + queda
    private var pasos = 0
    var agotado = false; private set

    /** Una vuelta de cualquier bucle que decida el archivo. */
    fun paso() { if (++pasos and 0x3ff == 0) mira() }
    fun mira() {
        if (parado.get()) throw Parado()
        if (System.nanoTime() - fin > 0) { agotado = true; throw Basta() }
    }
    /** Cuenta solo mientras dura [hacer]: para lo que se lee a ratos. */
    fun <T> corre(hacer: () -> T): T { fin = System.nanoTime() + queda; try { return hacer() } finally { queda = fin - System.nanoTime() } }
    fun copia(n: Int) { letras -= n; if (letras < 0) { agotado = true; throw Basta() } }
}

/** Bytes en orden inverso (little-endian). Fuera de sus límites, [Roto]; nunca otra excepción. */
internal class Bytes(val b: ByteArray, val desde: Int = 0, val hasta: Int = b.size) {
    val largo get() = hasta - desde
    private fun lugar(i: Int, n: Int): Int { if (i < 0 || n < 0 || i > largo - n) throw Roto("fuera de sitio"); return desde + i }
    fun u8(i: Int) = b[lugar(i, 1)].toInt() and 0xff
    fun u16(i: Int): Int { val p = lugar(i, 2); return (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8) }
    fun i32(i: Int): Int { val p = lugar(i, 4); return (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8) or ((b[p + 2].toInt() and 0xff) shl 16) or (b[p + 3].toInt() shl 24) }
    /** Un tamaño o un lugar dentro de estos bytes: si no cabe en ellos, está roto. */
    fun sitio(i: Int): Int = i32(i).also { if (it < 0 || it > largo) throw Roto("fuera de sitio") }
    fun i64(i: Int): Long = (i32(i).toLong() and 0xffffffffL) or (i32(i + 4).toLong() shl 32)
    fun trozo(i: Int, n: Int): Bytes { val p = lugar(i, n); return Bytes(b, p, p + n) }
    fun copia(i: Int = 0, n: Int = largo): ByteArray { val p = lugar(i, n); return b.copyOfRange(p, p + n) }
}

/** Un archivo, o un trozo de él, que se lee por partes. */
internal class Fuente private constructor(private val f: RandomAccessFile, private val desde: Long, val largo: Long, private val duena: Boolean) : Closeable {
    constructor(archivo: File) : this(RandomAccessFile(archivo, "r"), 0, archivo.length(), true)

    fun lee(pos: Long, n: Int): ByteArray {
        if (pos < 0 || n < 0 || pos > largo - n) throw Roto("fuera de sitio")
        val b = ByteArray(n)
        llena(pos, b, n)
        return b
    }
    /** [b] ya existe: para leer algo grande sin reservarlo entero. */
    fun llena(pos: Long, b: ByteArray, n: Int) {
        if (pos < 0 || n < 0 || n > b.size || pos > largo - n) throw Roto("fuera de sitio")
        f.seek(desde + pos)
        try { f.readFully(b, 0, n) } catch (_: java.io.EOFException) { throw Roto("cortado") }
    }
    /** Un archivo sin comprimir dentro de este. */
    fun trozo(pos: Long, n: Long): Fuente {
        if (pos < 0 || n < 0 || pos > largo - n) throw Roto("fuera de sitio")
        return Fuente(f, desde + pos, n, false)
    }
    override fun close() { if (duena) f.close() }
}
