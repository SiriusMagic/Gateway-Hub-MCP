package com.zirakusa.gatewayhub.vista

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream

/**
 * Enseña una página que escribió el modelo sin dejar que salga nada del teléfono. Tres capas: el marco y la CSP de
 * [Documento], el programa que corre antes que la página, y un WebView que contesta vacío a todo lo que se le pida.
 *
 * Con JavaScript solo si el WebView sabe correr algo antes que la página en todos los marcos; si no, sin él, y avisa.
 */
class VistaAislada internal constructor(context: Context, private val sabe: (String) -> Boolean, private val antes: (WebView) -> Unit) : FrameLayout(context) {
    constructor(context: Context) : this(context, WebViewFeature::isFeatureSupported, { WebViewCompat.addDocumentStartJavaScript(it, Documento.ANTES, setOf("*")) })

    enum class Aviso { SIN_JS, CAIDA }
    var alAvisar: (Aviso) -> Unit = {}

    /** Un error de la página ([Fallos]) y su línea, contando desde la primera de la página; 0 si no se sabe. */
    var alFallar: (String, Int) -> Unit = { _, _ -> }
    internal var fallos = Fallos { _, _ -> }
        private set

    internal var web: WebView? = null
        private set
    private var vuelta = 0

    fun ensenar(html: String, conJs: Boolean) {
        val js = conJs && sabe(WebViewFeature.DOCUMENT_START_SCRIPT)
        quitar()
        val delante = Documento.lineasDelante(html, js)
        fallos = Fallos { que, linea -> alFallar(que, maxOf(0, linea - delante)) }
        val w = WebView(context).also { cerrar(it, js); web = it }
        addView(w, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        if (js) antes(w)
        val esta = ++vuelta
        sinSalida { if (esta == vuelta && web === w) { w.resumeTimers(); w.loadDataWithBaseURL(null, Documento.de(html, js), "text/html", "utf-8", null) } }
        if (conJs && !js) alAvisar(Aviso.SIN_JS)
    }

    /** La página se para y su memoria se suelta. */
    fun quitar() {
        vuelta++
        web?.let { web = null; removeView(it); it.stopLoading(); it.destroy() }
    }

    /** Fuera de la vista, la página no sigue trabajando. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        val w = web ?: return
        if (visibility == View.VISIBLE) { w.onResume(); w.resumeTimers() } else { w.onPause(); w.pauseTimers() }
    }

    /**
     * Todo lo que un WebView de Arka pidiera iría a un puerto de este teléfono en el que ninguna app puede escuchar
     * (el 1, reservado al sistema). Vale para todos los WebView de Arka, y Arka solo tiene este.
     */
    private fun sinSalida(luego: () -> Unit) {
        if (!sabe(WebViewFeature.PROXY_OVERRIDE)) return luego()
        val nada = ProxyConfig.Builder().addProxyRule("127.0.0.1:1").removeImplicitRules().build()
        runCatching { ProxyController.getInstance().setProxyOverride(nada, { post(it) }, luego) }.onFailure { luego() }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("SetJavaScriptEnabled")   // la página lo necesita para funcionar; lo que puede hacer está arriba
    private fun cerrar(w: WebView, js: Boolean) {
        w.settings.apply {
            javaScriptEnabled = js
            blockNetworkLoads = true
            cacheMode = WebSettings.LOAD_CACHE_ONLY
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            domStorageEnabled = false
            databaseEnabled = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
            safeBrowsingEnabled = false          // pregunta a Google; aquí no hay direcciones que mirar
            builtInZoomControls = true
            displayZoomControls = false
        }
        w.setBackgroundColor(0)
        w.setDownloadListener { _, _, _, _, _ -> }
        w.webViewClient = Cliente()
        w.webChromeClient = Ventana(fallos)
    }

    private inner class Cliente : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = respuesta(request.url)

        /** La página gastó toda la memoria o se cayó: sin esto se cerraría Arka. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (web === view) { quitar(); alAvisar(Aviso.CAIDA) } else view.destroy()
            return true
        }
    }

    internal companion object {
        const val MAX_FALLOS = 20
        const val MAX_LETRAS = 300

        /** Lo que ya está dentro de la página sigue; a lo demás, nada. */
        fun respuesta(url: Uri): WebResourceResponse? =
            if (url.scheme?.lowercase() in setOf("data", "blob", "about")) null
            else WebResourceResponse("text/plain", "utf-8", 403, "No", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    /**
     * Los errores de la página, para enseñarlos. Es lo que el WebView ya escribe en su consola cuando nadie lo recoge: la
     * página no recibe ningún objeto ni programa para hablar con Arka. Es texto de fuera: pocos, cortos y sin repetir.
     */
    internal class Fallos(private val dice: (String, Int) -> Unit) {
        private val vistos = HashSet<Pair<String, Int>>()
        fun oye(m: ConsoleMessage) {
            if (m.messageLevel() != ConsoleMessage.MessageLevel.ERROR || vistos.size >= MAX_FALLOS) return
            val que = m.message().orEmpty().take(MAX_LETRAS).replace(Regex("[\\p{Cntrl}\\p{Cf}\\s]+"), " ").trim()
            // De un programa hecho al vuelo, la línea no es de la página.
            val linea = if (m.sourceId().orEmpty().startsWith("about:")) m.lineNumber() else 0
            if (que.isNotEmpty() && vistos.add(que to linea)) dice(que, linea)
        }
    }

    /** Ni permisos, ni archivos, ni ventanas, ni diálogos. */
    internal class Ventana(private val fallos: Fallos) : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean { callback.onReceiveValue(null); return true }
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message) = false
        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }
        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }
        override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean { result.cancel(); return true }
        override fun onJsBeforeUnload(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.confirm(); return true }
        override fun onConsoleMessage(message: ConsoleMessage): Boolean { fallos.oye(message); return true }
    }
}
