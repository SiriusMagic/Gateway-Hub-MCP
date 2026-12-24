package com.zirakusa.gatewayhub

import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.Brain
import com.zirakusa.gatewayhub.assistant.Brightness
import com.zirakusa.gatewayhub.assistant.Hands
import com.zirakusa.gatewayhub.assistant.Parser
import com.zirakusa.gatewayhub.assistant.Say
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** «Apaga la pantalla», «captura de pantalla», «baja el brillo»: what is understood, what is done, and what it needs. */
@RunWith(RobolectricTestRunner::class)
class SystemOrdersTest {
    private fun p(text: String) = Parser.parse(text)

    private class SystemHands : FakeHands() {
        var writeSettings = true; var bright = 60
        override fun brightness() = bright
        override fun setBrightness(percent: Int): Boolean { if (!writeSettings) throw Hands.NeedWriteSettings(); bright = percent; return done.add("brightness $percent") }
    }

    @Test fun phrases() {
        listOf("apaga la pantalla", "Apagar pantalla", "bloquea el teléfono", "bloquea el celular").forEach { assertEquals(it, Action.SCREEN_OFF, p(it).action) }
        listOf("captura de pantalla", "toma una captura de pantalla", "haz una captura", "hazme un pantallazo", "captura la pantalla", "screenshot",
            "saca una foto de la pantalla").forEach { assertEquals(it, Action.SCREENSHOT, p(it).action) }
        assertEquals("down", p("baja el brillo")["brightness_step"]); assertEquals("up", p("sube el brillo de la pantalla")["brightness_step"])
        assertEquals("down", p("bájale un poco el brillo")["brightness_step"]); assertEquals("down", p("menos brillo")["brightness_step"])
        assertEquals("40", p("pon el brillo de la pantalla al 40 por ciento")["brightness"]); assertEquals("100", p("brillo al máximo")["brightness"])
        assertEquals("0", p("baja el brillo al mínimo")["brightness"]); assertEquals("50", p("brillo del teléfono a la mitad")["brightness"])
        // What stays as it was: the torch, the camera's photo, Stone Video's own brightness and the media «apaga».
        assertEquals(Action.TORCH, p("apaga la linterna").action); assertEquals("camera_capture", p("toma una foto")["tool"])
        assertEquals("video_set_brightness", p("brillo al 40 por ciento")["tool"]); assertEquals(Action.MEDIA, p("apaga la música").action)
    }

    @Test fun theBrainDoesThem() {
        val hands = SystemHands(); val brain = Brain(hands)
        val down = brain.handle("baja el brillo")
        assertEquals(Say.BRIGHTNESS_SET, down.reply.say); assertEquals(listOf("40"), down.reply.args)
        assertEquals(listOf("brightness 40"), hands.done)
        hands.bright = 95; brain.handle("sube el brillo"); assertEquals(100, hands.bright)
        // A bare «brillo al 30 %» is the phone's unless a video plays in Stone Video.
        brain.handle("brillo al 30 por ciento"); assertEquals(30, hands.bright)
        hands.playing = "video"
        assertEquals(Action.TOOL, brain.handle("brillo al 70 por ciento").command.action); assertEquals(30, hands.bright)
    }

    /** «Revisa la seguridad»: Lucía opens MCP › Puertos (the scan runs there, nothing leaves the phone). */
    @Test fun securityCheck() {
        listOf("revisa la seguridad", "Revisa la seguridad del teléfono", "escanea los puertos", "haz un escaneo de puertos",
            "análisis de seguridad", "hay puertos abiertos", "revisa los protocolos de las apps", "¿está mi teléfono seguro?").forEach {
            assertEquals(it, Action.SECURITY, p(it).action)
        }
        // What stays as it was: Redes' own Wi‑Fi tool, and «estoy seguro» as an answer.
        assertEquals("network_wifi_nearby", p("qué redes wifi hay cerca")["tool"])
        assertFalse(p("estoy seguro").action == Action.SECURITY)   // an answer to «¿seguro?», not an order
        val hands = SystemHands(); val turn = Brain(hands).handle("revisa la seguridad")
        assertEquals(Say.SECURITY, turn.reply.say); assertTrue(turn.ok); assertTrue(hands.done.isEmpty())
    }

    /** Only an accessibility service could lock the screen or capture it, and Arka has none: she says which buttons do it. */
    @Test fun theScreenOrdersPointToTheButtons() {
        val hands = SystemHands(); val brain = Brain(hands)
        for (order in listOf("apaga la pantalla", "toma una captura de pantalla")) brain.handle(order).let {
            assertEquals(Say.SCREEN_BUTTONS, it.reply.say); assertFalse(it.ok)
        }
        assertTrue(hands.done.isEmpty())
    }

    @Test fun whatTheyNeedIsAskedFor() {
        val hands = SystemHands().apply { writeSettings = false }
        assertEquals(Say.NEED_WRITE_SETTINGS, Brain(hands).handle("baja el brillo").reply.say)
        assertTrue(hands.done.isEmpty())
    }

    @Test fun brightnessMath() {
        assertEquals(Brightness.Change.Step(false), Brightness.take("baja el brillo"))
        assertNull(Brightness.take("brillo al 40 por ciento"))                              // Stone Video's, decided by Brain
        assertEquals(40, Brightness.apply(Brightness.Change.Step(false), 60))
        assertEquals(0, Brightness.apply(Brightness.Change.Step(false), 10))
        assertEquals(1, Brightness.raw(0, 255))                                              // never black
        assertEquals(255, Brightness.raw(100, 255)); assertEquals(64, Brightness.raw(50, 255)); assertEquals(512, Brightness.raw(50, 2047))
        for (p in 5..100 step 5) assertEquals(p, Brightness.percent(Brightness.raw(p, 2047), 2047))
    }
}
