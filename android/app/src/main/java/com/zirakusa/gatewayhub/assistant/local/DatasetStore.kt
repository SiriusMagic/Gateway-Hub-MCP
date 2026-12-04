package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.zirakusa.gatewayhub.assistant.ALL
import com.zirakusa.gatewayhub.assistant.DatasetAsk
import com.zirakusa.gatewayhub.assistant.DatasetControls
import com.zirakusa.gatewayhub.assistant.DatasetNote
import com.zirakusa.gatewayhub.assistant.DatasetNote.Reason
import com.zirakusa.gatewayhub.assistant.DatasetPhrase
import com.zirakusa.gatewayhub.assistant.DatasetProgress
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.LocalFallback
import com.zirakusa.gatewayhub.data.KeystoreSecret
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
internal class DatasetStore(private val context: Context, private val folder: ModelFolderAccess, private val scope: CoroutineScope,
    private val local: () -> LocalFallback? = { null }) : DatasetControls {
    private val internal = File(context.filesDir, IntentDataset.FILE)
    private val shared = SharedDocument(context.contentResolver, IntentDataset.FILE, "application/octet-stream")
    private val secret = KeystoreSecret(context, "deepseek")
    private val lock = Mutex()

    override var dataset by mutableStateOf(IntentDataset.EMPTY)
        private set
    override var expanding by mutableStateOf<String?>(null)
        private set
    /** The saved phrases are in memory (rules are checked against them). */
    var ready by mutableStateOf(false)
        private set
    override var note by mutableStateOf<DatasetNote?>(null)
        private set
    override var progress by mutableStateOf<DatasetProgress?>(null)
        private set
    private var widening: kotlinx.coroutines.Job? = null
    override var hasKey by mutableStateOf(secret.present)
        private set
    override val where get() = folder.folder?.path?.takeIf { folder.linked && folder.writable }

    init {
        scope.launch {
            val own = withContext(Dispatchers.IO) {
                IntentDataset.read(runCatching { internal.readText().takeIf { it.length <= IntentDataset.MAX_BYTES } }.getOrNull())
            }
            dataset = own.dataset.plus(dataset.phrases)
            ready = true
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

    override fun expand(group: String, asks: List<DatasetAsk>) = widen(group, asks)

    override fun expandAll(groups: List<Pair<String, List<DatasetAsk>>>) = widen(ALL, groups.flatMap { it.second }.distinctBy { it.intent })

    /**
     * Asks DeepSeek for more ways of saying [asks], in batches. When DeepSeek can't (no tokens or balance, busy, no
     * network, no key), the rest goes to the local model, smaller batches; the note says which and why. Every phrase,
     * from either, passes the dataset's validation before it is kept and saved.
     */
    private fun widen(label: String, asks: List<DatasetAsk>) {
        if (expanding != null || asks.isEmpty()) return
        expanding = label
        note = null
        progress = DatasetProgress(0, (asks.size + DeepSeek.BATCH - 1) / DeepSeek.BATCH)
        widening = scope.launch {
            var added = 0
            var dropped = 0
            var notice: Reason? = null
            var pending = asks
            fun count(result: Pair<Int, Int>) { added += result.first; dropped += result.second }
            try {
                val key = secret.load()
                if (key == null) { hasKey = false; notice = Reason.NO_KEY }
                else try {
                    for ((i, batch) in asks.chunked(DeepSeek.BATCH).withIndex()) {
                        progress = DatasetProgress(i, (asks.size + DeepSeek.BATCH - 1) / DeepSeek.BATCH)
                        // The socket ignores cancellation: the call runs apart, so «Cancelar» stops waiting at once.
                        val call = io.async { DeepSeek.variants(DeepSeek.send(key, DeepSeek.request(batch)), ids(batch)) }
                        val found = try { call.await() } finally { call.cancel() }
                        count(keep(batch, found))
                        pending = pending.drop(batch.size)
                    }
                } catch (e: DeepSeek.Failed) {
                    if (e.failure == DeepSeek.Failure.FORMAT) throw e
                    notice = reason(e.failure)
                }
                val why = notice
                if (why != null && pending.isNotEmpty()) {
                    val model = local()?.takeIf { it.name != null }
                    if (model == null) { note = DatasetNote.Failed(why, noLocal = true); return@launch }
                    val local = pending.chunked(LOCAL_BATCH)
                    for ((i, batch) in local.withIndex()) {
                        progress = DatasetProgress(i, local.size)
                        val (system, user) = DeepSeek.prompt(batch, es = 2, en = 1)
                        val found = try { DeepSeek.variantsIn(model.json(system, user), ids(batch)) }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
                        count(keep(batch, found))
                    }
                    note = DatasetNote.Added(added, dropped, model.name, why)
                } else note = DatasetNote.Added(added, dropped)
            } catch (e: kotlinx.coroutines.CancellationException) {
                note = DatasetNote.Cancelled(added)
                throw e
            } catch (e: DeepSeek.Failed) {
                note = DatasetNote.Failed(reason(e.failure))
            } finally {
                expanding = null
                progress = null
                widening = null
            }
        }
    }

    private fun ids(batch: List<DatasetAsk>) = batch.map { it.intent }.toSet()

    /** Keeps the valid phrases of [found] (not the canonical ones); how many were kept and dropped. */
    private fun keep(batch: List<DatasetAsk>, found: List<DatasetPhrase>): Pair<Int, Int> {
        val canonical = batch.map { IntentDataset.key(it.phrase) }.toSet()
        val candidates = found.filter { IntentDataset.key(it.text) !in canonical }
        val before = dataset.size
        dataset = dataset.plus(IntentDataset.of(candidates).dataset.phrases)
        val added = dataset.size - before
        if (added > 0) save()
        return added to (candidates.size - added)
    }

    private fun reason(f: DeepSeek.Failure) = when (f) {
        DeepSeek.Failure.KEY -> Reason.KEY
        DeepSeek.Failure.BALANCE -> Reason.BALANCE
        DeepSeek.Failure.BUSY -> Reason.BUSY
        DeepSeek.Failure.NETWORK -> Reason.NETWORK
        DeepSeek.Failure.FORMAT -> Reason.FORMAT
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

    /** The DeepSeek key, unsealed only for the call that needs it; never kept or logged. */
    fun apiKey(): String? = secret.load().also { if (it == null) hasKey = false }

    override fun remove(phrase: DatasetPhrase) {
        dataset = dataset.minus(phrase)
        save()
    }

    override fun removeAll(phrases: List<DatasetPhrase>) {
        if (phrases.isEmpty()) return
        dataset = phrases.fold(dataset) { d, p -> d.minus(p) }
        save()
    }

    override fun cancel() { widening?.cancel() }

    /** Where the DeepSeek calls run, apart from [scope], so cancelling never waits for a socket. */
    private val io = kotlinx.coroutines.CoroutineScope(Dispatchers.IO)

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

    private companion object {
        /** The local model writes less at a time (it is slower and its answers shorter). */
        const val LOCAL_BATCH = 2
    }
}
