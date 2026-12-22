package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import androidx.core.content.edit

/** [GenerationSettings] per model (its id: the built-in model's name or the linked file's uri), only inside Arka. */
class GenerationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("generation", Context.MODE_PRIVATE)

    fun load(model: String?): GenerationSettings =
        model?.let { GenerationSettings.fromJson(prefs.getString(key(it), null)) } ?: GenerationSettings()

    /** Saved only when valid; returns whether it was. */
    fun save(model: String, settings: GenerationSettings, cores: Int = Runtime.getRuntime().availableProcessors()): Boolean {
        if (settings.problems(cores).isNotEmpty()) return false
        prefs.edit { putString(key(model), settings.toJson().toString()) }
        return true
    }

    fun reset(model: String) = prefs.edit { remove(key(model)) }

    private fun key(model: String) = "m:" + model.hashCode().toUInt().toString(16) + ":" + model.takeLast(60)
}
