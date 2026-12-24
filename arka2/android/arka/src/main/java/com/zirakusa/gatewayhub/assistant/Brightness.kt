package com.zirakusa.gatewayhub.assistant

/**
 * The phone's screen brightness by voice: «baja el brillo», «sube el brillo», «brillo de la pantalla al 40 %», «brillo al
 * máximo». Percent is what the person sees on the phone's slider; Android keeps a raw value (0–255, more on some phones)
 * that grows much faster than the eye notices, so the two are converted with a curve. Pure.
 */
internal object Brightness {
    const val STEP = 20

    sealed interface Change {
        data class To(val percent: Int) : Change
        data class Step(val up: Boolean) : Change
    }

    private const val PHONE = " (?:de la pantalla|del telefono|del celular|del movil)"
    private val screen = "(?:$PHONE)?"
    private val number = Regex("^(?:pon |ponme |cambia |deja |ajusta )?(?:el )?brillo$PHONE (?:al|a|en) (\\d{1,3})(?: por ciento| porciento| %)?$")
    private val word = Regex("^(?:pon |ponme |sube |baja |deja )?(?:el )?brillo$screen (?:al|a|en) (?:el |la )?(maximo|tope|minimo|mitad|medio)$")
    private val step = Regex("^(sube(?:le)?|subir|aumenta|aumentar|mas|baja(?:le)?|bajar|reduce|reducir|disminuye|disminuir|menos|bajame|subeme)(?: (?:un poco )?(?:el |de )?brillo)$screen(?: un poco)?$")

    /**
     * The change [t] (normalized) asks for, or null. A bare «brillo al 40 %» is not here: it is Stone Video's own
     * ([video_set_brightness]); Brain moves it to the phone when no video plays.
     */
    fun take(t: String): Change? {
        number.find(t)?.let { m -> return Change.To(m.groupValues[1].toInt().coerceIn(0, 100)) }
        word.find(t)?.let { m -> return Change.To(when (m.groupValues[1]) { "maximo", "tope" -> 100; "minimo" -> 0; else -> 50 }) }
        step.find(t)?.let { m -> return Change.Step(m.groupValues[1].let { it.startsWith("sub") || it.startsWith("aument") || it == "mas" }) }
        return null
    }

    /** The new percent after [change], from [now]. */
    fun apply(change: Change, now: Int): Int = when (change) {
        is Change.To -> change.percent
        is Change.Step -> (now + if (change.up) STEP else -STEP).coerceIn(0, 100)
    }

    /** The raw value for [percent] on a phone whose brightest is [max]; never 0 (some phones turn the screen black). */
    fun raw(percent: Int, max: Int): Int {
        val p = percent.coerceIn(0, 100) / 100.0
        return (Math.round(max * p * p).toInt()).coerceIn(1, max)
    }

    /** The slider's percent for a [raw] value: the inverse of [raw]. */
    fun percent(raw: Int, max: Int): Int = if (max <= 0) 0 else Math.round(Math.sqrt(raw.coerceIn(0, max).toDouble() / max) * 100).toInt()
}
