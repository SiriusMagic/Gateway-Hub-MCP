package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma

/** One tool the person can give a phrase to: its intent, what it does in Spanish and the app («Sistema» for Mocos'). */
internal data class ToolChoice(val intent: String, val label: String, val app: String)

/**
 * Every tool of the family that a phrase can be taught to, in Spanish and grouped by app (Sistema first, then the apps in
 * the catalog's order). Intents with a name or message template («llama a {contacto}») are left out: a fixed phrase
 * would always call the same person. Pure.
 */
internal object ToolChoices {
    const val SYSTEM = "Sistema"

    private val spanish: List<ToolChoice> by lazy {
        val order = listOf(IntentRecovery.LUCIA) + Catalog.apps.map { it.id }
        DatasetIntents.canonical.keys.filter { DatasetIntents.template(it)?.let(Templates::has) != true }.map { id ->
            val label = Examples.rules.firstOrNull { DatasetIntents.of(it) == id }?.label ?: DatasetIntents.canonical.getValue(id)
            val app = IntentRecovery.appOf(id)
            ToolChoice(id, label.replaceFirstChar(Char::uppercase), Catalog.apps.firstOrNull { it.id == app }?.name ?: SYSTEM)
        }.sortedWith(compareBy({ order.indexOf(IntentRecovery.appOf(it.intent)).let { i -> if (i < 0) order.size else i } }, { it.app }, { it.label }))
    }
    private val english: List<ToolChoice> by lazy {
        spanish.map { it.copy(label = SkillWords.nombre(it.intent) ?: it.label, app = if (it.app == SYSTEM) "Phone" else it.app) }
    }

    /** In the language Arka speaks; the phrases stay in Spanish. */
    val all: List<ToolChoice> get() = if (Idioma.ingles) english else spanish
}
