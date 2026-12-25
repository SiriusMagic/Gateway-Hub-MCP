package com.zirakusa.arka.asistente

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionSession
import android.speech.RecognitionService
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arka.R
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.asistente.Fase
import com.zirakusa.gatewayhub.asistente.Toques
import com.zirakusa.gatewayhub.asistente.Vista
import com.zirakusa.gatewayhub.asistente.VistaDelPanel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AsistenteTest {
    private val contexto: Context = ApplicationProvider.getApplicationContext()
    private val tocado = mutableListOf<String>()
    private val toques = object : Toques {
        override fun microfono() { tocado += "microfono" }
        override fun si() { tocado += "si" }
        override fun no() { tocado += "no" }
        override fun seguir() { tocado += "seguir" }
        override fun cerrar() { tocado += "cerrar" }
        override fun sinFoco() { tocado += "sinFoco" }
    }

    @Before fun enEspanol() = Idioma.poner(contexto, "es")

    private fun todas(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { todas(g.getChildAt(it)) } } ?: emptyList())
    private fun seVe(v: View, hasta: View): Boolean = v.visibility == View.VISIBLE && (v === hasta || seVe(v.parent as View, hasta))
    private fun textos(v: VistaDelPanel) = todas(v).filterIsInstance<TextView>().filter { seVe(it, v) }.map { it.text.toString() }
    private fun con(v: VistaDelPanel, t: String) = todas(v).first { it is TextView && it.text.toString() == t }

    @Test fun loQueSeLeDiceAAndroid() {
        val x = contexto.resources.getXml(R.xml.asistente); while (x.eventType != XmlPullParser.START_TAG) x.next()
        val v = (0 until x.attributeCount).associate { x.getAttributeName(it) to x.getAttributeValue(it) }
        assertEquals("false", v["supportsLaunchVoiceAssistFromKeyguard"]); assertEquals("false", v["supportsLocalInteraction"])
        assertEquals(SesionesDelAsistente::class.java.name, v["sessionService"]); assertEquals(SinDictado::class.java.name, v["recognitionService"])
        assertEquals(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT, ArkaAsistente.SIN_PANTALLA)
        // Lo que hay en pantalla no lo recoge nadie: ni se sobrescribe.
        val suyos = SesionDelAsistente::class.java.declaredMethods.map { it.name }
        assertFalse(suyos.any { "Assist" in it && it.startsWith("onHandle") || "Screenshot" in it })
    }

    /** Otra app no enseña el panel ni con datos dentro. */
    @Test fun otraAppNoAbreLaSesion() {
        for (de in listOf(VoiceInteractionSession.SHOW_SOURCE_APPLICATION, VoiceInteractionSession.SHOW_SOURCE_ACTIVITY)) {
            val s = SesionDelAsistente(contexto)
            s.onPrepareShow(Bundle().apply { putString("texto", "llama a Ana") }, de or VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE)
            assertFalse(s.seVera)
        }
        val s = SesionDelAsistente(contexto); s.onPrepareShow(null, VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE); assertTrue(s.seVera)
    }

    /** Aunque lo llame otra app: ni micrófono, ni resultados. */
    @Test fun elReconocedorObligatorioNoReconoce() {
        val suyos = SinDictado::class.java.declaredMethods.map { it.name }.toSet()
        assertTrue(suyos.containsAll(listOf("onStartListening", "onStopListening", "onCancel")))
        val s = Robolectric.buildService(SinDictado::class.java).create().get()
        assertNotNull(s.onBind(Intent(RecognitionService.SERVICE_INTERFACE)))
    }

    @Test fun sinElegirloNoLoEsYSeAbreLaPaginaDeAndroid() {
        assertFalse(ArkaAsistente.loEs(contexto)); assertTrue(ArkaAsistente.abreAjustes(contexto))
        val app = shadowOf(contexto as android.app.Application)
        assertEquals(Settings.ACTION_VOICE_INPUT_SETTINGS, app.nextStartedActivity.action); assertNull(app.nextStartedActivity)
    }

    // ── La vista ──

    @Test fun bloqueadoSoloDiceEso() {
        val v = VistaDelPanel(contexto, toques)
        v.pinta(Vista(Fase.PREGUNTA, "llama a Ana", "¿Llamo a Ana?", "Teléfono")); assertTrue("Sí" in textos(v) && "¿Llamo a Ana?" in textos(v))
        v.pinta(Vista(Fase.BLOQUEADO)); assertEquals(listOf("Arka", "Desbloquea el teléfono"), textos(v))
        v.pinta(Vista(Fase.BLOQUEADO, "secreto", "secreto")); assertFalse("secreto" in textos(v))
        assertFalse(todas(v).any { it.isClickable && seVe(it, v) && it.contentDescription == "Hablar" })
    }

    @Test fun losBotones() {
        val v = VistaDelPanel(contexto, toques); v.pinta(Vista(Fase.PREGUNTA, "llama a Ana", "¿Llamo a Ana?"))
        assertTrue("con otra ventana encima el toque no vale", con(v, "Sí").filterTouchesWhenObscured)
        listOf("Sí", "No", "Seguir en Arka").forEach { con(v, it).performClick() }; v.performClick()
        assertEquals(listOf("si", "no", "seguir", "cerrar"), tocado)
        v.onWindowFocusChanged(false); assertEquals("sinFoco", tocado.last())
        v.pinta(Vista(Fase.QUIETO)); assertFalse("Sí" in textos(v)); assertFalse("No" in textos(v))
        v.pinta(Vista(Fase.PIENSA)); assertFalse(todas(v).single { it.contentDescription == "Hablar" }.isEnabled)
    }

    /** Se dibuja de verdad, claro, oscuro y con la letra grande. Con `ARKA_PANTALLAS` deja las imágenes en esa carpeta. */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
    fun seDibuja() {
        val largo = "La fotosíntesis es lo que hacen las plantas para convertir luz, agua y aire en alimento. ".repeat(14)
        val vistas = mapOf("escucha" to Vista(Fase.ESCUCHA, "pon una alarma"), "pregunta" to Vista(Fase.PREGUNTA, "llama a Ana", "¿Llamo a Ana Pérez?", "Teléfono"),
            "respuesta" to Vista(Fase.QUIETO, "pon una alarma a las siete", "Alarma a las 7:00.", "Reloj"), "largo" to Vista(Fase.QUIETO, "explícame la fotosíntesis", largo),
            "fallo" to Vista(Fase.QUIETO, respuesta = "No pude usar el micrófono. Quizá lo tiene otra app.", fallo = true), "bloqueado" to Vista(Fase.BLOQUEADO))
        for ((noche, letra) in listOf(false to 1f, true to 1f, false to 1.8f)) for ((nombre, vista) in vistas) {
            val conf = android.content.res.Configuration(contexto.resources.configuration).apply { fontScale = letra
                uiMode = uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv() or if (noche) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO }
            val v = VistaDelPanel(contexto.createConfigurationContext(conf), toques); v.pinta(vista); if (nombre == "escucha") v.nivel(0.6f)
            val w = 786; val h = 1702
            repeat(2) { v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)); v.layout(0, 0, w, h) }
            for (b in todas(v).filter { it.isClickable && it !== v && seVe(it, v) && it.contentDescription != null || it is TextView && it.isClickable && seVe(it, v) })
                assertTrue("$nombre: ${b.height}", b.height >= 96 && b.width >= 96)
            val sitio = IntArray(2); if (vista.fase != Fase.BLOQUEADO) { con(v, "Seguir en Arka").let { it.getLocationInWindow(sitio); assertTrue("$nombre $sitio", sitio[1] + it.height <= h) } }
            assertTrue(todas(v).filter { it.parent === v }.all { it.top >= 0 && it.bottom == h })
            val mapa = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(mapa))
            assertTrue(mapa.getPixel(w / 2, h - 4) != mapa.getPixel(w / 2, 4))
            System.getenv("ARKA_PANTALLAS")?.let { d -> File(d, "$nombre-${if (noche) "oscuro" else "claro"}-$letra.png").outputStream().use { mapa.compress(Bitmap.CompressFormat.PNG, 90, it) } }
        }
    }
}
