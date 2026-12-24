package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import com.zirakusa.gatewayhub.assistant.MissReason
import com.zirakusa.gatewayhub.assistant.MissedIntents
import com.zirakusa.gatewayhub.assistant.MissedLog
import java.io.File

/**
 * «No reconocidas» on disk: `files/lucia-no-reconocidas.json`, only inside Arka (out of backups: what the person said
 * stays on the phone). Written as «.part» and renamed, so a cut write never breaks it. Used from Arka's own thread.
 */
internal class MissedStore(context: Context, private val clock: () -> Long = System::currentTimeMillis) : MissedLog {
    private val file = File(context.filesDir, MissedIntents.FILE)
    private val log = MissedIntents.fromJson(runCatching { file.readText().take(MAX_CHARS) }.getOrNull())
    override val items get() = log.items

    override fun add(said: String, reason: MissReason) { if (log.add(said, clock(), reason)) save() }
    override fun remove(said: String) { if (log.remove(said)) save() }

    private fun save() { runCatching { File(file.parentFile, "${file.name}.part").apply { writeText(log.toJson()) }.renameTo(file) } }

    private companion object { const val MAX_CHARS = 256 * 1024 }
}
