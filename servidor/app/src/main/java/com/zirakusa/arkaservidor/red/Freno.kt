package com.zirakusa.arkaservidor.red

import java.net.InetAddress

/** Quien falla varias veces seguidas espera, y cada vez más. Va por dirección: uno que ataca no deja fuera a los demás. */
class Freno(private val ahora: () -> Long = System::nanoTime) {
    private class Cuenta(var fallos: Int, var hasta: Long)
    private val cuentas = object : LinkedHashMap<InetAddress, Cuenta>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<InetAddress, Cuenta>) = size > 256
    }

    @Synchronized fun frenada(de: InetAddress): Boolean = cuentas[de]?.let { it.fallos >= LIBRES && ahora() - it.hasta < 0 } ?: false

    @Synchronized fun fallo(de: InetAddress) {
        val c = cuentas.getOrPut(de) { Cuenta(0, 0) }
        c.fallos++
        if (c.fallos >= LIBRES) c.hasta = ahora() + minOf(MAX_S, 1L shl minOf(c.fallos - LIBRES, 20)) * 1_000_000_000
    }

    @Synchronized fun bien(de: InetAddress) { cuentas.remove(de) }

    companion object { const val LIBRES = 5; const val MAX_S = 300L }
}
