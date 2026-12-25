package com.zirakusa.arka.asistente

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Arka como asistente del teléfono, si la persona lo elige en los ajustes de Android; de fábrica no lo es. Mientras lo sea,
 * el sistema mantiene este servicio en marcha. No escucha: no hay palabra de activación.
 */
class ArkaAsistente : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        // Android no nos manda ni lo que hay en pantalla ni una captura.
        setDisabledShowContext(SIN_PANTALLA)
    }

    companion object {
        const val SIN_PANTALLA = VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT

        fun loEs(context: Context): Boolean = runCatching {
            Build.VERSION.SDK_INT >= 29 && context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true ||
                isActiveService(context, ComponentName(context, ArkaAsistente::class.java))
        }.getOrDefault(false)

        /** La página de Android donde se elige. Una app no puede ponerse sola. False si este teléfono no tiene ninguna. */
        fun abreAjustes(context: Context): Boolean = listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)
            .any { runCatching { context.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
    }
}

class SesionesDelAsistente : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = SesionDelAsistente(this)
}

/**
 * Android exige que un asistente traiga su reconocedor de voz. Este no lo es: contesta siempre que no, sin abrir el
 * micrófono, para que ninguna otra app oiga a través de Arka.
 */
class SinDictado : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback) {
        runCatching { listener.error(if (Build.VERSION.SDK_INT >= 31) SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE else SpeechRecognizer.ERROR_CLIENT) }
    }
    override fun onStopListening(listener: Callback) = Unit
    override fun onCancel(listener: Callback) = Unit
}
