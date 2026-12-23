package com.zirakusa.gatewayhub.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.data.InternetExit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The downloaded local model, used when «Salida a internet» can't answer (off, no balance, busy, no network). It writes
 * only a JSON object (a grammar), which then goes through exactly the same checks.
 */
internal interface LocalFallback {
    /** The model that would answer (the chosen one, else one in «Descargas/model/»), or null when there is none. */
    val name: String?
    suspend fun json(system: String, user: String): String
}

/** The chat's and RS's handle on «Regenerar con tu IA» / «Enviar a tu IA» and «Guardar en reglas» (a fake in screenshots). */
internal interface RecoveryControls {
    /** «Salida a internet» is on and set up. */
    val exitOn: Boolean
    /** «Analizar todo con tu IA» is running. */
    val analyzing: Boolean
    /** The last phrase saved in the rules (it has left «No reconocidas»), for a confirmation there. */
    val lastSaved: Recovery.Saved?
    /** The last result for [said] (accents, case and punctuation aside), or null when never asked. */
    fun of(said: String): Recovery?
    fun recover(said: List<String>)
    /** «Guardar en reglas»: a found intent goes to `learned_intents.lucia`, validated again. */
    fun save(said: String)
    /** «Guardar» on the result's card: the intent with the variants that pass, even when some failed ([savable]). */
    fun saveValid(said: String) = save(said)
    /**
     * «Refuerzo humano»: the person approved the proposal or chose the tool ([intent]) for [said]. Kept as a verified rule
     * with [variants] (the chips they confirmed), [said] and its normalized form; the card leaves «No reconocidas».
     */
    fun approve(said: String, intent: String, variants: List<String> = emptyList()) {}
}

/** The proposal on a card that the person can approve with a tap: an intent was found, even if the strict rules refused it. */
internal fun proposal(r: Recovery?): RecoveredIntent? = when (r) {
    is Recovery.Found -> r.intent
    is Recovery.Failed -> r.intent
    else -> null
}

/** Whether «Guardar» can keep something of [r]: an intent was found, and what failed (if anything) was only some phrases. */
internal fun savable(r: Recovery?): Boolean = when (r) {
    is Recovery.Found -> true
    is Recovery.Failed -> r.intent != null && r.failure in setOf(RecoveryFailure.COLLISION, RecoveryFailure.VARIANTS, RecoveryFailure.REJECTED,
        RecoveryFailure.LOW_CONFIDENCE)
    else -> false
}

/** What saving a found intent did: how many variants were kept and where, or why nothing was. */
internal sealed interface SaveOutcome {
    data class Kept(val added: Int, val where: String?) : SaveOutcome
    data class Refused(val failure: RecoveryFailure, val detail: String? = null) : SaveOutcome
}

/**
 * Asks the exit's model about each phrase Lucía did not understand (one request per phrase) and keeps each answer by
 * phrase. When the exit is off or fails for want of balance, network or key, the local model answers instead and a notice says why;
 * without a local model the notice offers one. A found intent is checked against the rules at once ([verify]: no
 * collision, every variant valid), so «Guardar en reglas» only shows when it can be kept; [keep] checks again and writes.
 */
internal class RecoveryStore(
    private val exitReady: () -> Boolean,
    private val verify: (RecoveredIntent) -> SaveOutcome.Refused?,
    private val keep: (RecoveredIntent) -> SaveOutcome,
    private val missed: () -> MissedLog?,
    private val scope: CoroutineScope,
    private val local: () -> LocalFallback? = { null },
    private val keepValid: (RecoveredIntent) -> SaveOutcome = keep,
    /** A verified rule from human feedback ([LearnedControls.keepHuman]). */
    private val keepHuman: (String, List<String>) -> SaveOutcome = { _, _ -> SaveOutcome.Refused(RecoveryFailure.STORAGE) },
    /** Written down in the IPC analytics once a rule is learned that way (the intent only, never the phrase). */
    private val reinforced: (String) -> Unit = {},
    private val send: (String) -> String = { throw InternetExit.Failed(InternetExit.Failure.OFF) },
    private val io: CoroutineContext = Dispatchers.IO,
) : RecoveryControls {
    private val results = mutableStateMapOf<String, Recovery>()
    override val exitOn get() = exitReady()
    override var analyzing by mutableStateOf(false)
        private set
    override var lastSaved by mutableStateOf<Recovery.Saved?>(null)
        private set

    override fun of(said: String) = results[IntentDataset.key(said)]

    override fun recover(said: List<String>) {
        val asks = said.map(String::trim).filter { IntentDataset.key(it).isNotBlank() && of(it) !is Recovery.Working }
            .distinctBy(IntentDataset::key)
        if (asks.isEmpty()) return
        asks.forEach { results[IntentDataset.key(it)] = Recovery.Working }
        analyzing = asks.size > 1
        scope.launch {
            try {
                for (s in asks) results[IntentDataset.key(s)] = checked(ask(s))
            } finally {
                analyzing = false
                // Whatever was still waiting (a cancelled scope) is never left spinning.
                asks.filter { of(it) is Recovery.Working }.forEach { results[IntentDataset.key(it)] = Recovery.Failed(RecoveryFailure.NETWORK) }
            }
        }
    }

    /** The exit first; on a failure that isn't its answer's shape, the local model. */
    private suspend fun ask(said: String): Recovery {
        val failure = if (!exitReady()) RecoveryFailure.OFF else try {
            return withContext(io) { IntentRecovery.parse(send(IntentRecovery.request(said)), said) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InternetExit.Failed) {
            failure(e.failure)
        } catch (_: Exception) {
            RecoveryFailure.NETWORK
        }
        if (failure == RecoveryFailure.FORMAT) return Recovery.Failed(failure)
        val model = local()?.takeIf { it.name != null } ?: return Recovery.Failed(failure, noLocal = true)
        val by = Classifier(model.name, failure)
        return try {
            IntentRecovery.check(model.json(IntentRecovery.system(), IntentRecovery.user(said)), said, by)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Recovery.Failed(failure, noLocal = true)
        }
    }

    /** A found intent that the rules would refuse is shown as refused, with the variant at fault. */
    private fun checked(r: Recovery): Recovery {
        val found = (r as? Recovery.Found)?.intent ?: return r
        val refused = verify(found) ?: return r
        return Recovery.Failed(refused.failure, found, found.reason.ifBlank { null }, refused.detail, found.by.notice)
    }

    /**
     * A rule «Rellenado» found while charging ([content]: the classifier's JSON): checked again now and, when the rules
     * take it, saved at once; otherwise it waits in «No reconocidas» like any other answer.
     */
    fun adopt(said: String, content: String, model: String?) {
        val r = checked(IntentRecovery.check(content, said, Classifier(model)))
        results[IntentDataset.key(said)] = r
        if (r is Recovery.Found) save(said)
    }

    override fun save(said: String) {
        val found = (results[IntentDataset.key(said)] as? Recovery.Found)?.intent ?: return
        store(said, found, keep(found))
    }

    override fun saveValid(said: String) {
        val r = results[IntentDataset.key(said)]
        if (!savable(r)) return
        val found = (r as? Recovery.Found)?.intent ?: (r as Recovery.Failed).intent!!
        store(said, found, keepValid(found))
    }

    override fun approve(said: String, intent: String, variants: List<String>) {
        val asked = proposal(results[IntentDataset.key(said)])?.takeIf { it.intentId == intent }
        // A name or message template («llama a {contacto}») keeps the rules' own checks.
        if (asked != null && DatasetIntents.template(intent)?.let(Templates::has) == true) return saveValid(said)
        val texts = listOf(said, HumanRules.tidy(said)) + variants
        val found = (asked ?: RecoveredIntent(said, intent, IntentRecovery.appOf(intent), DatasetIntents.template(intent).orEmpty(),
            emptyList(), 1.0)).copy(variants = variants)
        when (val outcome = keepHuman(intent, texts)) {
            is SaveOutcome.Kept -> {
                missed()?.remove(said)
                results[IntentDataset.key(said)] = Recovery.Saved(found, outcome.added, outcome.where, human = true).also { lastSaved = it }
                reinforced(intent)
            }
            is SaveOutcome.Refused -> results[IntentDataset.key(said)] =
                Recovery.Failed(outcome.failure, found, found.reason.ifBlank { null }, outcome.detail, found.by.notice)
        }
    }

    private fun store(said: String, found: RecoveredIntent, outcome: SaveOutcome) {
        results[IntentDataset.key(said)] = when (outcome) {
            is SaveOutcome.Kept -> {
                missed()?.remove(said)
                Recovery.Saved(found, outcome.added, outcome.where).also { lastSaved = it }
            }
            is SaveOutcome.Refused -> Recovery.Failed(outcome.failure, found, found.reason.ifBlank { null }, outcome.detail, found.by.notice)
        }
    }

    private fun failure(f: InternetExit.Failure) = when (f) {
        InternetExit.Failure.OFF -> RecoveryFailure.OFF
        InternetExit.Failure.KEY -> RecoveryFailure.KEY
        InternetExit.Failure.BALANCE -> RecoveryFailure.BALANCE
        InternetExit.Failure.BUSY -> RecoveryFailure.BUSY
        InternetExit.Failure.NETWORK -> RecoveryFailure.NETWORK
        InternetExit.Failure.FORMAT -> RecoveryFailure.FORMAT
    }
}
