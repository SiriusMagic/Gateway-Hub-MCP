package com.zirakusa.gatewayhub.assistant

import com.zirakusa.gatewayhub.Dos
import com.zirakusa.gatewayhub.Idioma.t
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Stone Focus 0.2.0: the workout going on, the routines and the progress. Pausing, resuming and the next step can be said;
 * starting and ending are the person's, in the app. Every phrase names the workout, because a bare «pausa» is the music's. Pure.
 */
object FocusSkills {
    private const val T = "(?:(?:el |mi |este )?(?:entrenamiento|entreno)|(?:la |mi |esta )?rutina(?: de (?:ejercicios?|entrenamiento))?)"
    private val orders = listOf(
        Skills.r("(?:pausa|pausar|deten|para|pon en pausa|ponme en pausa) $T|pon(?:le)? pausa (?:a |al )$T") to "pause",
        Skills.r("(?:sigue|continua|reanuda|seguir|continuar|reanudar)(?: con)? $T|quita(?:le)? la pausa (?:a|al|del?) $T") to "resume",
        Skills.r("(?:ya )?(?:termine|hice|acabe) (?:la |mi |esta )?serie|serie (?:hecha|lista|terminada)|(?:pasa a )?(?:la )?siguiente serie|(?:salta|saltar|saltate|quita) (?:el|este) descanso|(?:pasa al |salta al |el )?siguiente (?:ejercicio|paso (?:del|de) $T)|(?:salta|saltar) (?:el|este) ejercicio") to "next",
    )
    private val now = Skills.r("como (?:va|voy (?:con|en)) $T|cuanto (?:me )?(?:falta|queda) (?:de|del|para (?:terminar|acabar)) (?:el )?(?:descanso|$T)|(?:en|por) que (?:serie|ronda|ejercicio) voy|que (?:serie|ejercicio) (?:me toca|toca|viene|sigue|estoy haciendo)(?: ahora)?")
    private val routines = Skills.r("(?:(?:que|cuales|cuantas) rutinas (?:tengo|hay)|(?:dime |leeme |cuales son |muestrame )?mis rutinas)(?: de (?:ejercicios?|entrenamiento)| guardadas| en (?:stone )?focus)?")
    private val week = Skills.r("(?:cuanto|cuantos dias|cuantas veces) (?:entrene|he entrenado|llevo entrenando|llevo entrenados)(?: (?:en |durante )?esta semana)?|(?:como va )?mi progreso (?:de(?:l)? (?:entrenamiento|entreno|gimnasio)|en (?:el )?(?:gimnasio|entrenamiento|focus))")
    private val last = Skills.r("(?:cual|como) fue mi ultimo (?:entrenamiento|entreno)|mi ultimo (?:entrenamiento|entreno)|cuando (?:entrene por ultima vez|fue (?:mi |la )ultim[oa] (?:entrenamiento|entreno|vez que entrene))")
    private val record = Skills.r("(?:cual es |dime )?mi (?:record|marca|mejor marca|maximo|peso maximo) (?:en|de|del) (?:el |la |los |las )?(.{2,40})")
    /** «Mi récord de pasos», «de velocidad»: not a gym exercise's. */
    private val others = Regex("\\b(?:pasos|velocidad|descarga|internet|ventas|gigas|juego)\\b")

    val all = listOf(
        Skill("focus_control", "focus", "Manejar el entrenamiento") { s, _ -> orders.firstOrNull { it.first.matches(s.t) }?.let { Args().put("action", it.second) } },
        Skill("focus_now", "focus", "Entrenamiento en curso") { s, _ -> Args().takeIf { now.matches(s.t) } },
        Skill("focus_routines", "focus", "Rutinas") { s, _ -> Args().takeIf { routines.matches(s.t) } },
        Skill("focus_progress", "focus", "Progreso del entrenamiento") { s, _ ->
            when {
                week.matches(s.t) -> Args().put("_ask", "week")
                last.matches(s.t) -> Args().put("_ask", "last")
                else -> record.matchEntire(s.t)?.groupValues?.get(1)?.trim()?.takeUnless(others::containsMatchIn)?.let { Args().put("_ask", "record").put("_name", it) }
            }
        },
    )
}

/** Only what Stone Focus answered. */
internal object FocusSpeech {
    fun say(tool: String, r: JSONObject, args: JSONObject, today: LocalDate): String? = when (tool) {
        "focus_control" -> control(r)
        "focus_now" -> now(r)
        "focus_routines" -> routines(r)
        "focus_progress" -> when (args.optString("_ask")) { "last" -> last(r, today); "record" -> record(r, args.optString("_name")); else -> week(r) }
        else -> null
    }

    private fun objects(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull(a::optJSONObject)
    private fun word(n: Int, one: Dos, many: Dos) = (if (n == 1) one else many).let { "$n ${t(it.es, it.en)}" }
    private fun sets(n: Int) = word(n, Dos("serie", "set"), Dos("series", "sets"))
    private fun days(n: Int) = word(n, Dos("día", "day"), Dos("días", "days"))
    private fun weight(v: Double, unit: String) = (Math.round(v * 10) / 10.0).let { if (it % 1.0 == 0.0) "${it.toLong()}" else "$it" } + " " + if (unit == "lb") t("libras", "pounds") else t("kilos", "kilos")
    private fun time(s: Int): String = when {
        s < 60 -> word(s, Dos("segundo", "second"), Dos("segundos", "seconds"))
        s % 60 == 0 || s >= 600 -> word(s / 60, Dos("minuto", "minute"), Dos("minutos", "minutes"))
        else -> word(s / 60, Dos("minuto", "minute"), Dos("minutos", "minutes")) + t(" y ", " and ") + time(s % 60)
    }
    private fun JSONObject.text(key: String) = if (isNull(key)) null else optString(key).ifBlank { null }

    private fun control(r: JSONObject): String = when {
        !r.optBoolean("training") -> t("Terminaste el entrenamiento.", "You finished the workout.")
        r.optString("action") == "pause" -> t("Entrenamiento en pausa.", "Workout paused.")
        r.optString("action") == "resume" -> t("Seguimos.", "Here we go again.")
        else -> now(r)
    }

    private fun now(r: JSONObject): String {
        if (!r.optBoolean("training")) return t("No hay ningún entrenamiento en marcha.", "There is no workout going on.")
        val exercise = r.text("exercise"); val left = r.optInt("seconds_left").takeIf { r.has("seconds_left") }?.let(::time)
        val set = if (r.optInt("of") > 0) (if (r.optString("kind") == "sets") t("serie ${r.optInt("number")} de ${r.optInt("of")}", "set ${r.optInt("number")} of ${r.optInt("of")}")
            else t("ronda ${r.optInt("number")} de ${r.optInt("of")}", "round ${r.optInt("number")} of ${r.optInt("of")}")) else null
        val what = listOfNotNull(exercise, set).joinToString(", ")
        val phrase = when (r.optString("phase")) {
            "rest" -> t("Descanso, quedan $left.", "Rest, $left left.") + if (what.isEmpty()) "" else t(" Sigue: $what.", " Next: $what.")
            "prepare" -> t("Prepárate, empieza en $left.", "Get ready, it starts in $left.")
            else -> listOfNotNull(what.ifEmpty { r.text("routine") }, left?.let { t("quedan $it", "$it left") }).joinToString(", ") + "."
        }
        return (if (r.optBoolean("paused")) t("Está en pausa. ", "It is paused. ") else "") + phrase
    }

    private fun routines(r: JSONObject): String {
        val all = objects(r.optJSONArray("routines"))
        if (all.isEmpty()) return t("No tienes rutinas guardadas en Stone Focus.", "You have no routines saved in Stone Focus.")
        return word(all.size, Dos("rutina", "routine"), Dos("rutinas", "routines")) + ": " + all.take(8).joinToString("; ") { o ->
            "${o.optString("name")}, " + if (o.optString("kind") == "time") time(o.optInt("seconds")) else sets(o.optInt("sets")) } + if (all.size > 8) t(" y más.", " and more.") else "."
    }

    private fun week(r: JSONObject): String {
        val w = r.optJSONObject("this_week"); val d = w?.optInt("days") ?: 0
        if (w == null || d == 0) return t("Esta semana todavía no has entrenado.", "You haven’t trained yet this week.")
        val total = w.optDouble("total_weight", 0.0)
        return t("Esta semana entrenaste ${days(d)}: ${sets(w.optInt("sets"))}", "This week you trained ${days(d)}: ${sets(w.optInt("sets"))}") + if (total > 0) t(" y ${weight(total, r.optString("unit"))} en total.", " and ${weight(total, r.optString("unit"))} in total.") else "."
    }

    private fun last(r: JSONObject, today: LocalDate): String {
        val w = objects(r.optJSONArray("last_workouts")).firstOrNull() ?: return t("Todavía no hay entrenamientos guardados.", "There are no saved workouts yet.")
        val ago = runCatching { today.toEpochDay() - LocalDate.parse(w.optString("day")).toEpochDay() }.getOrNull()
        val at = when { ago == null || ago < 0 -> w.optString("day"); ago == 0L -> t("hoy", "today"); ago == 1L -> t("ayer", "yesterday"); else -> t("hace ${days(ago.toInt())}", "${days(ago.toInt())} ago") }
        return t("El último fue ${w.optString("name")}, $at: ${time(w.optInt("seconds"))} y ${sets(w.optInt("sets"))}.", "The last one was ${w.optString("name")}, $at: ${time(w.optInt("seconds"))} and ${sets(w.optInt("sets"))}.")
    }

    private fun record(r: JSONObject, name: String): String {
        val key = Words.normalize(name)
        val all = objects(r.optJSONArray("records"))
        val o = all.firstOrNull { Words.normalize(it.optString("exercise")) == key } ?: all.firstOrNull { it.optString("exercise").let(Words::normalize).contains(key) }
            ?: return t("No tengo ninguna marca de $name en Stone Focus.", "There is no record of $name in Stone Focus.")
        val e = o.optString("exercise")
        return when (o.optString("metric")) {
            "estimated_max" -> weight(o.optDouble("best"), r.optString("unit")).let { t("$e: tu máximo estimado es $it. Es un cálculo, no una prueba.", "$e: your estimated max is $it. It is worked out, not tested.") }
            "seconds" -> t("$e: tu mejor marca es ${time(o.optInt("best"))}.", "$e: your best is ${time(o.optInt("best"))}.")
            else -> t("$e: tu mejor marca es de ${o.optInt("best")} repeticiones.", "$e: your best is ${o.optInt("best")} reps.")
        }
    }
}
