package com.zirakusa.gatewayhub.vista

import android.net.Uri
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewFeature
import com.zirakusa.gatewayhub.vista.VistaAislada.Aviso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class VistaAisladaTest {
    private val antes = mutableListOf<WebView>()
    private val avisos = mutableListOf<Aviso>()
    private fun vista(vararg sabe: String) = VistaAislada(RuntimeEnvironment.getApplication(), { it in sabe }, { antes += it }).also { it.alAvisar = { a -> avisos += a } }
    private val moderna get() = vista(WebViewFeature.DOCUMENT_START_SCRIPT)
    private fun VistaAislada.doc() = shadowOf(web!!).lastLoadDataWithBaseURL
    private fun pide(url: String) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "POST"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun conProgramas() {
        val v = moderna; v.ensenar("<p>1</p>", conJs = true)
        assertTrue(v.web!!.settings.javaScriptEnabled); assertEquals(listOf(v.web), antes); assertTrue(avisos.isEmpty())
        assertEquals(Documento.de("<p>1</p>", true), v.doc().data); assertNull(v.doc().baseUrl); assertEquals("text/html", v.doc().mimeType)
    }

    @Test fun unWebViewAntiguoLaEnsenaSinProgramasYLoDice() {
        val v = vista(); v.ensenar("<p>1</p>", conJs = true)
        assertFalse(v.web!!.settings.javaScriptEnabled); assertTrue(antes.isEmpty()); assertEquals(listOf(Aviso.SIN_JS), avisos)
        assertEquals(Documento.de("<p>1</p>", false), v.doc().data)
        avisos.clear(); v.ensenar("<p>2</p>", conJs = false); assertTrue(avisos.isEmpty())
    }

    @Test fun losAjustes() {
        for (js in listOf(true, false)) {
            val v = moderna; v.ensenar("x", js)
            v.web!!.settings.apply {
                assertEquals(js, javaScriptEnabled); assertTrue(blockNetworkLoads); assertEquals(WebSettings.LOAD_CACHE_ONLY, cacheMode)
                assertFalse(allowFileAccess); assertFalse(allowContentAccess); assertFalse(allowFileAccessFromFileURLs); assertFalse(allowUniversalAccessFromFileURLs)
                assertFalse(domStorageEnabled); assertFalse(databaseEnabled); assertFalse(supportMultipleWindows()); assertFalse(javaScriptCanOpenWindowsAutomatically)
                assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, mixedContentMode); assertTrue(mediaPlaybackRequiresUserGesture); assertFalse(safeBrowsingEnabled)
            }
        }
    }

    @Test fun nadaSeAbreNiSeCarga() {
        val v = moderna; v.ensenar("x", true); val c = shadowOf(v.web!!).webViewClient
        for (u in listOf("https://a.test/", "http://127.0.0.1:1", "intent://x", "tel:1", "file:///etc/hosts", "content://com.zirakusa.notas.x", "javascript:1", "about:blank")) assertTrue(u, c.shouldOverrideUrlLoading(v.web!!, pide(u)))
        for (u in listOf("https://a.test/x?d=1", "HTTP://a.test", "ws://a.test", "file:///data/x", "content://x/y", "ftp://a", "raro:x")) {
            val r = c.shouldInterceptRequest(v.web!!, pide(u))
            assertNotNull(u, r); assertEquals(403, r!!.statusCode); assertEquals(0, r.data.available())
        }
        for (u in listOf("data:image/png;base64,AA==", "blob:null/1", "about:srcdoc")) assertNull(u, c.shouldInterceptRequest(v.web!!, pide(u)))
    }

    @Test fun niPermisosNiArchivosNiVentanas() {
        val v = moderna; v.ensenar("x", true); val c: WebChromeClient = shadowOf(v.web!!).webChromeClient!!
        var no = 0
        c.onPermissionRequest(object : PermissionRequest() {
            override fun getOrigin(): Uri = Uri.EMPTY
            override fun getResources() = arrayOf(RESOURCE_AUDIO_CAPTURE, RESOURCE_VIDEO_CAPTURE)
            override fun grant(resources: Array<String>) = throw AssertionError()
            override fun deny() { no++ }
        })
        assertEquals(1, no)
        c.onGeolocationPermissionsShowPrompt("null", GeolocationPermissions.Callback { _, si, siempre -> assertFalse(si); assertFalse(siempre); no++ })
        assertEquals(2, no)
        assertTrue(c.onShowFileChooser(v.web!!, ValueCallback { assertNull(it); no++ }, object : WebChromeClient.FileChooserParams() {
            override fun getMode() = 0
            override fun getAcceptTypes() = emptyArray<String>()
            override fun isCaptureEnabled() = false
            override fun getTitle() = null
            override fun getFilenameHint() = null
            override fun createIntent() = throw AssertionError()
        }))
        assertEquals(3, no)
        assertFalse(c.onCreateWindow(v.web!!, false, true, android.os.Message()))
    }

    @Test fun seParaAlSalirYSiSeCaeArkaSigue() {
        val v = moderna; v.ensenar("1", true); val uno = v.web!!
        v.dispatchWindowVisibilityChanged(View.GONE); assertTrue(shadowOf(uno).wasOnPauseCalled())
        v.dispatchWindowVisibilityChanged(View.VISIBLE); assertTrue(shadowOf(uno).wasOnResumeCalled())
        v.ensenar("2", true); assertTrue(shadowOf(uno).wasDestroyCalled()); assertEquals(1, v.childCount)
        val dos = v.web!!; assertSame(dos, v.getChildAt(0))
        val fin = object : RenderProcessGoneDetail() { override fun didCrash() = false; override fun rendererPriorityAtExit() = 0 }
        assertTrue(shadowOf(dos).webViewClient.onRenderProcessGone(dos, fin))
        assertNull(v.web); assertEquals(0, v.childCount); assertEquals(listOf(Aviso.CAIDA), avisos)
        v.quitar(); v.quitar()
    }

    /** Los errores salen por la consola del WebView: la página no recibe nada para hablar con Arka. */
    @Test fun losErroresDeLaPagina() {
        val v = moderna; val oidos = mutableListOf<Pair<String, Int>>(); v.alFallar = { q, l -> oidos += q to l }
        val html = "<!DOCTYPE html>\n<script>x()</script>"
        v.ensenar(html, true); val c = shadowOf(v.web!!).webChromeClient!!
        val linea = v.doc().data!!.substringAfter("srcdoc=\"").lines().indexOfFirst { "x()" in it } + 1
        fun dice(q: String, l: Int, de: String = "about:srcdoc", n: ConsoleMessage.MessageLevel = ConsoleMessage.MessageLevel.ERROR) = assertTrue(c.onConsoleMessage(ConsoleMessage(q, de, l, n)))
        dice("Uncaught ReferenceError: x is not defined", linea); dice("Uncaught ReferenceError: x is not defined", linea)
        dice("hola", 1, n = ConsoleMessage.MessageLevel.LOG); dice("ojo", 1, n = ConsoleMessage.MessageLevel.WARNING); dice("  \n", 1)
        dice("al vuelo", 7, de = "blob:null/1"); dice("nuestro", 1); dice("largo\n\u202e" + "a".repeat(9999), linea)
        assertEquals(listOf("Uncaught ReferenceError: x is not defined" to 2, "al vuelo" to 0, "nuestro" to 0, "largo " + "a".repeat(293) to 2), oidos)
        repeat(500) { dice("e$it", 1) }; assertEquals(VistaAislada.MAX_FALLOS, oidos.size)
        v.ensenar(html, true); shadowOf(v.web!!).webChromeClient!!.onConsoleMessage(ConsoleMessage("otra", "about:srcdoc", linea, ConsoleMessage.MessageLevel.ERROR))
        assertEquals("otra" to 2, oidos.last())
        assertTrue(antes.all { shadowOf(it).getJavascriptInterface("arka") == null })
    }
}
