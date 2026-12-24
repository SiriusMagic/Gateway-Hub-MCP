package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.agent.MemoryRules

/** Donde se guarda «guarda en tu memoria que…». En Arka 2 todavía no hay ninguna: [AndroidHands] contesta que no pudo. */
interface Memoria {
    fun remember(fact: String): MemoryRules.Change
}
