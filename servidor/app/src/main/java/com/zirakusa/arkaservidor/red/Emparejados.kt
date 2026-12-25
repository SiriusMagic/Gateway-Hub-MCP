package com.zirakusa.arkaservidor.red

import android.content.SharedPreferences
import androidx.core.content.edit
import com.zirakusa.telefonoservidor.B64
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONArray
import org.json.JSONObject

/** Un teléfono que puede usar el modelo. De su token solo se guarda el resumen: con lo guardado no se puede entrar. */
class Emparejado(val id: String, val nombre: String, internal val resumen: ByteArray, val desde: Long)

/** Los teléfonos que la persona dejó entrar. */
class Emparejados(private val guardado: SharedPreferences) {
    @Volatile private var todos: List<Emparejado> = lee()

    fun lista() = todos
    fun esta(id: String) = todos.any { it.id == id }

    /** El token nuevo, que solo existe aquí y en la respuesta; null si ya hay demasiados. */
    @Synchronized fun nuevo(nombre: String, ahora: Long): Pair<Emparejado, String>? {
        if (todos.size >= MAX) return null
        val token = azar(32)
        val e = Emparejado(B64.escribe(azar(9)), nombre, resume(token), ahora)
        guarda(todos + e)
        return e to B64.escribe(token)
    }

    /** Se compara con todos y cada comparación tarda lo mismo: lo que tarda no dice nada. */
    fun de(token: String): Emparejado? {
        val r = resume(B64.lee(token) ?: return null)
        var es: Emparejado? = null
        for (e in todos) if (MessageDigest.isEqual(e.resumen, r)) es = e
        return es
    }

    @Synchronized fun quitar(id: String) = guarda(todos.filter { it.id != id })

    private fun guarda(nuevos: List<Emparejado>) {
        val j = JSONArray()
        for (e in nuevos) j.put(JSONObject().put("id", e.id).put("nombre", e.nombre).put("resumen", B64.escribe(e.resumen)).put("desde", e.desde))
        todos = nuevos
        // En el acto: un teléfono quitado no puede volver porque Android cerrara la app antes de escribirlo.
        guardado.edit(commit = true) { putString(CLAVE, j.toString()) }
    }

    private fun lee(): List<Emparejado> = runCatching {
        val j = JSONArray(guardado.getString(CLAVE, null) ?: "[]")
        (0 until j.length()).map { j.getJSONObject(it) }.map {
            Emparejado(it.getString("id"), it.getString("nombre"), B64.lee(it.getString("resumen"))!!, it.getLong("desde"))
        }
    }.getOrDefault(emptyList())

    companion object {
        const val MAX = 8
        private const val CLAVE = "telefonos"
        private val dado = SecureRandom()
        fun azar(n: Int) = ByteArray(n).also(dado::nextBytes)
        private fun resume(token: ByteArray) = MessageDigest.getInstance("SHA-256").digest(token)
    }
}

/** El código del QR que se está enseñando: uno, de un solo uso, y dura dos minutos. */
class Puerta(private val ahora: () -> Long = System::nanoTime) {
    private var codigo: ByteArray? = null
    private var caduca = 0L

    /** El anterior deja de valer. */
    @Synchronized fun nuevo(): ByteArray = Emparejados.azar(16).also { codigo = it; caduca = ahora() + DURA_MS * 1_000_000 }
    @Synchronized fun cerrar() { codigo = null }

    /** Vale una vez: al acertarlo se gasta, se deje entrar después o no. */
    @Synchronized fun gasta(dicho: String): Boolean {
        val vale = codigo ?: return false
        if (ahora() - caduca >= 0) { codigo = null; return false }
        if (!MessageDigest.isEqual(vale, B64.lee(dicho) ?: return false)) return false
        codigo = null
        return true
    }

    companion object { const val DURA_MS = 120_000L }
}
