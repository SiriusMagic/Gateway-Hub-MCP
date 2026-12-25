package com.zirakusa.gatewayhub.revisar

/**
 * Direcciones web y cosas con forma de clave que hay escritas en un archivo de la app. Una sola pasada sobre los bytes,
 * sin fiarse de ningún índice. Las claves no se guardan ni se enseñan: solo cuántas hay de cada tipo.
 */
internal class Rastro {
    val direcciones = LinkedHashSet<String>()
    /** Tipo → cuántas distintas. */
    val claves: Map<String, Int> get() = vistas.groupingBy { it.first }.eachCount()
    private val vistas = HashSet<Pair<String, Int>>()
    var hayMas = false; private set

    fun mira(b: ByteArray, desde: Int, hasta: Int, g: Gasto) {
        var i = desde
        // Lo ya mirado como dirección o como clave no se mira otra vez: así es una sola pasada.
        var trasDireccion = desde; var trasClave = desde
        while (i < hasta) {
            g.paso()
            val c = b[i].toInt()
            if (c == ':'.code && i >= trasDireccion && i + 3 < hasta && b[i + 1] == BARRA && b[i + 2] == BARRA) {
                val e = ESQUEMAS.firstOrNull { va(b, i - it.length, desde, i, it) }
                val fin = if (e == null) 0 else finDe(b, i + 3, minOf(hasta, i + 3 + LARGA))
                if (e != null && fin - i > 6) {
                    direccion(String(b, i - e.length, fin - i + e.length, Charsets.ISO_8859_1))
                    trasDireccion = fin
                }
                i += 3; continue
            }
            if (INICIAL[c and 0xff] && i >= trasClave && empieza(b, i, desde)) trasClave = clave(b, i, hasta)
            i++
        }
    }

    private fun direccion(cruda: String) {
        val d = tapa(cruda) ?: return
        if (direcciones.size >= MAX) { if (d !in direcciones) hayMas = true } else direcciones += d
    }

    /** Al principio de un texto o tras algo que no es letra ni cifra. En DEX y recursos, el tamaño va delante y puede parecer una letra. */
    private fun empieza(b: ByteArray, i: Int, desde: Int): Boolean {
        if (i == desde || !letraOCifra(b[i - 1].toInt())) return true
        return i - 2 < desde || b[i - 2].toInt() == 0 || i - 3 >= desde && b[i - 3].toInt() == 0
    }

    /** Hasta dónde se ha mirado. */
    private fun clave(b: ByteArray, i: Int, hasta: Int): Int {
        var visto = i
        for (f in FORMAS) {
            if (!va(b, i, i, hasta, f.empieza)) continue
            var p = i + f.empieza.length
            // Las bibliotecas llevan solo la cabecera; la clave de verdad viene en la línea siguiente.
            if (f.tipo == PEM) while (p < hasta && p < i + 60 && (b[p] <= 32 || b[p] == '\\'.code.toByte() || b[p] == 'n'.code.toByte())) p++
            val desdeAqui = p
            val tope = minOf(hasta, p + 400)
            var cifras = 0; var mayusculas = 0
            while (p < tope) {
                val c = b[p].toInt()
                if (!(letraOCifra(c) || c == '-'.code || c == '_'.code || f.puntos && (c == '.'.code || c == '='.code) || f.tipo == PEM && (c == '+'.code || c == '/'.code))) break
                if (c in 48..57) cifras++ else if (c in 65..90) mayusculas++
                p++
            }
            val n = p - desdeAqui
            visto = maxOf(visto, p)
            if (n < f.cola || f.justa && n != f.cola || cifras == 0 || cifras + mayusculas < 3) continue
            if (vistas.size < 1_000) { var h = 7; for (k in i until p) h = h * 31 + b[k]; vistas += f.tipo to h }
            return p
        }
        return visto
    }

    private class Forma(val empieza: String, val cola: Int, val tipo: String, val justa: Boolean = false, val puntos: Boolean = false)

    companion object {
        const val MAX = 5_000
        private const val LARGA = 300
        private const val PEM = "PEM"
        private const val BARRA = '/'.code.toByte()
        private val ESQUEMAS = listOf("https", "http", "wss", "ws", "ftp")
        private val FORMAS = listOf(
            Forma("AIza", 35, "Google", justa = true), Forma("ya29.", 20, "Google"), Forma("GOCSPX-", 20, "Google"),
            Forma("AKIA", 16, "Amazon", justa = true), Forma("ASIA", 16, "Amazon", justa = true),
            Forma("ghp_", 30, "GitHub"), Forma("gho_", 30, "GitHub"), Forma("ghs_", 30, "GitHub"), Forma("github_pat_", 30, "GitHub"), Forma("glpat-", 18, "GitLab"),
            Forma("sk-ant-", 20, "Anthropic"), Forma("sk-proj-", 20, "OpenAI"), Forma("sk-", 32, "OpenAI"), Forma("hf_", 30, "Hugging Face"), Forma("gsk_", 30, "Groq"),
            Forma("sk_live_", 16, "Stripe"), Forma("rk_live_", 16, "Stripe"), Forma("whsec_", 20, "Stripe"),
            Forma("xoxb-", 20, "Slack"), Forma("xoxp-", 20, "Slack"), Forma("SG.", 40, "SendGrid", puntos = true), Forma("shpat_", 20, "Shopify"), Forma("npm_", 30, "npm"),
            Forma("eyJ", 60, "JWT", puntos = true),
            Forma("-----BEGIN RSA PRIVATE KEY-----", 40, PEM), Forma("-----BEGIN PRIVATE KEY-----", 40, PEM),
            Forma("-----BEGIN EC PRIVATE KEY-----", 40, PEM), Forma("-----BEGIN OPENSSH PRIVATE KEY-----", 40, PEM),
        )
        private val INICIAL = BooleanArray(256).also { a -> FORMAS.forEach { a[it.empieza[0].code] = true } }

        private fun letraOCifra(c: Int) = c in 48..57 || c in 65..90 || c in 97..122
        private fun va(b: ByteArray, i: Int, desde: Int, hasta: Int, t: String): Boolean {
            if (i < desde || i + t.length > hasta) return false
            for (k in t.indices) if (b[i + k].toInt() != t[k].code) return false
            return true
        }
        private fun finDe(b: ByteArray, i: Int, hasta: Int): Int {
            var p = i
            while (p < hasta) { val c = b[p].toInt(); if (c <= 32 || c == 127 || c.toChar() in "\"'<>\\`{}|^()[],;") break; p++ }
            return p
        }

        /** Sin usuario ni contraseña, sin lo que va detrás de «?» o «#», y sin los trozos que parecen una clave. Null: no es una dirección. */
        fun tapa(cruda: String): String? {
            val i = cruda.indexOf("://")
            if (i < 0) return null
            val resto = cruda.substring(i + 3)
            val corte = resto.indexOfAny(charArrayOf('?', '#'))
            val limpio = if (corte < 0) resto else resto.substring(0, corte)
            val barra = limpio.indexOf('/').let { if (it < 0) limpio.length else it }
            val casa = limpio.substring(0, barra).substringAfterLast('@')
            if (casa.isEmpty() || !letraOCifra(casa[0].code) || casa.any { !(letraOCifra(it.code) || it in ".-_:%") }) return null
            if ('.' !in casa && !casa.startsWith("localhost")) return null
            val camino = limpio.substring(barra).split('/').joinToString("/") { if (secreto(it)) "•••" else it }
            return cruda.substring(0, i + 3) + (if ('@' in limpio.substring(0, barra)) "•••@" else "") + casa.trimEnd('.') + camino.trimEnd('.') + if (corte < 0) "" else resto[corte] + "…"
        }
        /** Un trozo largo con cifras y letras mezcladas, o con dos puntos («123456789:AA…»). */
        private fun secreto(t: String): Boolean {
            if (t.length < 16) return false
            val cifras = t.count { it in '0'..'9' }
            val letras = t.count { letraOCifra(it.code) } - cifras
            if (cifras == 0) return t.length >= 24 && t.all { letraOCifra(it.code) } && t.any { it in 'A'..'Z' } && t.any { it in 'a'..'z' }
            return letras >= 4 && cifras >= 3 && t.split('-', '_', '.').any { it.length >= 12 && it.any { c -> c in '0'..'9' } && it.any { c -> c !in '0'..'9' } } || t.length >= 32 && cifras >= 4
        }
    }
}

/** Un texto de la app antes de enseñarlo: en una línea, sin letras invisibles ni de las que cambian el orden, y corto. */
internal fun limpio(t: String?, largo: Int = 200): String {
    if (t == null) return ""
    val s = StringBuilder(minOf(t.length, largo))
    var i = 0
    var vistas = 0
    while (i < t.length && s.length < largo && vistas++ < largo * 4) {
        val c = t.codePointAt(i)
        i += Character.charCount(c)
        when (Character.getType(c).toByte()) {
            Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SPACE_SEPARATOR -> if (s.isNotEmpty() && s.last() != ' ') s.append(' ')
            Character.FORMAT, Character.SURROGATE, Character.UNASSIGNED, Character.PRIVATE_USE -> {}
            else -> s.appendCodePoint(c)
        }
    }
    val r = s.toString().trim()
    return if (i < t.length) "$r…" else r
}
