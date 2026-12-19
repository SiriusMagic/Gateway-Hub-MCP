package com.zirakusa.gatewayhub.assistant

import android.content.Context
import androidx.core.content.edit

/** Lucía's settings: the name, spoken answers, how she answers and «Permitir MCP local». */
class Prefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    /** One name only («Mocos»); an older saved choice reads as it. */
    val name: WakeName get() = WakeName.from(p.getString("name", null))
    /** «Pausar modelo» (⋮ in «Modelo»): the phone's model stays off until resumed. */
    var modelPaused: Boolean get() = p.getBoolean("model_paused", false); set(v) = p.edit { putBoolean("model_paused", v) }
    /** The chat open last («Asistente», «Modelo» or «API»). */
    var chat: ChatKind get() = ChatKind.from(p.getString("chat", null)); set(v) = p.edit { putString("chat", v.name) }
    var mode: AnswerMode get() = AnswerMode.from(p.getString("mode", null)); set(v) = p.edit { putString("mode", v.name) }
    var rulesWhenLocked: Boolean get() = p.getBoolean("rules_locked", true); set(v) = p.edit { putBoolean("rules_locked", v) }
    /** «Aprender intenciones nuevas»: what the model teaches the rules is kept. On by default. */
    var learnIntents: Boolean get() = p.getBoolean("learn_intents", true); set(v) = p.edit { putBoolean("learn_intents", v) }
    var interpreter: Interpreter get() = Interpreter.from(p.getString("interpreter", null)); set(v) = p.edit { putString("interpreter", v.name) }
    /** Ajustes › Dictado › «Espera al terminar de hablar» ([com.zirakusa.gatewayhub.assistant.asr.ListenPace]). */
    var listenPace: com.zirakusa.gatewayhub.assistant.asr.ListenPace
        get() = com.zirakusa.gatewayhub.assistant.asr.ListenPace.from(p.getString("listen_pace", null))
        set(v) = p.edit { putString("listen_pace", v.name) }
    var voiceAnswers: Boolean get() = p.getBoolean("voice", true); set(v) = p.edit { putBoolean("voice", v) }
    /** Arka › MCP › «Permitir MCP local»: Lucía may run the family apps' tools on the phone. Off by default. */
    var localMcp: Boolean get() = p.getBoolean("local_mcp", false); set(v) = p.edit { putBoolean("local_mcp", v) }
    /** Harness › «MCP para el modelo local»: the «Modelo» chat may use the family's tools (on the phone). On by default. */
    var modelMcp: Boolean get() = p.getBoolean("model_mcp", true); set(v) = p.edit { putBoolean("model_mcp", v) }
    /** Harness › «MCP para la API»: the «API» chat may use them; what they read goes to the API. Off by default. */
    var apiMcp: Boolean get() = p.getBoolean("api_mcp", false); set(v) = p.edit { putBoolean("api_mcp", v) }
}
