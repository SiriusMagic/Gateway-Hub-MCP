package com.zirakusa.gatewayhub.data

/**
 * Lo que abre una cartera o una cuenta sin parecer un código: las frases de recuperación (BIP39, en inglés y en español) y
 * las claves de API que se reconocen por su forma. Lo usa [ExitFilter] sobre todo lo que viaja junto, así que también ve
 * una frase repartida en una lista o en varios mensajes. Puro; recorre el texto una vez.
 *
 * Las listas de palabras son las de BIP-0039 (github.com/bitcoin/bips, licencia MIT), sin cambiar.
 */
internal object Llaves {
    /** La frase más corta que existe. Con más, se tapan todas. */
    const val MINIMO = 12
    /** Lo que se escribe al numerar o enumerar la frase: ni cuenta ni la corta («palabra 3: …», «zona y zorro»). */
    private val NEUTRAS = setOf("palabra", "numero", "y", "e", "and", "n", "no", "num")

    private fun lista(cual: String): Set<String> {
        val texto = Llaves::class.java.getResourceAsStream("bip39-$cual.txt")!!.use { it.readBytes().toString(Charsets.UTF_8) }
        return texto.lineSequence().map(::doblada).filter { it.isNotEmpty() }.toHashSet().also { check(it.size == 2048) }
    }
    private fun doblada(palabra: String) = Secrets.Folded(palabra.trim()).text
    private val listas by lazy { listOf(lista("en"), lista("es")) }

    /** Los trozos de [f] (en su texto doblado) que no pueden salir. */
    fun busca(f: Secrets.Folded): List<IntRange> = frases(f.text) + claves(f)

    private fun frases(t: String): List<IntRange> {
        val palabras = ArrayList<IntRange>()
        var i = 0
        while (i < t.length) {
            if (!t[i].isLetter()) { i++; continue }
            val desde = i
            while (i < t.length && t[i].isLetter()) i++
            palabras += desde until i
        }
        if (palabras.size < MINIMO) return emptyList()
        val tapadas = ArrayList<IntRange>()
        for (lista in listas) {
            val racha = ArrayList<IntRange>()
            fun cierra() { if (racha.size >= MINIMO) tapadas += racha; racha.clear() }
            for (p in palabras) t.substring(p).let { w -> if (w in lista) racha += p else if (w !in NEUTRAS) cierra() }
            cierra()
        }
        return tapadas
    }

    private const val L = "(?<![a-z0-9])"
    /** El principio que ponen los servicios y, detrás, la parte secreta. El texto ya viene en minúsculas. */
    private val conocidas = Regex(L + "(?:" +
        "(?:sk|pk|rk|gsk|xai|whsec|r8|hf|npm|pypi|dop_v1|shpat|shpss|glpat|glrt|lin_api|ntn|pplx|nvapi|sbp|tvly|fw)[-_][a-z0-9_-]{16,}+" +
        "|gh[pousr]_[a-z0-9]{16,}+|github_pat_[a-z0-9_]{16,}+" +
        "|xox[a-z][-.][a-z0-9-]{10,}+|xapp-[a-z0-9-]{10,}+" +
        "|aiza[a-z0-9_-]{30,}+|ya29\\.[a-z0-9_-]{16,}+|gocspx-[a-z0-9_-]{16,}+" +
        "|sg\\.[a-z0-9_-]{16,}+\\.[a-z0-9_-]{16,}+" +
        "|[0-9]{8,10}:aa[a-z0-9_-]{30,}+" +
        "|eyj[a-z0-9_-]{8,}+\\.[a-z0-9_-]{8,}+(?:\\.[a-z0-9_-]*+)*+)")
    private val aws = Regex(L + "(?:akia|asia|aroa|aida|abia|acca)[a-z0-9]{16}(?![a-z0-9])")
    private val pem = Regex("-----begin [a-z0-9 ]{0,40}private key(?: block)?-----")
    private const val FIN = "-----end "

    private fun claves(f: Secrets.Folded): List<IntRange> {
        val t = f.text
        // Una clave de verdad lleva cifras o mayúsculas; «sk-learn-preprocessing-example» es un nombre.
        val halladas = conocidas.findAll(t).map { it.range }.filter { r -> r.any { t[it].isDigit() } || f.anyUpper(r.first, r.last + 1) }.toMutableList()
        halladas += aws.findAll(t).map { it.range }.filter { f.upper(it.first, it.first + 4) }
        var desde = 0
        while (true) {
            val m = pem.find(t, desde) ?: break
            // Sin su final (cortada al copiarla) se tapa hasta donde acaba ese texto.
            val fin = t.indexOf(FIN, m.range.last + 1).takeIf { it >= 0 }?.let { (t.indexOf("-----", it + FIN.length).takeIf { e -> e in 0..it + 80 } ?: it) + 5 }
                ?: finDelTexto(f, m.range.last + 1)
            halladas += m.range.first until minOf(fin, t.length)
            desde = minOf(fin, t.length)
        }
        return halladas
    }
    /** Entre dos textos de la misma hoja, [ExitFilter] deja al menos cinco saltos de línea. */
    private fun finDelTexto(f: Secrets.Folded, desde: Int): Int {
        var saltos = 0
        for (i in desde until f.text.length) {
            saltos = if (f.original[f.start(i)] == '\n') saltos + 1 else 0
            if (saltos == 5) return i - 4
        }
        return f.text.length
    }
}
