package com.zirakusa.gatewayhub.vista

/**
 * El documento que enseña [VistaAislada]: la página, tal como la escribió el modelo, dentro de un marco sin origen,
 * formularios, ventanas ni navegación. Sin Android, para probarlo entero.
 */
internal object Documento {
    /** Corre antes que la página en cada marco (`addDocumentStartJavaScript`) y otra vez al principio del de dentro. */
    val ANTES: String by lazy { Documento::class.java.getResourceAsStream("/com/zirakusa/gatewayhub/vista/antes.js")!!.use { it.readBytes().toString(Charsets.UTF_8) } }

    /** El marco de dentro hereda la de fuera; va en los dos para no depender de ello. */
    fun csp(conJs: Boolean) = "default-src 'none'; " +
        (if (conJs) "script-src 'unsafe-inline' 'unsafe-eval' blob:; worker-src blob:; require-trusted-types-for 'script'; trusted-types default; " else "script-src 'none'; ") +
        "style-src 'unsafe-inline'; img-src data: blob:; font-src data:; media-src data: blob:; " +
        "connect-src 'none'; form-action 'none'; base-uri 'none'; frame-src 'none'; object-src 'none'"

    private fun cabeza(conJs: Boolean) = "<meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"${csp(conJs)}\">" +
        "<meta http-equiv=\"x-dns-prefetch-control\" content=\"off\"><meta name=\"referrer\" content=\"no-referrer\">"

    fun de(html: String, conJs: Boolean): String = "<!DOCTYPE html><html><head>${cabeza(conJs)}" +
        "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>html,body{margin:0;height:100%;overflow:hidden}iframe{display:block;width:100%;height:100%;border:0}</style></head>" +
        "<body><iframe sandbox=\"${if (conJs) "allow-scripts" else ""}\" srcdoc=\"${atributo(dentro(html, conJs))}\"></iframe></body></html>"

    /** Lo nuestro va lo primero, delante de lo que traiga la página: un `<head>` dentro de un comentario no lo esconde. */
    fun dentro(html: String, conJs: Boolean): String = delante(html, conJs) + limpia(html)

    private fun delante(html: String, conJs: Boolean) = "<!DOCTYPE html>${cabeza(conJs)}" +
        (if (conJs) "<script>$ANTES</script>" else "") + AJUSTE + (if (ENTERO.containsMatchIn(html)) "" else SUELTO)

    /** Las líneas nuestras que van antes de la primera de la página: lo que hay que restar a la de un error. */
    fun lineasDelante(html: String, conJs: Boolean) = delante(html, conJs).count { it == '\n' }

    /**
     * Ni enlaces de cabecera ni marcos: una `<link>` puede preguntar por un nombre de internet sin que la CSP lo impida, y
     * de fuera no se carga nada de todos modos. Quedan como etiquetas que no hacen nada.
     */
    fun limpia(html: String): String = html
        .replace(LETRA) { m ->                                  // type="&#115;peculationrules": la letra, tal cual
            val n = m.groupValues[1].toIntOrNull(16) ?: m.groupValues[2].toIntOrNull()
            if (n != null && (n in 65..90 || n in 97..122)) n.toChar().toString() else m.value
        }
        .replace(NO, "<$1x-$2").replace(REGLAS, "x-rules")

    /** Para un atributo entre comillas dobles. */
    fun atributo(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;")

    private val NO = Regex("<((?:[^\\s/>:]+:)?)(link|base|iframe|frame|frameset|object|embed|portal|fencedframe)(?=[\\s/>]|$)", RegexOption.IGNORE_CASE)
    private val LETRA = Regex("&#(?:x([0-9a-f]+)|([0-9]+));?", RegexOption.IGNORE_CASE)
    private val REGLAS = Regex("speculationrules", RegexOption.IGNORE_CASE)
    private val ENTERO = Regex("^\\s*(?:<!doctype\\s|<html[\\s>])", RegexOption.IGNORE_CASE)

    /** Páginas pensadas para un ordenador, en un sitio estrecho. */
    private const val AJUSTE = "<style>html,body{height:auto!important;min-height:100%!important}body>*{max-width:100vw;box-sizing:border-box}" +
        "img,video,svg,canvas{max-width:100%;height:auto}table,pre,code{max-width:100%;overflow-x:auto}</style>"
    /** Un trozo suelto, sin documento: letra y margen. */
    private const val SUELTO = "<style>html,body{margin:0;padding:12px;font-family:Roboto,sans-serif}" +
        "@media(prefers-color-scheme:dark){html,body{background:#1c1c1e;color:#f5f5f7}a{color:#4ea3ff}}</style>"
}
