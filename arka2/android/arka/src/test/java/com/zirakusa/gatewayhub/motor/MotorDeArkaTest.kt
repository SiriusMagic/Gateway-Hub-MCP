package com.zirakusa.gatewayhub.motor

import com.zirakusa.gatewayhub.motor.MotorDeArka.Contestado
import com.zirakusa.gatewayhub.motor.MotorDeArka.Motivo
import com.zirakusa.gatewayhub.motor.MotorDeArka.NoDisponible
import com.zirakusa.gatewayhub.motor.MotorDeArka.Pedido
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** El motor prestado: abierto y libre, o un «no» en el acto. */
class MotorDeArkaTest {
    private class Pantalla(val alPedir: (Pedido) -> Unit = {}) : MotorDeArka.Interfaz {
        val parados = mutableListOf<String>()
        override fun pide(p: Pedido) = alPedir(p)
        override fun para(id: String) { parados += id }
    }
    private var abierta: Pantalla? = null
    private fun abre(alPedir: (Pedido) -> Unit = {}) = Pantalla(alPedir).also { abierta = it; MotorDeArka.abre(it) }
    @After fun cierra() { abierta?.let(MotorDeArka::cierra) }

    private suspend fun pide() = MotorDeArka.pide { Pedido.Texto(it, "s", "u", 0.2, 256) }
    private suspend fun motivo() = try { pide(); null } catch (e: NoDisponible) { e.motivo }

    @Test fun cerradaOcupadaOSinModeloContestaEnElActo() = runBlocking {
        assertEquals(Motivo.CERRADA, motivo())
        for (m in Motivo.entries) { abre { MotorDeArka.rechaza(it.id, m) }; assertEquals(m, motivo()) }
        abre { error("sin nadie que escuche") }; assertEquals(Motivo.CERRADA, motivo())
    }

    @Test fun congeladaNoHaceEsperarYLoQueLlegaTardeNoCuenta() = runBlocking {
        var id = ""
        val p = abre { id = it.id }
        val t = System.nanoTime()
        assertEquals(Motivo.CERRADA, motivo())
        assertTrue((System.nanoTime() - t) / 1_000_000 < MotorDeArka.ACEPTA_MS + 1_500)
        assertEquals(listOf(id), p.parados)
        assertFalse(MotorDeArka.acepta(id)); MotorDeArka.contesta(id, Contestado("tarde", ""))
    }

    @Test fun siSeCierraAMediasSeSabeEnseguida() = runBlocking {
        val p = abre { MotorDeArka.acepta(it.id) }
        val a = async(Dispatchers.Default) { motivo() }
        while (!a.isCompleted) { MotorDeArka.cierra(p); kotlinx.coroutines.delay(5) }
        assertEquals(Motivo.CERRADA, a.await())
    }

    @Test fun alCancelarLaInterfazPara() = runBlocking {
        var id = ""
        val p = abre { MotorDeArka.acepta(it.id); id = it.id }
        val a = async(Dispatchers.Default) { pide() }
        while (id.isEmpty()) kotlinx.coroutines.delay(5)
        a.cancelAndJoin()
        assertEquals(listOf(id), p.parados)
    }

    @Test fun sinAceptarNoVale() = runBlocking {
        abre { MotorDeArka.contesta(it.id, Contestado("x", "")); assertTrue(MotorDeArka.acepta(it.id)); assertFalse(MotorDeArka.acepta(it.id)); MotorDeArka.contesta(it.id, Contestado("y", "m")) }
        assertEquals("y", pide().texto)
    }
}
