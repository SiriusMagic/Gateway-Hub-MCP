package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.DatasetControls
import com.zirakusa.gatewayhub.assistant.DatasetNote
import com.zirakusa.gatewayhub.assistant.DatasetNote.Reason
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.data.KeystoreSecret
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Lucía's dataset on disk: `intents_dataset.lucia` inside Arka (the fallback) and, with the shared folder linked and
 * writable, also in «Descargas/model/», so Arka and Arka Prueba share it and it outlives a reinstall. Every read (Arka's
 * own file, the shared one, an imported one) goes through [IntentDataset.read]'s strict validation. «Ampliar con IA»
 * asks DeepSeek, with the key sealed in the Keystore, and keeps only the phrases that pass the same validation.
 */
internal class DatasetStore(private val context: Context, private val folder: ModelFolderAccess, private val scope: CoroutineScope) : DatasetControls {
    private val internal = File(context.filesDir, IntentDataset.FILE)
    private val shared = SharedDocument(context.contentResolver, IntentDataset.FILE, "application/octet-stream")
    private val secret = KeystoreSecret(context, "deepseek")
    private val lock = Mutex()

    override var dataset by mutableStateOf(IntentDataset.EMPTY)
        private set
    override var expanding by mutableStateOf<String?>(null)
        private set
    override var note by mutableStateOf<DatasetNote?>(null)
        private set
    override var hasKey by mutableStateOf(secret.present)
        private set
    override val where get() = folder.folder?.path?.takeIf { folder.linked && folder.writable }

    init {
        scope.launch {
            val own = withContext(Dispatchers.IO) {
                IntentDataset.read(runCatching { internal.readText().takeIf { it.length <= IntentDataset.MAX_BYTES } }.getOrNull())
            }
            dataset = own.dataset.plus(dataset.phrases)
            snapshotFlow { folder.folder?.let { folder.uri } }.distinctUntilChanged().collect { tree ->
                if (tree != null) launch { mergeShared(tree) }
            }
        }
    }

    /** What the other app (or a reinstall) left in the shared folder joins this one; then both files hold the union. */
    private suspend fun mergeShared(tree: Uri) {
        val read = withContext(Dispatchers.IO) { IntentDataset.read(shared.read(tree, IntentDataset.MAX_BYTES)) }
        val before = dataset
        dataset = dataset.plus(read.dataset.phrases)
        if (dataset !== before || read.dataset.size < dataset.size) save()
    }

    private fun save() {
        val json = dataset.toJson()
        val tree = folder.uri.takeIf { folder.linked && folder.writable }
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                val inside = runCatching { File(internal.parentFile, "${internal.name}.part").apply { writeText(json) }.renameTo(internal) }
                    .getOrDefault(false)
                val outside = tree == null || shared.write(tree, json)
                if (!inside || !outside) note = DatasetNote.Failed(Reason.STORAGE)
            }
        }
    }

    override fun expand(group: String, asks: List<DatasetAsk>) {
        if (expanding != null || asks.isEmpty()) return
        val key = secret.load()
        if (key == null) { hasKey = false; note = DatasetNote.Failed(Reason.NO_KEY); return }
        expanding = group
        note = null
        scope.launch {
            var added = 0
            var dropped = 0
            try {
                for (batch in asks.chunked(DeepSeek.BATCH)) {
                    val found = withContext(Dispatchers.IO) {
                        val answer = DeepSeek.send(key, DeepSeek.request(batch))
                        val canonical = batch.map { IntentDataset.key(it.phrase) }.toSet()
                        val candidates = DeepSeek.variants(answer, batch.map { it.intent }.toSet())
                            .filter { IntentDataset.key(it.text) !in canonical }
                        candidates to IntentDataset.of(candidates).dataset
                    }
                    val before = dataset.size
                    dataset = dataset.plus(found.second.phrases)
                    added += dataset.size - before
                    dropped += found.first.size - (dataset.size - before)
                    if (dataset.size != before) save()
                }
                note = DatasetNote.Added(added, dropped)
            } catch (e: DeepSeek.Failed) {
                note = DatasetNote.Failed(when (e.failure) {
                    DeepSeek.Failure.KEY -> Reason.KEY
                    DeepSeek.Failure.BALANCE -> Reason.BALANCE
                    DeepSeek.Failure.BUSY -> Reason.BUSY
                    DeepSeek.Failure.NETWORK -> Reason.NETWORK
                    DeepSeek.Failure.FORMAT -> Reason.FORMAT
                })
            } finally {
                expanding = null
            }
        }
    }

    override fun import(uri: Uri) {
        if (uri.scheme != "content") return
        scope.launch {
            val read = withContext(Dispatchers.IO) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { s ->
                        val bytes = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (bytes.size() <= IntentDataset.MAX_BYTES) { val n = s.read(buffer); if (n < 0) break; bytes.write(buffer, 0, n) }
                        bytes.toString(Charsets.UTF_8.name())
                    }
                }.getOrNull()
                IntentDataset.read(text)
            }
            if (!read.ok) { note = DatasetNote.Failed(Reason.NOT_A_DATASET); return@launch }
            val before = dataset.size
            dataset = dataset.plus(read.dataset.phrases)
            val added = dataset.size - before
            note = DatasetNote.Imported(added, read.dropped + read.dataset.size - added)
            if (added > 0) save()
        }
    }

    /**
     * «Guardar en reglas»: [phrases] (a DeepSeek result) pass the dataset's validation; the ones that do are kept and
     * saved in «Descargas/model/» (and inside Arka). How many valid phrases the dataset now holds (new or already there).
     */
    fun learn(phrases: List<DatasetPhrase>): Int {
        val good = IntentDataset.of(phrases).dataset.phrases
        val before = dataset
        dataset = dataset.plus(good)
        if (dataset !== before) save()
        val held = dataset.phrases.map { IntentDataset.key(it.text) to it.intent }.toSet()
        return good.count { (IntentDataset.key(it.text) to it.intent) in held }
    }

    /** The DeepSeek key, unsealed only for the call that needs it; never kept or logged. */
    fun apiKey(): String? = secret.load().also { if (it == null) hasKey = false }

    override fun remove(phrase: DatasetPhrase) {
        dataset = dataset.minus(phrase)
        save()
    }

    /** Only something shaped like an API key is kept (no spaces, printable, a sensible length). */
    override fun saveKey(key: String): Boolean {
        val k = key.trim()
        if (k.length !in 16..200 || k.any { it.code !in 33..126 }) return false
        val saved = secret.save(k)
        hasKey = saved && secret.present
        if (saved) note = null
        return saved
    }

    override fun forgetKey() {
        secret.clear()
        hasKey = false
    }
}
