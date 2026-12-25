package com.zirakusa.gatewayhub.text

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Arka's text service for the family apps (`transform_text`): checks who asks, reads the request strictly, then tries
 * its engines in order — rules, then the phone's model (for «Regenerar» the rules go last, since they always write the
 * same) — and only passes on an answer that keeps the text's numbers, units and markers ([TextIntegrity]).
 * Never waits longer than [timeoutMs]; «Cancelar» stops it. The apps never see which providers exist.
 */
class TextService(
    private val engines: List<TextEngine>,
    private val log: TextLog,
    private val timeoutMs: Long = TIMEOUT_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { "arka-" + UUID.randomUUID().toString().take(13) },
) {
    /** Each one waiting holds a binder thread: a family app calling in a loop must not take them all. */
    private val room = Semaphore(MAX_AT_ONCE)
    private val running = ConcurrentHashMap<String, Deferred<TextResponse>>()

    /** [caller] is the asking package; [signed] that it carries Arka's own signature (checked by the provider). */
    suspend fun transform(json: String?, caller: String?, signed: Boolean): TextResponse {
        val started = clock()
        val tracking = newId()
        fun done(r: TextResponse, request: TextRequest? = null, inputChars: Int = 0) =
            r.copy(elapsedMs = clock() - started).also { log.add(TextLog.Entry.of(it, request, caller, inputChars, started)) }
        // Not in the log either: a stranger could fill it.
        if (caller == null || !signed) return TextResponse(TextStatus.PERMISSION_DENIED, tracking, message = "Firma distinta")
        val request = when (val p = TextRequest.parse(json)) {
            is TextRequest.Companion.Bad -> return done(TextResponse(p.status, tracking, p.requestId, message = p.reason))
            is TextRequest.Companion.Ok -> p.request
        }
        if (!TextSources.allowed(request.source, caller)) {
            return done(TextResponse(TextStatus.PERMISSION_DENIED, tracking, request.requestId, message = "Origen no permitido"), request)
        }
        val key = "$caller/${request.requestId}"
        if (!room.tryAcquire()) return done(fail(request, tracking, TextStatus.TIMEOUT, "too_many"), request, request.text.length)
        val answer = try { coroutineScope {
            // Started by await(), after it is registered, so «Cancelar» can always find it.
            val work = async(start = CoroutineStart.LAZY) { withTimeoutOrNull(timeoutMs) { chain(request, tracking) } ?: fail(request, tracking, TextStatus.TIMEOUT, "timeout") }
            running.put(key, work)?.cancel()
            try {
                work.await()
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
                fail(request, tracking, TextStatus.CANCELLED, "cancelled")
            } finally {
                running.remove(key, work)
            }
        } } finally { room.release() }
        return done(answer, request, request.text.length)
    }

    /** «Cancelar» from the same app: true when a request was running. */
    fun cancel(caller: String?, requestId: String?): Boolean =
        caller != null && requestId != null && running.remove("$caller/$requestId")?.also { it.cancel() } != null

    private suspend fun chain(r: TextRequest, tracking: String): TextResponse {
        var tried = false
        var last: TextFailure? = null
        val order = if (r.regenerate) engines.filter { it !is RulesEngine } + engines.filter { it is RulesEngine } else engines
        for (engine in order) {
            val out = try {
                engine.run(r) ?: continue
            } catch (e: CancellationException) {
                throw e
            } catch (f: TextFailure) {
                tried = true; last = f; continue
            } catch (e: Exception) {
                tried = true; last = TextFailure(TextStatus.MODEL_ERROR, e.javaClass.simpleName); continue
            }
            tried = true
            val problem = TextIntegrity.check(r, out.text, out.sums)
            if (problem == null) return TextResponse(TextStatus.SUCCESS, tracking, r.requestId, out.text, out.engine, out.engineName)
            last = TextFailure(TextStatus.MODEL_ERROR, "integrity_${problem.name.lowercase()}:${out.engine}")
        }
        if (!tried) return fail(r, tracking, TextStatus.NO_MODEL_AVAILABLE, "no_engine")
        val f = last ?: TextFailure(TextStatus.MODEL_ERROR, "unknown")
        return fail(r, tracking, f.status, f.reason)
    }

    private fun fail(r: TextRequest, tracking: String, status: TextStatus, reason: String) =
        TextResponse(status, tracking, r.requestId, message = reason)

    companion object { const val TIMEOUT_MS = 120_000L; const val MAX_AT_ONCE = 4 }
}

/** Which family app may use which `source` name: only its own (Notas is `notes`). Pure. */
object TextSources {
    private val packages = mapOf("notes" to "com.zirakusa.notas", "notas" to "com.zirakusa.notas")

    fun allowed(source: String, caller: String): Boolean {
        val pkg = packages[source] ?: return false
        return caller == pkg || caller.startsWith("$pkg.")
    }
}
