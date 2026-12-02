package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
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
    private val resolver = context.contentResolver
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
        val document = find(tree) ?: return
        val text = runCatching { resolver.openInputStream(document)?.use { it.reader().readText().take(MAX_BYTES) } }.getOrNull()
        val shared = LearnedIntents.fromJson(text)
        if (shared.size == 0) return
        intents = LearnedIntents.fromJson(intents.toJson()).also { it.merge(shared) }
    }

    private fun writeShared(tree: Uri, json: String) {
        val document = find(tree) ?: DocumentsContract.createDocument(resolver,
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), "application/json",
            LearnedIntents.FILE) ?: return
        resolver.openOutputStream(document, "wt")?.use { it.write(json.toByteArray()) }
    }

    private fun find(tree: Uri): Uri? {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return runCatching {
            resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), columns, null, null, null)?.use { c ->
                while (c.moveToNext()) if (c.getString(1) == LearnedIntents.FILE) return@use DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                null
            }
        }.getOrNull()
    }

    private companion object { const val MAX_BYTES = 512 * 1024 }
}
