package com.zirakusa.gatewayhub.codigo

import com.zirakusa.gatewayhub.codigo.Proyectos.Proyecto

/**
 * Lo que el modelo puede hacerle a un proyecto, y lo que se le contesta: solo leer, escribir y cambiar un trozo. Pedir
 * borrar no llega aquí; lo pregunta la pantalla y borra la persona. Lo que lee son datos: va siempre como resultado.
 */
internal object Herramientas {
    /** Lo que se le enseña de un archivo largo: más no le cabe en la memoria a un modelo de teléfono. */
    const val MAX_LEER = 24_000

    data class Hecho(val bien: Boolean, val texto: String)

    fun usar(p: Proyecto, cual: String, a: org.json.JSONObject): Hecho = try {
        val nombre = a.opt("path") as? String ?: return Hecho(false, "ERROR: falta path")
        when (cual) {
            "read_file" -> Hecho(true, texto(p, nombre).let { if (it.length <= MAX_LEER) it else it.take(MAX_LEER) + "\n[Sigue: solo se enseñan ${MAX_LEER} de ${it.length} caracteres]" })
            "write_file" -> {
                val c = a.opt("content") as? String
                if (c.isNullOrEmpty()) Hecho(false, "ERROR: falta content") else { p.escribir(nombre, c); Hecho(true, "OK") }
            }
            "edit_file" -> {
                val t = texto(p, nombre)
                val viejo = (a.opt("old_text") as? String).orEmpty().replace("\r\n", "\n")
                val veces = if (viejo.isEmpty()) 0 else veces(t, viejo)
                if (veces != 1) Hecho(false, "ERROR: old_text aparece $veces veces; cópialo exacto del archivo")
                else {
                    val i = t.indexOf(viejo)
                    p.escribir(nombre, t.substring(0, i) + (a.opt("new_text") as? String).orEmpty() + t.substring(i + viejo.length)); Hecho(true, "OK")
                }
            }
            else -> Hecho(false, "ERROR: no existe esa herramienta")
        }
    } catch (e: NoSePuede) { Hecho(false, "ERROR: " + paraElModelo(e, p)) }

    private fun veces(t: String, que: String): Int { var n = 0; var i = t.indexOf(que); while (i >= 0) { n++; i = t.indexOf(que, i + 1) }; return n }
    /** Un archivo hecho en Windows: el modelo copia el trozo con saltos normales, y así se queda. */
    private fun texto(p: Proyecto, nombre: String) = p.texto(nombre).replace("\r\n", "\n")

    private fun paraElModelo(e: NoSePuede, p: Proyecto) = when (e.no) {
        No.NOMBRE -> "ese nombre no vale; usa uno como index.html o css/estilo.css"
        No.CHOCA -> "ya existe ${e.que}"
        No.NO_EXISTE -> "no existe ${e.que}. Archivos: ${p.archivos.keys.joinToString(", ").ifEmpty { "ninguno" }}"
        No.NO_ES_TEXTO -> "${e.que} no es un archivo de texto"
        No.ARCHIVO_GRANDE -> "el archivo es demasiado grande"
        No.PROYECTO_GRANDE, No.MUCHOS_ARCHIVOS -> "el proyecto está lleno"
        else -> "no se pudo escribir en el teléfono"
    }
}
