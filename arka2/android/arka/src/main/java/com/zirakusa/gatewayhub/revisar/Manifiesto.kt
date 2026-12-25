package com.zirakusa.gatewayhub.revisar

/** Lo que una app declara de sí misma en AndroidManifest.xml. */
internal class Manifiesto {
    enum class Tipo { ACTIVIDAD, SERVICIO, RECEPTOR, PROVEEDOR }
    class Permiso(val nombre: String, val hasta: Int?)
    class Componente(val tipo: Tipo, val nombre: String, val permiso: String?, val abierto: Boolean, val acciones: List<String>, val categorias: List<String>, val primerPlano: Int, val apagado: Boolean)

    var paquete = ""
    var parte: String? = null
    var version = ""; var codigo = 0L
    var sdkMinimo = 1; var sdkDestino = 0
    var nombre: Valor? = null
    var depurable = false; var soloPruebas = false
    var claro: Boolean? = null; var copia = true; var redPropia = false
    var usuarioComun: String? = null
    val permisos = ArrayList<Permiso>()
    val componentes = ArrayList<Componente>()
    /** Se dejó de entender antes del final. */
    var cortado = false

    companion object {
        private const val NOMBRE = 0x01010003; private const val ETIQUETA = 0x01010001; private const val PERMISO = 0x01010006
        private const val ENCENDIDO = 0x0101000e; private const val DEPURABLE = 0x0101000f; private const val EXPORTADO = 0x01010010
        private const val USUARIO = 0x0101000b; private const val VERSION = 0x0101021c; private const val CODIGO = 0x0101021b; private const val CODIGO_ALTO = 0x01010576
        private const val MINIMO = 0x0101020c; private const val DESTINO = 0x01010270; private const val HASTA = 0x01010271
        private const val PRUEBAS = 0x01010272; private const val COPIA = 0x01010280; private const val CLARO = 0x010104ec; private const val RED = 0x01010527
        private const val PRIMER_PLANO = 0x01010599
        /** Más de esto no lo declara ninguna app de verdad. */
        const val MAX_PERMISOS = 2_000; const val MAX_COMPONENTES = 10_000
        /** De lo que dicen los filtros, solo esto hace falta. */
        private val INTERESAN = setOf("android.intent.action.MAIN", "android.intent.category.LAUNCHER", "android.intent.category.LEANBACK_LAUNCHER", "android.intent.category.INFO", "android.intent.category.HOME",
            "android.intent.action.BOOT_COMPLETED", "android.intent.action.LOCKED_BOOT_COMPLETED", "android.accessibilityservice.AccessibilityService", "android.app.action.DEVICE_ADMIN_ENABLED",
            "android.service.notification.NotificationListenerService")

        private class Abierto(val tipo: Tipo, val e: Axml.Etiqueta) { val acciones = LinkedHashSet<String>(); val categorias = LinkedHashSet<String>(); var filtros = 0 }

        fun de(xml: ByteArray, g: Gasto, recursos: Recursos?): Manifiesto {
            val m = Manifiesto()
            val camino = ArrayList<String>()
            var ahora: Abierto? = null
            fun texto(v: Valor?): String? = v?.texto ?: v?.let { if (it.referencia) recursos?.texto(it) else null }
            fun num(v: Valor?): Int? = v?.let { if (it.referencia) recursos?.resuelve(it) else it }?.takeIf { it.tipo in 0x10..0x1f }?.dato
            fun si(v: Valor?): Boolean? = num(v)?.let { it != 0 } ?: texto(v)?.lowercase()?.let { it == "true" || it == "1" }
            fun entera(n: String): String = limpio(when { n.startsWith(".") -> m.paquete + n; '.' !in n && n.isNotEmpty() -> m.paquete + "." + n; else -> n }, 300)

            fun abre(e: Axml.Etiqueta) {
                val donde = camino.joinToString("/")
                when {
                    donde.isEmpty() && e.nombre == "manifest" -> {
                        m.paquete = limpio(e.suelto("package")?.texto, 255); m.parte = e.suelto("split")?.texto?.takeIf { it.isNotEmpty() }?.let { limpio(it) }
                        m.version = limpio(texto(e[VERSION]) ?: num(e[VERSION])?.toString(), 80)
                        m.codigo = (num(e[CODIGO]) ?: 0).toLong() and 0xffffffffL or ((num(e[CODIGO_ALTO]) ?: 0).toLong() shl 32)
                        m.usuarioComun = texto(e[USUARIO])?.let { limpio(it) }
                    }
                    donde == "manifest" -> when (e.nombre) {
                        "uses-sdk" -> { num(e[MINIMO])?.let { m.sdkMinimo = it }; num(e[DESTINO])?.let { m.sdkDestino = it } }
                        "uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m" -> texto(e[NOMBRE])?.let { n -> if (m.permisos.size < MAX_PERMISOS) m.permisos += Permiso(limpio(n), num(e[HASTA])) }
                        "application" -> {
                            m.nombre = e[ETIQUETA]
                            m.depurable = si(e[DEPURABLE]) == true; m.soloPruebas = si(e[PRUEBAS]) == true
                            m.claro = si(e[CLARO]); m.copia = si(e[COPIA]) != false; m.redPropia = e[RED] != null
                        }
                    }
                    donde == "manifest/application" -> TIPOS[e.nombre]?.let { ahora = Abierto(it, e) }
                    donde.startsWith("manifest/application/") -> ahora?.let { a -> when (e.nombre) {
                        "intent-filter" -> a.filtros++
                        "action" -> texto(e[NOMBRE])?.let { if (it in INTERESAN) a.acciones += it }
                        "category" -> texto(e[NOMBRE])?.let { if (it in INTERESAN) a.categorias += it }
                    } }
                }
            }
            fun cierra(a: Abierto) {
                if (m.componentes.size >= MAX_COMPONENTES) { m.cortado = true; return }
                val abierto = si(a.e[EXPORTADO]) ?: if (a.tipo == Tipo.PROVEEDOR) m.sdkDestino < 17 else a.filtros > 0
                m.componentes += Componente(a.tipo, entera(texto(a.e[NOMBRE]).orEmpty()), texto(a.e[PERMISO])?.takeIf { it.isNotEmpty() }?.let { limpio(it) }, abierto,
                    a.acciones.toList(), a.categorias.toList(), num(a.e[PRIMER_PLANO]) ?: 0, si(a.e[ENCENDIDO]) == false)
            }
            var hondo = 0
            try {
                Axml(Bytes(xml), g).recorre({ e ->
                    // Nada de lo que interesa está a más de cinco pisos; de ahí para abajo solo se cuenta.
                    if (hondo++ < HONDO) { abre(e); camino += e.nombre.take(40) }
                }, {
                    if (hondo > 0 && hondo-- <= HONDO) {
                        val cual = camino.removeAt(camino.size - 1)
                        if (camino.size == 2 && cual in TIPOS) { ahora?.let(::cierra); ahora = null }
                    }
                })
            } catch (r: Roto) { if (m.paquete.isEmpty()) throw r; ahora?.let(::cierra); m.cortado = true }
            catch (b: Basta) { ahora?.let(::cierra); m.cortado = true }
            if (m.sdkDestino == 0) m.sdkDestino = m.sdkMinimo
            return m
        }
        private const val HONDO = 6
        private val TIPOS = mapOf("activity" to Tipo.ACTIVIDAD, "activity-alias" to Tipo.ACTIVIDAD, "service" to Tipo.SERVICIO, "receiver" to Tipo.RECEPTOR, "provider" to Tipo.PROVEEDOR)
    }
}
