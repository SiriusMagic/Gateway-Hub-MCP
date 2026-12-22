package com.zirakusa.gatewayhub.assistant.local

/**
 * PocketPal's «cabe / justo / no cabe» before downloading or loading a model: its file (the weights), its KV cache for
 * the chosen context, and a margin for the runtime, against the RAM Android says is free. An estimate: the KV cache is
 * guessed from the file size (bigger models have more and wider layers), not read from the GGUF. Pure.
 */
internal object MemoryFit {
    enum class Verdict { FITS, TIGHT, NO }

    private const val RUNTIME = 300_000_000L
    private const val KV_PER_TOKEN_PER_GB = 64 * 1024L

    /** Bytes the model needs with a [context] of tokens; [kvQ8] halves the cache. */
    fun need(fileBytes: Long, context: Int, kvQ8: Boolean = false): Long {
        val gb = fileBytes / 1_000_000_000.0
        val kv = (context.toLong() * KV_PER_TOKEN_PER_GB * gb).toLong().let { if (kvQ8) it / 2 else it }
        return fileBytes + kv + RUNTIME
    }

    /**
     * [available]: what Android says is free now; [alreadyIn]: the model in memory now (freed before this one loads).
     * Fits with a 30 % margin; «justo» up to everything free; never more than 60 % of all the RAM.
     */
    fun verdict(need: Long, available: Long, total: Long, alreadyIn: Long = 0): Verdict {
        val free = available + alreadyIn
        return when {
            total > 0 && need > total * 6 / 10 -> Verdict.NO
            need <= free * 7 / 10 -> Verdict.FITS
            need <= free -> Verdict.TIGHT
            else -> Verdict.NO
        }
    }
}
