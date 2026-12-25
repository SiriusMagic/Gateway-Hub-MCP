package com.zirakusa.gatewayhub.codigo

import java.util.Base64

/**
 * Junta una página del proyecto y lo que usa (estilos, programas, imágenes) en un solo documento, que es lo que enseña
 * `VistaAislada`. No es una barrera: el aislamiento lo pone la vista, con esto o sin ello. Puro.
 */
internal class Pagina private constructor(private val lee: (String) -> ByteArray?) {
    /** [linea] de [archivo] empieza en la línea [desde] del documento, y siguen seguidas. */
    data class Tramo(val desde: Int, val archivo: String, val linea: Int)
    /** [faltan]: lo que la página pide y no se carga, por estar fuera del proyecto o no estar. */
    data class Junta(val html: String, val faltan: List<String>, val mapa: List<Tramo>)

    private val faltan = LinkedHashSet<String>()
    private val sale = StringBuilder()
    private val mapa = ArrayList<Tramo>()
    private var linea = 1
    private var gastado = 0L
    /** `defer` y los módulos esperan a que la página esté entera; dentro de la página, van al final. */
    private val alFinal = ArrayList<() -> Unit>()

    private fun pon(s: String) { sale.append(s); linea += s.count { it == '\n' } }
    private fun desde(archivo: String, n: Int) { mapa += Tramo(linea, archivo, n) }

    private fun junta(entrada: String, html: String): Junta {
        desde(entrada, 1)
        var i = 0
        var n = 1                                   // la línea de [html]
        fun copia(hasta: Int) { val s = html.substring(i, hasta); pon(s); n += s.count { it == '\n' }; i = hasta }
        /** En vez de lo que hay hasta [hasta], [escribe]; después se sigue en el archivo. */
        fun cambia(hasta: Int, escribe: () -> Unit) { escribe(); n += html.substring(i, hasta).count { it == '\n' }; i = hasta; desde(entrada, n) }
        while (i < html.length) {
            val a = html.indexOf('<', i)
            if (a < 0) { copia(html.length); break }
            copia(a)
            if (html.startsWith("<!--", a)) { copia(html.indexOf("-->", a + 4).let { if (it < 0) html.length else it + 3 }); continue }
            val e = Etiqueta.en(html, a)
            if (e == null) {
                // Una etiqueta que no se cierra se lleva lo que queda, como en el navegador; si no, es un «<» suelto.
                val abre = html.getOrNull(if (html.getOrNull(a + 1) == '/') a + 2 else a + 1).let { it != null && (it in 'a'..'z' || it in 'A'..'Z') }
                copia(if (abre) html.length else a + 1); continue
            }
            if (e.nombre == "body" && e.cierra || e.nombre == "html" && e.cierra) {
                if (alFinal.isNotEmpty()) cambia(a) { sueltaLoDelFinal() }
                copia(e.fin); continue
            }
            if (e.cierra) { copia(e.fin); continue }
            when (e.nombre) {
                "link" -> cambia(e.fin) { enlace(e, entrada) }
                "script" -> {
                    val fin = cierre(html, e.fin, "script")
                    val src = e["src"]
                    if (src == null) {
                        if (e["type"]?.lowercase() == "module") avisaModulos(html.substring(e.fin, fin.first))
                        copia(fin.second)
                    } else cambia(fin.second) { programa(e, src, entrada) }
                }
                "style" -> {
                    val fin = cierre(html, e.fin, "style")
                    copia(e.fin)
                    // Las líneas son las mismas: dentro solo cambian las direcciones, salvo con @import.
                    cambia(fin.first) { pon(estilo(html.substring(e.fin, fin.first), entrada, 0)) }
                    copia(fin.second)
                }
                "textarea", "title" -> copia(cierre(html, e.fin, e.nombre).second)
                else -> { val nueva = conDatos(e, entrada); if (nueva == null) copia(e.fin) else cambia(e.fin) { pon(nueva) } }
            }
        }
        sueltaLoDelFinal()
        return Junta(sale.toString(), faltan.toList(), ordena(entrada))
    }

    /**
     * Uno por línea. Donde acaba un programa y sigue la página, la línea es del programa (los errores son suyos) y la
     * página se cuenta desde la siguiente.
     */
    private fun ordena(entrada: String): List<Tramo> {
        val sale = ArrayList<Tramo>()
        val donde = mapa.mapTo(HashSet()) { it.desde }
        for ((l, t) in mapa.groupBy { it.desde }) {
            val fin = t.last()
            val suyo = t.lastOrNull { it.archivo != entrada }
            if (suyo == null || suyo === fin) sale += fin
            else { sale += suyo; if (l + 1 !in donde) sale += Tramo(l + 1, fin.archivo, fin.linea + 1) }
        }
        return sale
    }

    private fun sueltaLoDelFinal() { alFinal.toList().also { alFinal.clear() }.forEach { it() } }

    /** Dónde empieza y dónde acaba «</script>»; al final si no está. */
    private fun cierre(html: String, desde: Int, nombre: String): Pair<Int, Int> =
        Regex("</$nombre(?=[\\s/>])[^>]*>", RegexOption.IGNORE_CASE).find(html, desde)?.let { it.range.first to it.range.last + 1 } ?: (html.length to html.length)

    private fun enlace(e: Etiqueta, en: String) {
        val href = e["href"] ?: return
        val rel = e["rel"].orEmpty().lowercase().split(' ')
        // El icono de la pestaña y lo que solo adelanta trabajo aquí no hacen nada.
        if ("stylesheet" !in rel) return
        val (n, css) = texto(href, en) ?: return
        val medio = e["media"]?.takeIf { it.isNotBlank() }?.let { " media=\"${it.replace("\"", "&quot;")}\"" }.orEmpty()
        pon("<style$medio>"); desde(n, 1)
        pon(estilo(css, n, 0)); pon("</style>")
    }

    private fun programa(e: Etiqueta, src: String, en: String) {
        val (n, js) = texto(src, en) ?: return
        val modulo = e["type"]?.lowercase() == "module"
        if (modulo) avisaModulos(js)
        val tipo = e["type"]?.let { " type=\"${it.replace("\"", "&quot;")}\"" }.orEmpty()
        val escribe = {
            pon("<script$tipo>"); desde(n, 1)
            pon(js.replace(Regex("</(?=script)", RegexOption.IGNORE_CASE), "<\\\\/").replace("<!--", "<\\!--")); pon("</script>")
        }
        if (!modulo && (e.tiene("defer") || e.tiene("async"))) alFinal += escribe else escribe()
    }

    /** Un módulo que trae otro: aquí no hay de dónde. */
    private fun avisaModulos(js: String) { TRAE.findAll(js).forEach { faltan += it.groupValues[1].take(MAX_NOMBRE) } }

    private fun estilo(css: String, en: String, hondo: Int): String {
        val juntos = IMPORTA.replace(css) { m ->
            val ref = m.groupValues.drop(1).take(3).first { it.isNotEmpty() }
            val medio = m.groupValues[4].trim()
            if (hondo >= 5) "" else texto(ref, en)?.let { (n, t) -> estilo(t, n, hondo + 1).let { if (medio.isEmpty()) it else "@media $medio{$it}" } }.orEmpty()
        }
        return URL.replace(juntos) { m ->
            val ref = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty().trim()
            datos(ref, en)?.let { "url(\"$it\")" } ?: if (ref.startsWith("data:", true) || ref.startsWith("#")) m.value else "url(\"data:,\")"
        }.replace(Regex("</(?=style)", RegexOption.IGNORE_CASE), "<\\\\/")
    }

    /** La etiqueta con sus imágenes y sonidos dentro, o null si no hay nada que cambiar. */
    private fun conDatos(e: Etiqueta, en: String): String? {
        val nuevos = HashMap<String, String?>()
        for (a in when (e.nombre) { "img", "source", "audio", "track", "input", "embed" -> listOf("src"); "video" -> listOf("src", "poster"); "image" -> listOf("href", "xlink:href"); else -> emptyList() }) {
            val v = e[a] ?: continue
            if (v.isNotBlank()) nuevos[a] = datos(v, en) ?: continue
        }
        // Varios tamaños de la misma imagen: vale la de `src`.
        e["srcset"]?.let { s -> if (!s.contains("data:")) nuevos["srcset"] = if (e.nombre == "source") datos(s.trim().substringBefore(' ').substringBefore(','), en) else null }
        e["style"]?.let { s -> if (s.contains("url(", true)) nuevos["style"] = estilo(s, en, 5) }
        return if (nuevos.isEmpty()) null else e.con(nuevos)
    }

    /** `data:` con el archivo, o null: no está en el proyecto (se apunta) o ya va dentro. */
    private fun datos(ref: String, en: String): String? {
        val n = busca(ref, en) ?: return null
        val b = lee(n)!!
        if (b.size > MAX_IMAGEN || gastado + b.size > MAX_IMAGENES) { faltan += n; return null }
        gastado += b.size
        return "data:${tipo(n)};base64,${Base64.getEncoder().encodeToString(b)}"
    }

    private fun texto(ref: String, en: String): Pair<String, String>? {
        val n = busca(ref, en) ?: return null
        val t = lee(n)?.let { Proyectos.comoTexto(it) }
        if (t == null) faltan += n
        return t?.let { n to it.replace("\r\n", "\n").removePrefix("\uFEFF") }
    }

    /** El archivo del proyecto al que se refiere [ref], escrito en [en]. */
    private fun busca(ref: String, en: String): String? {
        val r = ref.trim()
        if (r.isEmpty() || r.startsWith("#") || DENTRO.containsMatchIn(r)) return null
        val n = if (FUERA.containsMatchIn(r)) null else resuelve(r.substringBefore('#').substringBefore('?'), en)
        return n?.takeIf { lee(it) != null } ?: run { if (faltan.size < 50) faltan += r.take(MAX_NOMBRE); null }
    }

    private fun resuelve(ref: String, en: String): String? {
        val r = if ('%' in ref) runCatching { java.net.URLDecoder.decode(ref.replace("+", "%2B"), "UTF-8") }.getOrDefault(ref) else ref
        val partes = if (r.startsWith("/")) ArrayList() else ArrayList(en.split('/').dropLast(1))
        for (p in r.split('/')) when (p) { "", "." -> Unit; ".." -> if (partes.isEmpty()) return null else partes.removeAt(partes.size - 1); else -> partes += p }
        return partes.joinToString("/")
    }

    internal companion object {
        const val MAX_IMAGEN = 3 * 1024 * 1024
        const val MAX_IMAGENES = 6L * 1024 * 1024
        private const val MAX_NOMBRE = 160
        private val DENTRO = Regex("^(?:data|blob|about|javascript):", RegexOption.IGNORE_CASE)
        private val FUERA = Regex("^(?:[a-z][a-z0-9+.-]*:|//)", RegexOption.IGNORE_CASE)
        private val TRAE = Regex("(?:\\bimport|\\bfrom)\\s*\\(?\\s*[\"']([^\"'\\n]+)[\"']")
        private val URL = Regex("url\\(\\s*+(?:\"([^\"]*+)\"|'([^']*+)'|([^()\"']*+))\\s*+\\)", RegexOption.IGNORE_CASE)
        private val IMPORTA = Regex("@import\\s++(?:url\\(\\s*+[\"']?([^\"')]++)[\"']?\\s*+\\)|\"([^\"]++)\"|'([^']++)')([^;@]*+);", RegexOption.IGNORE_CASE)

        fun de(entrada: String, lee: (String) -> ByteArray?): Junta? {
            val html = lee(entrada)?.let { Proyectos.comoTexto(it) } ?: return null
            return Pagina(lee).junta(entrada, html.replace("\r\n", "\n").removePrefix("\uFEFF"))
        }

        /** La que se enseña al abrir: `index.html`, mejor la de más fuera; si no, cualquier otra. */
        fun entradas(nombres: Collection<String>): List<String> = nombres.filter { it.endsWith(".html", true) || it.endsWith(".htm", true) }
            .sortedWith(compareBy({ n -> !n.substringAfterLast('/').startsWith("index.", true) }, { n -> n.count { it == '/' } }, { it }))

        fun tipo(n: String) = when (n.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"; "svg" -> "image/svg+xml"; "avif" -> "image/avif"; "bmp" -> "image/bmp"; "ico" -> "image/x-icon"
            "woff2" -> "font/woff2"; "woff" -> "font/woff"; "ttf" -> "font/ttf"; "otf" -> "font/otf"
            "mp3" -> "audio/mpeg"; "ogg", "oga" -> "audio/ogg"; "wav" -> "audio/wav"; "m4a" -> "audio/mp4"; "mp4" -> "video/mp4"; "webm" -> "video/webm"
            else -> "application/octet-stream"
        }
    }

    /** Una etiqueta de HTML tal como está escrita, con sus atributos. */
    private class Etiqueta(val nombre: String, val cierra: Boolean, val fin: Int, private val crudo: String, private val atributos: List<Atributo>) {
        /** [de] a [a]: dónde está entero, contando desde el «<». */
        class Atributo(val nombre: String, val valor: String, val de: Int, val a: Int)

        operator fun get(n: String): String? = atributos.firstOrNull { it.nombre == n }?.valor
        fun tiene(n: String) = atributos.any { it.nombre == n }

        /** La misma, con otros valores; null quita el atributo. */
        fun con(nuevos: Map<String, String?>): String {
            val s = StringBuilder(); var i = 0
            for (a in atributos) if (a.nombre in nuevos) {
                s.append(crudo, i, a.de); i = a.a
                nuevos[a.nombre]?.let { s.append(a.nombre).append("=\"").append(it.replace("&", "&amp;").replace("\"", "&quot;")).append('"') }
            }
            return s.append(crudo, i, crudo.length).toString()
        }

        companion object {
            fun en(h: String, ini: Int): Etiqueta? {
                var i = ini + 1
                val cierra = h.getOrNull(i) == '/'
                if (cierra) i++
                if (h.getOrNull(i)?.let { it in 'a'..'z' || it in 'A'..'Z' } != true) return null
                val n0 = i
                while (i < h.length && !h[i].isWhitespace() && h[i] != '/' && h[i] != '>') i++
                val nombre = h.substring(n0, i).lowercase()
                val at = ArrayList<Atributo>()
                while (i < h.length && h[i] != '>') {
                    if (h[i].isWhitespace() || h[i] == '/') { i++; continue }
                    val a0 = i
                    i++
                    while (i < h.length && !h[i].isWhitespace() && h[i] != '/' && h[i] != '>' && h[i] != '=') i++
                    val an = h.substring(a0, i).lowercase()
                    var j = i
                    while (j < h.length && h[j].isWhitespace()) j++
                    var v = ""
                    if (h.getOrNull(j) == '=') {
                        i = j + 1
                        while (i < h.length && h[i].isWhitespace()) i++
                        val c = h.getOrNull(i)
                        if (c == '"' || c == '\'') {
                            val f = h.indexOf(c, i + 1); if (f < 0) return null
                            v = h.substring(i + 1, f); i = f + 1
                        } else { val v0 = i; while (i < h.length && !h[i].isWhitespace() && h[i] != '>') i++; v = h.substring(v0, i) }
                    }
                    at += Atributo(an, descifra(v), a0 - ini, i - ini)
                }
                if (i >= h.length) return null
                return Etiqueta(nombre, cierra, i + 1, h.substring(ini, i + 1), at)
            }

            private fun descifra(v: String) = if ('&' !in v) v else v.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        }
    }
}
