package com.zirakusa.gatewayhub.chat

import android.content.res.Resources
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.Idioma.t
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.AndroidHands
import com.zirakusa.gatewayhub.assistant.ArkaOrders
import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.Command
import com.zirakusa.gatewayhub.assistant.Confirmation
import com.zirakusa.gatewayhub.assistant.Conversation
import com.zirakusa.gatewayhub.assistant.FamilyApp
import com.zirakusa.gatewayhub.assistant.Guardia
import com.zirakusa.gatewayhub.assistant.Hands
import com.zirakusa.gatewayhub.assistant.Intents
import com.zirakusa.gatewayhub.assistant.OutsidePlayers
import com.zirakusa.gatewayhub.assistant.PhoneSpeech
import com.zirakusa.gatewayhub.assistant.Reply
import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.StoneOrder
import com.zirakusa.gatewayhub.assistant.Talk
import com.zirakusa.gatewayhub.assistant.ToolStatus
import com.zirakusa.gatewayhub.assistant.Turn
import com.zirakusa.gatewayhub.assistant.WakeName
import com.zirakusa.gatewayhub.assistant.Words
import java.util.UUID
import org.json.JSONObject

/**
 * Cómo quedó una orden. Solo [HECHO] está hecho. [ESPERA]: la app la recibió, pero falta que la persona la confirme allí.
 * [PREGUNTA]: Arka espera un «sí», un número o un nombre. [PERMISO]: falta un permiso de Android.
 */
enum class Estado { HECHO, ESPERA, PREGUNTA, PERMISO, FALLO }

/**
 * Una respuesta de Arka para el chat. [app]: quien la hizo («Reloj»), o null si fue Arka. [pide]: el permiso que falta.
 * [pagina]: la página de la app que hay que abrir ([PRUEBA], [MODELOS], [MEMORIA]…). [reemplaza]: la respuesta anterior que corrige.
 */
data class Respuesta(val id: String, val texto: String, val app: String?, val estado: Estado, val pide: String? = null,
    val pagina: String? = null, val reemplaza: String? = null,
    /** Una pregunta de sí o no (y no «¿a quién?»). */
    val siONo: Boolean = false,
    /** Se abrió otra app: el panel del asistente se quita de delante. */
    val abre: Boolean = false)

const val PRUEBA = "prueba"
const val MODELOS = "modelos"
/** Las de Arka, en Ajustes. */
const val MEMORIA = "memoria"
const val SALIDA = "salida"
const val SEGURIDAD = "seguridad"
const val TAREAS = "tareas"
const val CODIGO = "codigo"
/** Igual, con lo que dijo la persona ya escrito y sin enviar. */
const val CODIGO_NUEVO = "codigo_nuevo"
const val REVISAR = "revisar"
/** Con la app que se nombró. */
const val REVISAR_APP = "revisar_app"
const val SERVIDOR = "servidor"
/** La misma página, que además cambia quién contesta y dice cómo quedó. */
const val SERVIDOR_USAR = "servidor_usar"
const val SERVIDOR_DEJAR = "servidor_dejar"

/**
 * Las órdenes escritas o dichas en el chat. Solo recibe texto de la persona: lo que escribe el modelo nunca llega aquí.
 * Lo que no es una orden lo dice [entiende] y sigue al modelo como siempre.
 *
 * Una pregunta («¿Llamo a Ana?») vive en un solo chat, un minuto, y se olvida si la persona cambia de chat o le habla al
 * modelo: un «sí» dirigido a otro no hace nada. Se usa desde un solo hilo.
 */
class OrdenesDelChat internal constructor(manos: Hands, /** En el idioma de Arka: cambia si la persona lo cambia. */ internal var textos: Resources, private val reloj: () -> Long = System::currentTimeMillis,
    /** «Permitir MCP local»: sin él, las cuentas y conversiones las contesta el modelo. */
    private val mcp: () -> Boolean = { true },
    /** Si el teléfono tiene un icono con ese nombre ([AndroidHands.hasApp]). */
    private val tieneApp: (String) -> Boolean = { false },
    /** Lo que la persona le corrigió a Arka; null: nada. */
    private val frases: Frases? = null,
    /** El panel del asistente. Con ella, lo dicho nunca vale de «sí»: solo [contestar], que es un toque. */
    private val guardia: Guardia? = null) {
    /** Las manos, apuntando si alguna herramienta contestó «falta que lo confirmen». */
    private inner class Manos(private val m: Hands) : Hands by m {
        override fun tool(app: FamilyApp, name: String, args: JSONObject) = m.tool(app, name, args).also(::mira)
        override fun tracedTool(app: FamilyApp, name: String, args: JSONObject, id: String) = m.tracedTool(app, name, args, id).also(::mira)
        private fun mira(r: JSONObject?) { if (r != null && ToolStatus.isWaiting(r)) falta = true }
    }

    private val manos = Manos(manos)
    private var falta = false
    private var chat: String? = null
    private lateinit var brain: Brain
    private lateinit var estado: AssistantState
    private var preguntaHasta = 0L
    private var salidas = mutableListOf<Respuesta>()
    private var ultima: Respuesta? = null
    private var musica: Respuesta? = null
    /** Vive en su chat: hablar en otro, o con el modelo, no lo corta. */
    private var conteo: Conteo? = null

    init { olvidar() }

    /** Nada de lo anterior cuenta ya: ni preguntas, ni listas, ni cambios que deshacer. */
    fun olvidar() {
        brain = Brain(manos, guardia, reloj)
        estado = AssistantState(brain).also { it.onTurn = ::anota }
        preguntaHasta = 0L
        ultima = null
    }

    private fun entra(enChat: String) { if (chat != enChat) { olvidar(); chat = enChat } }

    /** Si [texto] es para Arka. Lo que no lo es va al modelo, y entonces se olvida lo que estuviera a medias. */
    fun entiende(texto: String, enChat: String): Boolean {
        entra(enChat)
        if (guardia != null && (brain.asking || brain.askingToCall)) olvidar()
        return (cuenta(texto) || esOrden(texto)).also { if (!it) olvidar() }
    }

    /** Hace la orden y dice cómo quedó. Vacío si no era una orden: no se hace nada. */
    fun atender(texto: String, porVoz: Boolean, enChat: String): List<Respuesta> {
        if (!entiende(texto, enChat)) return emptyList()
        if (cuenta(texto)) return conteo!!.oye(texto).let { d -> listOf(Respuesta(UUID.randomUUID().toString(), d.texto, d.app, d.estado)) }
        return recoge { estado.send(ensenada(sinNombre(texto)) ?: FiltroDelChat.sinQueDiga(FiltroDelChat.aLaMemoria(texto)), porVoz) }
    }

    /** La persona tocó «Sí» o «No». Vacío si ya no hay pregunta o pasó su minuto. */
    fun contestar(si: Boolean, enChat: String): List<Respuesta> {
        if (chat != enChat || !(brain.askingToCall || brain.asking && reloj() <= preguntaHasta)) return emptyList()
        return recoge { estado.send(if (si) "si" else "no", false) }
    }

    private fun cuenta(texto: String): Boolean {
        if (conteo?.vencido == true) conteo = null
        return !brain.asking && !brain.askingToCall && texto.length <= MAX_LETRAS && '\n' !in texto && conteo?.takeIf { it.chat == chat }?.cuenta(texto) == true
    }

    /** La persona contestó al permiso que pidió la última respuesta. */
    fun reanudar(concedido: Boolean, enChat: String): List<Respuesta> {
        if (chat != enChat) return emptyList()
        val antes = ultima ?: return emptyList()
        return when (estado.last?.reply?.say) {
            Say.NEED_CALL_PERMISSION -> recoge { estado.finishCallPermission(concedido) { anota(it, reemplaza = antes.id) } }
            Say.NEED_CONTACTS -> if (concedido) recoge { estado.retryContactPermission() } else emptyList()
            else -> emptyList()
        }
    }

    /** La música que se pidió no empezó a sonar: la respuesta corregida, o null si no hay ninguna. */
    fun noSuena(): Respuesta? {
        val m = musica ?: return null
        musica = null
        val aviso = Reply(Say.NOT_PLAYING, listOf(m.app ?: "Stone"))
        estado.late(aviso)
        return m.copy(texto = Talk.text(aviso, textos, Idioma.locale), estado = Estado.FALLO, reemplaza = m.id)
    }

    private fun recoge(hacer: () -> Unit): List<Respuesta> {
        salidas = mutableListOf()
        falta = false
        hacer()
        return salidas
    }

    // ── Qué es una orden ──

    private fun esOrden(texto: String): Boolean {
        val t = texto.trim()
        if (t.length > MAX_LETRAS || '\n' in t) return false
        val dicho = sinNombre(t)
        if (dicho.isBlank()) return false
        if (StoneOrder.choose(estado.last, dicho) != null || contesta(dicho)) return true
        if (frases?.esCharla(t) == true) return false
        if (ensenada(dicho) != null) return true
        val c = brain.commandFor(dicho)
        if (c.action == Action.UNKNOWN && estado.askingCallName && dicho.split(' ').size <= 4 && PhoneSpeech.answerName(dicho) != null) return true
        val plan = Intents.split(dicho, brain::commandFor)
        if (plan.size > 1) return plan.all { esDeArka(it, brain.commandFor(it)) }
        return esDeArka(dicho, brain.commandFor(plan[0]).takeIf { it.action != Action.UNKNOWN } ?: c)
    }

    private fun sinNombre(t: String) = WakeName.strip(t.trim()).let { Conversation.correct(it, estado.last?.said) ?: it }

    /** La orden que la persona le enseñó para [dicho]; nada mientras haya una pregunta abierta. */
    private fun ensenada(dicho: String): String? = if (brain.asking || brain.askingToCall || estado.askingCallName) null
        else frases?.orden(dicho) { brain.commandFor(it).action != Action.UNKNOWN }

    /** «Sí» o «no» a la pregunta que está abierta. */
    private fun contesta(dicho: String): Boolean {
        if (brain.askingToCall) return Confirmation.callAnswer(dicho) != null
        if (!brain.asking || reloj() > preguntaHasta) return false
        val t = Words.normalize(dicho).replace('ñ', 'n')
        return Confirmation.yes.matches(t) || Confirmation.no.matches(t)
    }

    private fun esDeArka(dicho: String, c: Command) = FiltroDelChat.esOrden(dicho, c,
        musicaAntes = estado.last?.command?.action in MUSICA, suena = manos.activePlayer() != null,
        herramientas = { mcp() && manos.installed(Catalog.byId(it)) }, tieneApp = tieneApp)

    // ── Cómo quedó ──

    private fun anota(t: Turn) = anota(t, null)

    private fun anota(t: Turn, reemplaza: String?) {
        val say = t.reply.say
        if (say == Say.CONFIRM) preguntaHasta = reloj() + Brain.CONFIRM_MS
        val pide = PIDE[say]
        val sinHacer = todavia(t)
        if (say == Say.COUNTING && guardia == null) conteo = Conteo(chat.orEmpty(), t.command["title"].orEmpty(), reloj, manos::saveNote)
        val r = Respuesta(
            id = UUID.randomUUID().toString(),
            texto = sinHacer ?: when {
                say == Say.COUNTING -> Conteo.EMPIEZA
                // En el panel se contesta tocando: sin «Di «sí» o «no»».
                say == Say.CONFIRM && guardia != null -> t.reply.args[0]
                else -> Talk.text(t.reply, textos, Idioma.locale)
            },
            app = if (sinHacer != null || say == Say.COUNTING) null else t.app?.name ?: t.command["player"]?.let { OutsidePlayers.Player.valueOf(it).label },
            estado = when {
                sinHacer != null -> Estado.FALLO
                pide != null -> Estado.PERMISO
                say in PREGUNTAS || t.mcp?.code == "AMBIGUOUS_TITLE" -> Estado.PREGUNTA
                say == Say.WEB_QUERY || !t.ok -> Estado.FALLO
                falta || say in FALTA_UN_TOQUE -> Estado.ESPERA
                else -> Estado.HECHO
            },
            pide = pide,
            pagina = if (say == Say.SECURITY) SEGURIDAD else PAGINAS[t.command["page"]].takeIf { say == Say.OPEN_PAGE },
            reemplaza = reemplaza,
            siONo = say == Say.CONFIRM || t.reply.asksToCall,
            abre = t.ok && (say in ABREN || t.command.action in setOf(Action.PHOTO, Action.SCAN, Action.SPEED)),
        )
        falta = false
        salidas += r
        ultima = r
        if (t.command.action in MUSICA) musica = r.takeIf { t.ok && t.command["key"] != "PAUSE" }
    }

    /** Lo que Arka 1.1.2 hacía en una pantalla que aquí todavía no está: se dice, nunca como hecho. */
    private fun todavia(t: Turn): String? = when (t.command.action) {
        Action.ARKA_PAGE -> when (t.command["page"]) {
            in PAGINAS -> null
            ArkaOrders.Page.SKILLS.name -> t("La página de habilidades", "The skills page")
            ArkaOrders.Page.SERVERS.name -> t("La página de servidores MCP", "The MCP servers page")
            else -> t("Esa página", "That page")
        }
        // El conteo vive en un chat: al cerrar el panel se perdería.
        Action.COUNT -> if (guardia == null) null else t("Contar desde aquí", "Counting from here")
        else -> null
    }?.let { textos.getString(R.string.arka2_not_yet, it) }

    companion object {
        /** Más largo que esto no es una orden: es algo para el modelo. */
        const val MAX_LETRAS = 200
        private val PREGUNTAS = setOf(Say.CONFIRM, Say.CONFIRM_CALL, Say.CONFIRM_SPEAKER_CALL, Say.ASK_CALL_CONTACT)
        /** Se abrió el marcador o el mensaje escrito: falta «Llamar» o «Enviar». */
        private val FALTA_UN_TOQUE = setOf(Say.CALLING, Say.MESSAGING)
        private val ABREN = setOf(Say.OPENING, Say.CALLING, Say.MESSAGING, Say.CALL_STARTED, Say.PLAYING_IN, Say.PLAYING_QUERY_IN, Say.SEARCHING_IN, Say.WEB_OPENED)
        private val MUSICA = setOf(Action.PLAY_MUSIC, Action.PLAY_RECOMMENDED, Action.MEDIA)
        const val AJUSTE_BRILLO = "android.permission.WRITE_SETTINGS"
        private val PIDE = mapOf(
            Say.NEED_CALL_PERMISSION to "android.permission.CALL_PHONE",
            Say.NEED_CONTACTS to "android.permission.READ_CONTACTS",
            Say.NEED_PHONE to "android.permission.ANSWER_PHONE_CALLS",
            Say.NEED_WRITE_SETTINGS to AJUSTE_BRILLO,
        )
        private val PAGINAS = mapOf(ArkaOrders.Page.BENCH.name to PRUEBA, ArkaOrders.Page.MODEL_SETTINGS.name to MODELOS,
            ArkaOrders.Page.MEMORY.name to MEMORIA, ArkaOrders.Page.EXIT.name to SALIDA,
            ArkaOrders.Page.TASKS.name to TAREAS, ArkaOrders.Page.CODE.name to CODIGO, ArkaOrders.Page.CODE_NEW.name to CODIGO_NUEVO,
            ArkaOrders.Page.REVIEW.name to REVISAR, ArkaOrders.Page.REVIEW_APP.name to REVISAR_APP,
            ArkaOrders.Page.PHONE_SERVER.name to SERVIDOR, ArkaOrders.Page.PHONE_SERVER_USE.name to SERVIDOR_USAR, ArkaOrders.Page.PHONE_SERVER_STOP.name to SERVIDOR_DEJAR)
    }
}
