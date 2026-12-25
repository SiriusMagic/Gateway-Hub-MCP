package com.zirakusa.gatewayhub.paginas

import android.content.Context
import com.zirakusa.gatewayhub.assistant.security.AccessEntry
import com.zirakusa.gatewayhub.assistant.security.CrashLog
import com.zirakusa.gatewayhub.assistant.security.Ports
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Lo que recibe la página «Seguridad». */
@RunWith(RobolectricTestRunner::class)
class SeguridadTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    @Test fun seVeArkaYSusCierres() {
        CrashLog.clear(app)
        assertEquals(0, JSONObject(PaginasDeArka(app).seguridad()).getJSONArray("cierres").length())
        val antes = Thread.getDefaultUncaughtExceptionHandler()
        var siguio = false
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, _ -> siguio = true }
            CrashLog.install(app); CrashLog.install(app)
            Thread { error("se cayó") }.apply { start(); join() }
        } finally { Thread.setDefaultUncaughtExceptionHandler(antes) }
        assertTrue("Android lo cierra igual", siguio)
        val r = JSONObject(PaginasDeArka(app).seguridad())
        assertEquals("java.lang.IllegalStateException: se cayó", r.getJSONArray("cierres").getJSONObject(0).getString("error"))
        assertEquals(app.packageName, r.getJSONArray("apps").getJSONObject(0).getString("paquete"))
        assertEquals(0, r.getJSONObject("accesos").getInt("total"))
        PaginasDeArka(app).borrarCierres()
        assertTrue(CrashLog.read(app).isEmpty())
    }

    @Test fun losAccesosDicenQuienYPorQue() {
        val a = Seguridad.accesos((1..3).map { AccessEntry("SMS", 1_000L - it, "com.example.spy", 403, "tools/list") } +
            AccessEntry("Notas", 5, "com.zirakusa.gatewayhub", 403, "tools/list"), 1_000)
        assertTrue(a.getBoolean("alarma")); assertEquals(3, a.getInt("rechazados"))
        val ultimos = a.getJSONArray("ultimos")
        assertEquals("HUB_ONLY", ultimos.getJSONObject(0).getString("motivo"))
        ultimos.getJSONObject(3).let { assertEquals("Arka", it.getString("de")); assertEquals("IPC_OFF", it.getString("motivo")); assertFalse(it.getBoolean("rechazado")) }
    }

    @Test fun losPuertosSeMiranEnSuHilo() {
        val p = Ports.QUICK.firstNotNullOfOrNull { n -> runCatching { ServerSocket(n, 5, InetAddress.getLoopbackAddress()) }.getOrNull() }
        assumeTrue(p != null)
        p!!.use {
            val fin = CompletableFuture<String>()
            val paginas = PaginasDeArka(app)
            paginas.puertos(false) { r -> r.fold(fin::complete, fin::completeExceptionally) }
            val vistos = JSONArray(fin.get(30, TimeUnit.SECONDS)).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).getInt("puerto") } }
            assertTrue(p.localPort in vistos)
            // Al salir de la página se deja a medias: contesta con error, no se queda esperando.
            val a = CompletableFuture<Boolean>()
            paginas.puertos(true) { r -> a.complete(r.isFailure) }
            Thread.sleep(50); paginas.dejarDeMirar()
            assertTrue(a.get(10, TimeUnit.SECONDS))
        }
    }
}
