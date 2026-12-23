package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.IntentRecovery
import com.zirakusa.gatewayhub.assistant.LearnedControls
import com.zirakusa.gatewayhub.assistant.LearnedControls.Saved
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.RecoveredIntent
import com.zirakusa.gatewayhub.assistant.SaveOutcome
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * `learned_intents.lucia` on disk: in «Descargas/model/» when the shared folder is linked and writable (Arka and Arka
 * Prueba share it; it outlives a reinstall) and always inside Arka as the fallback. Both are written as «.part» and then
 * renamed, so a cut write never breaks the rules already there. What is in memory is what Lucía matches against, so a
 * saved rule or category works at once, without restarting. Every read goes through [LearnedRules.read].
 */
internal class LearnedStore(context: Context, private val folder: ModelFolderAccess, private val scope: CoroutineScope,
    private val dataset: () -> IntentDataset, private val clock: () -> Long = System::currentTimeMillis) : LearnedControls {
    private val internal = File(context.filesDir, LearnedRules.FILE)
    private val shared = SharedDocument(context.contentResolver, LearnedRules.FILE, "application/octet-stream")
    private val lock = Mutex()

    override var learned by mutableStateOf(LearnedRules.EMPTY)
        private set
    override val where get() = folder.folder?.path?.takeIf { folder.linked && folder.writable }
    /** The saved rules are in memory: writing now cannot replace them. */
    var ready by mutableStateOf(false)
        private set

    init {
        scope.launch {
            val own = withContext(Dispatchers.IO) {
                LearnedRules.read(runCatching { internal.readText().takeIf { it.length <= LearnedRules.MAX_BYTES } }.getOrNull())
            }
            learned = own.rules.merge(learned)
            ready = true
            snapshotFlow { folder.folder?.let { folder.uri } }.distinctUntilChanged().collect { tree ->
                if (tree != null) launch { mergeShared(tree) }
            }
        }
    }

    /** What the other app (or a reinstall) left in the folder joins these; then both files hold the union. */
    private suspend fun mergeShared(tree: Uri) {
        val read = withContext(Dispatchers.IO) { LearnedRules.read(shared.read(tree, LearnedRules.MAX_BYTES)) }
        val joined = learned.merge(read.rules)
        if (joined != learned || joined != read.rules) { learned = joined; save() }
    }

    /** Writes both files; tells [done] where it ended up. */
    private fun save(done: (Saved) -> Unit = {}) {
        val json = learned.toJson()
        val tree = folder.uri.takeIf { folder.linked && folder.writable }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                lock.withLock {
                    val inside = runCatching { File(internal.parentFile, "${internal.name}.part").apply { writeText(json) }.renameTo(internal) }
                        .getOrDefault(false)
                    val outside = tree != null && shared.write(tree, json)
                    when { outside -> Saved.SHARED; inside -> Saved.PRIVATE; else -> Saved.FAILED }
                }
            }
            done(saved)
        }
    }

    private fun attempt(r: RecoveredIntent, lenient: Boolean = false) = learned.add(r.intentId, IntentRecovery.saidAsRule(r),
        IntentRecovery.variantsAsRule(r), r.language, clock(), dataset(), lenient = lenient)

    /** Whether [r] could be kept, without keeping it. */
    fun verify(r: RecoveredIntent): SaveOutcome.Refused? =
        (attempt(r) as? LearnedRules.Outcome.Refused)?.let { SaveOutcome.Refused(it.failure, it.detail) }

    /** «Guardar en reglas»: validated again and, only then, written. */
    fun keep(r: RecoveredIntent): SaveOutcome = keep(r, lenient = false)

    /** «Guardar» on the result's card: what passes is kept even when some variants fail. */
    fun keepValid(r: RecoveredIntent): SaveOutcome = keep(r, lenient = true)

    private fun keep(r: RecoveredIntent, lenient: Boolean): SaveOutcome = when (val outcome = attempt(r, lenient)) {
        is LearnedRules.Outcome.Refused -> SaveOutcome.Refused(outcome.failure, outcome.detail)
        is LearnedRules.Outcome.Added -> {
            if (outcome.kept > 0) { learned = outcome.rules; save() }
            SaveOutcome.Kept(outcome.kept, where)
        }
    }

    /** «Refuerzo humano»: kept at once, without the strict validator (the person approved it), in «Descargas/model/». */
    override fun keepHuman(intent: String, texts: List<String>): SaveOutcome = when (val outcome = learned.addHuman(intent, texts, clock())) {
        is LearnedRules.Outcome.Refused -> SaveOutcome.Refused(outcome.failure, outcome.detail)
        is LearnedRules.Outcome.Added -> {
            if (outcome.rules != learned) { learned = outcome.rules; save() }
            SaveOutcome.Kept(outcome.kept, where)
        }
    }

    override fun setCategory(intent: String, category: String?, done: (Saved) -> Unit) {
        val moved = learned.withCategory(intent, category, clock()) ?: return done(Saved.FAILED)
        learned = moved
        save(done)
    }

    override fun remove(intent: String, text: String) {
        val left = learned.minus(intent, text)
        if (left != learned) { learned = left; save() }
    }
}
