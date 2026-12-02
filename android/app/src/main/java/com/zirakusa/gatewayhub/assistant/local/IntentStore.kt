package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.snapshotFlow
import com.zirakusa.gatewayhub.assistant.IntentMemory
import com.zirakusa.gatewayhub.assistant.LearnedIntents
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Learned intents on disk: always inside Arka (`files/lucia-intenciones.json`, the fallback) and, when the shared folder
 * is linked with write access, also as `lucia-intenciones.json` there, so Arka Prueba learns them too. Reading the folder
 * merges what the other app taught.
 */
internal class IntentStore(context: Context, private val folder: ModelFolderAccess, private val scope: CoroutineScope) : IntentMemory {
    private val document = SharedDocument(context.contentResolver, LearnedIntents.FILE, "application/json")
    private val internal = File(context.filesDir, LearnedIntents.FILE)
    private val lock = Mutex()
    @Volatile private var intents = LearnedIntents.fromJson(runCatching { internal.readText() }.getOrNull())

    init {
        scope.launch {
            snapshotFlow { folder.folder?.let { folder.uri } }.distinctUntilChanged().collect { tree ->
                if (tree != null) launch(Dispatchers.IO) { lock.withLock { readShared(tree) } }
            }
        }
    }

    override val where get() = folder.folder?.path?.takeIf { folder.linked && folder.writable }

    override fun recall(said: String) = intents.recall(said)

    override fun learn(said: String, orders: List<String>) {
        if (intents.learn(said, orders)) save()
    }

    override fun forget(said: String) {
        if (intents.forget(said)) save()
    }

    private fun save() {
        val json = intents.toJson()
        val tree = folder.uri.takeIf { folder.linked && folder.writable }
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                runCatching { internal.writeText(json) }
                if (tree != null) runCatching { writeShared(tree, json) }
            }
        }
    }

    private fun readShared(tree: Uri) {
        val shared = LearnedIntents.fromJson(document.read(tree, MAX_BYTES))
        if (shared.size == 0) return
        intents = LearnedIntents.fromJson(intents.toJson()).also { it.merge(shared) }
    }

    private fun writeShared(tree: Uri, json: String) { document.write(tree, json) }

    private companion object { const val MAX_BYTES = 512 * 1024 }
}
