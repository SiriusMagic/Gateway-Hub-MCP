package com.zirakusa.gatewayhub.vista

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentoTest {
    /** Lo que el navegador leería en el atributo. */
    private fun srcdoc(doc: String) = doc.substringAfter("srcdoc=\"").substringBefore("\"").replace("&quot;", "\"").replace("&amp;", "&")

    @Test fun laPaginaVaEnteraDentroDelMarco() {
        val html = "<p title=\"a&amp;b\">\"hola\" &quot; & </iframe></p><script>if (a && \"</b>\") x()</script>"
        for (js in listOf(true, false)) {
            val doc = Documento.de(html, js)
            assertEquals(Documento.dentro(html, js), srcdoc(doc))
            assertTrue(srcdoc(doc).endsWith(html))
            // Ninguna comilla de la página cierra el atributo: detrás solo queda el final del documento.
            assertTrue(doc.endsWith("\"></iframe></body></html>"))
            assertEquals("></iframe></body></html>", doc.substringAfter("srcdoc=\"").substringAfter("\""))
        }
    }

    @Test fun soloProgramasYSoloSiHacenFalta() {
        assertTrue(Documento.de("x", true).contains("<iframe sandbox=\"allow-scripts\" srcdoc="))
        assertTrue(Documento.de("x", false).contains("<iframe sandbox=\"\" srcdoc="))
        assertTrue(Documento.csp(false).contains("script-src 'none'")); assertFalse(Documento.dentro("x", false).contains("<script"))
        assertTrue(Documento.dentro("x", true).contains("<script>${Documento.ANTES}</script>"))
        assertFalse(Documento.ANTES.contains("</script", ignoreCase = true)); assertTrue(Documento.ANTES.contains("RTC"))
    }

    @Test fun laCspVaPrimeroEnLosDosYNoDejaSalidas() {
        for (js in listOf(true, false)) {
            val csp = Documento.csp(js)
            for (d in listOf("default-src", "connect-src", "form-action", "base-uri", "frame-src", "object-src")) assertTrue(d, csp.contains("$d 'none'"))
            assertFalse(csp.contains("http")); assertFalse(csp.contains("*")); assertFalse(csp.contains('"'))
            // Aunque la página traiga su cabecera dentro de un comentario.
            val raro = "<!-- <head> --><!doctype html><html><head><title>t</title></head><body>b</body></html>"
            for (d in listOf(Documento.de(raro, js), Documento.dentro(raro, js)))
                assertTrue(d.substringBefore("<title>").indexOf("content=\"$csp\"") in 1..160)
        }
    }

    @Test fun niEnlacesNiMarcosNiReglas() {
        val limpio = mapOf(
            "<link rel=preconnect href=//a>" to "<x-link rel=preconnect href=//a>", "<LINK/rel=x>" to "<x-LINK/rel=x>", "<link\nrel=x>" to "<x-link\nrel=x>",
            "<h:link xmlns:h='x'>" to "<h:x-link xmlns:h='x'>", "<iframe srcdoc='&lt;link>'></iframe>" to "<x-iframe srcdoc='&lt;link>'></iframe>",
            "<object data=x><embed src=x><base href=//a><frameset><frame src=x>" to "<x-object data=x><x-embed src=x><x-base href=//a><x-frameset><x-frame src=x>",
            "<script type=speculationrules>{}</script>" to "<script type=x-rules>{}</script>",
            "<script type='&#115;pecul&#X61;tion&#0114ules'>" to "<script type='x-rules'>", "<li&#110;k>" to "<x-link>",
        )
        for ((de, a) in limpio) assertEquals(a, Documento.limpia(de))
        for (igual in listOf("<link-card>", "<linked>", "<b>link</b>", "a < link", "&#60;link>", "&#9731; &#241;", "&#99999999999;", "<p>ñ 😀</p>")) assertEquals(igual, Documento.limpia(igual))
    }

    @Test fun unTrozoSueltoLlevaMargenYUnDocumentoNo() {
        assertTrue(Documento.dentro("<p>x</p>", false).contains("padding:12px"))
        for (d in listOf("<!DOCTYPE html><p>", " \n<html lang=es>", "<HTML>")) assertFalse(d, Documento.dentro(d, false).contains("padding:12px"))
        assertFalse(Documento.dentro("", true).isEmpty())
    }
}
