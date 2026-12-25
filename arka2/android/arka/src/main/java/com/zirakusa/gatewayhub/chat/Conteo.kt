package com.zirakusa.gatewayhub.chat

import com.zirakusa.gatewayhub.assistant.Tallied
import com.zirakusa.gatewayhub.assistant.Tally
import com.zirakusa.gatewayhub.assistant.TallyOrder
import com.zirakusa.gatewayhub.assistant.TallyWords
import com.zirakusa.gatewayhub.assistant.Words

/**
 * «Vamos a contar» dentro de un chat: hasta «termina», lo que se nombra se cuenta. Lo que se le pregunta al modelo o se le
 * ordena a Arka mientras tanto no se cuenta ([cuenta]) y no corta el conteo. Las reglas son las de 1.1.2 ([Tally]).
 */
internal class Conteo(val chat: String, titulo: String, private val reloj: () -> Long, private val guardar: (titulo: String, tabla: String, carpeta: String) -> Long?) {
    data class Dicho(val texto: String, val estado: Estado, val app: String? = null)

    private val titulo = titulo.trim().replaceFirstChar(Char::uppercase)
    private val lista = Tally(titulo)
    private var ultimo = reloj()
    var acabado = false; private set
    val vencido get() = acabado || reloj() - ultimo > DURA_MS

    /** Si [dicho] es del conteo. Ante la duda, no: un número de más se nota menos que una pregunta sin contestar. */
    fun cuenta(dicho: String): Boolean {
        val t = Words.normalize(dicho).trim()
        return when (val o = orden(dicho)) {
            TallyOrder.Nothing -> false
            TallyOrder.Finish, TallyOrder.Cancel, TallyOrder.Undo -> true
            is TallyOrder.Read -> o.item == null || esta(o.item)
            is TallyOrder.Remove -> o.item == null || esta(o.item)
            is TallyOrder.Add -> '?' !in dicho && !pideAlgo.containsMatchIn(t) && t !in cortesia && o.items.all { it.first.split(' ').size <= 5 }
        }
    }

    fun oye(dicho: String): Dicho {
        ultimo = reloj()
        val antes = lista.lines
        val r = lista.apply(orden(dicho))
        val lineas = r.lines.joinToString(", ") { it.texto() }
        return when (r.kind) {
            Tally.Kind.ADDED, Tally.Kind.REMOVED -> hecho(lineas)
            Tally.Kind.UNDONE -> hecho("Deshecho. $lineas")
            Tally.Kind.READ -> hecho(if (lista.lines.isEmpty()) "Aún no hay nada contado." else if (r.lines.size > 1) "$lineas. Total: ${lista.total}." else lineas)
            Tally.Kind.NOT_FOUND, Tally.Kind.NOTHING -> Dicho("Eso no está en la lista.", Estado.FALLO)
            Tally.Kind.CANCEL -> { acabado = true; hecho(if (antes.isEmpty()) "Conteo terminado sin guardar." else "Conteo descartado, sin guardar. Llevabas: ${antes.joinToString(", ") { it.texto() }}.") }
            Tally.Kind.FINISH -> termina(antes)
        }
    }

    private fun termina(lineas: List<Tallied>): Dicho {
        if (lineas.isEmpty()) { acabado = true; return hecho("Conteo terminado: no había nada contado.") }
        val resumen = "${lineas.joinToString(", ") { it.texto() }}. Total: ${lista.total}."
        val nota = guardar(if (titulo.isBlank()) "Conteo" else "Conteo: $titulo", lista.table("Punto", "Cantidad", "Total"), "Conteos")
            // Sigue abierto: se puede instalar o abrir Notas y decir otra vez «termina».
            ?: return Dicho("No pude guardarlo en Notas (instálala o actualízala). El conteo sigue abierto. $resumen", Estado.FALLO, "Notas")
        check(nota > 0)
        acabado = true
        return Dicho("Guardado en Notas. $resumen", Estado.HECHO, "Notas")
    }

    private fun orden(dicho: String) = TallyWords.order(dicho, lista.lines.map { it.key })
    private fun esta(cosa: String) = TallyWords.key(cosa).let { k -> lista.lines.any { it.key == k } }
    private fun Tallied.texto() = "$label: $n"
    private fun hecho(texto: String) = Dicho(texto, Estado.HECHO)

    companion object {
        const val DURA_MS = 60 * 60_000L
        const val EMPIEZA = "Dime lo que cuentas: «foco», «dos tomacorrientes», «quita uno», «cuántos van». Con «termina» lo guardo en Notas."
        /** Empieza por un verbo o una pregunta: es una orden o algo para el modelo, no una cosa que contar. */
        private val pideAlgo = Regex("^(?:por favor |oye |arka |mocos )*(?:que|quien|como|cuando|donde|por que|cual|dime|di|dame|explica\\w*|escribe\\w*|traduce\\w*|resume\\w*|corrige\\w*|haz\\w*|busca\\w*|" +
            "pon\\w{0,3}|abre\\w*|cierra\\w*|llama\\w*|marca|manda\\w*|envia\\w*|enciende|prende|apaga|sube\\w*|baja\\w*|pausa|sigue|reproduce|toca|anota\\w*|apunta\\w*|recuerda\\w*|crea\\w*|borra\\w*|" +
            "calcula\\w*|cuentame|necesito|quiero|puedes|podrias|tengo|es|esta|hay|creo|vamos|nuevo conteo|conteo|modo)\\b")
        private val cortesia = setOf("hola", "gracias", "muchas gracias", "ok", "okay", "vale", "si", "no", "buenas", "buenos dias", "buenas tardes", "buenas noches", "perfecto", "adios", "bien", "claro")
    }
}
