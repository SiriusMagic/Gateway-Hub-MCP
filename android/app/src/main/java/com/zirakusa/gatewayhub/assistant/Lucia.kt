package com.zirakusa.gatewayhub.assistant

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import com.zirakusa.gatewayhub.assistant.local.LinkedModelFiles

/**
 * Arka's speech recognizer for other apps: the voice model chosen in Configuración › Modelos y Voz, on the phone (it only
 * turns speech into text, nothing else). Arka does not take the phone's assistant role. Without a model it answers
 * «idioma no disponible», and Lucía's own screen asks to download one.
 */
class LuciaRecognition : RecognitionService() {
    private var ears: Ears? = null
    private var documents: LinkedModelFiles? = null

    override fun onStartListening(intent: Intent?, callback: Callback) {
        ears?.stop()
        val files = documents ?: LinkedModelFiles(this).also { documents = it }
        ears = Ears(this, heard = { text, final ->
            val b = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }
            runCatching { if (final) callback.results(b) else callback.partialResults(b) }
        }, level = { runCatching { callback.rmsChanged(it * 10f) } }, failed = { code ->
            val error = if (code == Ears.NO_MODEL && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE else SpeechRecognizer.ERROR_CLIENT
            runCatching { callback.error(error) }
        })
        runCatching { callback.readyForSpeech(Bundle()) }
        ears?.start(engines = savedEngines(this, files))
    }

    override fun onStopListening(callback: Callback) { ears?.stop() }
    override fun onCancel(callback: Callback) { ears?.stop(); ears = null }
    override fun onDestroy() { ears?.stop(); documents?.closeAll(); super.onDestroy() }
}
