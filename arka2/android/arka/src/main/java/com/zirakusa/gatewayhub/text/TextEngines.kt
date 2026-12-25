package com.zirakusa.gatewayhub.text

import com.zirakusa.gatewayhub.motor.MotorDeArka
import com.zirakusa.gatewayhub.motor.MotorDeArka.Motivo

/** What an engine wrote; [sums] are the new numbers it made on purpose (the rules' additions). */
data class TextOutput(val text: String, val engine: String, val engineName: String, val sums: Set<String> = emptySet())

/** An engine that could not finish: the status the app sees and a short reason for the log. */
class TextFailure(val status: TextStatus, val reason: String) : Exception(reason)

/** One way of writing the text. [run] is null when this engine doesn't apply or isn't set up (the next one is tried). */
interface TextEngine {
    suspend fun run(r: TextRequest): TextOutput?
}

/** 1. Arka's own rules (no model). */
object RulesEngine : TextEngine {
    const val ID = "rules"
    override suspend fun run(r: TextRequest) =
        TextRules.transform(r)?.let { TextOutput(it.text, ID, "Reglas de Arka", it.sums) }
}

/** 2. The model open in Arka's chat, lent by [MotorDeArka]. Never «Tu Workflow»: a note's text does not leave the phone. */
object LocalModelEngine : TextEngine {
    const val ID = "local_model"
    /** About 2 500 tokens of text: with the instructions and the answer, the 4 096 of the context. */
    const val MAX_INPUT = 6_000
    const val MAX_LIMIT = 2_048
    /** What an app reads in `message` to say «abre Arka». */
    const val OPEN_ARKA = "open_arka"

    override suspend fun run(r: TextRequest): TextOutput {
        if (r.text.length > MAX_INPUT) throw TextFailure(TextStatus.INVALID_REQUEST, "too_long_for_model")
        val answer = try {
            MotorDeArka.pide { MotorDeArka.Pedido.Texto(it, TextPrompt.system(r), TextPrompt.user(r), if (r.regenerate) 0.9 else 0.2, limit(r)) }
        } catch (e: MotorDeArka.NoDisponible) {
            throw when (e.motivo) {
                Motivo.CERRADA, Motivo.SIN_MODELO -> TextFailure(TextStatus.NO_MODEL_AVAILABLE, OPEN_ARKA)
                Motivo.OCUPADO -> TextFailure(TextStatus.NO_MODEL_AVAILABLE, "busy")
                Motivo.FALLO -> TextFailure(TextStatus.MODEL_ERROR, "model")
            }
        }
        return TextOutput(TextPrompt.clean(answer.texto), ID, answer.detalle.take(60).ifBlank { "Modelo del teléfono" })
    }

    fun limit(r: TextRequest): Int {
        val tokens = r.text.length / 3 + 64
        return (if (r.operation == TextOperation.EXPAND) tokens * 3 else tokens * 2).coerceIn(256, MAX_LIMIT)
    }
}
