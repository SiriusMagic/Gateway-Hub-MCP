package com.zirakusa.gatewayhub.servidor

import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Varios hilos piden, cortan, sueltan y pierden la red a la vez: cada red pedida se suelta, y nadie se queda esperando. */
class EnlacesAlAzarTest {
    private class Pedida(val red: RedDirecta, val oye: Redes.Oye) { val sueltas = AtomicInteger() }

    @Test fun `toda red pedida se suelta`() {
        val pedidas = ConcurrentLinkedQueue<Pedida>()
        val android = Executors.newScheduledThreadPool(2)
        val redes = object : Redes {
            override fun casa(): SocketFactory? = null
            override val directo = true
            override fun pide(red: RedDirecta, oye: Redes.Oye): AutoCloseable {
                val r = Random.nextInt(10)
                if (r == 0) throw IllegalStateException("demasiadas")
                val p = Pedida(red, oye); pedidas += p
                if (r == 1) oye.perdida()
                else if (r < 8) android.schedule({ oye.lista(SocketFactory.getDefault()); if (Random.nextInt(4) == 0) oye.perdida() }, Random.nextLong(4), TimeUnit.MILLISECONDS)
                return AutoCloseable { p.sueltas.incrementAndGet() }
            }
        }
        val e = Enlaces(redes, ocioMs = 3, esperaMs = 20)
        val dos = listOf("a", "b").map { RedDirecta.de("DIRECT-x$it-Arka", "clave-$it-12345")!! }
        val raros = ConcurrentLinkedQueue<Throwable>()
        val hilos = Executors.newFixedThreadPool(6)
        val caidas = AtomicInteger(); val buenas = AtomicInteger()
        repeat(6) { hilos.execute { repeat(400) {
            when (Random.nextInt(12)) {
                0 -> e.corta()
                1 -> e.suelta()
                else -> try {
                    e.con(dos[if (Random.nextInt(8) == 0) 1 else 0], { Random.nextInt(20) != 0 }) { _, alCaer -> alCaer { caidas.incrementAndGet() }; Thread.sleep(Random.nextLong(3)); buenas.incrementAndGet() }
                } catch (_: FalloDelServidor) {} catch (x: Throwable) { raros += x }
            }
        } } }
        hilos.shutdown()
        assertTrue("alguien se quedó esperando", hilos.awaitTermination(50, TimeUnit.SECONDS))
        Thread.sleep(300) // el rato sin uso, sin que nadie llame a soltar
        android.shutdownNow()
        assertEquals(emptyList<Throwable>(), raros.toList())
        assertTrue("${buenas.get()} buenas, ${pedidas.size} pedidas", buenas.get() > 50 && pedidas.size > 50)
        // Dos veces no importa: a la segunda Android ya no la tiene y [RedesDeAndroid] lo ignora. Ninguna, sí.
        assertEquals(0, pedidas.count { it.sueltas.get() == 0 })
    }
}
