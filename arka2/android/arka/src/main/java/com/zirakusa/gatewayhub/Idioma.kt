package com.zirakusa.gatewayhub

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * El idioma elegido en Arka: español o inglés. Lo dice la interfaz y se guarda aquí, porque una tarea o una transcripción
 * escriben con la interfaz cerrada. Mientras no lo haya dicho vale el del teléfono: español si es español, si no inglés.
 *
 * Solo cambia lo que Arka contesta. Las órdenes se entienden en español con cualquiera de los dos.
 */
object Idioma {
    private const val PREFS = "idioma"
    private const val CLAVE = "codigo"

    @Volatile var ingles = false; private set
    val locale: Locale get() = if (ingles) Locale.ENGLISH else Locale.forLanguageTag("es")

    fun preparar(context: Context) {
        ingles = !esEspanol(prefs(context).getString(CLAVE, null) ?: context.resources.configuration.locales[0].language)
    }

    fun poner(context: Context, codigo: String) {
        ingles = !esEspanol(codigo)
        prefs(context).edit().putString(CLAVE, if (ingles) "en" else "es").apply()
    }

    /** Los `strings.xml` en el idioma de Arka, que puede no ser el del teléfono. */
    fun textos(context: Context): Context =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Idioma.locale) })

    /** Lo que se dice sin pasar por `strings.xml`. Los dos juntos, para que no falte ninguno. */
    internal fun t(es: String, en: String) = if (ingles) en else es

    /** «es», «es-MX», «es_419». */
    internal fun esEspanol(codigo: String) = codigo.lowercase(Locale.ROOT).split('-', '_')[0] == "es"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Pruebas. */
    internal fun en(ingles: Boolean) { this.ingles = ingles }
}

/** Un texto en los dos idiomas, para las listas que se crean una sola vez. */
internal data class Dos(val es: String, val en: String) {
    override fun toString() = Idioma.t(es, en)
}
