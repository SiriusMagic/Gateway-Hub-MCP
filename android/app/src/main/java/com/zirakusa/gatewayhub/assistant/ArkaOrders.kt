package com.zirakusa.gatewayhub.assistant

/**
 * Arka's own pages by voice or text (Lucía's intents for Arka 1.0's features): «mide la velocidad del modelo» opens
 * Benchmark, «ajustes del modelo» the model's settings. They only open a page: every change there is the person's.
 * Pure; [t] is the normalized text ([Words.normalize]).
 */
internal object ArkaOrders {
    enum class Page { BENCH, MODEL_SETTINGS }

    private const val OPEN = "(?:(?:abre|abrir|abreme|muestra|muestrame|ensename|ve a|ir a|llevame a|entra a|entra en|ver)(?: el| la| los| las| mis| mi)? )?"
    private val bench = Regex("^$OPEN(?:benchmark|banco de pruebas|prueba de velocidad del modelo)$|" +
        "^(?:mide|medir|mideme|prueba|probar|haz|hazme|corre|ejecuta|calcula)(?: la| el| un| una)? (?:velocidad|rendimiento|benchmark|prueba de velocidad)" +
        "(?: del modelo| del modelo local| de la ia| de la ia local)?$|^(?:que tan|cuan) rapido (?:va|es|corre) el modelo(?: local)?$")
    private val modelSettings = Regex("^$OPEN(?:ajustes|configuracion|parametros|opciones) del modelo(?: local)?$|" +
        "^(?:configura|configurar|ajusta|ajustar)(?: el)? modelo(?: local)?$")

    fun page(t: String): Page? = when {
        bench.matches(t) -> Page.BENCH
        modelSettings.matches(t) -> Page.MODEL_SETTINGS
        else -> null
    }
}
