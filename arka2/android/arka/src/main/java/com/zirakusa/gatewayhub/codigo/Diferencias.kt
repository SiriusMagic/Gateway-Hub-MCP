package com.zirakusa.gatewayhub.codigo

/** Qué cambió entre dos versiones de un texto, por líneas. Puro. */
internal object Diferencias {
    /** [signo]: '+' nueva, '-' quitada, ' ' igual, '…' líneas iguales que no se enseñan. */
    data class Linea(val signo: Char, val texto: String)
    data class Cambio(val mas: Int, val menos: Int, val lineas: List<Linea>)

    private const val CERCA = 3
    /** Más allá no se busca el parecido: todo lo de en medio, quitado y puesto. */
    private const val CELDAS = 4_000_000L
    const val MAX_LINEAS = 400
    private const val MAX_LARGO = 300

    fun de(antes: String, ahora: String): Cambio {
        val a = lineas(antes); val b = lineas(ahora)
        var ini = 0
        while (ini < a.size && ini < b.size && a[ini] == b[ini]) ini++
        var fin = 0
        while (fin < a.size - ini && fin < b.size - ini && a[a.size - 1 - fin] == b[b.size - 1 - fin]) fin++
        val todo = ArrayList<Linea>()
        for (i in 0 until ini) todo += Linea(' ', a[i])
        medio(a.subList(ini, a.size - fin), b.subList(ini, b.size - fin), todo)
        for (i in a.size - fin until a.size) todo += Linea(' ', a[i])
        return Cambio(todo.count { it.signo == '+' }, todo.count { it.signo == '-' }, recorta(todo))
    }

    private fun lineas(s: String) = if (s.isEmpty()) emptyList() else s.removeSuffix("\n").split('\n').map { it.removeSuffix("\r") }

    private fun medio(a: List<String>, b: List<String>, sale: MutableList<Linea>) {
        if (a.isEmpty() || b.isEmpty() || (a.size + 1L) * (b.size + 1L) > CELDAS) {
            a.mapTo(sale) { Linea('-', it) }; b.mapTo(sale) { Linea('+', it) }
            return
        }
        val largo = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed())
            largo[i][j] = if (a[i] == b[j]) largo[i + 1][j + 1] + 1 else maxOf(largo[i + 1][j], largo[i][j + 1])
        var i = 0; var j = 0
        while (i < a.size || j < b.size) when {
            i < a.size && j < b.size && a[i] == b[j] -> { sale += Linea(' ', a[i]); i++; j++ }
            i < a.size && (j == b.size || largo[i + 1][j] >= largo[i][j + 1]) -> sale += Linea('-', a[i++])
            else -> sale += Linea('+', b[j++])
        }
    }

    /** Solo lo que cambió y tres líneas alrededor. */
    private fun recorta(todo: List<Linea>): List<Linea> {
        val ver = BooleanArray(todo.size)
        todo.forEachIndexed { i, l -> if (l.signo != ' ') for (k in maxOf(0, i - CERCA)..minOf(todo.size - 1, i + CERCA)) ver[k] = true }
        val sale = ArrayList<Linea>()
        for (i in todo.indices) {
            if (ver[i]) sale += todo[i].copy(texto = todo[i].texto.take(MAX_LARGO)) else if (sale.lastOrNull()?.signo != '…') sale += Linea('…', "")
            if (sale.size >= MAX_LINEAS) { sale += Linea('…', ""); break }
        }
        return if (sale.all { it.signo == '…' }) emptyList() else sale
    }
}
