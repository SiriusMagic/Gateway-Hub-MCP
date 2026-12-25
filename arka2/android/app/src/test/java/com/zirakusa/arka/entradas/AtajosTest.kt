package com.zirakusa.arka.entradas

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arka.MainActivity
import com.zirakusa.arka.R
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.xmlpull.v1.XmlPullParser

/** «Hablar», «Chat nuevo» y el botón rápido: a dónde llevan, y que nadie más llegue ahí. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AtajosTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    @Before fun limpia() { Entradas.toma(); Entradas.aviso = null }

    private fun abre(i: Intent): Intent? = Robolectric.buildActivity(AtajoActivity::class.java, i).create().use { c ->
        assertTrue(c.get().isFinishing)
        shadowOf(c.get()).nextStartedActivity
    }

    @Test fun losDosDestinosYNingunoMas() {
        for ((accion, entrada) in listOf(AtajoActivity.HABLAR to Entrada.Hablar, AtajoActivity.CHAT_NUEVO to Entrada.ChatNuevo)) {
            val arka = abre(Intent(accion).putExtra("texto", "pon música").putExtra("pagina", "salida"))!!
            assertEquals(MainActivity::class.java.name, arka.component?.className)
            assertEquals(Intent.ACTION_MAIN, arka.action)
            assertNull(arka.extras); assertNull(arka.data)
            assertEquals(entrada, Entradas.toma())
        }
        for (otra in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, "com.zirakusa.gatewayhub.action.SALIDA", null)) {
            assertNull(otra, abre(Intent(otra))); assertNull(Entradas.toma())
        }
    }

    @Test fun seEntregaUnaVezYCaduca() {
        var avisos = 0
        Entradas.aviso = { avisos++ }
        Entradas.pon(Entrada.ChatNuevo); Entradas.pon(Entrada.Hablar)
        assertEquals(2, avisos); assertEquals(Entrada.Hablar, Entradas.toma()); assertNull(Entradas.toma())
        Entradas.pon(Entrada.Hablar)
        ShadowSystemClock.advanceBy(Duration.ofMillis(Entradas.CADUCA_MS + 1))
        assertNull("${SystemClock.elapsedRealtime()}", Entradas.toma())
    }

    /** Lo que envíe otra app a la actividad del icono no llega a nada: Arka no lee su `Intent`. */
    @Test fun laActividadDelIconoNoLeeNada() {
        val codigo = java.io.File("src/main/java/com/zirakusa/arka/MainActivity.kt").readText()
        for (lee in listOf("intent", "Intent", "extras", "getStringExtra")) assertFalse(lee, Regex("\\b$lee\\b").containsMatchIn(codigo))
    }

    @Test fun losAtajosDelIcono() {
        val android = "http://schemas.android.com/apk/res/android"
        val x = app.resources.getXml(R.xml.atajos)
        val vistos = mutableListOf<String>()
        while (x.next() != XmlPullParser.END_DOCUMENT) {
            if (x.eventType != XmlPullParser.START_TAG) continue
            if (x.name == "shortcut") vistos += x.getAttributeValue(android, "shortcutId")
            if (x.name == "intent") {
                assertEquals(AtajoActivity::class.java.name, x.getAttributeValue(android, "targetClass"))
                assertEquals(app.packageName, x.getAttributeValue(android, "targetPackage"))
                vistos += x.getAttributeValue(android, "action")
            }
        }
        assertEquals(listOf("lucia", AtajoActivity.HABLAR, "chat_nuevo", AtajoActivity.CHAT_NUEVO), vistos)
    }
}
