package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.assistant.MissReason
import com.zirakusa.gatewayhub.assistant.Missed
import com.zirakusa.gatewayhub.assistant.MissedIntents
import com.zirakusa.gatewayhub.assistant.MissedLog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * «No reconocidas» on disk: `files/lucia-no-reconocidas.json`, only inside Arka (out of backups, never in the shared
 * folder: what the person said stays on the phone). Written as «.part» and renamed, so a cut write never breaks it.
 */
internal class MissedStore(context: Context, private val scope: CoroutineScope, private val clock: () -> Long = System::currentTimeMillis) : MissedLog {
    private val file = File(context.filesDir, MissedIntents.FILE)
    private val lock = Mutex()
    private var log = MissedIntents()
    /** Until the file is read, nothing is written (it would replace the saved history). */
    private var loaded = false
    override var items by mutableStateOf(emptyList<Missed>())
        private set

    init {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { MissedIntents.fromJson(runCatching { file.readText().take(MAX_CHARS) }.getOrNull()) }
            // What was missed while the file loaded joins the saved history (newest on top).
            val early = log.items
            early.reversed().forEach { saved.add(it.said, it.at, it.reason) }
            log = saved
            loaded = true
            if (early.isNotEmpty()) changed() else items = log.items
        }
    }

    override fun add(said: String, reason: MissReason) {
        if (log.add(said, clock(), reason)) changed()
    }

    override fun remove(said: String) {
        if (log.remove(said)) changed()
    }

    private fun changed() {
        items = log.items
        if (!loaded) return
        val json = log.toJson()
        scope.launch(Dispatchers.IO) {
            lock.withLock { runCatching { File(file.parentFile, "${file.name}.part").apply { writeText(json) }.renameTo(file) } }
        }
    }

    private companion object { const val MAX_CHARS = 256 * 1024 }
}
