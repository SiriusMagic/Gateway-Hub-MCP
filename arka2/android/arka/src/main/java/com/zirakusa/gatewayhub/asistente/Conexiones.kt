package com.zirakusa.gatewayhub.asistente

import android.app.KeyguardManager
import android.content.Context
import com.zirakusa.gatewayhub.Idioma.t
import com.zirakusa.gatewayhub.assistant.Command
import com.zirakusa.gatewayhub.assistant.Guardia
import com.zirakusa.gatewayhub.chat.HiloDeArka
import com.zirakusa.gatewayhub.chat.Respuesta
import com.zirakusa.gatewayhub.motor.MotorDeArka
import com.zirakusa.gatewayhub.motor.MotorDeArka.Motivo
import com.zirakusa.gatewayhub.motor.MotorDeArka.NoDisponible
import com.zirakusa.gatewayhub.motor.MotorDeArka.Pedido
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Bloqueado también si no tiene PIN: la persona no lo ha abierto. Si Android no contesta, bloqueado. */
class CandadoDelTelefono(context: Context) : Candado {
    private val llavero = context.applicationContext.getSystemService(KeyguardManager::class.java)
    override fun bloqueado() = runCatching { llavero.isKeyguardLocked || llavero.isDeviceLocked }.getOrDefault(true)
}

/** La misma vía que el chat ([HiloDeArka] y sus filtros), en un chat propio y con [Guardia]. */
class OrdenesDelPanel(crea: (Guardia) -> HiloDeArka) : Ordenes {
    constructor(context: Context, corrige: (Respuesta) -> Unit) : this({ HiloDeArka.crear(context, it, corrige) })

    /** El permiso de lo que se está haciendo ahora. Solo se cambia en el hilo de las órdenes. */
    @Volatile private var vale: () -> Boolean = { false }
    private val hilo = crea(object : Guardia {
        override fun puede() = vale()
        override fun pregunta(c: Command) = ReglaDelPanel.pregunta(c)
    })

    override fun oye(texto: String, vale: () -> Boolean, listo: (Result<List<Respuesta>?>) -> Unit) = hilo.en({ o ->
        this.vale = vale
        if (!vale()) emptyList() else if (o.entiende(texto, CHAT)) o.atender(texto, true, CHAT) else null
    }, listo)

    override fun contesta(si: Boolean, vale: () -> Boolean, listo: (Result<List<Respuesta>>) -> Unit) = hilo.en({ o ->
        this.vale = vale
        if (!vale()) emptyList() else o.contestar(si, CHAT)
    }, listo)

    override fun olvida() = hilo.en({ it.olvidar() })
    fun cierra() = hilo.cerrar()

    private companion object { const val CHAT = "asistente" }
}

/** El modelo abierto en Arka, prestado como a las apps de la familia. Nunca «Tu Workflow»: de aquí no sale nada a internet. */
class ModeloPrestado(private val ambito: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)) : Modelo {
    override fun pide(texto: String, listo: (Modelo.Dice) -> Unit): () -> Unit {
        val trabajo = ambito.launch {
            val dice = try {
                withTimeoutOrNull(ESPERA_MS) { MotorDeArka.pide { Pedido.Texto(it, SISTEMA(), texto, 0.4, MAXIMO) } }
                    ?.texto?.replace(PENSADO, "")?.trim()?.takeIf { it.isNotEmpty() }?.let { Modelo.Dice.Texto(it) } ?: Modelo.Dice.Fallo
            } catch (e: NoDisponible) {
                when (e.motivo) { Motivo.CERRADA, Motivo.SIN_MODELO -> Modelo.Dice.NoEsta; Motivo.OCUPADO -> Modelo.Dice.Ocupado; Motivo.FALLO -> Modelo.Dice.Fallo }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { Modelo.Dice.Fallo }
            listo(dice)
        }
        return { trabajo.cancel() }
    }

    private companion object {
        const val ESPERA_MS = 60_000L
        const val MAXIMO = 400
        val PENSADO = Regex("(?s)<think>.*?</think>")
        val SISTEMA = { t("Eres Arka, el asistente de este teléfono. Contesta en español, en una a tres frases, sin listas ni formato. No digas que has hecho nada en el teléfono: aquí solo contestas.",
            "You are Arka, this phone’s assistant. Answer in English, in one to three sentences, with no lists or formatting. Never say you did something on the phone: here you only answer.") }
    }
}
