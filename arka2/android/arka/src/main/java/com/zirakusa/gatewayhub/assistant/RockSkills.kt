package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma.t
import org.json.JSONObject
import java.time.LocalDate

/**
 * Brújula 1.2.0 › Geología as things to say: what was measured on the rocks. They only read the log; measuring, writing and
 * deleting are done by the person on the phone. Read from the phrase as it was said, for its numbers. Pure; in `RockSkillsTest`.
 */
object RockSkills {
    private const val N = Measures.N
    private const val GEO = "(?:de geologia|geologicas?|de (?:las )?rocas?)"
    /** «La medida 4», «la G-004», «la última medida de geología». */
    private const val WHICH = "(?:(?:la |el )?(?:medida |medicion |registro )?(?:numero )?(g ?-? ?\\d{1,5}|sim ?-? ?\\d{1,5})|(?:la )?(?:medida|medicion) (?:numero )?(\\d{1,5})(?: $GEO)?|(?:la )?(?:ultima )?(?:medida|medicion) $GEO|(?:la )?(?:ultima )?roca que medi)"
    private val kinds = listOf("estratos?" to "bedding", "foliacion(?:es)?" to "foliation", "diaclasas?" to "joint", "fallas?(?: geologicas?)?" to "fault", "vetas?" to "vein", "contactos? geologicos?" to "contact", "lineacion(?:es)?" to "lineation")
    private val KIND = "(${kinds.joinToString("|") { it.first }})"

    private fun said(label: String, tool: String, read: (String) -> Args?) = Skill(tool, "brujula", label) { s, _ -> s.raw?.let { read(Measures.read(it).trim(' ', ';').replace(Regex("^(?:lucia|arka|oye) ?;? ?"), "")) } }
    private fun find(t: String, vararg patterns: String) = patterns.firstNotNullOfOrNull { Skills.r(it).find(t) }
    private fun kind(word: String?) = word?.let { w -> kinds.firstOrNull { Regex(it.first).matches(w) }?.second }
    /** «G-004» from the groups at [i] and the next; null: the newest. */
    private fun MatchResult.id(i: Int): String? {
        val (letters, digits) = groups[i]?.value?.let { g -> g.takeWhile(Char::isLetter).uppercase() to g.filter(Char::isDigit) } ?: groups[i + 1]?.value?.let { "G" to it } ?: return null
        return "$letters-${digits.padStart(3, '0')}"
    }

    val all = listOf(
        said("Medidas de geología", "compass_rocks") { t ->
            val (m, kind) = (find(t, "(?:que|cuant[oa]s) $KIND (?:medi|he medido|tengo (?:medid[oa]s|guardad[oa]s|en (?:la )?brujula))") ?: find(t, "(?:mis|las|los) $KIND que (?:medi|he medido)"))
                ?.let { it to kind(it.groupValues[1]) }
                ?: (find(t, "(?:que|cuantas) rocas (?:medi|he medido|tengo (?:medidas|guardadas))", "(?:(?:que|cuantas) |(?:dime |leeme |muestrame )?(?:mis |las )?)(?:medidas|mediciones) $GEO(?: (?:tengo|hay|hice)(?: guardadas)?)?",
                    "(?:(?:que (?:hay|tengo) en|abre|leeme|dime) )?(?:el |mi )?registro (?:de geologia|geologico)") to null)
            if (m == null) null else Args().put("limit", 5).also { a -> kind?.let { a.put("structure", it) } }
        },
        said("Una medida de roca", "compass_rock") { t ->
            find(t, "cuanto (?:buza|se ve buzar|buzaria|se inclina) $WHICH (?:en|visto en|visto desde) un corte (?:a|de|hacia) ($N)(?:deg)?(?: grados)?")?.let { m ->
                return@said Args().put("section", m.groupValues[3].toDouble()).also { a -> m.id(1)?.let { a.put("id", it) } } }
            find(t, "(?:donde|en que linea) se (?:cruzan|cortan) (?:las |los )?(?:medidas |planos |mediciones )(?:g ?-? ?)?(\\d{1,5}) (?:y|con) (?:la )?(?:g ?-? ?)?(\\d{1,5})", "(?:que |cual es el )angulo (?:hay )?entre (?:las |los )?(?:medidas |planos |mediciones )(?:g ?-? ?)?(\\d{1,5}) y (?:la )?(?:g ?-? ?)?(\\d{1,5})")
                ?.let { m -> return@said Args().put("id", "G-" + m.groupValues[1].padStart(3, '0')).put("with", "G-" + m.groupValues[2].padStart(3, '0')) }
            find(t, "(?:cual (?:es|fue) |dime |leeme |como salio |que (?:rumbo|buzamiento|rumbo y buzamiento) (?:tiene|tenia|salio en|dio) |cuanto buza |hacia donde buza |(?:el )?(?:rumbo|buzamiento|rumbo y buzamiento) de )$WHICH")
                ?.let { m -> Args().also { a -> m.id(1)?.let { a.put("id", it) } } }
        },
    )

    /** Looked at with [BuildSkills], before the rules that lose the numbers. */
    fun find(raw: String, today: LocalDate): Pair<Skill, Args>? =
        Said(Words.normalize(raw), raw).let { said -> all.firstNotNullOfOrNull { s -> s.args(said, today)?.let { s to it } } }
}

/** Only what Brújula answered. */
internal object RockSpeech {
    private val names = mapOf("bedding" to Dos("un estrato", "a bed"), "foliation" to Dos("una foliación", "a foliation"), "joint" to Dos("una diaclasa", "a joint"), "fault" to Dos("una falla", "a fault"),
        "vein" to Dos("una veta", "a vein"), "contact" to Dos("un contacto", "a contact"), "lineation" to Dos("una lineación", "a lineation"))
    private val sides = listOf(Dos("norte", "north"), Dos("noreste", "northeast"), Dos("este", "east"), Dos("sureste", "southeast"), Dos("sur", "south"), Dos("suroeste", "southwest"), Dos("oeste", "west"), Dos("noroeste", "northwest"))

    fun say(tool: String, r: JSONObject): String? = when (tool) { "compass_rocks" -> list(r); "compass_rock" -> one(r); else -> null }

    private fun side(d: Double) = sides[((((d % 360) + 360) % 360 + 22.5) / 45).toInt() % 8].let { t(it.es, it.en) }
    private fun deg(d: Double) = num(d, 0)

    private fun list(r: JSONObject): String {
        val n = r.optInt("count"); val list = r.optJSONArray("rocks").items()
        val first = list.firstOrNull() ?: return t("No hay ninguna medida así guardada en Geología. Se toman en Brújula › Geología.", "There is no such measurement saved in Geology. They are taken in Brújula › Geology.")
        return (if (n == 1) t("Hay un registro. ", "There is one record. ") else t("Hay $n registros. El último: ", "There are $n records. The last one: ")) + what(first)
    }

    private fun one(r: JSONObject): String {
        val cut = r.number("apparent_dip")?.let { t(" En un corte a ${deg(r.optDouble("section"))} grados se ve buzar ${deg(it)}.", " On a cut at ${deg(r.optDouble("section"))} degrees it appears to dip ${deg(it)}.") }.orEmpty()
        val cross = r.number("angle_between")?.let { a ->
            t(" Forma ${deg(a)} grados con ${r.optString("with")}", " It makes ${deg(a)} degrees with ${r.optString("with")}") +
                (r.optJSONObject("intersection")?.let { t(" y se cruzan en una línea que baja ${deg(it.optDouble("plunge"))} grados hacia ${deg(it.optDouble("trend"))}.", " and they meet along a line that plunges ${deg(it.optDouble("plunge"))} degrees towards ${deg(it.optDouble("trend"))}.") }
                    ?: t(" y son paralelas.", " and they are parallel."))
        }.orEmpty()
        return what(r) + cut + cross
    }

    /** «G-004, una falla: rumbo 86, buza 30 grados hacia el sur.» */
    private fun what(r: JSONObject): String {
        val id = r.optString("id"); val head = names[r.optString("structure")]?.let { "$id, ${t(it.es, it.en)}" } ?: id
        if (r.optString("kind") == "photo") return r.optString("rock_name").ifBlank { null }?.let { t("$id, una foto de $it.", "$id, a photo of $it.") } ?: t("$id, una foto de roca sin nombre.", "$id, a photo of an unnamed rock.")
        val line = r.optJSONObject("line"); val strike = r.number("strike"); val dip = r.number("dip")
        val numbers = when {
            line != null -> t("baja ${deg(line.optDouble("plunge"))} grados hacia ${deg(line.optDouble("trend"))}", "it plunges ${deg(line.optDouble("plunge"))} degrees towards ${deg(line.optDouble("trend"))}")
            strike != null && dip != null -> t("rumbo ${deg(strike)}, buza ${deg(dip)} grados hacia el ${side(strike + 90)}", "strike ${deg(strike)}, dips ${deg(dip)} degrees to the ${side(strike + 90)}")
            dip != null -> t("buza ${deg(dip)} grados; se midió sin norte", "dips ${deg(dip)} degrees; it was measured without north")
            else -> return t("$head.", "$head.")
        }
        val north = if (r.optString("north") == "magnetic") t(", desde el norte magnético", ", from magnetic north") else ""
        val grade = if (r.optString("grade") == "poor") t(" Es una medida mala: conviene repetirla.", " It is a poor measurement: better repeat it.") else ""
        return "$head: $numbers$north.$grade"
    }
}
