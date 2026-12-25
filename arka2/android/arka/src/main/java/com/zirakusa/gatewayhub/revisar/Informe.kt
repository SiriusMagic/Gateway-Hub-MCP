package com.zirakusa.gatewayhub.revisar

import com.zirakusa.gatewayhub.Idioma.t
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Lo que Android dice de la misma app. */
internal class SegunAndroid(
    /** Android la entiende. */
    val entiende: Boolean,
    /** Android comprobó la firma y la da por buena. Null: no se le preguntó. */
    val firmaBuena: Boolean?,
    /** Ya está instalada en este teléfono, y con qué versión. */
    val instalada: String? = null,
    /** La que está instalada la firmó la misma persona. Null: no se sabe. */
    val mismaFirma: Boolean? = null,
    /** Quién la instaló (solo las instaladas). */
    val origen: String = "",
    /** Permisos que ya tiene concedidos (solo las instaladas). */
    val concedidos: Set<String> = emptySet(),
    /** Ahora mismo está activa como accesibilidad, avisos, administradora o teclado. */
    val activa: List<String> = emptyList(),
)

/** De [Revision] a la pantalla, a un texto para compartir y a lo poco que ve el modelo. */
internal class Informe(val r: Revision, val android: SegunAndroid, val archivo: String, val bytes: Long, val sha256: String, sdk: Int) {
    private val m = r.manifiesto
    val poderes = Poderes.de(r.permisos.values, r.componentes.values, sdk)
    val senales = Poderes.senales(poderes)
    private val abiertos = r.componentes.values.filter { it.abierto && !it.apagado }
    private val sinPermiso = abiertos.filter { it.permiso == null }
    /** La app tiene un icono para abrirla. Con otras partes sin leer no se sabe. */
    private val conIcono = r.componentes.values.any { it.tipo == Manifiesto.Tipo.ACTIVIDAD && "android.intent.action.MAIN" in it.acciones && ("android.intent.category.LAUNCHER" in it.categorias || "android.intent.category.LEANBACK_LAUNCHER" in it.categorias || "android.intent.category.INFO" in it.categorias) }

    /** Lo raro o que conviene saber, en frases de Arka. */
    val notas: List<String> = buildList {
        if (m != null && !conIcono && Revision.Falta.MANIFIESTO !in r.faltan) add(t("No pone un icono para abrirla: puede ser un complemento, o una app que no quiere que la veas.", "It has no icon to open it: it may be an add-on, or an app that doesn’t want to be seen."))
        if (r.dentro.isNotEmpty()) add(t("Lleva dentro ${r.dentro.size} app(s) más en archivos APK.", "It carries ${r.dentro.size} more app(s) inside, as APK files."))
        if (r.firma?.certificados?.any { it.dePruebas } == true) add(t("Está firmada con una clave de pruebas, de las que crean las herramientas al programar. Una app de tienda no suele llevarla.", "It is signed with a debug key, the kind that programming tools create. Store apps don’t usually have one."))
        if (r.firma != null && r.firma!!.esquemas.isEmpty()) add(t("No tiene firma: Android no la instalaría.", "It has no signature: Android would not install it."))
        else if (android.firmaBuena == false) add(t("Android no da por buena su firma: puede estar dañada o cambiada.", "Android does not accept its signature: it may be damaged or altered."))
        if (android.mismaFirma == false) add(t("La que tienes instalada con el mismo nombre de paquete la firmó otra persona.", "The one you have installed under the same package name was signed by someone else."))
        if (m?.depurable == true) add(t("Está en modo de pruebas (debuggable): se puede mirar por dentro con una computadora.", "It is in debug mode (debuggable): it can be inspected with a computer."))
        if (m?.claro == true) add(t("Permite conexiones sin cifrar (http).", "It allows unencrypted connections (http)."))
        if (m != null && m.sdkDestino in 1..22) add(t("Está hecha para un Android muy viejo: al instalarla se le conceden sus permisos sin preguntarte. Los Android nuevos no dejan instalarla.", "It targets a very old Android: its permissions are granted on install without asking you. New Android versions won’t install it."))
        if (sinPermiso.size > 1) add(t("${sinPermiso.size} de sus partes están abiertas a otras apps sin pedir permiso. A veces es lo normal; están en el detalle.", "${sinPermiso.size} of its parts are open to other apps without asking for a permission. Sometimes that is normal; see the details."))
        if (r.rastro.claves.isNotEmpty()) add(t("Parece haber claves escritas dentro (${r.rastro.claves.entries.joinToString { "${it.key}: ${it.value}" }}). No se enseñan; las de Google suelen ser normales.", "There seem to be keys written inside (${r.rastro.claves.entries.joinToString { "${it.key}: ${it.value}" }}). They are not shown; Google ones are usually normal."))
        if (r.ajenas.isNotEmpty()) add(t("El paquete trae APK de otra app distinta.", "The bundle carries APKs from a different app."))
        if (r.rarezas.isNotEmpty()) add(t("El archivo está hecho de una forma rara, que a veces se usa para que no se pueda revisar.", "The file is built in an odd way that is sometimes used to prevent inspection."))
        if (!android.entiende && Revision.Falta.ARCHIVO !in r.faltan) add(t("Android no entiende este archivo: no se podría instalar así.", "Android doesn’t understand this file: it could not be installed as it is."))
    }

    val faltas: List<String> = r.faltan.map { when (it) {
        Revision.Falta.ARCHIVO -> if (r.archivos.isEmpty()) t("Esto no es una app, o el archivo está roto.", "This is not an app, or the file is broken.") else t("La lista de archivos no está entera.", "The list of files is not complete.")
        Revision.Falta.MANIFIESTO -> if (m == null) t("No se pudo leer qué permisos pide.", "The permissions it asks for could not be read.") else t("Lo que declara la app se leyó solo en parte: puede poder más cosas.", "What the app declares was read only in part: it may be able to do more.")
        Revision.Falta.NOMBRE -> t("No se pudo leer su nombre.", "Its name could not be read.")
        Revision.Falta.FIRMA -> t("No se pudo leer su firma.", "Its signature could not be read.")
        Revision.Falta.CLASES -> t("La lista de clases no está entera.", "The list of classes is not complete.")
        Revision.Falta.DIRECCIONES -> t("Las direcciones web no están todas: parte no se pudo leer.", "Not all web addresses are listed: some parts could not be read.")
        Revision.Falta.PARTES -> t("Alguna de sus partes no se pudo leer.", "Some of its parts could not be read.")
    } }

    /** Siempre se enseña, haya señales o no. */
    val limite: String get() = t("Esto es lo que la app puede pedir, no lo que hace. Que no haya señales no quiere decir que sea segura.", "This is what the app may ask for, not what it does. No warnings does not mean it is safe.")

    private fun tipo(c: Manifiesto.Componente) = when (c.tipo) { Manifiesto.Tipo.ACTIVIDAD -> t("pantalla", "screen"); Manifiesto.Tipo.SERVICIO -> t("servicio", "service"); Manifiesto.Tipo.RECEPTOR -> t("receptor", "receiver"); Manifiesto.Tipo.PROVEEDOR -> t("proveedor", "provider") }

    fun json(): JSONObject = JSONObject().put("archivo", archivo).put("bytes", bytes).put("sha256", sha256).put("nombre", r.nombre)
        .put("paquete", m?.paquete.orEmpty()).put("version", m?.version.orEmpty()).put("codigo", m?.codigo ?: 0).put("sdkMinimo", m?.sdkMinimo ?: 0).put("sdkDestino", m?.sdkDestino ?: 0)
        .put("poderes", poderes.lista { JSONObject().put("id", it.id).put("peso", it.peso.name).put("frase", it.frase).put("pruebas", JSONArray(it.pruebas)).put("concedido", it.pruebas.any(android.concedidos::contains)) })
        .put("senales", senales.lista { JSONObject().put("id", it.id).put("frase", it.frase) })
        .put("notas", JSONArray(notas)).put("faltas", JSONArray(faltas)).put("limite", limite)
        .put("activa", JSONArray(android.activa)).put("instalada", android.instalada ?: "").put("mismaFirma", android.mismaFirma ?: JSONObject.NULL).put("origen", android.origen)
        .put("firma", JSONObject().put("esquemas", JSONArray(r.firma?.esquemas ?: emptyList<String>())).put("buena", android.firmaBuena ?: JSONObject.NULL)
            .put("certificados", (r.firma?.certificados ?: emptyList()).lista { JSONObject().put("huella", it.huella).put("dueno", it.dueno).put("pruebas", it.dePruebas) }))
        .put("banderas", JSONObject().put("depurable", m?.depurable == true).put("soloPruebas", m?.soloPruebas == true).put("claro", m?.claro ?: JSONObject.NULL).put("copia", m?.copia == true).put("redPropia", m?.redPropia == true))
        .put("permisos", r.permisos.values.take(500).lista { JSONObject().put("nombre", it.nombre).put("hasta", it.hasta ?: 0).put("concedido", it.nombre in android.concedidos) })
        .put("cuantosPermisos", r.permisos.size)
        .put("componentes", r.componentes.values.sortedByDescending { (if (it.abierto) 2 else 0) + if (it.abierto && it.permiso == null) 1 else 0 }.take(500)
            .lista { JSONObject().put("tipo", tipo(it)).put("nombre", it.nombre).put("abierto", it.abierto).put("permiso", it.permiso ?: "").put("apagado", it.apagado) })
        .put("cuantosComponentes", r.componentes.size).put("abiertos", abiertos.size)
        .put("bibliotecas", r.bibliotecas.groupBy({ it.second }, { it.first }).entries.take(300).toList().lista { JSONObject().put("nombre", it.key).put("abis", JSONArray(it.value.distinct())) })
        .put("abis", JSONArray(r.abis.take(20))).put("partes", JSONArray(r.partes)).put("dentro", JSONArray(r.dentro))
        .put("archivos", r.archivos.size).put("clases", r.cuantasClases).put("direcciones", r.rastro.direcciones.size)

    /** Un trozo de una de las tres listas largas. */
    fun busca(lista: String, texto: String, desde: Int): JSONObject {
        val q = texto.trim().take(100)
        val todo: Sequence<Pair<String, Long>> = when (lista) {
            "archivos" -> porTamano.asSequence().map { it.nombre to it.bytes }
            "clases" -> r.clases.asSequence().map { it to -1L }
            "direcciones" -> r.rastro.direcciones.asSequence().map { it to -1L }
            else -> emptySequence()
        }
        val hallados = todo.filter { q.isEmpty() || it.first.contains(q, ignoreCase = true) }
        val pagina = ArrayList<Pair<String, Long>>(); var n = 0
        for (x in hallados) { if (n >= desde && pagina.size < PAGINA) pagina += x; n++ }
        return JSONObject().put("total", n).put("filas", pagina.lista { JSONObject().put("t", it.first).put("bytes", it.second) })
    }
    private val porTamano by lazy { r.archivos.sortedByDescending { it.bytes } }

    fun texto(): String = buildString {
        fun parte(titulo: String, filas: List<String>) { if (filas.isEmpty()) return; append("\n## ").append(titulo).append('\n'); filas.forEach { append("- ").append(it).append('\n') } }
        fun corta(l: List<String>, n: Int) = if (l.size <= n) l else l.take(n) + t("… y ${l.size - n} más", "… and ${l.size - n} more")
        append("# ").append(r.nombre.ifEmpty { m?.paquete.orEmpty().ifEmpty { archivo } }).append('\n')
        append(t("Revisión hecha por Arka en el teléfono, sin abrir la app.", "Made by Arka on the phone, without opening the app.")).append('\n').append(limite).append('\n')
        for (p in Poderes.Peso.entries) parte(when (p) { Poderes.Peso.CONTROL -> t("Puede mandar en el teléfono o ver lo de otras apps", "It can control the phone or see other apps"); Poderes.Peso.DELICADO -> t("Puede usar cosas delicadas", "It can use sensitive things"); Poderes.Peso.NORMAL -> t("También puede", "It can also") },
            poderes.filter { it.peso == p }.map { "${it.frase} [${it.pruebas.joinToString { x -> x.removePrefix("android.permission.") }}]" })
        parte(t("Juntas, dan que pensar", "Together, worth a thought"), senales.map { it.frase })
        parte(t("Conviene saber", "Good to know"), notas)
        parte(t("Está activa ahora como", "Active right now as"), android.activa)
        parte(t("No se pudo leer todo", "Not everything could be read"), faltas)
        parte(t("Ficha", "Facts"), listOfNotNull(t("Archivo: ", "File: ") + "$archivo (${tamano(bytes)})", m?.let { t("Paquete: ", "Package: ") + it.paquete }, m?.let { t("Versión: ", "Version: ") + "${it.version} (${it.codigo})" },
            m?.let { t("Android: desde API ${it.sdkMinimo}, hecha para API ${it.sdkDestino}", "Android: from API ${it.sdkMinimo}, targets API ${it.sdkDestino}") }, "SHA-256: $sha256",
            r.firma?.let { t("Firma: ", "Signature: ") + it.esquemas.joinToString().ifEmpty { t("ninguna", "none") } + when (android.firmaBuena) { true -> t(", comprobada por Android", ", checked by Android"); false -> t(", Android no la da por buena", ", not accepted by Android"); null -> "" } },
            android.instalada?.let { t("Instalada aquí: $it", "Installed here: $it") + when (android.mismaFirma) { true -> t(", misma firma", ", same signature"); false -> t(", OTRA firma", ", DIFFERENT signature"); null -> "" } },
            android.origen.takeIf { it.isNotEmpty() }?.let { t("La instaló: ", "Installed by: ") + it },
            r.abis.takeIf { it.isNotEmpty() }?.let { "ABI: " + it.take(20).joinToString() }) + r.firma?.certificados.orEmpty().map { t("Huella de la firma: ", "Signature fingerprint: ") + it.huella + (if (it.dueno.isEmpty()) "" else t(" (dice ser ", " (claims to be ") + it.dueno + ")") })
        parte(t("Permisos (${r.permisos.size})", "Permissions (${r.permisos.size})"), corta(r.permisos.values.map { it.nombre + if (it.hasta == null) "" else t(" (hasta API ${it.hasta})", " (up to API ${it.hasta})") }, 200))
        parte(t("Abierto a otras apps (${abiertos.size})", "Open to other apps (${abiertos.size})"), corta(abiertos.map { "${tipo(it)} ${it.nombre}" + if (it.permiso == null) "" else t(" (pide ", " (requires ") + it.permiso + ")" }, 100))
        parte(t("Direcciones web escritas dentro (${r.rastro.direcciones.size})", "Web addresses written inside (${r.rastro.direcciones.size})"), corta(r.rastro.direcciones.toList(), 200))
        parte(t("Contenido", "Contents"), listOf(t("Archivos: ${r.archivos.size}", "Files: ${r.archivos.size}"), t("Clases: ${r.cuantasClases}", "Classes: ${r.cuantasClases}"), t("Bibliotecas nativas: ${r.bibliotecas.size}", "Native libraries: ${r.bibliotecas.size}")))
    }

    /**
     * Lo que ve el modelo del teléfono: frases de Arka, permisos que Arka conoce y números. Nada que haya escrito quien hizo
     * la app (ni su nombre, ni direcciones, ni clases): podría ser una orden disfrazada.
     */
    fun paraElModelo(): String = buildString {
        for (p in poderes) append("- ").append(p.frase).append(p.pruebas.filter { it in Poderes.conocidos }.takeIf { it.isNotEmpty() }?.joinToString(prefix = " [", postfix = "]") { it.substringAfterLast('.') }.orEmpty()).append('\n')
        if (poderes.isEmpty()) append(t("- No declara ningún permiso ni función que Arka conozca.\n", "- It declares no permission or feature that Arka knows.\n"))
        senales.forEach { append("- ").append(it.frase).append('\n') }
        notas.forEach { append("- ").append(it).append('\n') }
        android.activa.forEach { append("- ").append(t("Está activa ahora como: ", "Active right now as: ")).append(it).append('\n') }
        faltas.forEach { append("- ").append(it).append('\n') }
        append("- ").append(t("Pide ${r.permisos.size} permisos, tiene ${abiertos.size} partes abiertas a otras apps, ${r.cuantasClases} clases y ${r.rastro.direcciones.size} direcciones web escritas dentro.",
            "It asks for ${r.permisos.size} permissions, has ${abiertos.size} parts open to other apps, ${r.cuantasClases} classes and ${r.rastro.direcciones.size} web addresses written inside.")).append('\n')
        m?.let { append("- ").append(t("Hecha para Android API ${it.sdkDestino}.", "Targets Android API ${it.sdkDestino}.")).append('\n') }
        append("- ").append(limite)
    }

    companion object {
        const val PAGINA = 100
        fun tamano(b: Long): String = when { b >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", b / 1073741824.0); b >= 1 shl 20 -> String.format(Locale.ROOT, "%.1f MB", b / 1048576.0); b >= 1024 -> "${b / 1024} KB"; else -> "$b B" }
        private fun <T> List<T>.lista(hacer: (T) -> JSONObject) = JSONArray().also { a -> forEach { a.put(hacer(it)) } }
    }
}
