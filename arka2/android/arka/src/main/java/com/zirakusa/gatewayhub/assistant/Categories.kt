package com.zirakusa.gatewayhub.assistant

/**
 * The functional categories of «Reconocimiento de intenciones»: Sistema (the phone itself), Cámara (photos, video and QR),
 * Música (Stone) and Vídeo (Stone Video), then one per remaining family app (Reloj, Teléfono, Notas…). Each intent has
 * a default category; the person can move one ([LearnedRules.overrides]), which never changes what it does. Pure.
 */
internal object Categories {
    const val SISTEMA = "sistema"
    const val CAMARA = "camara"
    const val MUSICA = "musica"
    const val VIDEO = "video"

    /** The four the person can move a rule between, in this order (also the quick filters). */
    val functional = listOf(SISTEMA, CAMARA, MUSICA, VIDEO)

    /** Every category: the four functional ones, then each other app in the catalog's order. */
    val all: List<String> by lazy { functional + Catalog.apps.map { ofApp(it.id) }.filter { it !in functional }.distinct() }

    /** An app's category: Stone is Música, Stone Video is Vídeo, Cámara and QR are Cámara; the rest are themselves. */
    fun ofApp(app: String?): String = when (app) {
        null -> SISTEMA
        "stone" -> MUSICA
        "video" -> VIDEO
        "camara", "qr" -> CAMARA
        else -> app
    }

    /** Lucía's own actions by what they do (the rest of hers are Sistema). */
    private val lucia = mapOf(
        "open_app" to CAMARA, "photo_take" to CAMARA, "qr_scan" to CAMARA,
        "play_from_position" to MUSICA, "play_song" to MUSICA, "play_recommended" to MUSICA, "pause_music" to MUSICA, "next_song" to MUSICA,
        "alarm_set" to "reloj", "timer_set" to "reloj",
        "call" to "telefono", "call_answer" to "telefono", "call_hang_up" to "telefono", "message_send" to "sms",
        "weather_now" to "clima", "agenda_today" to "calendario", "note_add" to "notas", "speed_test" to "redes",
        "math_add" to "calculadora", "math_subtract" to "calculadora",
    )

    /** Where [intent] belongs before any change. */
    fun default(intent: String): String =
        if (intent.startsWith("lucia.")) lucia[intent.removePrefix("lucia.")] ?: SISTEMA else ofApp(DatasetIntents.app(intent))

    /** The app a category's «Abrir» opens (Sistema has none). */
    fun app(category: String): FamilyApp? = when (category) {
        SISTEMA -> null
        MUSICA -> Catalog.byId("stone")
        else -> Catalog.apps.firstOrNull { it.id == category }
    }

    fun valid(category: String) = category in all
}
