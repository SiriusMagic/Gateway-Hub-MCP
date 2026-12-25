package com.zirakusa.gatewayhub.assistant.asr

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What the family asked Arka to write down (Grabadora's recordings, «Rellenado»): one [Job] per file, with where it
 * stopped ([doneMs]) and the segments already written, so a job cut short (the phone left the charger, Android stopped
 * the work) goes on from there. Pure list rules; [QueueFile] keeps it in Arka's private files.
 */
internal data class TranscribeJob(
    val id: String, val caller: String, val uri: String, val name: String = "",
    val doneMs: Long = 0, val segments: List<Transcript.Segment> = emptyList(), val attempts: Int = 0,
) {
    val key get() = "$caller/$id"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("caller", caller).put("uri", uri).put("name", name)
        .put("done_ms", doneMs).put("attempts", attempts)
        .put("segments", JSONArray(segments.map { JSONArray(listOf(it.startMs, it.endMs, it.text)) }))

    companion object {
        /** A new job, or null if any part is not what it should be: the same strict reading as from the file. */
        fun of(id: String, caller: String, uri: String, name: String): TranscribeJob? =
            fromJson(JSONObject().put("id", id).put("caller", caller).put("uri", uri.takeIf { it.length <= 2_000 }).put("name", name))

        fun fromJson(o: JSONObject): TranscribeJob? {
            val id = o.optString("id").takeIf { it.isNotBlank() && it.length <= 100 } ?: return null
            val caller = o.optString("caller").takeIf { PACKAGE.matches(it) } ?: return null
            val uri = o.optString("uri").takeIf { it.startsWith("content://") } ?: return null
            val segments = o.optJSONArray("segments")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.takeIf { it.length() == 3 }?.let {
                    Transcript.Segment(it.optLong(0), it.optLong(1), it.optString(2))
                } }
            }.orEmpty()
            return TranscribeJob(id, caller, uri, o.optString("name").take(120), o.optLong("done_ms").coerceAtLeast(0), segments,
                o.optInt("attempts"))
        }

        private val PACKAGE = Regex("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+")
    }
}

internal object TranscribeQueue {
    const val MAX = 50
    /** A job started this many times without finishing a block (a broken file) is given up and reported. */
    const val MAX_ATTEMPTS = 3

    /**
     * Adds a job, or keeps the one already waiting for the same file (asking twice does not write it twice). Full: it
     * stays as it is, and whoever asks is told no; pushing another out would leave its app waiting.
     */
    fun add(jobs: List<TranscribeJob>, job: TranscribeJob): List<TranscribeJob> =
        if (jobs.any { it.key == job.key } || jobs.size >= MAX) jobs else jobs + job

    /** A block finished: where it ends and what it said. */
    fun progressed(jobs: List<TranscribeJob>, key: String, doneMs: Long, segments: List<Transcript.Segment>) =
        jobs.map { if (it.key == key) it.copy(doneMs = doneMs, segments = segments, attempts = 0) else it }

    /** Counted before starting, so a file that takes Arka down with it is not tried for ever. */
    fun started(jobs: List<TranscribeJob>, key: String) = jobs.map { if (it.key == key) it.copy(attempts = it.attempts + 1) else it }

    fun remove(jobs: List<TranscribeJob>, key: String) = jobs.filterNot { it.key == key }

    fun toJson(jobs: List<TranscribeJob>) = JSONArray(jobs.map(TranscribeJob::toJson)).toString()

    fun fromJson(text: String?): List<TranscribeJob> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(TranscribeJob::fromJson) }
    }.getOrDefault(emptyList())
}

/** The queue on disk (thread-safe: the service, the background job and the provider all touch it). */
internal class QueueFile(private val file: File) {
    @Synchronized fun read() = TranscribeQueue.fromJson(runCatching { file.readText() }.getOrNull())
    @Synchronized fun change(update: (List<TranscribeJob>) -> List<TranscribeJob>): List<TranscribeJob> {
        val next = update(read())
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(TranscribeQueue.toJson(next))
        tmp.renameTo(file)
        return next
    }
}
