package com.zirakusa.gatewayhub.revisar

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater

/** Archivos para las pruebas: los de muestra y otros hechos a mano, casi todos con mala idea. */
internal object Material {
    /** Una «linterna» de mentira hecha con aapt2, d8 y apksigner: pide SMS, dibujar encima y Accesibilidad. */
    fun muestra(cual: String = "muestra-apk.bin"): ByteArray = Material::class.java.getResourceAsStream("/revisar/$cual")!!.readBytes()

    class Sale { private val o = ByteArrayOutputStream()
        val largo get() = o.size()
        fun u8(x: Int) = apply { o.write(x) }
        fun u16(x: Int) = apply { o.write(x); o.write(x shr 8) }
        fun i32(x: Int) = apply { u16(x); u16(x ushr 16) }
        fun i64(x: Long) = apply { i32(x.toInt()); i32((x ushr 32).toInt()) }
        fun mas(b: ByteArray) = apply { o.write(b, 0, b.size) }
        fun bytes(): ByteArray = o.toByteArray() }

    fun deflate(b: ByteArray): ByteArray { val d = Deflater(9, true); d.setInput(b); d.finish(); val o = ByteArrayOutputStream(); val t = ByteArray(65536); while (!d.finished()) o.write(t, 0, d.deflate(t)); d.end(); return o.toByteArray() }

    class Una(val nombre: String, val datos: ByteArray, val metodo: Int = 0, val suelto: Long = datos.size.toLong(), val marcas: Int = 0, /** Comparte los bytes con la anterior. */ val sobre: Boolean = false)
    /** Un ZIP escrito a mano, sin las comprobaciones de java.util.zip. */
    fun zip(vararg e: Una, cuantas: Int = e.size): ByteArray {
        val o = Sale(); val indice = Sale(); var donde = 0
        for (x in e) {
            val n = x.nombre.toByteArray()
            if (!x.sobre) { donde = o.largo; o.i32(0x04034b50).u16(20).u16(x.marcas).u16(x.metodo).i32(0).i32(CRC32().apply { update(x.datos) }.value.toInt()).i32(x.datos.size).i32(x.suelto.toInt()).u16(n.size).u16(0).mas(n).mas(x.datos) }
            indice.i32(0x02014b50).u16(20).u16(20).u16(x.marcas).u16(x.metodo).i32(0).i32(0).i32(x.datos.size).i32(x.suelto.toInt()).u16(n.size).u16(0).u16(0).u16(0).u16(0).i32(0).i32(donde).mas(n)
        }
        val d = o.largo
        return o.mas(indice.bytes()).i32(0x06054b50).u16(0).u16(0).u16(cuantas).u16(cuantas).i32(indice.largo).i32(d).u16(0).bytes()
    }

    private fun trozo(tipo: Int, cabeza: Int, cuerpo: ByteArray) = Sale().u16(tipo).u16(cabeza).i32(cuerpo.size + 8).mas(cuerpo).bytes()
    /** Una tabla de textos UTF-16. [indices]: a cuál apunta cada uno (para repetir el mismo miles de veces). */
    fun textos(t: List<String>, indices: IntArray = IntArray(t.size) { it }): ByteArray {
        val datos = Sale(); val donde = IntArray(t.size)
        t.forEachIndexed { i, x -> donde[i] = datos.largo; if (x.length < 0x8000) datos.u16(x.length) else datos.u16(0x8000 or (x.length ushr 16)).u16(x.length); datos.mas(x.toByteArray(Charsets.UTF_16LE)).u16(0) }
        while (datos.largo % 4 != 0) datos.u8(0)
        val c = Sale().i32(indices.size).i32(0).i32(0).i32(28 + indices.size * 4).i32(0)
        indices.forEach { c.i32(donde[it]) }
        return trozo(1, 28, c.mas(datos.bytes()).bytes())
    }
    /** Una etiqueta; cada atributo: índice de su nombre, tipo y dato. */
    fun abre(nombre: Int, vararg a: Triple<Int, Int, Int>): ByteArray {
        val c = Sale().i32(1).i32(-1).i32(-1).i32(nombre).u16(20).u16(20).u16(a.size).u16(0).u16(0).u16(0)
        a.forEach { (n, tipo, dato) -> c.i32(-1).i32(n).i32(if (tipo == 3) dato else -1).u16(8).u8(0).u8(tipo).i32(dato) }
        return trozo(0x102, 16, c.bytes())
    }
    fun cierra(nombre: Int) = trozo(0x103, 16, Sale().i32(1).i32(-1).i32(-1).i32(nombre).bytes())
    fun xml(textos: ByteArray, ids: IntArray, cuerpo: ByteArray) = trozo(3, 8, Sale().mas(textos).mas(trozo(0x180, 8, Sale().apply { ids.forEach { i32(it) } }.bytes())).mas(cuerpo).bytes())
    /** Un manifiesto con lo justo. [dentro]: etiquetas ya escritas, dentro de <application>. */
    val PALABRAS = listOf("name", "manifest", "package", "com.prueba", "application", "service", "action", "uses-permission", "intent-filter")
    fun manifiesto(textos: ByteArray = textos(PALABRAS), ids: IntArray = intArrayOf(0x01010003), dentro: ByteArray = ByteArray(0)) =
        xml(textos, ids, Sale().mas(abre(1, Triple(2, 3, 3))).mas(abre(4)).mas(dentro).mas(cierra(4)).mas(cierra(1)).bytes())

    /** Un DEX con [clases] entradas que apuntan todas al mismo tipo, de nombre [nombre]. */
    fun dex(clases: Int, nombre: String): ByteArray {
        val t = nombre.toByteArray()
        val enTextos = 0x70; val enTipos = enTextos + 4; val enClases = enTipos + 4; val datos = enClases + clases * 32
        val c = Sale().i32(0x0a786564).i32(0x00353330).mas(ByteArray(24)).i32(datos + t.size + 3).i32(0x70).i32(0x12345678).i32(0).i32(0).i32(0).i32(1).i32(enTextos).i32(1).i32(enTipos)
        while (c.largo < 0x60) c.i32(0)
        c.i32(clases).i32(enClases).i32(0).i32(0).i32(datos).i32(0)
        return c.bytes() + ByteArray(clases * 32) + Sale().u8(0x80 or (t.size and 0x7f)).u8(t.size shr 7 and 0x7f).mas(t).u8(0).bytes()
    }
    fun enDisco(b: ByteArray): File = File.createTempFile("rea", ".apk").apply { deleteOnExit(); writeBytes(b) }
    fun lee(b: ByteArray, idioma: String = "es", tope: Int = 64 shl 20): Revision {
        val f = enDisco(b); val t = File(f.path + ".d").apply { mkdirs() }
        try { return Lector(t, idioma, tope = tope).archivo(f) } finally { f.delete(); t.deleteRecursively() }
    }
    /** Cuánto tardó, en segundos. */
    inline fun segundos(hacer: () -> Unit): Double { val t = System.nanoTime(); hacer(); return (System.nanoTime() - t) / 1e9 }
}
