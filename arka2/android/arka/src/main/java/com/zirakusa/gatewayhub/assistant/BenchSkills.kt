package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Idioma.t
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Stone Bench 0.2.0: the phone's own battery, memory, parts and the tests the person ran on it. All of them only read. Pure. */
object BenchSkills {
    private const val BATTERY = "(?:la |mi )?bateria(?: del?| de mi| de este)?(?: telefono| celular| movil)?"
    private const val PHONE = "(?:el |mi |este )?(?:telefono|celular|movil)"

    private fun asks(vararg rules: Pair<String, String>): (Said) -> Args? {
        val all = rules.map { (p, ask) -> Skills.r(p) to ask }
        return { s -> all.firstOrNull { (p, _) -> p.matches(s.t) }?.let { Args().put("_ask", it.second) } }
    }

    private val status = asks(
        "(?:cuanta|que|cual es la) (?:carga|bateria)(?: me)? (?:queda|tengo|hay|tiene $PHONE|le queda(?: a(?:l| mi| este)? (?:telefono|celular|movil))?)|(?:cuanto|que porcentaje) (?:de bateria )(?:me queda|tengo|queda)|nivel de $BATTERY" to "level",
        "(?:como esta|que tal(?: esta)?|cual es el estado de|(?:la )?salud de|revisa) $BATTERY" to "battery",
        "(?:que |cual es la )?temperatura (?:tiene |de )$BATTERY|(?:esta caliente $PHONE|$PHONE esta caliente|por que se calienta $PHONE|que temperatura tiene $PHONE)" to "heat",
        "cuantos ciclos (?:de carga )?tiene $BATTERY|ciclos de $BATTERY" to "cycles",
        "(?:cuanta|que) (?:ram|memoria ram) (?:(?:me )?queda|tengo|tengo libre|hay libre|esta en uso|usa $PHONE)|como esta la (?:memoria )?ram" to "memory",
    )
    private val sections = listOf(
        Skills.r("(?:que|cual) procesador (?:tengo|tiene $PHONE|es)|que chip tiene $PHONE") to "cpu",
        Skills.r("(?:que|cual) version de android (?:tengo|tiene $PHONE|es)|que android (?:tengo|tiene $PHONE)") to "system",
        Skills.r("que pantalla tiene $PHONE|(?:que|cual) resolucion (?:de pantalla )?tiene $PHONE") to "screen",
        Skills.r("(?:que|cual) (?:telefono|celular|movil|modelo de (?:telefono|celular)) (?:tengo|es este)|que modelo es $PHONE|(?:ficha|datos|informacion) (?:tecnica )?(?:de mi|de este|del) (?:telefono|celular|movil)") to "device",
    )
    private val checks = Skills.r("(?:que|cuales) pruebas (?:de(?:l| mi) (?:telefono|celular) )?(?:fallaron|faltan|pasaron|hice)|(?:como salieron |resultados? de )(?:las |mis )?pruebas de(?:l| mi) (?:telefono|celular)|que (?:falla|le falla) (?:en |a )?(?:al |$PHONE)")

    val all = listOf(
        Skill("bench_status", "bench", "Estado del teléfono") { s, _ -> status(s) },
        Skill("bench_device", "bench", "Ficha del teléfono") { s, _ -> sections.firstOrNull { it.first.matches(s.t) }?.let { Args().put("section", it.second) } },
        Skill("bench_checks", "bench", "Pruebas del teléfono") { s, _ -> Args().takeIf { checks.matches(s.t) } },
    )
}

/** Only what Stone Bench answered. A datum the phone does not give is said as missing, never filled in. */
internal object BenchSpeech {
    fun say(tool: String, r: JSONObject, args: JSONObject): String? = when (tool) {
        "bench_status" -> status(r, args.optString("_ask"))
        "bench_device" -> device(r, args.optString("section"))
        "bench_checks" -> checks(r)
        else -> null
    }

    private fun num(o: JSONObject?, key: String): Double? = o?.takeIf { it.has(key) && !it.isNull(key) }?.optDouble(key)?.takeUnless(Double::isNaN)
    private fun one(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun gb(v: Double) = "${one(v / (1L shl 30))} GB"

    private fun status(r: JSONObject, ask: String): String {
        val b = r.optJSONObject("battery"); val m = r.optJSONObject("memory")?.optJSONObject("usage")
        val level = num(b, "level_pct")?.let { t("La batería está al ${it.toInt()} %${if (b!!.optBoolean("charging")) ", cargando" else ""}.", "The battery is at ${it.toInt()}%${if (b!!.optBoolean("charging")) ", charging" else ""}.") }
        val temp = num(b, "temp_c")
        val hot = when { temp == null -> null
            temp >= 45 -> t("Está caliente: quita el cargador y déjalo enfriar.", "It is hot: unplug it and let it cool down.")
            temp >= 40 -> t("Está tibia.", "It is warm.")
            temp <= 5 -> t("Está muy fría: no la cargues todavía.", "It is very cold: don’t charge it yet.")
            else -> t("Es normal.", "That is normal.") }
        val heat = temp?.let { t("La batería está a ${one(it)} °C. ", "The battery is at ${one(it)} °C. ") + hot }
        val cycles = num(b, "cycles")?.toInt()?.let { t("La batería lleva $it ciclos de carga.", "The battery has $it charge cycles.") }
        val none = t("Este teléfono no informa ese dato.", "This phone does not report that.")
        return when (ask) {
            "level" -> level ?: none
            "heat" -> heat ?: none
            "cycles" -> cycles ?: if (b?.optJSONObject("missing")?.optString("cycles") == "needs_android14") t("Android solo da los ciclos desde la versión 14.", "Android only gives the cycles since version 14.") else none
            "memory" -> if (m == null) none else t("Hay ${gb(m.optDouble("avail"))} de RAM disponibles de ${gb(m.optDouble("total"))}.", "There is ${gb(m.optDouble("avail"))} of RAM available out of ${gb(m.optDouble("total"))}.")
            else -> listOfNotNull(level, heat, cycles, num(b, "wear_pct")?.toInt()?.let { t("Conserva cerca del $it % de su capacidad.", "It keeps about $it% of its capacity.") },
                if (b != null && b.optString("health").let { it.isNotEmpty() && it !in setOf("good", "null", "overheat", "cold") }) t("Android avisa de una falla: hazla revisar.", "Android reports a fault: have it checked.") else null)
                .joinToString(" ").ifEmpty { none }
        }
    }

    /** What matters of each section, in the words the phone's own language gave. */
    private val MAIN = mapOf("device" to listOf("maker", "model", "ram", "storage"), "system" to listOf("android", "patch"),
        "cpu" to listOf("chip", "cores", "cluster_1", "cluster_2", "cluster_3"), "screen" to listOf("resolution", "inches", "refresh_all"))

    private fun device(r: JSONObject, section: String): String {
        val facts = objects(objects(r.optJSONArray(section)).firstOrNull()?.optJSONArray("facts")).associateBy { it.optString("key") }
        return MAIN[section].orEmpty().mapNotNull { facts[it] }.joinToString(". ") { "${it.optString("label")}: ${it.optString("value")}" }
            .let { if (it.isEmpty()) t("Este teléfono no informa ese dato.", "This phone does not report that.") else "$it." }
    }

    private fun checks(r: JSONObject): String {
        val failed = objects(r.optJSONArray("checks")).filter { it.optString("result") == "failed" }.map { name(it.optString("key")) }
        val passed = r.optInt("passed"); val left = r.optInt("not_done")
        if (passed == 0 && failed.isEmpty()) return t("Todavía no has hecho ninguna prueba. Ábrelas en Stone Bench, en Pruebas.", "You have not run any test yet. Open them in Stone Bench, under Tests.")
        val bad = if (failed.isEmpty()) t("Ninguna prueba falló", "No test failed") else t("Falló: ${failed.joinToString(", ")}", "Failed: ${failed.joinToString(", ")}")
        return "$bad. " + t("Funcionan $passed", "$passed work") + (if (left > 0) t(" y faltan $left por hacer.", " and $left are still to do.") else ".")
    }

    private fun name(key: String) = when (key) {
        "screen_colors" -> t("los colores de la pantalla", "screen colors"); "touch_everywhere" -> t("el toque en toda la pantalla", "touch across the screen")
        "multi_touch" -> t("el toque con varios dedos", "multi-touch"); "speaker" -> t("el altavoz", "the speaker"); "earpiece" -> t("el auricular", "the earpiece")
        "microphone" -> t("el micrófono", "the microphone"); "vibration" -> t("la vibración", "vibration"); "flashlight" -> t("la linterna", "the flashlight")
        "volume_buttons" -> t("las teclas de volumen", "the volume keys"); "cameras" -> t("las cámaras", "the cameras"); "proximity" -> t("el sensor de proximidad", "the proximity sensor")
        "light" -> t("el sensor de luz", "the light sensor"); "fingerprint" -> t("la huella", "the fingerprint reader"); "bluetooth" -> "Bluetooth"; "wifi" -> "Wi-Fi"
        else -> t("otra prueba", "another test")
    }

    private fun objects(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull(a::optJSONObject)
}
