package com.zirakusa.gatewayhub.motor

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * El modelo del teléfono, prestado a otra app de la familia. El motor lo lleva la interfaz (JavaScript), así que solo
 * se presta si está abierta y contesta enseguida que está libre; si no, [NoDisponible] en el acto y nadie se queda esperando.
 *
 * **D0, sin contestar: ¿se puede usar el motor con la interfaz cerrada?** Hace falta un teléfono para saberlo. Si se
 * puede, se cambia solo aquí: en [pide], donde hoy falta [interfaz].
 */
object MotorDeArka {
    enum class Motivo { CERRADA, OCUPADO, SIN_MODELO, FALLO }

    class NoDisponible(val motivo: Motivo) : Exception(motivo.name)

    sealed interface Pedido {
        val id: String
        data class Texto(override val id: String, val sistema: String, val usuario: String, val temperatura: Double, val limite: Int) : Pedido
        /** [audio]: 16 kHz, mono, 16 bits, en base64. Vacío: solo si se podría dictar ahora. */
        data class Dictado(override val id: String, val audio: String) : Pedido
    }

    /** [detalle]: el nombre del modelo que escribió, o los trozos del dictado: `[[inicio, fin, texto]…]`, en ms. */
    class Contestado(val texto: String, val detalle: String)

    interface Interfaz {
        fun pide(p: Pedido)
        fun para(id: String)
    }

    private class Abierto {
        val aceptado = CompletableDeferred<Unit>()
        val respuesta = CompletableDeferred<Contestado>()
        fun falla(m: Motivo) { val e = NoDisponible(m); respuesta.completeExceptionally(e); aceptado.completeExceptionally(e) }
    }

    /** La interfaz tiene este tiempo para decir «lo hago yo». Una interfaz congelada por Android no lo dice. */
    const val ACEPTA_MS = 1_500L

    @Volatile private var interfaz: Interfaz? = null
    private val abiertos = ConcurrentHashMap<String, Abierto>()

    fun abre(i: Interfaz) { interfaz = i }

    /** La interfaz se fue: lo que tuviera a medias se contesta ya. */
    fun cierra(i: Interfaz) {
        if (interfaz !== i) return
        interfaz = null
        abiertos.values.forEach { it.falla(Motivo.CERRADA) }
    }

    /** False: ya no lo espera nadie, que no lo haga. */
    fun acepta(id: String): Boolean = abiertos[id]?.aceptado?.complete(Unit) == true

    fun contesta(id: String, c: Contestado) { abiertos[id]?.takeIf { it.aceptado.isCompleted }?.respuesta?.complete(c) }

    fun rechaza(id: String, m: Motivo) { abiertos[id]?.falla(m) }

    /** Quien llama pone el límite de tiempo del trabajo; al cancelarlo, la interfaz para. */
    suspend fun pide(hacer: (String) -> Pedido): Contestado {
        val i = interfaz ?: throw NoDisponible(Motivo.CERRADA)
        val p = hacer(UUID.randomUUID().toString())
        val a = Abierto()
        abiertos[p.id] = a
        try {
            if (interfaz !== i || runCatching { i.pide(p) }.isFailure) throw NoDisponible(Motivo.CERRADA)
            withTimeoutOrNull(ACEPTA_MS) { a.aceptado.await() } ?: throw NoDisponible(Motivo.CERRADA)
            return a.respuesta.await()
        } finally {
            abiertos.remove(p.id)
            if (!a.respuesta.isCompleted) runCatching { i.para(p.id) }
        }
    }
}
