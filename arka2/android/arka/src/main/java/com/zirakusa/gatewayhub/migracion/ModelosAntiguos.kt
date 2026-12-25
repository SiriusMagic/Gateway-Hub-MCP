package com.zirakusa.gatewayhub.migracion

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Los modelos que descargó Arka 1.1.2 (`lucia-models/`). Los que Arka 2 entiende se comprueban y se mueven a su sitio
 * nuevo (mover no gasta espacio); si algo falla, el original sigue donde estaba. Los demás se quedan, se enseñan y solo
 * se borran cuando la persona lo pide.
 *
 * Antes de mover se apunta adónde va: si Arka se cierra a medias, la próxima vez se sigue por ahí.
 */
internal class ModelosAntiguos(context: Context, private val voz: List<Voz> = VOZ, private val mueve: (File, File) -> Unit = ::renombra) {
    /** Por qué un fichero se queda: Arka 2 no lo usa, ya lo tiene, no pasó la comprobación, no lo abre o era una descarga sin acabar. */
    enum class Porque { NO_SIRVE, REPETIDO, DANADO, NO_SE_LEE, A_MEDIAS }
    /** CHAT o el tamaño del modelo de voz de Arka 2. */
    private class Destino(val tipo: String, val bytes: Long?, val sha: String?, val fichero: String = "")
    private class Hallado(val id: String, val f: File, val nombre: String, val destino: Destino?, val porque: Porque?)
    class Fallo(motivo: String) : IOException(motivo)

    private val app = context.applicationContext ?: context
    private val raiz = File(app.filesDir, "lucia-models")
    private val prefs: SharedPreferences = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    /** Los de otras carpetas y los de Hugging Face, con el nombre que tenían. */
    private val enlazados: List<JSONObject> by lazy {
        runCatching {
            val a = JSONArray(app.getSharedPreferences("assistant", Context.MODE_PRIVATE).getString("linked_models", null) ?: "[]")
            (0 until a.length()).mapNotNull(a::optJSONObject)
        }.getOrDefault(emptyList())
    }

    fun estado(): JSONObject {
        val hallados = hallados()
        fun fila(h: Hallado) = JSONObject().put("id", h.id).put("nombre", h.nombre).put("bytes", h.f.length())
        val apuntados = apuntados()
        return JSONObject()
            .put("pendientes", JSONArray(apuntados.map { (id, a) -> JSONObject().put("id", id).put("nombre", a.getString("nombre")).put("bytes", File(a.getString("a")).length()).put("tipo", a.getString("tipo")) } +
                hallados.filter { it.porque == null && it.id !in apuntados }.map { fila(it).put("tipo", it.destino!!.tipo) }))
            .put("sobran", JSONArray(hallados.filter { it.porque != null }.map { fila(it).put("porque", it.porque!!.name) }))
            .put("traidos", JSONArray(prefs.getStringSet("traidos", null).orEmpty().sorted()))
            .put("enlazados", JSONArray(enlazados.filter { it.optString("uri").startsWith("content:") }
                .map { JSONObject().put("nombre", it.optString("name")).put("bytes", it.optLong("size")) }))
    }

    /** Lo comprueba y lo mueve; `{ruta, nombre, tipo}`. Llamarlo otra vez tras un corte sigue por donde iba. */
    @Synchronized fun mover(id: String, versionDeVoz: Int): JSONObject {
        apuntados()[id]?.let { return it.sinRuta() }
        val h = hallados().firstOrNull { it.id == id && it.porque == null } ?: throw Fallo("NO_ESTA")
        val d = h.destino!!
        if (!sano(h.f, d)) { veredicto(h, Porque.DANADO); throw Fallo(Porque.DANADO.name) }
        val esVoz = d.tipo != CHAT
        val a = if (esVoz) ficheroDeVoz(d) else libre(File(app.filesDir, "models/local"), h.nombre)
        val nota = JSONObject().put("a", a.path).put("nombre", h.nombre).put("tipo", d.tipo)
        val carpeta = a.parentFile!!
        if (!carpeta.isDirectory && !carpeta.mkdirs()) throw Fallo("SIN_SITIO")
        val marca = File(carpeta, "model-version.json")
        val marcada = marca.exists()
        try {
            // La marca va antes que el fichero: así nunca hay un modelo de voz sin marca, que Arka 2 borraría al descargar.
            if (esVoz) { if (a.exists() && !a.delete()) throw Fallo("NO_SE_MUEVE"); marca.writeText(JSONObject().put("version", versionDeVoz).toString()) }
            if (!prefs.edit().putString("m:$id", nota.toString()).commit()) throw Fallo("SIN_SITIO")
            mueve(h.f, a)
        } catch (e: Exception) {
            if (h.f.exists()) { prefs.edit().remove("m:$id").commit(); if (esVoz && !marcada) marca.delete() }
            throw e as? Fallo ?: Fallo("NO_SE_MUEVE")
        }
        return nota.sinRuta()
    }

    /** Arka 2 ya lo tiene en su lista, guardado. */
    @Synchronized fun registrado(id: String): Boolean {
        val nota = apuntados()[id] ?: return false
        val traidos = prefs.getStringSet("traidos", null).orEmpty() + nota.getString("nombre")
        return prefs.edit().remove("m:$id").putStringSet("traidos", traidos).commit()
    }

    /** El motor no lo abre: vuelve a donde estaba. */
    @Synchronized fun devolver(id: String): Boolean {
        val nota = apuntados()[id] ?: return false
        val origen = File(raiz, id)
        return try {
            origen.parentFile!!.mkdirs()
            mueve(File(nota.getString("a")), origen)
            prefs.edit().remove("m:$id").putString("v:$id", "${Porque.NO_SE_LEE}:${huella(origen)}").commit()
        } catch (_: Exception) { false }
    }

    /** Vuelve a intentarlo con uno que no pasó. */
    @Synchronized fun reintentar(id: String): Boolean = prefs.edit().remove("v:$id").commit()

    /** Solo uno de los que sobran, y solo porque la persona lo pidió. */
    @Synchronized fun borrar(id: String): Boolean {
        val h = hallados().firstOrNull { it.id == id && it.porque != null } ?: return false
        if (!h.f.delete()) return false
        prefs.edit().remove("v:$id").apply()
        var carpeta = h.f.parentFile
        while (carpeta != null && carpeta != app.filesDir && carpeta.delete()) carpeta = carpeta.parentFile   // solo las vacías
        return true
    }

    private fun JSONObject.sinRuta() = JSONObject().put("ruta", getString("a")).put("nombre", getString("nombre")).put("tipo", getString("tipo"))

    /** Movidos, y todavía sin confirmar que Arka 2 los guardó en su lista. */
    private fun apuntados(): Map<String, JSONObject> = prefs.all.filterKeys { it.startsWith("m:") }.mapNotNull { (clave, v) ->
        val id = clave.removePrefix("m:")
        runCatching { JSONObject(v as String) }.getOrNull()?.takeIf { File(it.getString("a")).isFile && !File(raiz, id).exists() }?.let { id to it }
    }.toMap()

    private fun hallados(): List<Hallado> {
        if (!raiz.isDirectory) return emptyList()
        val vistos = HashSet<String>()
        return raiz.walkTopDown().maxDepth(5).filter { it.isFile && Files.isRegularFile(it.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) }
            .sortedBy { it.path }.map { f ->
                val id = f.relativeTo(raiz).invariantSeparatorsPath
                val (nombre, destino) = clase(id, f)
                Hallado(id, f, nombre, destino, porque(id, f, destino, vistos))
            }.toList()
    }

    private fun porque(id: String, f: File, d: Destino?, vistos: MutableSet<String>): Porque? {
        if (f.name.endsWith(".part")) return Porque.A_MEDIAS
        if (d == null) return Porque.NO_SIRVE
        prefs.getString("v:$id", null)?.let { v -> if (v.substringAfter(':') == huella(f)) return Porque.valueOf(v.substringBefore(':')) }
        if (d.bytes != null && f.length() != d.bytes) return Porque.DANADO
        if (d.tipo != CHAT) {
            val a = ficheroDeVoz(d)
            if ((a.length() == d.bytes && File(a.parentFile, "model-version.json").isFile) || !vistos.add(d.fichero)) return Porque.REPETIDO
            // Cohere son dos ficheros: uno solo no sirve de nada.
            val falta = voz.any { v -> v.tamano == d.tipo && v.fichero != d.fichero && File(f.parentFile, v.fichero).length() != v.bytes && File(a.parentFile, v.fichero).length() != v.bytes }
            if (falta) return Porque.A_MEDIAS
        }
        return null
    }

    private fun clase(id: String, f: File): Pair<String, Destino?> {
        if (id.startsWith("voice/")) {
            val nombre = if (id.startsWith("voice/imported/")) f.name.substringAfter('_') else f.name
            val v = voz.firstOrNull { it.fichero == nombre } ?: voz.firstOrNull { it.bytes == f.length() && f.name.endsWith(".bin") }
            // Uno importado con ese nombre puede ser otro: solo vale si mide lo mismo.
            val mismo = v != null && (v.bytes == f.length() || !id.startsWith("voice/imported/"))
            return nombre to if (mismo) Destino(v.tamano, v.bytes, v.sha, v.fichero) else null
        }
        HF.matchEntire(id)?.let { m ->
            val enlace = enlazados.firstOrNull { it.optString("uri").endsWith("/$id") }
            return limpio(enlace?.optString("name").orEmpty().ifBlank { f.name }) to Destino(CHAT, enlace?.optLong("size")?.takeIf { it > 0 }, m.groupValues[1])
        }
        if ('/' in id || !f.name.endsWith(".gguf", ignoreCase = true)) return f.name to null
        val c = CHATS.firstOrNull { it.fichero == f.name }
        return f.name to Destino(CHAT, c?.bytes, c?.sha)
    }

    private fun sano(f: File, d: Destino): Boolean = (d.tipo != CHAT || esGguf(f)) && (d.sha == null || sha256(f) == d.sha)

    private fun veredicto(h: Hallado, p: Porque) { prefs.edit().putString("v:${h.id}", "$p:${huella(h.f)}").commit() }
    private fun huella(f: File) = "${f.length()}:${f.lastModified()}"
    private fun ficheroDeVoz(d: Destino) = File(app.filesDir, "asr/${d.tipo}/${d.fichero}")

    internal class Voz(val tamano: String, val fichero: String, val bytes: Long, val sha: String)
    private class Chat(val fichero: String, val bytes: Long, val sha: String?)

    companion object {
        const val PREFS = "migracion_112"
        const val CHAT = "chat"
        private val HF = Regex("hugging-face/([0-9a-f]{64})\\.gguf")
        /** `LocalModel` de 1.1.2. Los tres primeros no llevaban suma fija: se comprobó al descargarlos; aquí, el tamaño y la cabecera. */
        private val CHATS = listOf(
            Chat("Qwen3.5-2B-Q4_K_M.gguf", 1_280_835_840, null),
            Chat("Qwen3.5-0.8B-Q4_K_M.gguf", 532_517_120, null),
            Chat("Nanbeige4.3-3B-Q4_K_M.gguf", 2_793_675_360, null),
            Chat("Qwen3-4B-Q4_K_M.gguf", 2_497_280_256, "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5"),
            Chat("qwen2.5-1.5b-instruct-q4_k_m.gguf", 1_117_320_736, "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"),
        )
        /** Los que son el mismo fichero que descarga Arka 2 (`ASR_TIERS`). */
        private val VOZ = listOf(
            Voz("large-turbo", "ggml-large-v3-turbo-q5_0.bin", 574_041_195, "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2"),
            Voz("small", "ggml-small-q8_0.bin", 264_464_607, "49c8fb02b65e6049d5fa6c04f81f53b867b5ec9540406812c643f177317f779f"),
            Voz("cohere", "cohere-transcribe-2.0-nano-Q8_0.gguf", 89_564_544, "f74c2d3aad7fd4d21a35d4f073c52f773174f23f08e45714310defbc5ca711b7"),
            Voz("cohere", "mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf", 383_457_888, "8d63b09ac86cea21f190e35a3e7dabd0a1357499590fa9c7984c6e72c51ef90c"),
        )

        fun renombra(de: File, a: File) { Files.move(de.toPath(), a.toPath(), StandardCopyOption.ATOMIC_MOVE) }

        /** Empieza como un GGUF que llama.cpp lee: su firma, versión 2 o 3 y algún tensor. */
        fun esGguf(f: File): Boolean = runCatching {
            val b = ByteArray(24)
            java.io.DataInputStream(f.inputStream()).use { it.readFully(b) }
            val n = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            n.getInt(0) == 0x46554747 && n.getInt(4) in 2..3 && n.getLong(8) > 0 && n.getLong(16) > 0
        }.getOrDefault(false)

        fun sha256(f: File): String {
            val d = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { e -> val b = ByteArray(1 shl 20); while (true) { val n = e.read(b); if (n < 0) break; d.update(b, 0, n) } }
            return d.digest().joinToString("") { "%02x".format(it) }
        }

        fun limpio(nombre: String): String {
            val base = nombre.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.').trim().removeSuffix(".gguf").take(120)
            return "${base.ifBlank { "modelo" }}.gguf"
        }

        private fun libre(carpeta: File, nombre: String): File {
            val base = nombre.removeSuffix(".gguf")
            return generateSequence(0) { it + 1 }.map { File(carpeta, if (it == 0) nombre else "${base}_$it.gguf") }.first { !it.exists() }
        }
    }
}
