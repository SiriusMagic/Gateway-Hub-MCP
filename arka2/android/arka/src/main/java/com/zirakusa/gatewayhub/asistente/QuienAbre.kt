package com.zirakusa.gatewayhub.asistente

import android.service.voice.VoiceInteractionSession

/**
 * Qué hacer según quién abre el panel. Cualquier app que esté en pantalla puede pedir a Android que enseñe el asistente
 * (`Activity.showAssist`), con los datos que quiera. Android lo marca, y a esas no se les abre. Los datos no se leen nunca.
 */
enum class QuienAbre {
    /** Otra app: ni se ve ni escucha. */
    OTRA_APP,
    /** El gesto o el botón del teléfono: se ve y escucha. */
    LA_PERSONA,
    /** Android, sin decir cómo: se ve, y el micrófono espera a un toque. */
    NO_SE_SABE;

    companion object {
        fun de(origen: Int) = when {
            origen and (VoiceInteractionSession.SHOW_SOURCE_APPLICATION or VoiceInteractionSession.SHOW_SOURCE_ACTIVITY) != 0 -> OTRA_APP
            origen and (VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE or VoiceInteractionSession.SHOW_SOURCE_PUSH_TO_TALK) != 0 -> LA_PERSONA
            else -> NO_SE_SABE
        }
    }
}
