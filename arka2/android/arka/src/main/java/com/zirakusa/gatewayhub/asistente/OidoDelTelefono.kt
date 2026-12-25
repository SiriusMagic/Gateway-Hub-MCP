package com.zirakusa.gatewayhub.asistente

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.zirakusa.gatewayhub.asistente.Oido.Fallo
import com.zirakusa.gatewayhub.assistant.EnergyGate
import com.zirakusa.gatewayhub.voz.Voces
import com.zirakusa.gatewayhub.voz.Voz
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Lo que hace falta de un micrófono: 16 kHz, mono, 16 bits. */
interface Microfono {
    fun empieza()
    /** Muestras leídas; 0 o menos si ya no da nada. */
    fun lee(a: ShortArray): Int
    /** Desde cualquier hilo, y las veces que haga falta. */
    fun suelta()
}

/**
 * Escucha una frase: desde el gesto o el toque hasta una pausa. El micrófono se suelta en cuanto la persona calla, tarda
 * demasiado, o el panel se cierra, se tapa o se bloquea; lo último se escribe con él ya suelto. No guarda audio.
 */
class OidoDelTelefono internal constructor(private val permiso: () -> Boolean, private val abre: () -> Microfono?, private val voz: () -> Pair<Voz?, Fallo?>) : Oido {
    /** Las palabras se escriben en su propio hilo: el micrófono nunca espera al modelo. */
    private val escribe = Executors.newSingleThreadExecutor { Thread(it, "arka-panel-voz").apply { isDaemon = true } }

    private class Toma(val o: Oido.Oyente, val sigue: () -> Boolean) {
        val tirada = AtomicBoolean(false)
        val acabada = AtomicBoolean(false)
        @Volatile var mic: Microfono? = null
        /** Que una pasada a medias no retrase la buena. */
        @Volatile var aMedias = AtomicBoolean(false)
        fun tira() { tirada.set(true); aMedias.set(true); mic?.suelta() }
        val vive get() = !tirada.get() && sigue()
    }
    @Volatile private var toma: Toma? = null

    override fun empieza(sigue: () -> Boolean, o: Oido.Oyente) {
        toma?.tira()
        if (!permiso()) return o.falla(Fallo.SIN_PERMISO)
        val (v, fallo) = voz()
        if (v == null) return o.falla(fallo ?: Fallo.SIN_MODELO)
        val esta = Toma(o, sigue).also { toma = it }
        Thread({ escucha(esta, v) }, "arka-panel-micro").start()
    }

    override fun acaba() { toma?.acabada?.set(true) }
    override fun suelta() { toma?.tira(); toma = null }

    private fun escucha(e: Toma, voz: Voz) {
        val pcm = FloatArray(RATE * MAXIMO_S)
        var total = 0; var primera = -1; var ultima = 0
        var rota = false
        // Mientras la persona habla se carga el modelo.
        escribe.execute { if (e.vive) runCatching { voz.carga() } }
        val mic = if (e.vive) abre() else null
        if (mic == null) { if (e.vive) e.o.falla(Fallo.SIN_MICROFONO); return }
        e.mic = mic
        try {
            mic.empieza()
            val trozo = ShortArray(RATE / 10)
            val puerta = EnergyGate(tailChunks = 0)
            var vueltas = 0; var habladas = 0; var enviado = 0
            val ocupado = AtomicBoolean(false)
            while (!e.tirada.get() && !e.acabada.get() && total < pcm.size) {
                // El candado, dos veces por segundo; el resto lo corta quien lleva el panel.
                if (vueltas++ % 5 == 0 && !e.sigue()) { e.tirada.set(true); break }
                val n = mic.lee(trozo)
                if (n <= 0) { rota = !e.tirada.get() && !e.acabada.get(); break }
                val fuerza = puerta.rms(trozo, n)
                e.o.nivel((fuerza / 3000).toFloat().coerceIn(0f, 1f))
                val caben = n.coerceAtMost(pcm.size - total)
                for (i in 0 until caben) pcm[total + i] = trozo[i] / 32768f
                total += caben
                if (puerta.open(fuerza)) { habladas++; ultima = total; if (primera < 0) primera = maxOf(0, total - n - RATE * 3 / 10) }
                if (habladas < VOZ_MINIMA) { if (total >= RATE * ESPERA_S) break; continue }
                if (total - ultima >= RATE * PAUSA_MS / 1000) break
                if (voz.rapida && total - enviado >= RATE * 12 / 10 && ocupado.compareAndSet(false, true)) {
                    enviado = total
                    val hasta = pcm.copyOfRange(primera, total)
                    escribe.execute {
                        val t = if (e.vive && !e.aMedias.get()) runCatching { voz.escribe(hasta, false, e.aMedias) }.getOrNull() else null
                        if (!t.isNullOrBlank() && !e.aMedias.get()) e.o.vaEntendiendo(t)
                        ocupado.set(false)
                    }
                }
            }
            if (habladas < VOZ_MINIMA) primera = -1
        } catch (_: RuntimeException) { rota = !e.tirada.get()
        } finally { mic.suelta() }
        e.aMedias.set(true)
        if (!e.vive) return
        if (rota) return e.o.falla(Fallo.SIN_MICROFONO)
        if (primera < 0) return e.o.falla(Fallo.SILENCIO)
        e.o.escribiendo()
        val frase = pcm.copyOfRange(primera, minOf(total, ultima + RATE / 5))
        escribe.execute {
            if (!e.vive) return@execute
            // `Throwable`: una biblioteca que no carga también es un fallo de la voz, no de Arka.
            val t = runCatching { if (voz.carga()) voz.escribe(frase, true, e.tirada) else null }.getOrNull()
            if (e.vive) if (t == null) e.o.falla(Fallo.SIN_MODELO) else e.o.dicho(t)
        }
    }

    /** Suelta el modelo de la memoria cuando acabe lo que esté escribiendo. */
    fun sueltaElModelo(v: () -> Voz?) = escribe.execute { if (toma == null) v()?.suelta() }

    companion object {
        const val RATE = 16_000
        private const val MAXIMO_S = 20
        /** Sin oír nada, este rato y se acaba. */
        const val ESPERA_S = 6
        const val PAUSA_MS = 1_200
        /** Décimas de segundo con voz para que cuente como que alguien habló. */
        private const val VOZ_MINIMA = 3

        fun de(context: Context, voces: Voces): Pair<OidoDelTelefono, () -> Unit> {
            val app = context.applicationContext
            var abierta: Pair<Voces.Modelo, Voz>? = null
            val oido = OidoDelTelefono({ puede(app) }, { MicrofonoDelTelefono.abre(app) }, {
                val m = voces.cual()
                if (m == null) null to Fallo.SIN_MODELO
                else abierta?.takeIf { it.first == m }?.let { it.second to null }
                    ?: if (!voces.cabe(m)) null to Fallo.SIN_MEMORIA else voces.abre(m).also { nueva ->
                        // Dos modelos a la vez no: el de antes se va, sin hacer esperar a la interfaz.
                        abierta?.second?.let { vieja -> Thread({ vieja.suelta() }, "arka-panel-suelta").start() }
                        abierta = m to nueva
                    } to null
            })
            return oido to { oido.sueltaElModelo { abierta?.second.also { abierta = null } } }
        }

        fun puede(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}

/** Mientras escucha, la música baja sola; al soltarlo vuelve. */
private class MicrofonoDelTelefono(private val grabadora: AudioRecord, private val audio: AudioManager?) : Microfono {
    private val foco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
    private val suelto = AtomicBoolean(false)

    override fun empieza() { audio?.requestAudioFocus(foco); if (suelto.get()) audio?.abandonAudioFocusRequest(foco) else grabadora.startRecording() }
    override fun lee(a: ShortArray) = grabadora.read(a, 0, a.size)
    /** `stop` despierta a quien esté leyendo. `release`, una sola vez. */
    override fun suelta() {
        if (!suelto.compareAndSet(false, true)) return
        runCatching { grabadora.stop() }
        grabadora.release()
        audio?.abandonAudioFocusRequest(foco)
    }

    companion object {
        @SuppressLint("MissingPermission") // lo mira [OidoDelTelefono.empieza]
        fun abre(context: Context): Microfono? = runCatching {
            val hueco = maxOf(AudioRecord.getMinBufferSize(OidoDelTelefono.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), OidoDelTelefono.RATE)
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, OidoDelTelefono.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, hueco).let {
                if (it.state == AudioRecord.STATE_INITIALIZED) MicrofonoDelTelefono(it, context.getSystemService(AudioManager::class.java)) else { it.release(); null }
            }
        }.getOrNull()
    }
}
