package com.zirakusa.gatewayhub.assistant

/**
 * What a model may not do alone ([Origin.MODEL]): it is shown to the person, word for word, and runs only after «sí».
 * Memory (the fact as the model wrote it), answering or hanging up a phone call, and any family tool that changes
 * something and doesn't already ask. Lucía's pages only open, and memory, tasks, servers, trust marks, model settings
 * and chats have no order a model could give. Pure.
 */
internal object OriginRules {
    fun question(c: Command): String? {
        if (c.origin != Origin.MODEL) return null
        return when (c.action) {
            Action.REMEMBER -> "El modelo quiere guardar en tu memoria: «${c["fact"].orEmpty()}». ¿Lo guardo?"
            Action.ANSWER -> "El modelo quiere contestar la llamada. ¿La contesto?"
            Action.HANG_UP -> "El modelo quiere colgar la llamada. ¿La cuelgo?"
            Action.TOOL -> Skills.byTool(c["tool"] ?: return null)
                // A skill with its own question asks anyway; one that only reads (no «hecho») runs.
                ?.takeIf { it.confirm == null && it.done != null }
                ?.let { s -> "El modelo propone: ${s.label}" + args(c) + ". ¿Lo hago?" }
            else -> null
        }
    }

    private fun args(c: Command): String = c.slots.filterKeys { it.substringBefore(':') in setOf("arg", "num", "bool", "dbl") }
        .entries.joinToString(", ") { "${it.key.substringAfter(':')}: ${it.value}" }.let { if (it.isEmpty()) "" else " ($it)" }
}
