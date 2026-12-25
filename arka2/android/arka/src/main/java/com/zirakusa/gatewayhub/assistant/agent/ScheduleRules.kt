package com.zirakusa.gatewayhub.assistant.agent

import com.zirakusa.gatewayhub.Idioma.t
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject

/**
 * A prompt the person wants asked at a set time («cada lunes a las 8: resume las noticias que te pego»). [days] empty
 * means once (on [date], or the next time [hour]:[minute] comes). The answer arrives as a notification; the task never
 * gets tools, so it can't change anything outside the chat.
 */
data class ScheduledTask(
    val id: Long, val title: String, val prompt: String, val hour: Int, val minute: Int,
    val days: Set<DayOfWeek> = emptySet(), val date: LocalDate? = null, val on: Boolean = true,
    val lastRun: Long = 0, val lastAnswer: String = "", val created: Long = 0,
)

/** «Tareas programadas»: validation, the next time a task is due, and storage. Pure. */
object ScheduleRules {
    const val MAX_TASKS = 20
    const val MAX_TITLE = 60
    const val MAX_PROMPT = 2000
    const val MAX_ANSWER = 4000

    enum class Problem { TITLE, PROMPT, TIME, PAST, FULL }

    fun problems(task: ScheduledTask, now: ZonedDateTime, count: Int = 0): List<Problem> = buildList {
        if (task.title.isBlank() || task.title.length > MAX_TITLE) add(Problem.TITLE)
        if (task.prompt.isBlank() || task.prompt.length > MAX_PROMPT) add(Problem.PROMPT)
        if (task.hour !in 0..23 || task.minute !in 0..59) add(Problem.TIME)
        else if (task.days.isEmpty() && task.date != null && task.date.atTime(task.hour, task.minute).atZone(now.zone) <= now) add(Problem.PAST)
        if (count >= MAX_TASKS) add(Problem.FULL)
    }

    /**
     * When [task] is next due after [now] (epoch millis), or null when it is off or a one-time task that already ran.
     * Daylight-saving gaps move the time forward, as [ZonedDateTime.of] does.
     */
    fun next(task: ScheduledTask, now: ZonedDateTime): Long? {
        if (!task.on || task.hour !in 0..23 || task.minute !in 0..59) return null
        val time = LocalTime.of(task.hour, task.minute)
        if (task.days.isEmpty()) {
            if (task.lastRun > 0) return null
            val at = task.date?.let { ZonedDateTime.of(it, time, now.zone) }
                ?: ZonedDateTime.of(now.toLocalDate(), time, now.zone).let { if (it <= now) it.plusDays(1) else it }
            return if (at <= now) null else at.toInstant().toEpochMilli()
        }
        for (plus in 0L..7L) {
            val day = now.toLocalDate().plusDays(plus)
            if (day.dayOfWeek !in task.days) continue
            val at = ZonedDateTime.of(day, time, now.zone)
            if (at > now) return at.toInstant().toEpochMilli()
        }
        return null
    }

    /** The soonest due task (id, millis) among [tasks]. */
    fun soonest(tasks: List<ScheduledTask>, now: ZonedDateTime): Pair<Long, Long>? =
        tasks.mapNotNull { t -> next(t, now)?.let { t.id to it } }.minByOrNull { it.second }

    /** A one-time task without a date gets the next day its time comes (so it is due once, not again tomorrow). */
    fun pinned(task: ScheduledTask, now: ZonedDateTime): ScheduledTask {
        if (task.days.isNotEmpty() || task.date != null || task.hour !in 0..23 || task.minute !in 0..59) return task
        val today = ZonedDateTime.of(now.toLocalDate(), LocalTime.of(task.hour, task.minute), now.zone)
        return task.copy(date = if (today <= now) now.toLocalDate().plusDays(1) else now.toLocalDate())
    }

    /**
     * The tasks whose time has come at [now] and that have not run since (nor since they were made): an alarm may come
     * late, never early, and a late one still runs each task once.
     */
    fun due(tasks: List<ScheduledTask>, now: ZonedDateTime): List<ScheduledTask> = tasks.filter { t ->
        if (!t.on || t.hour !in 0..23 || t.minute !in 0..59) return@filter false
        if (t.days.isEmpty()) {
            val date = t.date ?: return@filter false
            return@filter t.lastRun == 0L && ZonedDateTime.of(date, LocalTime.of(t.hour, t.minute), now.zone) <= now
        }
        val since = ZonedDateTime.ofInstant(Instant.ofEpochMilli(maxOf(t.lastRun, t.created)), now.zone)
        val at = next(t, since) ?: return@filter false
        at <= now.toInstant().toEpochMilli()
    }

    /** About how many times a month [task] runs (each run is one paid question to the person's API). */
    fun runsPerMonth(task: ScheduledTask): Int =
        if (task.days.isEmpty()) 1 else Math.round(task.days.size * 30.44 / 7).toInt()

    /** What the model is asked: the person's prompt, with the date so «hoy» means something. */
    fun question(task: ScheduledTask, now: ZonedDateTime) =
        "%02d:%02d".format(task.hour, task.minute).let { hora ->
            t("Tarea programada «${task.title}» (${now.toLocalDate()} $hora). Responde en texto; no tienes herramientas: no digas que enviaste, archivaste, llamaste o cambiaste algo.",
                "Scheduled task “${task.title}” (${now.toLocalDate()} $hora). Answer in text; you have no tools: don’t say you sent, archived, called or changed anything.")
        } + "\n\n${task.prompt}"

    fun toJson(tasks: List<ScheduledTask>): String = JSONObject().put("version", 1).put("tasks", JSONArray(tasks.take(MAX_TASKS).map {
        JSONObject().put("id", it.id).put("title", it.title).put("prompt", it.prompt).put("hour", it.hour).put("minute", it.minute)
            .put("days", JSONArray(it.days.map { d -> d.value }.sorted())).put("date", it.date?.toString() ?: "")
            .put("on", it.on).put("lastRun", it.lastRun).put("lastAnswer", it.lastAnswer.take(MAX_ANSWER)).put("created", it.created)
    })).toString()

    fun fromJson(text: String?): List<ScheduledTask> = runCatching {
        val a = JSONObject(text ?: return emptyList()).optJSONArray("tasks") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                val d = o.optJSONArray("days") ?: JSONArray()
                ScheduledTask(o.getLong("id"), o.getString("title").take(MAX_TITLE), o.getString("prompt").take(MAX_PROMPT),
                    o.getInt("hour"), o.getInt("minute"),
                    (0 until d.length()).mapNotNull { j -> d.optInt(j).takeIf { it in 1..7 }?.let(DayOfWeek::of) }.toSet(),
                    o.optString("date").takeIf { it.isNotEmpty() }?.let(LocalDate::parse), o.optBoolean("on", true),
                    o.optLong("lastRun"), o.optString("lastAnswer").take(MAX_ANSWER), o.optLong("created"))
                    .takeIf { it.hour in 0..23 && it.minute in 0..59 && it.title.isNotBlank() && it.prompt.isNotBlank() }
            }.getOrNull()
        }.distinctBy { it.id }.take(MAX_TASKS)
    }.getOrDefault(emptyList())
}
