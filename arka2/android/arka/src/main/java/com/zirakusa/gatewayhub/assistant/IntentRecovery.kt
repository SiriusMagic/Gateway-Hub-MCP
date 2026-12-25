package com.zirakusa.gatewayhub.assistant

/**
 * Why a phrase could not be taught. In Arka 1.1.2 a model could also propose what a phrase meant («Regenerar con tu IA»);
 * in Arka 2 only the person teaches one, by hand: nothing a model writes becomes an order.
 */
internal enum class RecoveryFailure { FORMAT, NOT_ALLOWED, VARIANTS, COLLISION, REJECTED }

internal object IntentRecovery {
    const val LUCIA = "lucia"
    /** Which app an intent belongs to («lucia» for her own). */
    fun appOf(intent: String) = DatasetIntents.app(intent) ?: LUCIA
}
