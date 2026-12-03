package com.zirakusa.gatewayhub.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The chat's and RS's handle on «Regenerar con DeepSeek» / «Enviar a DeepSeek» and «Guardar en reglas» (a fake in screenshots). */
internal interface RecoveryControls {
    val hasKey: Boolean
    /** «Analizar todo con DeepSeek» is running. */
    val analyzing: Boolean
    /** The last phrase saved in the rules (it has left «No reconocidas»), for a confirmation there. */
    val lastSaved: Recovery.Saved?
    /** The last result for [said] (accents, case and punctuation aside), or null when never asked. */
    fun of(said: String): Recovery?
    fun recover(said: List<String>)
    /** «Guardar en reglas»: a found intent goes to the dataset, validated again. */
    fun save(said: String)
}

/**
 * Asks DeepSeek about phrases Lucía did not understand and keeps each answer by phrase. Only an allowed intent that passed
 * [IntentRecovery.parse] can be saved, and then only the phrases that pass the dataset's validation ([learn], which writes
 * «Descargas/model/intents_dataset.lucia»). A saved phrase leaves «No reconocidas». Without a key, or when DeepSeek fails
 * or answers nothing valid, the phrase gets a clear notice and the history stays as it was.
 */
internal class RecoveryStore(
    private val key: () -> String?,
    private val keyPresent: () -> Boolean,
    private val learn: (List<DatasetPhrase>) -> Int,
    private val where: () -> String?,
    private val missed: () -> MissedLog?,
    private val scope: CoroutineScope,
    private val send: (String, String) -> String = DeepSeek::send,
    private val io: CoroutineContext = Dispatchers.IO,
) : RecoveryControls {
    private val results = mutableStateMapOf<String, Recovery>()
    override val hasKey get() = keyPresent()
    override var analyzing by mutableStateOf(false)
        private set
    override var lastSaved by mutableStateOf<Recovery.Saved?>(null)
        private set

    override fun of(said: String) = results[IntentDataset.key(said)]

    override fun recover(said: List<String>) {
        val asks = said.map(String::trim).filter { IntentDataset.key(it).isNotBlank() && of(it) !is Recovery.Working }
            .distinctBy(IntentDataset::key)
        if (asks.isEmpty()) return
        val apiKey = key()
        if (apiKey == null) {
            asks.forEach { results[IntentDataset.key(it)] = Recovery.Failed(RecoveryFailure.NO_KEY) }
            return
        }
        asks.forEach { results[IntentDataset.key(it)] = Recovery.Working }
        analyzing = asks.size > 1
        scope.launch {
            try {
                for (batch in asks.chunked(IntentRecovery.BATCH)) {
                    val found = ask(apiKey, batch)
                    batch.zip(found).forEach { (s, r) -> results[IntentDataset.key(s)] = r }
                }
            } finally {
                analyzing = false
                // Whatever was still waiting (a cancelled scope) is never left spinning.
                asks.filter { of(it) is Recovery.Working }.forEach { results[IntentDataset.key(it)] = Recovery.Failed(RecoveryFailure.NETWORK) }
            }
        }
    }

    private suspend fun ask(apiKey: String, batch: List<String>): List<Recovery> = try {
        withContext(io) { IntentRecovery.parse(send(apiKey, IntentRecovery.request(batch)), batch) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: DeepSeek.Failed) {
        batch.map { Recovery.Failed(failure(e.failure)) }
    } catch (_: Exception) {
        batch.map { Recovery.Failed(RecoveryFailure.NETWORK) }
    }

    override fun save(said: String) {
        val k = IntentDataset.key(said)
        val found = (results[k] as? Recovery.Found)?.intent ?: return
        val kept = learn(IntentRecovery.phrases(found))
        results[k] = if (kept > 0) {
            missed()?.remove(said)
            Recovery.Saved(found, kept, where()).also { lastSaved = it }
        } else Recovery.Failed(RecoveryFailure.REJECTED, found)
    }

    private fun failure(f: DeepSeek.Failure) = when (f) {
        DeepSeek.Failure.KEY -> RecoveryFailure.KEY
        DeepSeek.Failure.BALANCE -> RecoveryFailure.BALANCE
        DeepSeek.Failure.BUSY -> RecoveryFailure.BUSY
        DeepSeek.Failure.NETWORK -> RecoveryFailure.NETWORK
        DeepSeek.Failure.FORMAT -> RecoveryFailure.FORMAT
    }
}
