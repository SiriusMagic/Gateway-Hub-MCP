package com.zirakusa.gatewayhub.codigo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaginaTest {
    private val f = HashMap<String, ByteArray>()
    private fun con(vararg a: Pair<String, String>) { f.clear(); a.forEach { (n, t) -> f[n] = t.toByteArray() } }
    private fun pagina(n: String = "index.html") = Pagina.de(n) { f[it] }!!
    /** De dónde dice el mapa que sale cada línea en la que está [que]. */
    private fun donde(j: Pagina.Junta, que: String): String { val l = j.html.split('\n').indexOfFirst { que in it } + 1; val t = j.mapa.last { it.desde <= l }; return "${t.archivo}:${t.linea + l - t.desde}" }

    @Test fun incrustaYSabeDeDondeSaleCadaLinea() {
        con("index.html" to "<!DOCTYPE html>\n<html><head>\n<link rel=\"stylesheet\" href=\"css/a.css?v=2\">\n</head>\n<body>\n<img src='img/f.png' alt=\"x > y\">\n<script src=\"./app.js\"></script>\n<p>fin\n</body></html>",
            "css/a.css" to "p{}\nb{background:url(../img/f.png)}\n", "img/f.png" to "PNG", "app.js" to "let a = 1;\nfalla();\n")
        val j = pagina()
        assertEquals("<!DOCTYPE html>\n<html><head>\n<style>p{}\nb{background:url(\"data:image/png;base64,UE5H\")}\n</style>\n</head>\n<body>\n<img src=\"data:image/png;base64,UE5H\" alt=\"x > y\">\n<script>let a = 1;\nfalla();\n</script>\n<p>fin\n</body></html>", j.html)
        assertTrue(j.faltan.isEmpty())
        assertEquals("app.js:2", donde(j, "falla()")); assertEquals("css/a.css:2", donde(j, "b{")); assertEquals("index.html:8", donde(j, "<p>fin")); assertEquals("index.html:1", donde(j, "DOCTYPE"))
    }

    @Test fun loDeFueraSeDiceYNoSeCarga() {
        con("sub/index.html" to "<link rel=stylesheet href=https://cdn.test/x.css><script src=\"//cdn.test/y.js\"></script><img src=\"no.png\"><img src=\"/raiz.png\"><img src=\"../../fuera.png\"><img src=\"data:image/png;base64,AA\">" +
            "<link rel=\"icon\" href=\"f.ico\"><link rel=preconnect href=https://p.test><a href=\"https://a.test\">a</a><script type=module>import {x} from './m.js'; import('./n.js')</script><style>@import \"https://f.test/f.css\"; i{background:url(http://i.test/i.png)}</style>", "raiz.png" to "R")
        val j = pagina("sub/index.html")
        assertEquals(listOf("https://cdn.test/x.css", "//cdn.test/y.js", "no.png", "../../fuera.png", "./m.js", "./n.js", "https://f.test/f.css", "http://i.test/i.png"), j.faltan)
        assertFalse(j.html.contains("cdn.test")); assertFalse(j.html.contains("i.test")); assertTrue(j.html.contains("data:image/png;base64,Ug==")); assertTrue(j.html.contains("<a href=\"https://a.test\">")); assertTrue(j.html.contains("src=\"data:image/png;base64,AA\""))
    }

    /** Dentro de la página, `defer` no espera: el programa va al final, donde ya está todo. */
    @Test fun losQueEsperanVanAlFinal() {
        con("index.html" to "<html><head><script defer src=a.js></script><script src=b.js></script><script type=\"module\" src=m.js></script></head><body><p id=p></p></body></html>", "a.js" to "A", "b.js" to "B", "m.js" to "M")
        assertEquals("<html><head><script>B</script><script type=\"module\">M</script></head><body><p id=p></p><script>A</script></body></html>", pagina().html)
        con("index.html" to "<script defer src=a.js></script><p>", "a.js" to "A"); assertEquals("<p><script>A</script>", pagina().html)
    }

    @Test fun unArchivoNoSeSaleDeSuEtiqueta() {
        con("index.html" to "<script src=a.js></script><link rel=stylesheet href=a.css>", "a.js" to "x='</script><b>'; y='</SCRIPT >'; z='<!--'", "a.css" to "a{content:'</style><b>'}")
        assertEquals("<script>x='<\\/script><b>'; y='<\\/SCRIPT >'; z='<\\!--'</script><style>a{content:'<\\/style><b>'}</style>", pagina().html)
    }

    @Test fun loQueNoEsUnaEtiquetaSeQuedaIgual() {
        for (h in listOf("<!-- <script src=a.js></script> --><p>", "<script>s='<img src=a.js>'</script>", "<textarea><img src=a.js></textarea>", "<title><link rel=stylesheet href=a.js></title>", "a < b <3 <", "<p title=\"<img src=a.js>\">", "<img src=\"sin cerrar", "<!-- sin cerrar <img src=a.js>", "<script>sin cerrar", "", "<img>", "<img src>", "<script src=></script>".replace(" src=", ""))) {
            con("index.html" to h, "a.js" to "A"); val j = pagina(); assertEquals(h, j.html); assertTrue(h, j.faltan.isEmpty())
        }
    }

    @Test fun estilosQueTraenOtros() {
        con("index.html" to "<link rel=stylesheet href=a.css media=print>", "a.css" to "@import url('css/b.css') screen;\n@import \"a.css\";\nx{}", "css/b.css" to "b{background:URL( 'b.png' )}", "css/b.png" to "B")
        val h = pagina().html
        assertTrue(h, h.startsWith("<style media=\"print\">@media screen{b{background:url(\"data:image/png;base64,Qg==\")}}\n"))   // y no da vueltas sin fin
        con("index.html" to "<p style=\"background:url(&quot;f.png&quot;)\"><img srcset=\"f.png 1x, g.png 2x\" src=f.png><img src=\"mi%20foto.png\"><svg><image xlink:href=f.png /></svg>", "f.png" to "F", "mi foto.png" to "M")
        assertEquals("<p style=\"background:url(&quot;data:image/png;base64,Rg==&quot;)\"><img  src=\"data:image/png;base64,Rg==\"><img src=\"data:image/png;base64,TQ==\"><svg><image xlink:href=\"data:image/png;base64,Rg==\" /></svg>", pagina().html)
    }

    @Test fun topesYNoTextos() {
        con("index.html" to "<img src=g.png><img src=a.png><img src=b.png><img src=c.png><script src=x.js></script>"); f["g.png"] = ByteArray(Pagina.MAX_IMAGEN + 1); for (n in listOf("a", "b", "c")) f["$n.png"] = ByteArray(Pagina.MAX_IMAGEN); f["x.js"] = byteArrayOf(0, 1)
        assertEquals(listOf("g.png", "c.png", "x.js"), pagina().faltan)
        assertNull(Pagina.de("no.html") { null }); assertNull(Pagina.de("x.js") { f[it] })
        assertEquals(listOf("index.html", "web/index.html", "a.html", "z/b.htm"), Pagina.entradas(listOf("z/b.htm", "a.html", "web/index.html", "c.css", "index.html")))
        con("index.html" to "\uFEFF<p>\r\n<b>"); assertEquals("<p>\n<b>", pagina().html)
    }

    /** Un archivo a medias o hecho a propósito no deja a Código esperando. */
    @Test(timeout = 20_000) fun loQueNoSeCierraNoTardaSinFin() {
        val k = 300_000
        for (s in listOf("<a ".repeat(k / 3), "<a b=\"".repeat(k / 6) + "\"", "<style>a{b:url(" + " ".repeat(k) + "x\n(</style>", "<style>" + "url(".repeat(k / 4) + "</style>",
            "<style>" + "@import 'a' ".repeat(k / 12) + "</style>", "<style>@import url(" + " ".repeat(k) + "</style>")) Pagina.de("i.html") { if (it == "i.html") s.toByteArray() else null }
    }
}
