package com.zirakusa.gatewayhub.chat

import com.zirakusa.gatewayhub.Idioma.t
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
            is TallyOrder.Add -> t.isNotBlank() && '?' !in dicho && !pideAlgo.containsMatchIn(t) && !seHabla.containsMatchIn(t) && t !in cortesia && o.items.all { esCosa(it.first) }
        }
    }

    fun oye(dicho: String): Dicho {
        ultimo = reloj()
        val antes = lista.lines
        val r = lista.apply(orden(dicho))
        val lineas = r.lines.joinToString(", ") { it.texto() }
        return when (r.kind) {
            Tally.Kind.ADDED, Tally.Kind.REMOVED -> hecho(lineas)
            Tally.Kind.UNDONE -> hecho(t("Deshecho. $lineas", "Undone. $lineas"))
            Tally.Kind.READ -> hecho(if (lista.lines.isEmpty()) t("Aún no hay nada contado.", "Nothing has been counted yet.") else if (r.lines.size > 1) "$lineas. Total: ${lista.total}." else lineas)
            Tally.Kind.NOT_FOUND, Tally.Kind.NOTHING -> Dicho(t("Eso no está en la lista.", "That is not on the list."), Estado.FALLO)
            Tally.Kind.CANCEL -> { acabado = true; hecho(if (antes.isEmpty()) t("Conteo terminado sin guardar.", "Count ended without saving.") else t("Conteo descartado, sin guardar. Llevabas: ${antes.joinToString(", ") { it.texto() }}.", "Count discarded, not saved. You had: ${antes.joinToString(", ") { it.texto() }}.")) }
            Tally.Kind.FINISH -> termina(antes)
        }
    }

    private fun termina(lineas: List<Tallied>): Dicho {
        if (lineas.isEmpty()) { acabado = true; return hecho(t("Conteo terminado: no había nada contado.", "Count ended: nothing had been counted.")) }
        val resumen = "${lineas.joinToString(", ") { it.texto() }}. Total: ${lista.total}."
        val nota = guardar(if (titulo.isBlank()) t("Conteo", "Count") else t("Conteo: $titulo", "Count: $titulo"), lista.table(t("Punto", "Item"), t("Cantidad", "Quantity"), "Total"), "Conteos")
            // Sigue abierto: se puede instalar o abrir Notas y decir otra vez «termina».
            ?: return Dicho(t("No pude guardarlo en Notas (instálala o actualízala). El conteo sigue abierto. $resumen", "I couldn’t save it in Notas (install or update it). The count is still open. $resumen"), Estado.FALLO, "Notas")
        check(nota > 0)
        acabado = true
        return Dicho(t("Guardado en Notas. $resumen", "Saved in Notas. $resumen"), Estado.HECHO, "Notas")
    }

    /** «Interruptor de tres vías» es una cosa; cuatro palabras sueltas suelen ser una frase. */
    private fun esCosa(nombre: String) = nombre.split(' ').let { p -> p.size <= 3 || p.size <= 5 && p.any { it in setOf("de", "con", "para") } } || esta(nombre)
    private fun orden(dicho: String) = TallyWords.order(dicho, lista.lines.map { it.key })
    private fun esta(cosa: String) = TallyWords.key(cosa).let { k -> lista.lines.any { it.key == k } }
    private fun Tallied.texto() = "$label: $n"
    private fun hecho(texto: String) = Dicho(texto, Estado.HECHO)

    companion object {
        const val DURA_MS = 60 * 60_000L
        val EMPIEZA get() = t("Dime lo que cuentas: «foco», «dos tomacorrientes», «quita uno», «cuántos van». Con «termina» lo guardo en Notas.",
            "Tell me what you count, in Spanish: “foco”, “dos tomacorrientes”, “quita uno”, “cuántos van”. With “termina” I save it in Notas.")
        /** Empieza por un verbo o una pregunta: es una orden o algo para el modelo, no una cosa que contar. */
        private val pideAlgo = Regex("^(?:por favor |oye |arka |mocos )*(?:que|quien|como|cuando|donde|por que|cual|dime|di|dame|explica\\w*|escribe\\w*|traduce\\w*|resume\\w*|corrige\\w*|haz\\w*|busca\\w*|" +
            "pon\\w{0,3}|abre\\w*|cierra\\w*|llama\\w*|marca|manda\\w*|envia\\w*|enciende|prende|apaga|sube\\w*|baja\\w*|pausa|sigue|reproduce|toca|anota\\w*|apunta\\w*|recuerda\\w*|crea\\w*|borra\\w*|" +
            "calcula\\w*|cuentame|necesito|quiero|puedes|podrias|tengo|es|esta|hay|creo|vamos|nuevo conteo|conteo|modo)\\b")
        private val seHabla = Regex("\\b(?:me|te|se|nos|le|les|yo|tu|soy|eres|somos|son|estoy|estas|estan|era|fue|vivo|vive|puede\\w*|quiero|quieres|sabes|ayuda\\w*)\\b")
        private val cortesia = setOf("hola", "gracias", "muchas gracias", "ok", "okay", "vale", "si", "no", "buenas", "buenos dias", "buenas tardes", "buenas noches", "perfecto", "para", "alto", "sigue", "continua", "espera", "adios", "bien", "claro")
    }
}
