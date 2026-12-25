package com.zirakusa.gatewayhub.revisar

/** Los textos de un XML compilado o de una tabla de recursos. Cada uno se copia una vez. */
internal class Textos(private val b: Bytes, private val g: Gasto) {
    private val cuantos: Int
    private val utf8: Boolean
    private val inicio: Int
    private val cabeza = b.u16(2)
    private val leidos = HashMap<Int, String>()

    init {
        cuantos = b.i32(8).coerceIn(0, maxOf(0, (b.largo - cabeza) / 4))
        utf8 = b.i32(16) and 0x100 != 0
        inicio = b.sitio(20)
    }

    /** Null: ese índice no tiene texto. */
    operator fun get(i: Int): String? {
        if (i < 0 || i >= cuantos) return null
        leidos[i]?.let { return it }
        return try { lee(i) } catch (_: Roto) { "" }.also { leidos[i] = it }
    }

    private fun lee(i: Int): String {
        var p = inicio + b.sitio(cabeza + i * 4)
        if (utf8) {
            p += if (b.u8(p) and 0x80 != 0) 2 else 1
            var n = b.u8(p++)
            if (n and 0x80 != 0) n = (n and 0x7f shl 8) or b.u8(p++)
            g.copia(n)
            return String(b.copia(p, n), Charsets.UTF_8)
        }
        var n = b.u16(p); p += 2
        if (n and 0x8000 != 0) { n = (n and 0x7fff shl 16) or b.u16(p); p += 2 }
        n = minOf(n, MAX)
        g.copia(n)
        return String(b.copia(p, n * 2), Charsets.UTF_16LE)
    }

    companion object { const val MAX = 32_767 }
}

/** Un valor con su tipo, como lo guarda Android. */
internal class Valor(val tipo: Int, val dato: Int, val texto: String?) {
    val referencia get() = tipo == 0x01 || tipo == 0x07
}

/** Lee un XML compilado (AndroidManifest.xml) de principio a fin, sin guardarlo. */
internal class Axml(private val b: Bytes, private val g: Gasto) {
    /** Los atributos se buscan por su número, como hace Android: el nombre escrito puede mentir. */
    class Etiqueta(val nombre: String, private val porId: Map<Int, Valor>, private val porNombre: Map<String, Valor>) {
        operator fun get(id: Int): Valor? = porId[id]
        /** Solo «package» y otros dos no llevan número. */
        fun suelto(n: String): Valor? = porNombre[n]
    }

    /** [abre] y [cierra] van a la par; lo que falte por cerrar al acabar, falta. Lanza [Roto] donde deja de entenderse. */
    fun recorre(abre: (Etiqueta) -> Unit, cierra: () -> Unit) {
        var textos: Textos? = null
        var ids = IntArray(0)
        if (b.u16(0) != 0x0003 && b.u16(0) != 0) throw Roto("no es un XML de Android")
        var p = b.u16(2).coerceAtLeast(8)
        var visto = false
        while (p <= b.largo - 8) {
            g.paso()
            val tipo = b.u16(p)
            val largo = b.sitio(p + 4)
            if (largo < 8 || largo > b.largo - p) { if (visto) throw Roto("XML cortado"); throw Roto("no es un XML de Android") }
            val c = b.trozo(p, largo)
            when (tipo) {
                0x0001 -> if (textos == null) textos = Textos(c, g)
                0x0180 -> { val h = c.u16(2); if (h in 8..largo) ids = IntArray((largo - h) / 4) { g.paso(); c.i32(h + it * 4) } }
                0x0102 -> { visto = true; abre(etiqueta(c, textos ?: throw Roto("sin textos"), ids)) }
                0x0103 -> cierra()
            }
            p += largo
        }
        if (!visto) throw Roto("no es un XML de Android")
    }

    private fun etiqueta(c: Bytes, textos: Textos, ids: IntArray): Etiqueta {
        val h = c.u16(2)
        val nombre = textos[c.i32(h + 4)].orEmpty()
        val desde = h + c.u16(h + 8)
        val cada = c.u16(h + 10)
        val cuantos = c.u16(h + 12)
        if (cuantos > 0 && cada < 20) throw Roto("atributos")
        val porId = HashMap<Int, Valor>()
        val porNombre = HashMap<String, Valor>()
        for (i in 0 until cuantos) {
            g.paso()
            val a = desde + i * cada
            val n = c.i32(a + 4)
            val tipo = c.u8(a + 15)
            val dato = c.i32(a + 16)
            val v = Valor(tipo, dato, if (tipo == 0x03) textos[dato] else null)
            val id = ids.getOrElse(n) { 0 }
            if (id != 0) porId.putIfAbsent(id, v) else porNombre.putIfAbsent(textos[n].orEmpty(), v)
        }
        return Etiqueta(nombre, porId, porNombre)
    }
}

/** De `resources.arsc`, solo lo que hace falta para poner nombre a una app: qué texto o número hay detrás de un número. */
internal class Recursos(private val b: Bytes, private val g: Gasto, private val idioma: String) {
    /** [limpia]: sin más condiciones que la lengua y el país. */
    private class Tipo(val c: Bytes, val lengua: String, val pais: Boolean, val limpia: Boolean)
    private var globales: Textos? = null
    private val tipos = HashMap<Int, MutableList<Tipo>>()
    private val hallados = HashMap<Int, Valor?>()

    init {
        if (b.u16(0) != 0x0002) throw Roto("no es una tabla de recursos")
        trozos(b, b.u16(2)) { tipo, c ->
            if (tipo == 0x0001 && globales == null) globales = Textos(c, g)
            else if (tipo == 0x0200) {
                val paquete = c.i32(8) and 0xff
                trozos(c, c.u16(2)) { t, d -> if (t == 0x0201) tipos.getOrPut(paquete shl 8 or d.u8(8)) { ArrayList() } += tipo(d) }
            }
        }
    }

    /** Uno detrás de otro; donde uno está roto se deja de mirar. */
    private inline fun trozos(b: Bytes, desde: Int, hacer: (Int, Bytes) -> Unit) {
        var p = desde
        while (p in 8..b.largo - 8) {
            g.paso()
            val largo = b.i32(p + 4)
            if (largo < 8 || largo > b.largo - p) return
            try { hacer(b.u16(p), b.trozo(p, largo)) } catch (_: Roto) {}
            p += largo
        }
    }

    private fun tipo(c: Bytes): Tipo {
        // La configuración: tamaño, operador (4), lengua y país (4); el resto, si es cero, es «la de siempre».
        val k = 20
        val largo = c.i32(k)
        val a = if (largo >= 12) c.u8(k + 8) else 0
        val lengua = if (a == 0 || a and 0x80 != 0) "" else "${a.toChar()}${c.u8(k + 9).toChar()}"
        val limpia = (4 until minOf(largo, 64)).all { it in 8..11 || c.u8(k + it) == 0 }
        return Tipo(c, lengua, largo >= 12 && c.u16(k + 10) != 0, limpia)
    }

    fun texto(v: Valor?): String? = resuelve(v)?.texto

    /** El valor final, siguiendo las referencias. */
    fun resuelve(v: Valor?): Valor? {
        var x = v
        repeat(8) { val r = x ?: return null; if (!r.referencia) return r; x = busca(r.dato) }
        return null
    }

    private fun busca(id: Int): Valor? = hallados.getOrPut(id) {
        val lista = tipos[(id ushr 24 shl 8) or (id ushr 16 and 0xff)] ?: return@getOrPut null
        var mejor: Valor? = null; var puntos = 0
        for (t in lista) {
            g.paso()
            val p = when { t.lengua == idioma && t.limpia -> if (t.pais) 4 else 5; t.lengua.isEmpty() && t.limpia -> 3; t.lengua.isEmpty() -> 2; else -> 1 }
            if (p > puntos) try { valor(t.c, id and 0xffff)?.let { mejor = it; puntos = p } } catch (_: Roto) {}
        }
        mejor
    }

    private fun valor(c: Bytes, cual: Int): Valor? {
        val h = c.u16(2)
        val marcas = c.u8(9)
        val cuantos = c.i32(12)
        val inicio = c.sitio(16)
        val lejos = when {
            marcas and 1 != 0 -> {
                // Con huecos: parejas ordenadas de número y lugar.
                var a = 0; var z = minOf(cuantos, (c.largo - h) / 4) - 1; var r = -1
                while (a <= z) { val m = (a + z) ushr 1; val n = c.u16(h + m * 4); if (n == cual) { r = c.u16(h + m * 4 + 2) * 4; break }; if (n < cual) a = m + 1 else z = m - 1 }
                r
            }
            cual >= cuantos -> -1
            marcas and 2 != 0 -> c.u16(h + cual * 2).let { if (it == 0xffff) -1 else it * 4 }
            else -> c.i32(h + cual * 4)
        }
        if (lejos < 0) return null
        val e = inicio + lejos
        val m = c.u16(e + 2)
        if (m and 8 != 0) return de(m ushr 8, c.i32(e + 4))
        if (m and 1 != 0) return null
        val v = e + c.u16(e)
        return de(c.u8(v + 3), c.i32(v + 4))
    }
    private fun de(tipo: Int, dato: Int) = Valor(tipo, dato, if (tipo == 0x03) globales?.get(dato) else null)
}
