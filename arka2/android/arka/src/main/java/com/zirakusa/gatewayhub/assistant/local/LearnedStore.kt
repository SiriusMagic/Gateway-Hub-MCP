package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import com.zirakusa.gatewayhub.assistant.IntentDataset
import com.zirakusa.gatewayhub.assistant.IntentRecovery
import com.zirakusa.gatewayhub.assistant.LearnedControls
import com.zirakusa.gatewayhub.assistant.LearnedControls.Saved
import com.zirakusa.gatewayhub.assistant.LearnedRules
import com.zirakusa.gatewayhub.assistant.RecoveredIntent
import com.zirakusa.gatewayhub.assistant.SaveOutcome
import java.io.File

/**
 * `learned_intents.lucia`, inside Arka: the same file 1.1.2 keeps there, so the phrases it learned go on working. Written
 * as «.part» and renamed, so a cut write never breaks the rules already there. What is in memory is what Arka matches
 * against, so a saved phrase works at once. Every read goes through [LearnedRules.read]. Used from Arka's own thread.
 */
internal class LearnedStore(context: Context, private val dataset: () -> IntentDataset = { IntentDataset.EMPTY },
    private val clock: () -> Long = System::currentTimeMillis) : LearnedControls {
    private val file = File(context.filesDir, LearnedRules.FILE)

    @Volatile override var learned = LearnedRules.read(runCatching { file.readText().takeIf { it.length <= LearnedRules.MAX_BYTES } }.getOrNull()).rules
        private set
    override val where: String? get() = null

    private fun save(done: (Saved) -> Unit = {}) {
        val ok = runCatching { File(file.parentFile, "${file.name}.part").apply { writeText(learned.toJson()) }.renameTo(file) }.getOrDefault(false)
        done(if (ok) Saved.PRIVATE else Saved.FAILED)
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

    /** «Refuerzo humano»: kept at once, without the strict validator (the person approved it). */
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
