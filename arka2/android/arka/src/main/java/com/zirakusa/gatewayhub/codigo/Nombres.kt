package com.zirakusa.gatewayhub.codigo

import java.text.Normalizer
import java.util.Locale

/**
 * Los nombres de archivo que puede tener un proyecto: relativos y con «/». Ninguno llega a ser una ruta del teléfono
 * ([Proyectos] guarda por huella), pero salen a un ZIP que alguien abrirá en otro sitio.
 */
internal object Nombres {
    private const val MAX = 160
    private const val HONDO = 8
    private val PROHIBIDO = Regex("[\\\\:*?\"<>|\\p{Cntrl}\\p{Cf}]")
    private val RESERVADO = Regex("(?i)(?:con|prn|aux|nul|com[0-9]|lpt[0-9])(?:\\..*)?")

    /** El nombre limpio, o null si no vale. Un «./» delante se perdona: los modelos lo escriben. */
    fun limpio(nombre: String): String? {
        val n = Normalizer.normalize(nombre.trim(), Normalizer.Form.NFC).let { var s = it; while (s.startsWith("./")) s = s.drop(2); s }
        if (n.isEmpty() || n.length > MAX || PROHIBIDO.containsMatchIn(n)) return null
        val partes = n.split('/')
        if (partes.size > HONDO) return null
        // Vacía: «/etc», «a//b», «a/». Con punto delante: «..», «.git», «.env».
        return n.takeIf { partes.all { p -> p.isNotBlank() && p == p.trim() && !p.startsWith('.') && !p.endsWith('.') && !RESERVADO.matches(p) } }
    }

    /** Iguales para quien no distingue mayúsculas: «Index.html» e «index.html» se pisarían al sacarlos. */
    fun clave(nombre: String) = nombre.lowercase(Locale.ROOT)

    /** El que ya hay y choca con [nuevo]: el mismo con otras mayúsculas, o un archivo donde haría falta una carpeta. */
    fun choca(nuevo: String, hay: Collection<String>): String? {
        val n = clave(nuevo)
        return hay.firstOrNull { val h = clave(it); it != nuevo && (h == n || h.startsWith("$n/") || n.startsWith("$h/")) }
    }

    /** Lo que se deja fuera al importar sin contarlo como un problema. */
    fun deMas(nombre: String) = nombre.split('/').any { it.startsWith('.') && it != ".." && it != "." || it == "node_modules" || it == "__MACOSX" }

    /** Un nombre de proyecto para un archivo del teléfono. */
    fun deArchivo(proyecto: String) = proyecto.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifEmpty { "proyecto" }
}
