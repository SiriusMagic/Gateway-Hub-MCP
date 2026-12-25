package com.zirakusa.gatewayhub.assistant

/**
 * Arka's own pages by voice or text (Lucía's intents for Arka 1.0's features): «mide la velocidad del modelo» opens
 * Benchmark, «ajustes del modelo» the model's settings, «abre la memoria», «tareas programadas», «habilidades» and
 * «servidores MCP» their pages, «salida a internet» its settings. They only open a page: every change there is the
 * person's (no order, tool or model can turn the exit on, or read or delete a key).
 * «Abre Código» opens the projects; «hazme una página web que…» opens them with those words written, not sent.
 * Pure; [t] is the normalized text ([Words.normalize]).
 */
internal object ArkaOrders {
    enum class Page { BENCH, MODEL_SETTINGS, MEMORY, TASKS, SKILLS, SERVERS, EXIT, CODE, CODE_NEW }

    private const val OPEN = "(?:(?:abre|abrir|abreme|muestra|muestrame|ensename|ve a|ir a|llevame a|entra a|entra en|ver)(?: el| la| los| las| mis| mi| tu| tus)? )?"
    private const val MODEL = "(?: del modelo| del modelo local| de la ia| de la ia local)"
    private val bench = Regex("^$OPEN(?:benchmark|banco de pruebas|prueba de velocidad del modelo)$|" +
        "^(?:mide|medir|mideme|prueba|probar|haz|hazme|corre|ejecuta|calcula)(?: la| el| un| una)? " +
        "(?:(?:rendimiento|benchmark)$MODEL?|(?:velocidad|prueba de velocidad)$MODEL)$|^(?:que tan|cuan) rapido (?:va|es|corre) el modelo(?: local)?$")
    private val modelSettings = Regex("^$OPEN(?:ajustes|configuracion|parametros|opciones) del modelo(?: local)?$|" +
        "^(?:configura|configurar|ajusta|ajustar)(?: el)? modelo(?: local)?$")
    private val memory = Regex("^$OPEN(?:memoria|memoria de arka|datos que recuerdas)$|^que (?:recuerdas|sabes) de mi$")
    private val tasks = Regex("^$OPEN(?:tareas programadas|tarea programada)$")
    private val skills = Regex("^$OPEN(?:habilidades|habilidades importadas|skills)$")
    private val servers = Regex("^$OPEN(?:servidores mcp|servidores remotos|mcp remotos)$")

    private val exit = Regex("^$OPEN(?:salida a internet|ajustes de la salida a internet)$|^(?:configura|configurar|ajusta|ajustar)(?: la| mi)? salida a internet$")

    private val code = Regex("^$OPEN(?:codigo|proyectos de codigo|paginas web)$")
    private val newCode = Regex("^(?:haz|hazme|haznos|crea|creame|crear|programa|programame|dise[nñ]a|dise[nñ]ame|construye)(?: un| una| otra| 1)? " +
        "(?:(?:pagina|app|aplicacion)(?: web| html| en html)|web|pagina(?= (?:que|con|para) )|sitio web)(?: .+)?$")

    /** «Hazme una página web con un reloj y pon una alarma a las 7»: todo lo que sigue es de la página, nunca otra orden. */
    fun newPage(raw: String) = newCode.matches(Words.normalize(raw))

    fun page(t: String): Page? = when {
        bench.matches(t) -> Page.BENCH
        modelSettings.matches(t) -> Page.MODEL_SETTINGS
        memory.matches(t) -> Page.MEMORY
        tasks.matches(t) -> Page.TASKS
        skills.matches(t) -> Page.SKILLS
        servers.matches(t) -> Page.SERVERS
        exit.matches(t) -> Page.EXIT
        code.matches(t) -> Page.CODE
        newCode.matches(t) -> Page.CODE_NEW
        else -> null
    }

    private val remember = Regex("^\\s*(?:lucia[,:]?\\s+)?(?:guarda|anota|apunta|añade|agrega)\\s+en\\s+(?:tu|la)\\s+memoria\\s+(?:que\\s+)?(.+)$|" +
        "^\\s*(?:lucia[,:]?\\s+)?(?:memoriza|recuerda siempre)\\s+(?:que\\s+)?(.+)$", RegexOption.IGNORE_CASE)

    /** The fact in «guarda en tu memoria que …», «memoriza que …», «recuerda siempre que …», kept as said ([raw]). */
    fun fact(raw: String): String? {
        // «Lucía» with or without its accent; the replacement keeps every position, so the fact is cut from [raw].
        val m = remember.find(raw.replace('í', 'i').replace('Í', 'I')) ?: return null
        val group = m.groups.drop(1).firstOrNull { it != null && it.value.isNotBlank() } ?: return null
        return com.zirakusa.gatewayhub.assistant.agent.MemoryRules.clean(raw.substring(group.range))
    }
}
