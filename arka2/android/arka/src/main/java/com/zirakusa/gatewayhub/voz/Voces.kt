package com.zirakusa.gatewayhub.voz

import android.app.ActivityManager
import android.content.Context
import com.zirakusa.gatewayhub.Idioma
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/** Un modelo que escribe lo que se dice, sin JavaScript. Se usa desde un solo hilo, menos [suelta]. */
interface Voz {
    /** Es lo bastante rápido para ir enseñando lo que entiende. */
    val rapida: Boolean
    fun carga(): Boolean
    /** Null si se paró o falló. [fin]: la pasada buena. */
    fun escribe(pcm: FloatArray, fin: Boolean, parar: AtomicBoolean): String?
    fun suelta()
}

/**
 * Los modelos de voz que la persona descargó en Arka: los mismos ficheros que usa el chat (`asr/<modelo>/`). La interfaz
 * dice cuál eligió ([elige]); si ese no está, vale el primero que haya.
 */
class Voces(context: Context, private val memoriaLibre: () -> Long = { libre(context) }) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("asistente", Context.MODE_PRIVATE)
    private val carpeta = File(app.filesDir, "asr")

    /** [idioma]: el que detectó el dictado, o vacío. */
    fun elige(modelo: String, idioma: String) = prefs.edit().putString("modelo", modelo).putString("idioma", idioma.take(8)).apply()

    /** El idioma en que se habla. Sin saberlo, el de Arka: averiguarlo cuesta otra pasada y con frases cortas falla. */
    val idioma: String get() = prefs.getString("idioma", null)?.takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: Idioma.locale.language

    private fun esta(m: Modelo) = runCatching { m.ficheros.all { File(carpeta, "${m.id}/$it").length() > 0 } &&
        JSONObject(File(carpeta, "${m.id}/model-version.json").readText()).getInt("version") == 1 }.getOrDefault(false)

    /** El que se va a usar, o null si no hay ninguno. */
    fun cual(): Modelo? = (Modelo.entries.filter { it.id == prefs.getString("modelo", null) } + Modelo.entries).firstOrNull(::esta)
    fun cabe(m: Modelo) = memoriaLibre() >= m.memoria

    fun abre(m: Modelo): Voz = m.ficheros.map { File(carpeta, "${m.id}/$it") }.let { f ->
        if (m == Modelo.COHERE) VozCohere(Cohere(f[0], f[1])) { idioma } else VozWhisper(f[0], m == Modelo.BASE || m == Modelo.SMALL) { idioma }
    }

    /** Como `ASR_TIERS` en la interfaz. [memoria]: lo que ocupa trabajando. */
    enum class Modelo(val id: String, val memoria: Long, vararg f: String) {
        BASE("base", 330_000_000, "ggml-base-q8_0.bin"),
        SMALL("small", 650_000_000, "ggml-small-q8_0.bin"),
        COHERE("cohere", 850_000_000, "cohere-transcribe-2.0-nano-Q8_0.gguf", "mmproj-cohere-transcribe-2.0-nano-Q8_0.gguf"),
        TURBO("large-turbo", 1_200_000_000, "ggml-large-v3-turbo-q5_0.bin");
        val ficheros = f.toList()
    }

    companion object {
        private fun libre(c: Context) = ActivityManager.MemoryInfo().also { c.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.availMem
    }
}

private class VozCohere(private val cohere: Cohere, private val idioma: () -> String) : Voz {
    override val rapida = false
    override fun carga() = runCatching { cohere.cargar() }.isSuccess
    override fun escribe(pcm: FloatArray, fin: Boolean, parar: AtomicBoolean): String? = runCatching {
        cohere.transcribir(pcm, idioma(), parar)?.let { a -> (0 until a.length()).joinToString(" ") { a.getJSONArray(it).getString(2) } }
    }.getOrNull()
    override fun suelta() = cohere.soltar()
}
