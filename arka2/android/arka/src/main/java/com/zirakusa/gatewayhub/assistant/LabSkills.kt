package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.Idioma.t
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Herramientas 1.3.0 › Laboratorio as things to say: the shakes the phone kept, a motor's vibration and small physics. They
 * read the phrase as it was said, for its decimals. All of them only read or calculate: the microphone, the camera and
 * the seismograph are only turned on by the person, on the screen. Pure; every phrase is in `LabSkillsTest`.
 */
object LabSkills {
    private const val N = Measures.N
    private const val SHAKES = "(?:sacudidas?|vibraciones|vibracion|temblor|temblores)"
    private const val WHO = "(?:el sismografo|(?:el |mi )?(?:telefono|celular))"
    private const val AIR = "(?: (?:a|con) ($N)(?:deg)?(?: centigrados| celsius)?)?"

    private fun said(label: String, tool: String, read: (String) -> Args?) = Skill(tool, "nivel", label) { s, _ -> s.raw?.let { read(Measures.read(it).trim(' ', ';').replace(Regex("^(?:lucia|arka|oye) ?;? ?"), "")) } }
    private fun find(t: String, vararg patterns: String) = patterns.firstNotNullOfOrNull { Skills.r(it).find(t) }
    private fun MatchResult.n(i: Int) = groups[i]?.value?.toDoubleOrNull()
    /** A length token in metres; one without a unit is not guessed. */
    private fun metres(token: String): Double? = Measures.length(token)?.let { (v, u) ->
        when (u) { "m" -> v; "cm" -> v / 100; "mm" -> v / 1000; "in" -> v * 0.0254; "ft" -> v * 0.3048; "yd" -> v * 0.9144; else -> null } }

    val all = listOf(
        said("Estado del laboratorio", "level_lab_status") { t ->
            when {
                find(t, "(?:esta |sigue )?(?:encendido |prendido |vigilando |activo )?el sismografo(?: esta)?(?: (?:encendido|prendido|vigilando|activo))?", "(?:$WHO )(?:esta|sigue) vigilando(?: (?:temblores|vibraciones))?") != null && t != "el sismografo" -> "watch"
                find(t, "(?:que|cuanto) (?:midio|marco|dio) el sonar", "(?:la )?ultima medida del sonar") != null -> "sonar"
                find(t, "que gravedad (?:salio|dio)(?: en)? (?:el |mi )?video", "(?:la )?ultima medida del video") != null -> "video"
                else -> null
            }?.let { Args().put("_ask", it) }
        },
        said("Sacudidas guardadas", "level_lab_events") { t ->
            val all = find(t, "(?:que|cuant[oa]s) $SHAKES (?:guardo|registro|detecto|sintio|ha guardado|ha registrado|ha detectado|ha sentido|tiene) $WHO",
                "(?:$WHO )(?:guardo|registro|detecto|sintio) (?:algun[oa]?s? |un[oa]? )?$SHAKES", "(?:guardo|registro|detecto|sintio) (?:algun[oa]?s? |un[oa]? )?$SHAKES $WHO", "(?:mis |las )?sacudidas guardadas", "que (?:registro|guardo|sintio) el sismografo")
            val last = find(t, "(?:la |el |cual fue la |cual fue el |cuando fue la |cuando fue el )ultim[oa] (?:sacudida|temblor|vibracion)(?: (?:guardad[oa]|del sismografo|que (?:guardo|registro|sintio) $WHO))?")
            when { last != null -> Args().put("limit", 1).put("_ask", "last"); all != null -> Args().put("limit", 5); else -> null }
        },
        said("Vibración de un motor", "level_machine_check") { t ->
            val m = find(t, "(?:(?:que tan (?:mal|grave) (?:esta|es)|esta bien|es normal(?: que)?|revisa|como esta|que significa que) )?(?:un|el|mi) motor (?:(?:de ($N) ?(kw|kilowatts?|kilovatios?|hp|caballos?)) )?(?:que |si )?vibr(?:a|ando) a ($N)mm por segundo(?:(?: y)?(?: gira| girando)? a ($N) (?:rpm|revoluciones(?: por minuto)?|vueltas por minuto))?(?: ;? ?(?:esta bien|es normal|es malo|es mucho|que significa))?")
            when {
                m != null -> Args().put("velocity_mm_s", m.n(3)!!).also { a ->
                    m.n(4)?.let { a.put("rpm", it) }
                    m.n(1)?.let { v -> val kw = if (m.groupValues[2].startsWith("k")) v else v * 0.7457; a.put("size", if (kw <= 15) "small" else if (kw <= 75) "medium" else "large") } ?: a.put("_ask", "size")
                }
                find(t, "(?:como (?:esta|salio)|que tal (?:esta|salio)) (?:el |mi )?motor(?: que (?:medi|revise))", "(?:el |mi )?ultimo motor(?: que)? (?:medido|revisado|medi|revise)", "como salio (?:el|mi) motor") != null -> Args().put("_ask", "saved")
                else -> null
            }
        },
        said("Física", "level_physics") { t -> physics(t) },
    )

    /** Looked at with [BuildSkills], before the rules that lose the decimals. */
    fun find(raw: String, today: LocalDate): Pair<Skill, Args>? =
        Said(Words.normalize(raw), raw).let { said -> all.firstNotNullOfOrNull { s -> s.args(said, today)?.let { s to it } } }

    private fun physics(t: String): Args? {
        val seconds = "($N) segundos?"
        find(t, "(?:a que distancia|que tan lejos|como de lejos) (?:cayo|esta|estuvo|fue) (?:el |un |ese )?(?:rayo|relampago|trueno)(?: ;)? (?:si |que )?(?:(?:el |su )?(?:trueno|sonido) )?(?:(?:se )?(?:oi|oyo|escucho|escuche|tardo|sono|llego)(?: el trueno)?(?: a los| en)?) $seconds(?: despues| mas tarde| en (?:oirse|llegar|sonar))?$AIR")
            ?.let { m -> return Args().put("calculation", "sound").put("seconds", m.n(1)!!).put("_ask", "far").also { a -> m.n(2)?.let { a.put("celsius", it) } } }
        find(t, "(?:cual es |a cuanto va |dime |que )?(?:la )?velocidad (?:tiene |lleva )?(?:del|el) sonido(?: en el aire)?$AIR")
            // «Velocidad del sonido» on its own is a subject to talk about, not an order.
            ?.takeIf { m -> m.groups[1] != null || !m.value.startsWith("velocidad") && !m.value.startsWith("la velocidad") }
            ?.let { m -> return Args().put("calculation", "sound").put("_ask", "speed").also { a -> m.n(1)?.let { a.put("celsius", it) } } }
        find(t, "(?:cuanto (?:tarda|tardaria|demora|demoraria)|en cuanto tiempo cae|con que velocidad (?:cae|llega)|a que velocidad (?:cae|llega)(?: al suelo)?) (?:en caer |en llegar al suelo )?(?:(?:algo|una piedra|un objeto|una pelota) )?(?:(?:que cae|que se cae|cayendo|si cae|en caer) )?(?:desde|de) (?:una altura de )?${Measures.LEN}(?: de altura| de alto)?")
            ?.let { m -> return metres(m.groupValues[1])?.let { Args().put("calculation", "fall").put("height_m", it) } }
        find(t, "(?:cual es |cuanto es |cuanto dura )?(?:el )?periodo de un pendulo de ${Measures.LEN}(?: de largo)?", "cuanto tarda (?:en ir y volver )?un pendulo de ${Measures.LEN}(?: de largo)?(?: en ir y volver)?")
            ?.let { m -> return metres(m.groupValues[1])?.let { Args().put("calculation", "pendulum").put("length_m", it) } }
        find(t, "(?:que|calcula la|cual es la) gravedad (?:da |de |con )?un pendulo de ${Measures.LEN}(?: de largo)?(?: y| que| con)?(?: un)?(?: periodo de| tarda| va y vuelve en)? $seconds")
            ?.let { m -> return metres(m.groupValues[1])?.let { Args().put("calculation", "pendulum").put("length_m", it).put("period_s", m.n(2)!!) } }
        return null
    }
}

/** Only what Herramientas answered; what it does not know is said. */
internal object LabSpeech {
    fun say(tool: String, r: JSONObject, args: JSONObject): String? = when (tool) {
        "level_lab_status" -> status(r, args.optString("_ask"))
        "level_lab_events" -> events(r, args.optString("_ask"))
        "level_machine_check" -> machine(r, args.optString("_ask"))
        "level_physics" -> physics(r, args.optString("_ask"))
        else -> null
    }

    private fun day(o: JSONObject): String = runCatching {
        Instant.parse(o.getString("at")).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(t("d 'de' MMMM 'a las' H:mm", "MMMM d 'at' H:mm"), if (Idioma.ingles) Locale.ENGLISH else Locale.forLanguageTag("es")))
    }.getOrDefault("")

    private fun status(r: JSONObject, ask: String): String = when (ask) {
        "sonar" -> r.optJSONObject("last_sonar")?.let { t("El sonar midió ${num(it.optDouble("distance_m"), 2)} metros, el ${day(it)}.", "The sonar measured ${num(it.optDouble("distance_m"), 2)} meters, on ${day(it)}.") }
            ?: t("No hay ninguna medida del sonar guardada.", "There is no saved sonar measurement.")
        "video" -> r.optJSONObject("last_motion")?.let { t("Salieron ${num(it.optDouble("acceleration_m_s2"), 2)} metros por segundo al cuadrado, con un margen de ${num(it.optDouble("error_m_s2"), 2)}.", "It came out at ${num(it.optDouble("acceleration_m_s2"), 2)} meters per second squared, give or take ${num(it.optDouble("error_m_s2"), 2)}.") }
            ?: t("No hay ninguna medida de video guardada.", "There is no saved video measurement.")
        else -> if (r.optBoolean("seismograph_watching")) t("El sismógrafo está vigilando. Desde que empezó guardó ${shakes(r.optInt("kept_since_start"))}.", "The seismograph is watching. It has kept ${shakes(r.optInt("kept_since_start"))} since it started.")
            else t("El sismógrafo está apagado. Se enciende en Herramientas › Sismógrafo.", "The seismograph is off. Turn it on in Herramientas › Seismograph.")
    }
    private fun shakes(n: Int) = if (n == 1) t("una sacudida", "one shake") else t("$n sacudidas", "$n shakes")

    private fun events(r: JSONObject, ask: String): String {
        val list = r.optJSONArray("events").items(); val e = list.firstOrNull() ?: return t("El sismógrafo no tiene ninguna sacudida guardada.", "The seismograph has no saved shakes.")
        val last = t("fue el ${day(e)}: ${num(e.optDouble("peak_mg"))} milésimas de la gravedad durante ${num(e.optDouble("seconds"), 0)} segundos", "was on ${day(e)}: ${num(e.optDouble("peak_mg"))} thousandths of gravity for ${num(e.optDouble("seconds"), 0)} seconds")
        val note = t(" Puede ser un golpe o un paso cerca, no solo un temblor.", " It may be a knock or a step nearby, not only a tremor.")
        return (if (ask == "last") "" else t("Hay ${shakes(r.optInt("total"))} en el teléfono. ", "There are ${shakes(r.optInt("total"))} on the phone. ")) + t("La última $last.", "The last one $last.") + note
    }

    private val meaning = mapOf("A" to Dos("como nuevo", "like new"), "B" to Dos("puede trabajar sin límite", "fine to run without limit"),
        "C" to Dos("aguanta poco tiempo así: conviene planear la reparación", "not for long like this: plan the repair"), "D" to Dos("tanta vibración puede dañarlo: hay que pararlo y revisarlo", "this much vibration can damage it: stop it and have it checked"))
    private fun machine(r: JSONObject, ask: String): String {
        val zone = r.optString("zone"); val what = meaning[zone]?.let { t(it.es, it.en) }.orEmpty(); val hz = r.optJSONObject("look_at_hz")
        return t("${num(r.optDouble("velocity_mm_s"), 2)} milímetros por segundo es zona $zone: $what.", "${num(r.optDouble("velocity_mm_s"), 2)} millimeters per second is zone $zone: $what.") +
            (if (ask.isNotEmpty()) t(" Lo juzgué como un motor de hasta 15 kilovatios.", " I judged it as a motor of up to 15 kilowatts.") else "") +
            (hz?.let { t(" Si es desbalance se ve en ${num(it.optDouble("unbalance_1x"))} hercios; si es desalineación, en ${num(it.optDouble("misalignment_2x"))}.", " Unbalance shows at ${num(it.optDouble("unbalance_1x"))} hertz; misalignment, at ${num(it.optDouble("misalignment_2x"))}.") } ?: "") +
            t(" Es una guía: no reemplaza a un técnico.", " This is a guide: it does not replace a technician.")
    }

    private fun physics(r: JSONObject, ask: String): String? = when (r.optString("calculation")) {
        "sound" -> r.number("distance_m").let { d -> val c = num(r.optDouble("celsius"), 0)
            if (ask == "far" && d != null) (if (d >= 1000) t("A unos ${num(d / 1000)} kilómetros.", "About ${num(d / 1000)} kilometers away.") else t("A unos ${num(d, 0)} metros.", "About ${num(d, 0)} meters away.")) + t(" Si truena, ponte a cubierto.", " If you hear thunder, take shelter.")
            else t("El sonido va a ${num(r.optDouble("sound_m_s"), 0)} metros por segundo con el aire a $c grados.", "Sound travels at ${num(r.optDouble("sound_m_s"), 0)} meters per second with the air at $c degrees Celsius.") }
        "fall" -> t("Tarda ${num(r.optDouble("seconds"), 2)} segundos y llega a ${num(r.optDouble("speed_km_h"), 0)} kilómetros por hora, sin contar el aire.", "It takes ${num(r.optDouble("seconds"), 2)} seconds and lands at ${num(r.optDouble("speed_km_h"), 0)} kilometers per hour, ignoring the air.")
        "pendulum" -> r.number("gravity_m_s2")?.let { t("Da ${num(it, 2)} metros por segundo al cuadrado; la de la Tierra es ${num(9.81, 2)}.", "It gives ${num(it, 2)} meters per second squared; the Earth’s is ${num(9.81, 2)}.") }
            ?: t("Va y vuelve en ${num(r.optDouble("period_s"), 2)} segundos.", "It goes there and back in ${num(r.optDouble("period_s"), 2)} seconds.")
        else -> null
    }
}
