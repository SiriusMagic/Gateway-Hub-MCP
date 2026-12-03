package com.zirakusa.gatewayhub.assistant.security

import android.content.Context
import java.io.File

/** One time Arka closed by itself: when, on which thread, and the error with where it happened. */
data class Crash(val at: Long, val thread: String, val error: String, val trace: List<String>) {
    /** What «Copiar» puts on the clipboard, to send to whoever fixes it. */
    fun report() = (listOf("Arka · $thread · $at", error) + trace).joinToString("\n")
}

/**
 * «Arka se ha detenido»: the last errors that closed Arka, kept in the phone (`files/crashes.txt`, out of backups) so they
 * can be found later in MCP › Puertos. Only the error's class, its message (cut short) and Arka's lines of the stack:
 * nothing the person said or typed is added. Rules pure; [install] and the file are Android's.
 */
object CrashLog {
    const val MAX = 5
    private const val LINES = 25
    private const val SEPARATOR = "\u001E"

    fun format(at: Long, thread: String, error: Throwable): String {
        val root = generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.last()
        val message = (error.message ?: "").take(200).replace('\n', ' ')
        val trace = (error.stackTrace.toList() + if (root !== error) root.stackTrace.toList() else emptyList())
            .map { "  at $it" }.take(LINES)
        val cause = if (root !== error) listOf("Causa: ${root.javaClass.name}: ${(root.message ?: "").take(200).replace('\n', ' ')}") else emptyList()
        return (listOf("$at", thread.take(60), "${error.javaClass.name}: $message") + cause + trace).joinToString("\n")
    }

    /** The saved errors, newest first; a damaged record is skipped. */
    fun parse(text: String?): List<Crash> = text.orEmpty().split(SEPARATOR).mapNotNull { block ->
        val lines = block.trim('\n').lines()
        val at = lines.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
        Crash(at, lines.getOrElse(1) { "?" }, lines.getOrElse(2) { "?" }, lines.drop(3))
    }.sortedByDescending { it.at }.take(MAX)

    /** [old] with [record] added, keeping only the last [MAX]. */
    fun append(old: String?, record: String): String =
        (old.orEmpty().split(SEPARATOR).filter { it.isNotBlank() } + record).takeLast(MAX).joinToString(SEPARATOR)

    private fun file(context: Context) = File(context.filesDir, "crashes.txt")

    /** Notes every error that would close Arka, then lets Android close it as usual. */
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Recorder) return
        Thread.setDefaultUncaughtExceptionHandler(Recorder(file(context.applicationContext), previous))
    }

    fun read(context: Context): List<Crash> = parse(runCatching { file(context).readText() }.getOrNull())

    fun clear(context: Context) { file(context).delete() }

    private class Recorder(private val file: File, private val previous: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            runCatching {
                val old = if (file.exists()) file.readText() else null
                file.writeText(append(old, format(System.currentTimeMillis(), thread.name, error)))
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
