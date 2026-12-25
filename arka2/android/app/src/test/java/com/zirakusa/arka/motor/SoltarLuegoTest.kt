package com.zirakusa.arka.motor

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SoltarLuegoTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dicho = ArrayList<String>()
    private val s = SoltarLuego(app) { dicho += it }
    private fun pasan(ms: Long) = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun avisa_una_vez_al_pasar_el_tiempo() {
        s.empieza(1000); pasan(600); s.empieza(1000); pasan(600); assertEquals(emptyList<String>(), dicho)
        pasan(500); app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE); assertEquals(listOf("TIEMPO"), dicho)
    }

    @Test fun al_volver_no_avisa() { s.empieza(1000); s.deja(); pasan(5000); app.onLowMemory(); assertEquals(emptyList<String>(), dicho) }

    @Suppress("DEPRECATION") @Test fun avisa_antes_si_falta_memoria() {
        s.empieza(1000); app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN); assertEquals(emptyList<String>(), dicho)
        for (nivel in listOf(10, 15, 60, 80)) { s.empieza(1000); app.onTrimMemory(nivel) }
        s.empieza(1000); app.onLowMemory(); pasan(5000)
        assertEquals(List(5) { "MEMORIA" }, dicho)
    }

    @Suppress("DEPRECATION") @Test fun quedar_detras_no_es_falta_de_memoria() {
        val m = shadowOf(app.getSystemService(ActivityManager::class.java))
        s.empieza(1000); app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND); assertEquals(emptyList<String>(), dicho)
        m.setMemoryInfo(ActivityManager.MemoryInfo().apply { lowMemory = true })
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND); assertEquals(listOf("MEMORIA"), dicho)
    }
}
