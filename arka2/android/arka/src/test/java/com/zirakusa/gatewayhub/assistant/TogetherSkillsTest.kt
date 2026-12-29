package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** «Escuchar juntos» de Stone: cada frase manda lo suyo, y las de música de siempre siguen donde estaban. */
@RunWith(RobolectricTestRunner::class)
class TogetherSkillsTest {
    private fun p(text: String) = Parser.parse(text, LocalDate.of(2026, 12, 28))

    @Test fun eachPhraseSendsItsOwnArguments() {
        for (said in listOf("escuchar juntos", "Quiero escuchar música juntos", "escuchemos juntos", "haz un jam", "comparte mi música con los demás teléfonos"))
            p(said).let { assertEquals(said, "together_start", it["tool"]); assertEquals(said, "host", it["arg:mode"]) }
        for (said in listOf("únete al jam", "quiero unirme a la música de otro teléfono"))
            p(said).let { assertEquals(said, "together_start", it["tool"]); assertEquals(said, "join", it["arg:mode"]) }
        assertEquals("true", p("que todos puedan poner canciones")["bool:enabled"])
        assertEquals("false", p("que nadie más ponga canciones")["bool:enabled"])
        assertEquals("left", p("este teléfono es el altavoz izquierdo")["arg:side"])
        assertEquals("right", p("que este teléfono suene como lado derecho")["arg:side"])
        assertEquals("both", p("que este teléfono suene completo")["arg:side"])
    }

    @Test fun theVideoGoesToStoneVideo() {
        for (said in listOf("escuchar juntos en Stone Video", "quiero oír el video juntos", "comparte el sonido del video con los demás teléfonos"))
            p(said).let { assertEquals(said, "video_together_start", it["tool"]); assertEquals(said, "host", it["arg:mode"]) }
        for (said in listOf("únete al video de otro teléfono", "únete a escuchar juntos en Stone Video"))
            p(said).let { assertEquals(said, "video_together_start", it["tool"]); assertEquals(said, "join", it["arg:mode"]) }
        assertEquals("video_together_leave", p("deja de compartir el sonido del video")["tool"])
        for (tool in listOf("start", "leave", "status")) Skills.every.single { it.tool == "video_together_$tool" }
            .let { assertEquals("together_$tool", it.call); assertEquals("video", it.app) }
        for (said in listOf("pon el video de juntos", "busca el video de otro teléfono", "comparte el video"))
            assertNotEquals(said, true, p(said)["tool"]?.toString()?.startsWith("video_together_"))
    }

    @Test fun usualPhrasesAreNotTaken() {
        for (said in listOf("pon música", "sal", "quién llamó", "escuchar música", "pon canciones de Juntos", "abre Stone", "comparte la canción"))
            assertNotEquals(said, true, p(said)["tool"]?.toString()?.startsWith("together_"))
    }

    @Test fun theAnswerNamesWhoIsIn() {
        val today = LocalDate.of(2026, 12, 28)
        assertEquals("Ahora no estás escuchando junto a nadie.", Speech.say("together_status", JSONObject("""{"phones":[],"song":null}"""), today))
        val said = Speech.say("together_status", JSONObject("""{"phones":["Infinix","A22"],"song":"Luna"}"""), today)
        assertTrue(said, "Infinix, A22" in said && "«Luna»" in said)
    }
}
