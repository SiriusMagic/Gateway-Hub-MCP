package com.zirakusa.gatewayhub.voz

import com.zirakusa.gatewayhub.assistant.asr.Pcm
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray

/** El puente con `arka_cohere.cpp`: un modelo en memoria a la vez. */
internal object NativeCohere {
    init { System.loadLibrary("arka_cohere") }

    external fun load(decoder: String, encoder: String, threads: Int): Boolean
    external fun release()
    external fun transcribe(decoder: String, encoder: String, pcm: FloatArray, length: Int, threads: Int, language: String, cancelled: AtomicBoolean, loops: IntArray): ByteArray?
}

/** Lo que escribe el modelo en un trozo. Si se repetía sin acabar, solo lo de antes. */
internal class Dicho(val texto: String, val seRepite: Boolean)

/**
 * Dictado con Cohere Transcribe 2.0: parte el audio en trozos que le caben y escribe uno detrás de otro. No dice en qué
 * idioma se habló: con el que no es se repite sin fin, y entonces se le pide que lo averigüe.
 */
class Cohere internal constructor(private val decoder: File, private val encoder: File, private val motor: Motor) {
    constructor(decoder: File, encoder: File) : this(decoder, encoder, Nativo)

    internal interface Motor {
        fun carga(decoder: String, encoder: String): Boolean
        fun escribe(decoder: String, encoder: String, pcm: FloatArray, idioma: String, parar: AtomicBoolean): Dicho?
        fun suelta()
    }

    class Fallo : Exception()

    fun cargar() { if (!motor.carga(decoder.path, encoder.path)) throw Fallo() }
    fun soltar() = motor.suelta()

    /** `[[inicio, fin, texto]…]`, en ms; null si se paró. [pcm16]: 16 kHz mono, 16 bits, el byte bajo primero. */
    fun transcribir(pcm16: ByteArray, idioma: String, parar: AtomicBoolean): JSONArray? {
        return transcribir(FloatArray(pcm16.size / 2) { ((pcm16[2 * it].toInt() and 0xff) or (pcm16[2 * it + 1].toInt() shl 8)) / 32768f }, idioma, parar)
    }

    fun transcribir(pcm: FloatArray, idioma: String, parar: AtomicBoolean): JSONArray? {
        val salida = JSONArray()
        for ((de, a) in trozos(pcm)) if (!trozo(pcm, de, a, idioma, parar, salida, partir = 2)) return null
        return salida
    }

    /** False si se paró. Un trozo en el que se atasca se parte en dos, para perder lo menos posible. */
    private fun trozo(pcm: FloatArray, de: Int, a: Int, idioma: String, parar: AtomicBoolean, salida: JSONArray, partir: Int): Boolean {
        if (a - de < RATE / 4) return true
        val audio = pcm.copyOfRange(de, a)
        fun escribe(en: String): Dicho? = if (parar.get()) null else motor.escribe(decoder.path, encoder.path, audio, en, parar) ?: if (parar.get()) null else throw Fallo()
        var d = escribe(idioma) ?: return false
        if (d.seRepite && idioma.isNotEmpty()) d = escribe("") ?: return false
        if (d.seRepite && partir > 0 && a - de >= 6 * RATE) {
            val cuarto = (a - de) / 4
            val corte = Pcm.quietest(pcm, de + cuarto, a - cuarto)
            return trozo(pcm, de, corte, idioma, parar, salida, partir - 1) && trozo(pcm, corte, a, idioma, parar, salida, partir - 1)
        }
        // Lo de antes de atascarse sí se entendió; los puntos dicen que falta algo. Un ruido corto, nada.
        val texto = d.texto.trim().let { if (d.seRepite && (it.isNotEmpty() || partir < 2)) "$it…" else it }
        if (texto.isNotEmpty()) salida.put(JSONArray(listOf(de * 1000L / RATE, a * 1000L / RATE, texto)))
        return true
    }

    internal companion object {
        const val RATE = Pcm.RATE
        private const val MINIMO = 8 * RATE
        private const val MAXIMO = 35 * RATE

        /** Trozos de 8 a 35 s, cortados donde menos se oye. */
        fun trozos(pcm: FloatArray): List<Pair<Int, Int>> = buildList {
            var de = 0
            while (pcm.size - de > MAXIMO) {
                val corte = Pcm.quietest(pcm, de + MINIMO, de + MAXIMO)
                add(de to corte); de = corte
            }
            if (de < pcm.size) add(de to pcm.size)
        }

        /** Los núcleos rápidos, cuatro como mucho: con los lentos va peor. */
        fun hilos(maximas: List<Long>, nucleos: Int): Int {
            val sabidas = maximas.filter { it > 0 }
            return (if (sabidas.isEmpty()) nucleos / 2 else sabidas.count { it >= sabidas.max() * 3 / 4 }).coerceIn(1, 4)
        }

        /** Los de este teléfono. */
        val nucleos by lazy {
            val n = Runtime.getRuntime().availableProcessors()
            hilos((0 until n).map { i -> runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrDefault(0) }, n)
        }
    }

    private object Nativo : Motor {
        private val hilos get() = nucleos
        @Volatile private var usado = false
        override fun carga(decoder: String, encoder: String): Boolean { usado = true; return NativeCohere.load(decoder, encoder, hilos) }
        override fun escribe(decoder: String, encoder: String, pcm: FloatArray, idioma: String, parar: AtomicBoolean): Dicho? {
            usado = true
            val r = IntArray(1)
            return NativeCohere.transcribe(decoder, encoder, pcm, pcm.size, hilos, idioma, parar, r)?.let { Dicho(it.toString(Charsets.UTF_8), r[0] != 0) }
        }
        override fun suelta() { if (usado) { usado = false; NativeCohere.release() } }
    }
}
