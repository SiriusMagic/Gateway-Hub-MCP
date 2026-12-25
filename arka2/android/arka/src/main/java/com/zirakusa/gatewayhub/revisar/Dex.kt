package com.zirakusa.gatewayhub.revisar

/** Los nombres de las clases que trae un DEX. De su código no se lee nada. */
internal object Dex {
    /** Cuántas clases dice tener. [da] recibe cada nombre («com.zirakusa.Reloj»). */
    fun clases(todo: Bytes, g: Gasto, da: (String) -> Unit): Int {
        var total = 0
        var p = 0
        // Desde la versión 041 puede haber varios seguidos en el mismo archivo, con los textos en común.
        while (p <= todo.largo - 0x70) {
            g.paso()
            val d = todo.trozo(p, todo.largo - p)
            if (d.i32(0) != 0x0a786564 || d.u8(7) != 0) { if (p == 0) throw Roto("no es un DEX"); break }
            val junto = d.u16(4) == 0x3430 && d.u8(6) >= '1'.code
            // En los juntos, los lugares cuentan desde el principio del archivo.
            total += uno(d, if (junto) todo else d, g, da)
            val largo = d.i32(0x20)
            if (!junto || largo < 0x70 || largo > todo.largo - p) break
            p += largo
        }
        return total
    }

    private fun uno(d: Bytes, base: Bytes, g: Gasto, da: (String) -> Unit): Int {
        val textos = d.i32(0x38); val enTextos = d.i32(0x3c)
        val tipos = d.i32(0x40); val enTipos = d.i32(0x44)
        val clases = d.i32(0x60); val enClases = d.i32(0x64)
        if (clases == 0) return 0
        if (clases < 0 || clases > base.largo / 32) throw Roto("clases")
        base.trozo(enClases, clases * 32)
        for (i in 0 until clases) {
            g.paso()
            val t = base.i32(enClases + i * 32)
            try {
                if (t < 0 || t >= tipos || t >= 0x10000) continue
                val s = base.i32(enTipos + t * 4)
                if (s < 0 || s >= textos || s > base.largo / 4) continue
                nombre(base, base.sitio(enTextos + s * 4), g)?.let(da)
            } catch (_: Roto) {}
        }
        return clases
    }

    /** «Lcom/zirakusa/Reloj;» → «com.zirakusa.Reloj». */
    private fun nombre(b: Bytes, donde: Int, g: Gasto): String? {
        var p = donde
        var n = 0
        while (b.u8(p) and 0x80 != 0) { if (++n > 4) return null; p++ }
        p++
        val desde = p
        while (p - desde < MAX && b.u8(p) != 0) p++
        g.copia(p - desde + 40)
        // Más allá de ASCII, la forma propia del DEX solo se distingue de UTF-8 en letras que no salen en nombres.
        val t = String(b.copia(desde, p - desde), Charsets.UTF_8)
        if (!t.startsWith("L")) return null
        return t.substring(1).removeSuffix(";").replace('/', '.')
    }
    private const val MAX = 400
}
