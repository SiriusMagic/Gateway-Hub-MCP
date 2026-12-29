package com.zirakusa.gatewayhub

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.gatewayhub.assistant.DatasetIntents
import com.zirakusa.gatewayhub.assistant.SkillWords
import com.zirakusa.gatewayhub.assistant.Skills
import com.zirakusa.gatewayhub.assistant.Speech
import com.zirakusa.gatewayhub.assistant.StoneOrder
import com.zirakusa.gatewayhub.assistant.ToolChoices
import com.zirakusa.gatewayhub.assistant.ToolStatus
import java.io.File
import java.time.LocalDate
import java.util.Locale
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Lo que Arka contesta está en español y en inglés, y sigue el idioma elegido en Arka y no el del teléfono. */
@RunWith(RobolectricTestRunner::class)
class TextosTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val hoy = LocalDate.of(2026, 12, 25)

    @After fun espanol() = Idioma.en(false)

    // ── Que no falte ninguno ──

    @Test fun cadaHerramientaTieneSusPalabrasEnIngles() {
        val frases = Skills.every.flatMap { listOfNotNull(it.confirm, it.done) }
        assertTrue(frases.size > 60)
        assertEquals(emptyList<String>(), frases.filter { SkillWords.enIngles(it).isNullOrBlank() })
        // Con los mismos huecos.
        val hueco = Regex("\\{\\w+\\}")
        fun huecos(t: String) = hueco.findAll(t).map { it.value }.sorted().toList()
        frases.forEach { assertEquals(it, huecos(it), huecos(SkillWords.enIngles(it)!!)) }
        assertEquals(emptyList<String>(), DatasetIntents.canonical.keys.filter { SkillWords.nombre(it).isNullOrBlank() })
    }

    /**
     * En los ficheros que contestan, un texto en español fuera de `t("es", "en")` o `Dos("es", "en")` es uno que en inglés
     * saldría en español.
     */
    @Test fun ningunaRespuestaQuedaSoloEnEspanol() {
        val raiz = File("src/main/java/com/zirakusa/gatewayhub")
        val contestan = listOf("Speech", "BuildSpeech", "EmtSpeech", "CompassSpeech", "SpeechPieces", "ToolStatus", "ChannelErrors", "StoneOrder", "MusicPick", "Brain")
            .map { File(raiz, "assistant/$it.kt") } + listOf("chat/Conteo.kt", "chat/OrdenesDelChat.kt", "migracion/ChatsAntiguos.kt", "assistant/security/SecurityRules.kt",
            "assistant/security/AppAudit.kt").map { File(raiz, it) }
        val sueltos = contestan.flatMap { f -> sueltos(f.readText()).filter { it !in DATOS }.map { "${f.name}: $it" } }
        assertEquals(emptyList<String>(), sueltos)
        // Y la prueba ve lo que tiene que ver.
        assertEquals(listOf("No hay \${r.optString(\"x\")}."), sueltos("val a = \"No hay \${r.optString(\"x\")}.\"; val b = t(\"No hay \$n.\", \"There are no \$n.\")"))
    }

    // ── El idioma elegido ──

    @Test fun elIdiomaElegidoMandaSobreElDelTelefono() {
        fun telefono(codigo: String) = app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(codigo)) })
        // Sin haber elegido: el del teléfono si es español; si no, inglés.
        for ((codigo, ingles) in listOf("es" to false, "es-MX" to false, "es-419" to false, "en" to true, "fr" to true, "ca" to true)) {
            Idioma.preparar(telefono(codigo))
            assertEquals(codigo, ingles, Idioma.ingles)
        }
        Idioma.poner(app, "en")
        Idioma.en(false)
        Idioma.preparar(telefono("es"))                                                    // un proceso nuevo, con la interfaz cerrada
        assertTrue(Idioma.ingles)
        assertEquals("Transcriptions", Idioma.textos(app).getString(R.string.transcribe_channel))
        // Uno de los que ya no están: inglés, sin error.
        Idioma.poner(app, "es"); Idioma.poner(app, "ja")
        assertTrue(Idioma.ingles)
        Idioma.poner(app, "es-AR")
        assertEquals("Transcripciones", Idioma.textos(app).getString(R.string.transcribe_channel))
    }

    @Test fun enInglesNoSeMezclaElEspanol() {
        val casos = listOf<Pair<String, String>>(
            "clock_next_alarm" to """{"alarm":{"time":"07:00","label":"Work"},"in_text":"1 d 2 h"}""", "clock_alarms" to """{"alarms":[{"time":"07:00","enabled":false}]}""",
            "tasks_list" to """{"tasks":[{"text":"a"},{"text":"b"},{"text":"c"},{"text":"d"}]}""", "notes_list" to """{"notes":[{"title":"x","date":"2026-12-26"}],"total":1}""",
            "contacts_birthdays" to """{"birthdays":[{"name":"Ana","days":2,"turns":30},{"name":"Luis","days":0}]}""", "calendar_day" to """{"events":[{"title":"x","start":"2026-12-28T15:00:00+01:00"}]}""",
            "files_storage" to """{"freeBytes":1500000000,"totalBytes":64000000000}""", "gallery_stats" to """{"photos":1,"videos":2}""", "level_room" to """{"text":"12 m² · 14 m","closing_wall_m":2.5,"walls_m2":30,"volume_m3":28.8}""",
            "level_emt_bend" to """{"possible":true,"size":"3/4","measured_from":"start","cut_length_in":40.5,"marks":[{"mark_in":10,"angle_degrees":30},{"mark_in":20,"angle_degrees":30,"rotate_degrees":180}],"bender":{"take_up_in":6},"warnings":[{"code":"OVER_90","leg":1,"value":95}]}""",
            "level_build_calc" to """{"calculator":"slab","results":{"bags":{"text":"12"},"volume":{"text":"0.4 m³"}},"typical_assumed":["waste"],"assumed":{"waste":"10","thickness":"10 cm"},"note":"x"}""",
            "level_lab_events" to """{"total":2,"events":[{"at":"2026-12-28T15:00:00Z","peak_mg":37.9,"seconds":22.7}]}""", "level_lab_status" to """{"seismograph_watching":true,"kept_since_start":1}""",
            "level_machine_check" to """{"velocity_mm_s":3.49,"zone":"C","look_at_hz":{"unbalance_1x":29,"misalignment_2x":58}}""", "level_physics" to """{"calculation":"fall","seconds":1.428,"speed_km_h":50.4}""",
            "level_materials" to """{"total":2,"pending":1,"items":[{"name":"Pipe","done":true},{"name":"Wire"}]}""", "level_projects" to """{"projects":[]}""",
            "compass_level" to """{"aligned":false,"missing":["raise_edge","turn"],"raise_edge":"left","raise_degrees":3,"turn_degrees":12,"turn_side":"left"}""",
            "compass_rocks" to """{"count":2,"rocks":[{"id":"G-004","kind":"measurement","structure":"fault","strike":86.1,"dip":30,"north":"magnetic","grade":"poor"}]}""", "compass_rock" to """{"id":"G-004","kind":"measurement","structure":"joint","strike":86.1,"dip":30,"north":"true","grade":"good","section":90,"apparent_dip":2,"with":"G-001","angle_between":12,"intersection":{"trend":10,"plunge":4}}""",
            "compass_turn" to """{"phase":"paused","degrees":370,"turns":1,"side":"right","affected_by_metal":true}""", "player_state" to """{"playing":true,"title":"Alone","artist":"Marshmello"}""",
            "focus_now" to """{"training":true,"kind":"sets","phase":"rest","exercise":"Remo","number":2,"of":3,"seconds_left":75}""", "focus_progress" to """{"unit":"kg","this_week":{"days":2,"sets":18,"total_weight":900}}""", "focus_routines" to """{"routines":[{"name":"Tabata","kind":"time","seconds":240}]}""", "focus_control" to """{"training":true,"action":"pause"}""",
            "bench_status" to """{"battery":{"level_pct":76,"charging":true,"temp_c":46,"cycles":412,"wear_pct":90,"health":"failure"}}""", "bench_checks" to """{"passed":2,"failed":1,"not_done":3,"checks":[{"key":"speaker","result":"failed"}]}""",
            "gigas_balance" to """{"state":"active","left_bytes":1250000000,"left_seconds":60,"expires":"2027-01-03","demo":true}""", "ventas_code" to """{"state":"expired"}""",
            "ventas_today" to """{"whose":"seller","sales":2,"cents":150}""", "ventas_debts" to """{"whose":"business","cents":150,"debtors":[{"name":"Ana","cents":150}]}""",
            "ventas_report" to """{"period":"week","sales":2,"cents":150,"busiest_hour":18,"sellers":[{"name":"Ana","cents":150}]}""", "ventas_online" to """{"now":3,"week_ago":1,"today":9}""",
            "sms_send_request" to """{"proposed":true}""", "calendar_event_create" to """{"pending":true}""")
        Idioma.en(true)
        for ((herramienta, json) in casos + listOf("together_status" to """{"phones":["A22","Tecno"],"song":null}""", "library_formats" to """{"formats":[{"format":"mp3","count":2},{"format":"unknown","count":1}],"convertedOriginalsNotListed":1}""",
            "stone_troubleshoot" to """{"key":"NOT_PLAYABLE","cause":"x"}""")) {
            val dicho = Speech.say(herramienta, JSONObject(json), hoy)
            assertFalse("$herramienta: $dicho", pareceEspanol(dicho))
        }
        assertEquals("There is 1 note: x, tomorrow.", Speech.say("notes_list", JSONObject(casos[3].second), hoy))
        assertEquals("You have 1.5 GB free of 64.0 GB.", Speech.say("files_storage", JSONObject(casos[6].second), hoy))
        assertFalse(pareceEspanol(StoneOrder.advice("RESULT_UNCONFIRMED")))
        assertFalse(pareceEspanol(ToolStatus.waitingText("Notas", "notes_delete", JSONObject("""{"needs_confirmation":["archived","muted"]}"""))))
        assertEquals("Mark as favorite: Ana?", SkillWords.fill("¿{_how} a {found}?", mapOf("_how" to "Marco como favorito", "found" to "Ana")))
        // Lo que dijo la persona no se traduce.
        assertEquals("Move “foto” to Friday at 4:00?", SkillWords.fill("¿Muevo «{found}» al {_when}?", mapOf("_when" to "viernes a las 4:00", "found" to "foto")))
        assertEquals("Phone", ToolChoices.all.first().app)
        assertNotNull(ToolChoices.all.firstOrNull { it.label == "Delete note" })
    }

    private companion object {
        /** No son respuestas: palabras de una orden (Conteo) y una clave del JSON de los chats. */
        val DATOS = setOf("de", "con", "para")

        fun pareceEspanol(t: String) = Regex("[áéíóúñ¿¡«»]").containsMatchIn(t) ||
            Regex("(?i)(?<![\\p{L}_])(?:el|la|los|las|de|del|un|una|en|que|por|con|hay|y|tienes|para|está|se|su|tu)(?![\\p{L}_])").containsMatchIn(t)

        /** Los textos del código que parecen español y no van con su inglés al lado. */
        fun sueltos(codigo: String): List<String> {
            val sin = codigo.replace(Regex("(?s)/\\*.*?\\*/"), " ").lines().filterNot { "Regex(" in it || "joinToString(\"|\")" in it || it.contains("\\\\w") }.joinToString("\n") { it.replace(Regex("(?<![:\"])//.*$"), "") }
            val fuera = mutableListOf<String>()
            var i = 0
            var saltar = false
            while (i < sin.length) {
                if (sin[i] == '\'' && sin.getOrNull(i + 2) == '\'') { i += 3; continue }
                if (sin[i] != '"') { i++; continue }
                val fin = cierra(sin, i)
                val texto = sin.substring(i + 1, fin)
                val antes = sin.substring(0, i).trimEnd()
                val conIngles = Regex("(?:\\bt|\\bDos|KnownPort|[A-Z]{3,})\\((?:\\d+,\\s*)?$").containsMatchIn(antes)
                if (saltar) saltar = false
                else if (conIngles) saltar = Regex("^\"\\s*,\\s*(?:\"|if)").containsMatchIn(sin.substring(fin, minOf(fin + 60, sin.length)))
                else if (pareceEspanol(plano(texto))) fuera += texto
                i = fin + 1
            }
            return fuera
        }

        /** Dónde acaba el texto que empieza en [desde], contando los que lleva dentro de `${}`. */
        private fun cierra(s: String, desde: Int): Int {
            var i = desde + 1
            while (s[i] != '"') {
                if (s[i] == '\\') i++
                else if (s[i] == '$' && s[i + 1] == '{') {
                    var dentro = 1; i += 2
                    while (dentro > 0) { when (s[i]) { '"' -> i = cierra(s, i); '{' -> dentro++; '}' -> dentro-- }; i++ }
                    continue
                }
                i++
            }
            return i
        }

        private fun plano(t: String): String { val b = StringBuilder(); var i = 0
            while (i < t.length) {
                if (t[i] == '$' && t.getOrNull(i + 1) == '{') { var d = 1; i += 2; while (d > 0 && i < t.length) { if (t[i] == '{') d++ else if (t[i] == '}') d--; i++ }; b.append(' ') }
                else if (t[i] == '$') { i++; while (i < t.length && t[i].isLetterOrDigit()) i++; b.append(' ') } else b.append(t[i++])
            }
            return b.toString()
        }
    }
}
