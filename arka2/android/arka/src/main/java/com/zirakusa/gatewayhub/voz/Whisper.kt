package com.zirakusa.gatewayhub.voz

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** El puente con `arka_whisper.cpp`: un modelo en memoria a la vez, aparte del que cargue el chat. */
internal object NativeWhisper {
    /** La rápida solo en procesadores que saben hacer sus instrucciones; en otro se cerraría la app. */
    init { System.loadLibrary(if (rapido(runCatching { File("/proc/cpuinfo").readText() }.getOrDefault(""))) "arka_whisper_dot" else "arka_whisper") }

    external fun load(path: String): Boolean
    external fun release()
    external fun transcribe(path: String, pcm: FloatArray, threads: Int, language: String, last: Boolean, cancelled: AtomicBoolean): ByteArray?
}

/** Todos los núcleos tienen que saber: el trabajo cambia de uno a otro. */
internal fun rapido(cpuinfo: String): Boolean = cpuinfo.lineSequence().filter { it.startsWith("Features") }.map { it.substringAfter(':').trim().split(' ') }.toList()
    .let { n -> n.isNotEmpty() && n.all { "asimddp" in it && "asimdhp" in it && "fphp" in it } }

internal class VozWhisper(private val modelo: File, override val rapida: Boolean, private val idioma: () -> String) : Voz {
    override fun carga() = NativeWhisper.load(modelo.path)
    override fun escribe(pcm: FloatArray, fin: Boolean, parar: AtomicBoolean): String? =
        NativeWhisper.transcribe(modelo.path, pcm, Cohere.nucleos, idioma(), fin, parar)?.toString(Charsets.UTF_8)?.let(::limpia)
    override fun suelta() = NativeWhisper.release()

    internal companion object {
        /** Whisper apunta lo que no es voz entre corchetes: «[Música]», «(risas)». */
        private val noEsVoz = Regex("\\[[^\\]]*]|\\([^)]*\\)")
        fun limpia(t: String) = t.replace(noEsVoz, " ").replace(Regex("\\s+"), " ").trim()
    }
}
