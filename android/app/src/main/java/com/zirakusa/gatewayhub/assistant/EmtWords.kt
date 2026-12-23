package com.zirakusa.gatewayhub.assistant

/** The words of an EMT order: trade sizes, directions and what adds nothing ([EmtOrder] puts them together). Pure. */
internal object EmtWords {
    private const val SIZE = "media|pulgada|una|(?:0\\.5|0\\.75|1|1\\.25|1\\.5|2)(?:in)?"
    private const val TUBE = "(?:(?:en|con|para|de|del|a) )?(?:(?:un|una|el|la|1|este|mi) )?(?:tubo|tubos|tuberia|emt|conduit|cano)(?: (?:emt|conduit|metalico|electrico))*"
    private val sizes = mapOf("media" to "1/2", "0.5" to "1/2", "0.75" to "3/4", "pulgada" to "1", "una" to "1", "1" to "1", "1.25" to "1-1/4", "1.5" to "1-1/2", "2" to "2")
    val hint = Regex("dobl|tubo|tuber|cano|caño|emt|conduit|stub|subida|bajada|desv|offset|bayoneta|silla|saddle|espalda|back to back|curva|codo")
    val dirs = mapOf("arriba" to "up", "sube" to "up", "subiendo" to "up", "abajo" to "down", "baja" to "down", "bajando" to "down",
        "derecha" to "right", "izquierda" to "left", "frente" to "front", "adelante" to "front", "atras" to "back", "fondo" to "back")
    private val verbs = ("dobla|doblo|doblar|doblame|doblado|doblando|doblez|dobleces|curva|curvas|gira|marco|marca|marcas|marcar|corto|cortar|corta|hacia|luego|despues|recorrido|ruta|" +
        "pulgadas|medidas|medida|largo|corte|otra|vez|hazlo|emt|van|quedan|haga").split('|')
    val NOISE = Rest.NOISE + verbs

    /** The size said, taken out of [t]: «en tubo de media», «en tres cuartos», «emt de una pulgada»; "" when only «tubo» was said, null when neither. */
    fun size(t: Rest): String? {
        val tube = t.take("$TUBE(?: de| del)? ($SIZE)") ?: t.take(TUBE)?.let { listOf("", "") }
        val said = tube?.get(1).orEmpty().ifEmpty { t.take("en (media|0\\.5(?:in)?|0\\.75(?:in)?|1in|1\\.25(?:in)?|1\\.5(?:in)?)")?.get(1).orEmpty() }
        return if (said.isEmpty()) tube?.let { "" } else sizes.getValue(said.removeSuffix("in"))
    }
}
