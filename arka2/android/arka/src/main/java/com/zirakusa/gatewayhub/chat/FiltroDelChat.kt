package com.zirakusa.gatewayhub.chat

import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.ArkaOrders
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.Command
import com.zirakusa.gatewayhub.assistant.MediaKey
import com.zirakusa.gatewayhub.assistant.Parser
import com.zirakusa.gatewayhub.assistant.Words

/**
 * Qué se queda Arka y qué va al modelo. Las reglas de 1.1.2 suponen que todo lo dicho es una orden («escribe un poema» era
 * un mensaje para «poema»); en un chat con un modelo, casi todo es charla. Este filtro va después de las reglas y no las
 * cambia: solo deja pasar lo que de verdad parece una orden. Ante la duda, el modelo. Puro.
 *
 * Las frases de las dos partes están en las pruebas: `charla.txt` y las de `Examples`.
 */
internal object FiltroDelChat {
    /** Lo que se le pide a un modelo: escribir, explicar, traducir. */
    private val pideTexto = Regex("^(?:por favor )?(?:traduce|traducir|traduceme|explica|explicame|redacta|redactame|corrige|corrigeme|resume|resumeme|" +
        "escribe(?:me)? (?:un|una|el|la|los|las|unos|unas|algo|en|como|sobre) (?!mensaje a |mensaje para |mensaje al |sms |whatsapp )|" +
        "como (?:se|puedo|pongo|hago|hacer|funciona|funcionan|crear|poner|uso|usar) (?!llama esta|llama la cancion|llama lo que)|" +
        "por que|que significa|que quiere decir|que diferencia|ponte|ponle (?:titulo|nombre|comas|tildes|punto)|imagina|inventa|actua|compara)\\b")
    /** Palabras de trabajar con un texto o con código. */
    private val deTexto = Regex("\\b(?:textos?|parrafos?|frases?|oracion(?:es)?|poemas?|versos?|ensayos?|ejemplos?|(?<!(?:queda al|queda en el|saldo del) )codigo(?! qr| (?=[a-z -]*[2-9])[a-z0-9]{4}[ -]?[a-z0-9]{4}$)|python|javascript|java|html|sinonimos?|" +
        "antonimos?|redaccion|ortografia|gramatica|mayusculas|minusculas|comas|tildes|metaforas?|adjetivos?|titulares|dialogo|guion|escena|" +
        "(?:en|al|del) (?:ingles|frances|aleman|italiano|portugues|espanol|chino|japones))\\b")
    /** Nombrar la música quita la duda. */
    private val deMusica = Regex("\\b(?:musica|cancion(?:es)?|temas?|pistas?|discos?|album(?:es)?|artistas?|playlists?|stone|spotify|youtube|reproduccion|reproductor|podcasts?|radio|" +
        "lista de reproduccion|recomendaciones|mix|play|audio|video)\\b")

    /** «Manda a Luis a dormir» no es un mensaje: no dice ni «mensaje» ni «que…». */
    private val mandaAHacer = Regex("^(?:manda|mandale|envia|enviale|escribe|escribele)(?: a| al)? (?!(?:un |el )?(?:mensaje|sms|texto|whatsapp)\\b)(?:(?!que |diciendo ).)*? (?:a|al|para) \\S+")
    /** «Llama la atención», «marca la diferencia», «marca un antes y un después»; «marca el 099…» y «marca el número…» sí llaman. */
    private val noEsMarcar = Regex("^(?:llama|llamar|marca|marcar) (?:la|el|los|las|un|una|unos|unas|en|con|como|si|esto|eso|todas?|todos?) (?!(?:numero |telefono )?[0-9])")
    /** «Crea una nota musical», «haz una nota aclaratoria»: ahí «nota» no es la de Notas. */
    private val notaDeOtraCosa = Regex("^(?:crea|haz|escribe|guarda|nueva)(?: una)? nota (?:musical|musicales|aclaratoria|informativa|periodistica|de prensa|de voz|al pie|a pie|final|media|alta|baja|perfecta|maxima|minima|adhesiva|simple|formal|bonita|graciosa|corta|larga|breve)\\b")

    /** «Recuerda que te pedí un resumen», «recuerda que eres mi profesor»: le habla al modelo de esta conversación. */
    private val leRecuerda = Regex("^(?:oye |por favor |y |pero )*recuerda que (?:(?:ya|antes|hace un rato|al principio|siempre|nunca|no|tambien) )*(?:te|tu|eres|estas|debes|deberias|puedes|tienes|" +
        "dijiste|quedamos|hablamos|hablabamos|estamos|estabamos|(?:me|nos) (?:dijiste|diste|explicaste|pediste|preguntaste|prometiste|contaste|ibas|estas|estabas|tienes|debes)|" +
        "lo que (?:te|me|nos|dij|ped|habl)|(?:me |nos |lo |la )?(?:seas|respondas|contestes|uses|hables|escribas|expliques|digas|inventes|repitas)|" +
        "(?:quiero|queria|necesito|pedi) (?:un|una) (?:resumen|texto|respuesta|lista|tabla|explicacion)|" +
        // «No puedes usar tablas»: las reglas ya quitaron «puedes».
        "no \\S+[aei]r)\\b")

    private const val ABRIR = "(?:abre|abrir|abreme|abras|inicia|iniciar|lanza|ejecuta|entra a|entra en|ve a|ir a|llevame a|muestra|muestrame|ensename|pon|sal de|cierra|cerrar|cierrame|quita)"
    private val abrir = Regex("^(?:quiero |quiero que |puedes |por favor )?$ABRIR\\b")
    private val conArticulo = Regex("^(?:quiero |quiero que |puedes |por favor )?$ABRIR (?:el|la|los|las|un|una|unos|unas|mi|mis|tu|tus|su|este|esta|ese|esa) (?!app |aplicacion )")

    // Palabras que puede llevar cada pregunta corta. Si sobra una, pregunta otra cosa: «¿qué tiempo tarda un huevo?».
    private const val RELLENO = "que cual como es son el la los las lo de del al a en y me se te mi mis tu tus hay esta estan por favor dime di sabes puedes decir decirme ver quiero saber ahora ahorita mismo hoy actual oye hola"
    private const val CUANDO = "manana pasado tarde noche dia dias semana fin mes proximo proxima proximos siguiente este lunes martes miercoles jueves viernes sabado domingo"
    private fun palabras(vararg p: String) = p.flatMap { it.split(' ') }.toSet()
    private val TIEMPO = palabras(RELLENO, CUANDO, "tiempo clima temperatura hace hara haria va ira llover llovera lluvia llueve lloviendo nevar nieve frio calor viento grados pronostico necesito paraguas afuera fuera tal estara")
    private val HORA = palabras(RELLENO, "hora horas tienes dices marca reloj digas")
    private val FECHA = palabras(RELLENO, "dia fecha estamos semana mes ano hoy tenemos")
    private val AGENDA = palabras(RELLENO, CUANDO, "tengo agenda calendario evento eventos reunion reuniones cita citas pendiente pendientes plan planes para algo compromisos hacer recordatorios")
    private val DIA = palabras(RELLENO, CUANDO, "buenos buenas resumen resumeme dame haz muestrame cuentame novedades agenda pendientes tengo mocos arka")
    private val RECOMENDADO = palabras(RELLENO, "recomienda recomiendame recomendaciones recomendacion recomendada recomendadas recomendado sugiere sugiereme sugerencias pon ponme reproduce toca musica cancion canciones temas stone una un algo mix diario dia descubre descubrimientos para escuchar unas")

    private val queDiga = Regex("^((?:\\S+\\s+){0,4}?(?:an[oó]ta(?:me)?|ap[uú]nta(?:me)?|toma nota|nueva nota|(?:guarda|crea|haz|escribe)(?:me)? una nota))\\s*[,:]?\\s+" +
        "(?:que|donde)\\s+(?:diga|ponga)(?:\\s+que)?\\s*:?\\s+(?=\\S)", RegexOption.IGNORE_CASE)
    private val recuerda = Regex("^\\s*(?:por favor,?\\s+)?recuerda\\s+que\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val sobreMi = Regex("^(?:yo )?(?:soy|me llamo|me dicen|me gusta\\w*|no me gusta\\w*|me encanta\\w*|prefiero|odio|vivo|trabajo|naci|tengo|no tengo|hablo|uso|no como|mi|mis)\\b")
    private val fecha = Regex("\\b(?:hoy|manana|pasado|lunes|martes|miercoles|jueves|viernes|sabado|domingo|a las?|tengo que|semana|mes que viene|debo|cita|reunion)\\b")

    /** «Recuerda que soy zurdo» es un dato para la memoria; «recuerda que mañana compro pan», una nota, como en 1.1.2. */
    fun aLaMemoria(texto: String): String = recuerda.find(texto)?.groupValues?.get(1)
        ?.takeIf { d -> Words.normalize(d).let { sobreMi.containsMatchIn(it) && !fecha.containsMatchIn(it) } }?.let { "guarda en tu memoria que $it" } ?: texto

    /** «Crea una nota que diga comprar leche» → «Crea una nota comprar leche»: las reglas guardaban «diga comprar leche». */
    fun sinQueDiga(dicho: String): String = queDiga.replace(dicho.trim()) { it.groupValues[1] + " " }

    private fun solo(t: String, permitidas: Set<String>) = t.split(' ').all { it.isBlank() || it in permitidas }

    private val cuenta = Regex("^[0-9a-z√π+\\-*/^().,% ]+$")
    private val funcion = Regex("(?:sqrt|sin|cos|tan|log|ln|abs|pi|e|mod)")

    /**
     * Si [c], lo que las reglas entendieron de [dicho], es para Arka. [musicaAntes]: lo último de este chat fue música, y
     * «otra» o «sigue» hablan de ella. [suena]: suena un reproductor de la familia. [herramientas]: Arka puede usar las de
     * esa app. [tieneApp]: hay un icono con ese nombre en el teléfono.
     */
    fun esOrden(dicho: String, c: Command, musicaAntes: Boolean = false, suena: Boolean = false, herramientas: (String) -> Boolean = { true },
        tieneApp: (String) -> Boolean = { false }): Boolean {
        val t = Words.normalize(dicho)
        val n = t.split(' ').size
        if (c.action in setOf(Action.UNKNOWN, Action.CHAT, Action.PHONE_MCP)) return false
        if (c["follow"] != null || c.action == Action.UNDO) return true
        // «Abre código», «haz una página en html»: aquí esas palabras no son de un texto. Solo abren Código.
        if (c["page"] == "CODE" || c["page"] == "CODE_NEW" || c["page"] == "REVIEW" || c["page"].orEmpty().startsWith("PHONE_SERVER")) return true
        if (Parser.gigasScreen(t) != null) return true
        // «Analiza la aplicación de la ley» no habla de ninguna app: eso es para el modelo.
        if (c["page"] == "REVIEW_APP") return ArkaOrders.reviewed(dicho).let { r -> r.any(tieneApp) || ArkaOrders.asksWhatAppCan(dicho) && r.any { it.split(' ').size <= 3 } }
        // «¿Por qué no suena esta canción?» es una frase fija para Stone; los demás «por qué» son del modelo.
        if (c["tool"] != "stone_troubleshoot" && pideTexto.containsMatchIn(t)) return false
        // El texto de un mensaje o de una nota es de la persona: puede hablar de poemas o de código.
        val llevaTexto = c.action == Action.MESSAGE && c["text"] != null || c.action == Action.NOTE || c.action == Action.REMEMBER || c.action == Action.WEB_SEARCH ||
            c["tool"] in LLEVAN_TEXTO
        if (!llevaTexto && deTexto.containsMatchIn(t)) return false
        return when (c.action) {
            Action.OPEN, Action.CLOSE -> abre(t, n, c, tieneApp)
            Action.MESSAGE -> !mandaAHacer.containsMatchIn(t) && c["who"].orEmpty().let { quien -> quien.split(' ').size <= 3 && Regex("\\b(?:a|al|para)(?: el| la| mi| mis)? ${Regex.escape(quien.removePrefix("mi ").removePrefix("la ").removePrefix("el "))}\\b").containsMatchIn(t) }
            Action.CALL -> c["who"].orEmpty().let { quien -> quien.split(' ').size <= 3 || quien.any(Char::isDigit) } &&
                !noEsMarcar.containsMatchIn(t)
            Action.PLAY_MUSIC -> c["query"].let { q -> q == null || deMusica.containsMatchIn(t) && n <= 12 || cancion(if ("escuchar a " in t) q.removePrefix("a ") else q) }
            Action.PLAY_RECOMMENDED -> solo(t, RECOMENDADO) && (deMusica.containsMatchIn(t) || "recomendacion" in t || "algo" in t)
            Action.MEDIA -> deMusica.containsMatchIn(t) || n > 2 || musicaAntes ||
                c["key"] == MediaKey.PAUSE.name && (suena || t in PAUSAS)
            Action.WEATHER -> solo(t, TIEMPO)
            Action.TIME -> solo(t, HORA)
            Action.DATE -> solo(t, FECHA)
            Action.AGENDA -> solo(t, AGENDA)
            Action.TODAY -> solo(t, DIA) && t !in setOf("haz un resumen", "dame un resumen", "resumen", "haz resumen")
            Action.NOTE -> !notaDeOtraCosa.containsMatchIn(t) && !leRecuerda.containsMatchIn(t) && !Regex("^(?:escribe|haz|crea|genera) (?:me )?una nota (?:de|sobre) |\\b(?:este texto|del texto|ideas principales|lo que te|lo que me|lo anterior|lo que dij)").containsMatchIn(t)
            // «Vamos a contar una historia», «memoriza este poema»: es para el modelo.
            Action.COUNT -> !Regex("\\b(?:historias?|cuentos?|chistes?|anecdotas?|secretos?|algo|mentiras?|que|hasta|elecciones|palabras|letras)\\b").containsMatchIn(t)
            Action.REMEMBER -> !Regex("^(?:oye |por favor )?memoriza (?:este|esta|esto|estos|estas|ese|esa|eso|lo|el siguiente|la siguiente|los siguientes|las siguientes)\\b").containsMatchIn(t)
            Action.TOOL -> herramienta(t, n, c, herramientas)
            else -> true
        }
    }

    /** «Abre Reloj», «Spotify»; no «reloj de arena» ni «cierra el párrafo». */
    private fun abre(t: String, n: Int, c: Command, tieneApp: (String) -> Boolean): Boolean {
        val app = c["app"]?.let(Catalog::byId)
        if (app != null) return abrir.containsMatchIn(t) && n <= 6 || t == Words.normalize(app.name) || n == 1
        val nombre = c["app_name"].orEmpty().trim()
        return abrir.containsMatchIn(t) && !Regex("^(?:quiero |por favor )?(?:muestra|muestrame|ensename|pon|quita) ").containsMatchIn(t) &&
            nombre.split(' ').size in 1..3 && (!conArticulo.containsMatchIn(t) || tieneApp(nombre))
    }

    /** «Pon Soda Stereo» sí; «pon un ejemplo», «pon esto…», «toca madera» no. */
    private fun cancion(q: String) = q.split(' ').size <= 6 &&
        !Regex("^(?:un|una|unos|unas|esto|eso|este|esta|ese|esa|tu|tus|mi|su|nota|notas|atencion|cuidado|madera|serio|orden|fin|en|al|a|mas|menos|[0-9]+) |^(?:nota|esto|eso|madera|serio|atencion|orden|fin)$").containsMatchIn(q)

    private fun herramienta(t: String, n: Int, c: Command, puede: (String) -> Boolean): Boolean {
        val app = c["app"].orEmpty(); val tool = c["tool"].orEmpty()
        if (tool == "calc_evaluate") {
            val e = c["arg:expression"].orEmpty().lowercase()
            if (!cuenta.matches(e) || e.replace(funcion, "").any(Char::isLetter)) return false
        }
        if (tool == "playlist_create" && !deMusica.containsMatchIn(t) && !Regex("\\blista (?:llamada|con el nombre|que se llame) ").containsMatchIn(t)) return false
        // Lo que el modelo también sabe (cuentas, conversiones, la hora de otra ciudad) solo se lo queda Arka si su app contesta.
        return if (app in SABER || tool == "clock_world_time") puede(app) else n <= 25
    }

    private val SABER = setOf("calculadora", "nivel")
    private val PAUSAS = setOf("pausa", "pon pausa", "ponle pausa", "detente")
    private val LLEVAN_TEXTO = setOf("notes_update", "tasks_create", "sms_send_request", "walkie_send", "qr_create", "calendar_event_create", "notes_search",
        "files_search", "files_rename", "sms_search", "notes_get", "tasks_complete", "tasks_delete", "notes_delete")
}
