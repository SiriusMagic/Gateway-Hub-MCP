package com.zirakusa.gatewayhub.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class BenchSkillsTest {
    private val day = LocalDate.of(2026, 12, 28)
    private fun skill(p: String) = Skills.every.firstNotNullOfOrNull { s -> s.args(Said(Words.normalize(p), p), day)?.let { s to it } }
    private fun say(tool: String, json: String, vararg args: Pair<String, String>) = BenchSpeech.say(tool, JSONObject(json), JSONObject(args.toMap()))!!
    private val full = """{"battery":{"level_pct":76,"charging":false,"temp_c":31.4,"cycles":412,"wear_pct":90,"health":"good"},"memory":{"usage":{"avail":2147483648,"total":6442450944}}}"""

    @Test fun eachPhraseAsksForItsOwn() {
        mapOf("cuánta batería me queda" to "level", "cómo está la batería de mi teléfono" to "battery", "salud de la batería" to "battery", "qué temperatura tiene la batería" to "heat",
            "ciclos de mi batería" to "cycles", "cómo está la memoria RAM" to "memory").forEach { (p, ask) -> val (s, a) = skill(p) ?: error(p); assertEquals(p, "bench_status", s.tool); assertEquals(p, ask, a.values["_ask"]) }
        mapOf("qué chip tiene mi celular" to "cpu", "qué pantalla tiene mi teléfono" to "screen", "qué modelo es este teléfono" to "device")
            .forEach { (p, sec) -> val (s, a) = skill(p) ?: error(p); assertEquals(p, "bench_device", s.tool); assertEquals(p, sec, a.values["section"]) }
    }

    @Test fun otherPhrasesStayWhereTheyWere() {
        for (p in listOf("cómo está mi conexión", "qué temperatura hace ahora", "cuánto espacio me queda", "activa el ahorro de batería", "modo batería", "llama a Batería Pérez", "cómo está Ana", "qué pruebas tengo mañana", "mis pruebas de velocidad", "busca mi teléfono"))
            assertFalse(p, skill(p)?.first?.tool.orEmpty().startsWith("bench_"))
    }

    @Test fun itSaysOnlyWhatBenchAnswered() {
        assertEquals("La batería está al 76 %. La batería está a 31.4 °C. Es normal. La batería lleva 412 ciclos de carga. Conserva cerca del 90 % de su capacidad.", say("bench_status", full, "_ask" to "battery"))
        assertEquals("Hay 2.0 GB de RAM disponibles de 6.0 GB.", say("bench_status", full, "_ask" to "memory"))
        val old = """{"battery":{"level_pct":null,"cycles":null,"temp_c":null,"health":null,"missing":{"cycles":"needs_android14"}},"memory":null}"""
        assertEquals("Android solo da los ciclos desde la versión 14.", say("bench_status", old, "_ask" to "cycles"))
        for (ask in listOf("level", "heat", "memory", "battery")) assertEquals("Este teléfono no informa ese dato.", say("bench_status", old, "_ask" to ask))
        assertTrue(say("bench_status", """{"battery":{"temp_c":46}}""", "_ask" to "heat").contains("Está caliente"))
        assertEquals("Chip: MT6789. Núcleos: 8.", say("bench_device", """{"cpu":[{"facts":[{"key":"cores","label":"Núcleos","value":"8"},{"key":"chip","label":"Chip","value":"MT6789"},{"key":"abis","label":"x","value":"y"}]}]}""", "section" to "cpu"))
        assertEquals("Este teléfono no informa ese dato.", say("bench_device", "{}", "section" to "cpu"))
        assertTrue(say("bench_checks", """{"passed":0,"checks":[]}""").startsWith("Todavía no has hecho"))
        assertEquals("Falló: el altavoz. Funcionan 4 y faltan 2 por hacer.", say("bench_checks", """{"passed":4,"failed":1,"not_done":2,"checks":[{"key":"speaker","result":"failed"},{"key":"wifi","result":"passed"}]}"""))
    }
}
