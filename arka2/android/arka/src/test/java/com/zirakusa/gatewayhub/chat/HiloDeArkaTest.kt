package com.zirakusa.gatewayhub.chat

import android.provider.Settings
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.assistant.Hands
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class HiloDeArkaTest {
    private val app = RuntimeEnvironment.getApplication()
    private fun <T> espera(pide: ((T) -> Unit) -> Unit): T {
        val fin = CountDownLatch(1); var r: Any? = null
        pide { r = it; fin.countDown() }
        assertTrue(fin.await(10, TimeUnit.SECONDS))
        @Suppress("UNCHECKED_CAST") return r as T
    }

    @Test fun dosSeguidasVanDeUnaEnUna() {
        val dentro = CopyOnWriteArrayList<String>(); val suelta = CountDownLatch(1); val fin = CountDownLatch(2)
        val lentas = object : FakeHands() {
            override fun alarm(hour: Int, minute: Int): Boolean { dentro += "alarma"; suelta.await(10, TimeUnit.SECONDS); dentro += "fin"; return true }
            override fun torch(on: Boolean): Boolean { dentro += "linterna"; return true }
        }
        val h = HiloDeArka(app, lentas, { false }) {}
        h.atender("pon una alarma a las 7", false, "a") { fin.countDown() }
        h.atender("enciende la linterna", false, "a") { fin.countDown() }
        Thread.sleep(200); assertEquals(listOf("alarma"), dentro)
        suelta.countDown(); assertTrue(fin.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("alarma", "fin", "linterna"), dentro)
        h.cerrar()
        assertTrue(espera<Result<List<Respuesta>>> { h.atender("enciende la linterna", false, "a", it) }.isFailure)
        assertEquals(3, dentro.size)
    }

    @Test fun sinPermisoParaElBrilloAbreSusAjustes() {
        val manos = object : FakeHands() { override fun setBrightness(percent: Int): Boolean = throw Hands.NeedWriteSettings() }
        val h = HiloDeArka(app, manos, { false }) {}
        val r = espera<Result<List<Respuesta>>> { h.atender("baja el brillo", false, "a", it) }.getOrThrow().single()
        assertEquals(Estado.PERMISO, r.estado)
        assertEquals(Settings.ACTION_MANAGE_WRITE_SETTINGS, shadowOf(app).nextStartedActivity.action)
        h.cerrar()
    }

    @Test fun laMusicaMudaLlegaDespues() {
        val h0 = CountDownLatch(1); var c: Respuesta? = null
        val h = HiloDeArka(app, FakeHands(), { false }) { c = it; h0.countDown() }
        val r = espera<Result<List<Respuesta>>> { h.atender("pon música", false, "a", it) }.getOrThrow().single()
        h.noSuena(); assertTrue(h0.await(10, TimeUnit.SECONDS))
        assertEquals(r.id, c!!.reemplaza); assertEquals(Estado.FALLO, c!!.estado)
        h.cerrar()
    }

    @Test fun elMcpLocalEmpiezaApagado() {
        val h = HiloDeArka(app, FakeHands(), { false }) {}
        assertFalse(h.mcpLocal); h.mcpLocal = true
        assertTrue(HiloDeArka(app, FakeHands(), { false }) {}.mcpLocal)
        h.cerrar()
    }
}
