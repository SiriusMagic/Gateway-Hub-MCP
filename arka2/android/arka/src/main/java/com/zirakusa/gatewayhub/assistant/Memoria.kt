package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.assistant.agent.MemoryRules

/** Donde se guarda «guarda en tu memoria que…» ([com.zirakusa.gatewayhub.assistant.agent.AgentStore] en la app). */
interface Memoria {
    fun remember(fact: String): MemoryRules.Change
}
