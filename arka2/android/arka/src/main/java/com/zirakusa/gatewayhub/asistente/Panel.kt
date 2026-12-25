package com.zirakusa.gatewayhub.asistente

import com.zirakusa.gatewayhub.Idioma.t
import com.zirakusa.gatewayhub.chat.CODIGO
import com.zirakusa.gatewayhub.chat.CODIGO_NUEVO
import com.zirakusa.gatewayhub.chat.REVISAR
import com.zirakusa.gatewayhub.chat.REVISAR_APP
import com.zirakusa.gatewayhub.chat.SERVIDOR_DEJAR
import com.zirakusa.gatewayhub.chat.SERVIDOR_USAR
import com.zirakusa.gatewayhub.chat.Estado
import com.zirakusa.gatewayhub.chat.Respuesta
import java.util.concurrent.atomic.AtomicInteger

/** Si el teléfono está bloqueado. Se pregunta cada vez: nadie guarda la respuesta. */
fun interface Candado { fun bloqueado(): Boolean }

/** Las órdenes de Arka, las mismas que en el chat. [vale] se mira justo antes de cada una y de cada «sí». */
interface Ordenes {
    /** Null: no es una orden, es para el modelo. */
    fun oye(texto: String, vale: () -> Boolean, listo: (Result<List<Respuesta>?>) -> Unit)
    fun contesta(si: Boolean, vale: () -> Boolean, listo: (Result<List<Respuesta>>) -> Unit)
    fun olvida()
}

/** El micrófono y el modelo de voz. Los avisos llegan en cualquier hilo. */
interface Oido {
    enum class Fallo { SIN_PERMISO, SIN_MODELO, SIN_MEMORIA, SIN_MICROFONO, SILENCIO }
    interface Oyente {
        /** 0–1. */
        fun nivel(n: Float)
        fun vaEntendiendo(texto: String)
        /** El micrófono ya está suelto; falta escribir lo último. */
        fun escribiendo()
        fun dicho(texto: String)
        fun falla(f: Fallo)
    }
    /** [sigue] se mira mientras escucha: en cuanto dice que no, suelta el micrófono y no entrega nada. */
    fun empieza(sigue: () -> Boolean, o: Oyente)
    /** Suelta el micrófono y escribe lo oído hasta ahora. */
    fun acaba()
    /** Suelta el micrófono y tira lo oído. */
    fun suelta()
}

/** El modelo del chat, solo el del teléfono y solo si ya está cargado. */
fun interface Modelo {
    sealed interface Dice { data class Texto(val texto: String) : Dice; data object NoEsta : Dice; data object Ocupado : Dice; data object Fallo : Dice }
    /** Devuelve cómo pararlo. */
    fun pide(texto: String, listo: (Dice) -> Unit): () -> Unit
}

/** Adónde lleva «Seguir en Arka». */
sealed interface Destino {
    data object Arka : Destino
    /** Lo dicho, en la caja del chat y sin enviar. */
    data class Dicho(val texto: String) : Destino
    data class Pagina(val pagina: String) : Destino
}

enum class Fase { BLOQUEADO, QUIETO, ESCUCHA, ESCRIBE, PIENSA, PREGUNTA }

/** Todo lo que se ve. Bloqueado no lleva ningún texto de la persona. */
data class Vista(val fase: Fase, val dicho: String = "", val respuesta: String = "", val app: String? = null, val fallo: Boolean = false,
    val destino: Destino = Destino.Arka)

/**
 * El panel del asistente, sin Android: qué se enseña y qué se hace. Todo en el hilo de la interfaz; [enInterfaz] trae a él
 * lo que llega de fuera.
 *
 * Cada vez que se abre, se cierra o se bloquea empieza un turno nuevo, y lo que venga de uno anterior no hace ni enseña nada.
 */
class Panel(private val candado: Candado, private val ordenes: Ordenes, private val oido: Oido, private val modelo: Modelo,
    private val enInterfaz: (() -> Unit) -> Unit, private val pinta: (Vista) -> Unit, private val nivel: (Float) -> Unit,
    private val cierra: () -> Unit, private val abreArka: (Destino) -> Unit,
    /** Hace algo al cabo de unos ms (cerrar tras abrir otra app). */
    private val luego: (Long, () -> Unit) -> Unit) {
    private val turno = AtomicInteger()
    @Volatile private var abierto = false
    private var paraModelo: (() -> Unit)? = null
    var vista = Vista(Fase.QUIETO); private set
    /** La última respuesta, por si Arka la corrige («no empezó a sonar»). */
    private var ultima: Respuesta? = null

    /** Este turno sigue y el teléfono no está bloqueado. Desde cualquier hilo. */
    private fun vale(mio: Int): () -> Boolean = { abierto && turno.get() == mio && !candado.bloqueado() }

    private fun pon(v: Vista) { vista = v; pinta(v) }

    /** Lo que llega de otro hilo: solo si el turno sigue, y con el candado mirado otra vez antes de enseñarlo. */
    private fun alVolver(mio: Int, hacer: () -> Unit) = enInterfaz {
        if (abierto && turno.get() == mio) { if (candado.bloqueado()) bloquea() else hacer() }
    }

    /** Lo suelta todo: micrófono, modelo, órdenes en cola, preguntas y lo que se veía. */
    private fun corta(v: Vista) {
        turno.incrementAndGet()
        oido.suelta()
        paraModelo?.invoke(); paraModelo = null
        ordenes.olvida()
        ultima = null
        nivel(0f)
        pon(v)
    }

    /** [escuchar]: solo cuando lo abrió el gesto del teléfono. */
    fun abre(escuchar: Boolean) {
        abierto = true
        if (candado.bloqueado()) return corta(Vista(Fase.BLOQUEADO))
        corta(Vista(Fase.QUIETO))
        if (escuchar) escucha()
    }

    /** Se fue de la pantalla, sea por lo que sea. */
    fun cerrado() { abierto = false; corta(Vista(Fase.QUIETO)) }

    /** La pantalla se apagó o el teléfono se bloqueó. */
    fun bloquea() { if (abierto) corta(Vista(Fase.BLOQUEADO)) }

    /** Otra cosa tapa el panel: el micrófono no se queda abierto. Lo que ya se había dicho sigue. */
    fun pierdeElFoco() { if (vista.fase == Fase.ESCUCHA) { turno.incrementAndGet(); oido.suelta(); nivel(0f); pon(Vista(Fase.QUIETO)) } }

    /** El botón del micrófono: escuchar, o «ya terminé». */
    fun tocaMicrofono() {
        if (candado.bloqueado()) return bloquea()
        if (vista.fase == Fase.ESCUCHA) oido.acaba() else escucha()
    }

    private fun escucha() {
        // Hablar otra vez deja sin contestar la pregunta que hubiera: se olvida.
        if (vista.fase == Fase.PREGUNTA) ordenes.olvida()
        paraModelo?.invoke(); paraModelo = null
        val mio = turno.incrementAndGet()
        pon(Vista(Fase.ESCUCHA))
        oido.empieza(vale(mio), object : Oido.Oyente {
            override fun nivel(n: Float) = enInterfaz { if (turno.get() == mio && vista.fase == Fase.ESCUCHA) this@Panel.nivel(n) }
            override fun vaEntendiendo(texto: String) = alVolver(mio) { if (vista.fase == Fase.ESCUCHA) pon(vista.copy(dicho = texto)) }
            override fun escribiendo() = alVolver(mio) { nivel(0f); pon(vista.copy(fase = Fase.ESCRIBE)) }
            override fun dicho(texto: String) = alVolver(mio) { nivel(0f); if (texto.isBlank()) falla(Oido.Fallo.SILENCIO) else entiende(texto.trim(), mio) }
            override fun falla(f: Oido.Fallo) = alVolver(mio) {
                nivel(0f)
                pon(Vista(Fase.QUIETO, respuesta = deFallo(f), fallo = f != Oido.Fallo.SILENCIO,
                    destino = if (f == Oido.Fallo.SIN_PERMISO || f == Oido.Fallo.SIN_MODELO) Destino.Pagina(PAGINA) else Destino.Arka))
            }
        })
    }

    private fun entiende(texto: String, mio: Int) {
        pon(Vista(Fase.PIENSA, dicho = texto))
        ordenes.oye(texto, vale(mio)) { r -> alVolver(mio) {
            r.fold({ filas -> if (filas == null) alModelo(texto, mio) else contestado(filas) }, { noPudo() })
        } }
    }

    /** «Sí» o «No», siempre con un toque: el micrófono no llega aquí. */
    fun toca(si: Boolean) {
        if (candado.bloqueado()) return bloquea()
        if (vista.fase != Fase.PREGUNTA) return
        val mio = turno.incrementAndGet()
        pon(vista.copy(fase = Fase.PIENSA, respuesta = ""))
        ordenes.contesta(si, vale(mio)) { r -> alVolver(mio) {
            r.fold({ filas -> if (filas.isEmpty()) pon(vista.copy(fase = Fase.QUIETO, respuesta = t("Pasó mucho tiempo: dilo otra vez.", "Too much time went by: say it again."))) else contestado(filas) }, { noPudo() })
        } }
    }

    private fun noPudo() = pon(vista.copy(fase = Fase.QUIETO, respuesta = t("Algo falló al hacer la orden.", "Something went wrong with that order."), fallo = true, destino = Destino.Dicho(vista.dicho)))

    private fun contestado(filas: List<Respuesta>) {
        val fin = filas.lastOrNull() ?: return pon(vista.copy(fase = Fase.QUIETO))
        val pagina = filas.firstNotNullOfOrNull { it.pagina }
        // Código es trabajo largo y con archivos a la vista: aquí solo se ofrece ir. Con lo dicho, para que Arka lo lleve allí.
        if (pagina == CODIGO || pagina == CODIGO_NUEVO) return pon(vista.copy(fase = Fase.QUIETO, fallo = false,
            respuesta = t("Eso se hace en Código, dentro de Arka. Toca «Seguir en Arka».", "That is done in Code, inside Arka. Tap “Continue in Arka”."),
            destino = if (pagina == CODIGO) Destino.Pagina(CODIGO) else Destino.Dicho(vista.dicho)))
        if (pagina == REVISAR || pagina == REVISAR_APP) return pon(vista.copy(fase = Fase.QUIETO, fallo = false,
            respuesta = t("Las apps se revisan dentro de Arka. Toca «Seguir en Arka».", "Apps are inspected inside Arka. Tap “Continue in Arka”."),
            destino = if (pagina == REVISAR) Destino.Pagina(REVISAR) else Destino.Dicho(vista.dicho)))
        // Una página que se abre desde fuera solo se enseña: el cambio lo pide la persona dentro, con lo mismo que dijo.
        if (pagina == SERVIDOR_USAR || pagina == SERVIDOR_DEJAR) return pon(vista.copy(fase = Fase.QUIETO, fallo = false,
            respuesta = t("Quién contesta se cambia dentro de Arka. Toca «Seguir en Arka».", "Who answers is changed inside Arka. Tap “Continue in Arka”."), destino = Destino.Dicho(vista.dicho)))
        if (pagina != null) return sigue(Destino.Pagina(pagina))
        ultima = fin
        val falta = filas.any { it.estado == Estado.PERMISO }
        pon(vista.copy(fase = if (fin.siONo) Fase.PREGUNTA else Fase.QUIETO,
            respuesta = filas.joinToString("\n") { it.texto } + if (falta) "\n" + t("Sigue en Arka para dar el permiso.", "Continue in Arka to give the permission.") else "",
            app = fin.app.takeIf { filas.size == 1 }, fallo = fin.estado == Estado.FALLO, destino = if (falta) Destino.Dicho(vista.dicho) else Destino.Arka))
        if (!fin.siONo && filas.any { it.abre }) turno.get().let { mio -> luego(SE_LEE_MS) { if (abierto && turno.get() == mio) cierra() } }
    }

    /** La música que se pidió no empezó a sonar. Desde cualquier hilo. */
    fun corrige(r: Respuesta) = enInterfaz {
        if (abierto && !candado.bloqueado() && vista.fase == Fase.QUIETO && ultima?.id != null && ultima?.id == r.reemplaza) { ultima = r; pon(vista.copy(respuesta = r.texto, app = r.app, fallo = true)) }
    }

    private fun alModelo(texto: String, mio: Int) {
        paraModelo = modelo.pide(texto) { d -> alVolver(mio) {
            paraModelo = null
            val (dice, fallo) = when (d) {
                is Modelo.Dice.Texto -> d.texto to false
                Modelo.Dice.NoEsta -> t("Eso no es una orden. Para que conteste el modelo, sigue en Arka.", "That is not an order. For the model to answer, continue in Arka.") to false
                Modelo.Dice.Ocupado -> t("El modelo está ocupado. Prueba en un momento.", "The model is busy. Try again in a moment.") to true
                Modelo.Dice.Fallo -> t("El modelo no pudo contestar.", "The model couldn’t answer.") to true
            }
            pon(vista.copy(fase = Fase.QUIETO, respuesta = dice, fallo = fallo, destino = Destino.Dicho(texto)))
        } }
    }

    fun tocaSeguir() { if (candado.bloqueado()) bloquea() else sigue(vista.destino) }

    private fun sigue(d: Destino) { abreArka(d); cierra() }

    companion object {
        /** La página de Ajustes › Arka que habla de esto. */
        const val PAGINA = "asistente"
        const val SE_LEE_MS = 1_200L

        internal fun deFallo(f: Oido.Fallo) = when (f) {
            Oido.Fallo.SIN_PERMISO -> t("Arka no tiene permiso para el micrófono. Sigue en Arka para dárselo.", "Arka may not use the microphone. Continue in Arka to allow it.")
            Oido.Fallo.SIN_MODELO -> t("Falta un modelo de voz. Sigue en Arka para descargarlo.", "A voice model is missing. Continue in Arka to download it.")
            Oido.Fallo.SIN_MEMORIA -> t("No hay memoria libre para el modelo de voz. Cierra alguna app.", "There isn’t enough free memory for the voice model. Close some apps.")
            Oido.Fallo.SIN_MICROFONO -> t("No pude usar el micrófono. Quizá lo tiene otra app.", "I couldn’t use the microphone. Another app may have it.")
            Oido.Fallo.SILENCIO -> t("No oí nada. Toca el micrófono para hablar.", "I didn’t hear anything. Tap the microphone to talk.")
        }
    }
}
