// Adaptado de PocketPal (MIT): profiles and result fields of src/screens/BenchmarkScreen and src/store/BenchmarkStore.ts.
// Copyright (c) 2024 Asghar Ghorbani. See assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.assistant.bench

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/** One benchmark's shape: prompt tokens (pp), written tokens (tg), parallel sequences (pl) and repetitions (nr). */
data class BenchConfig(val pp: Int, val tg: Int, val pl: Int = 1, val nr: Int = 3) {
    /** pp 64–4096 and tg 32–2048 in powers of two, pl 1 (Arka runs one sequence), nr 1–10. */
    fun valid() = pp in 64..4096 && pp.countOneBits() == 1 && tg in 32..2048 && tg.countOneBits() == 1 && pl == 1 && nr in 1..10
    val label get() = "PP $pp · TG $tg · PL $pl · NR $nr"

    companion object {
        val DEFAULT = BenchConfig(512, 128)
        val FAST = BenchConfig(128, 32)
        /** The slider's steps for pp and tg (×2). */
        val PP_STEPS = generateSequence(64) { it * 2 }.takeWhile { it <= 4096 }.toList()
        val TG_STEPS = generateSequence(32) { it * 2 }.takeWhile { it <= 2048 }.toList()
    }
}

/** Mean and standard deviation (of the sample) of tokens per second. */
data class Speed(val mean: Double, val deviation: Double)

/** A saved result, only on this phone: never uploaded anywhere. */
data class BenchResult(
    val model: String, val sizeBytes: Long, val config: BenchConfig, val threads: Int,
    val prompt: Speed, val generation: Speed, val totalMs: Long, val peakRamBytes: Long, val totalRamBytes: Long, val at: Long,
) {
    val peakRamPercent get() = if (totalRamBytes > 0) (peakRamBytes * 100.0 / totalRamBytes) else 0.0
}

/** Pure: speeds from the timed runs, and the saved list as JSON. */
object BenchRules {
    const val MAX_RESULTS = 50

    /** Tokens per second for each run of [tokens] that took [ms]; runs of 0 ms are left out. */
    fun speed(tokens: Int, ms: List<Double>): Speed {
        val rates = ms.filter { it > 0 }.map { tokens * 1000.0 / it }
        if (rates.isEmpty()) return Speed(0.0, 0.0)
        val mean = rates.average()
        val deviation = if (rates.size < 2) 0.0 else sqrt(rates.sumOf { (it - mean) * (it - mean) } / (rates.size - 1))
        return Speed(mean, deviation)
    }

    /** The result of [runs] ({prompt ms, generation ms} each). */
    fun result(model: String, size: Long, config: BenchConfig, threads: Int, runs: List<DoubleArray>, totalMs: Long,
        peakRam: Long, totalRam: Long, at: Long) = BenchResult(model, size, config, threads,
        speed(config.pp, runs.map { it[0] }), speed(config.tg, runs.map { it[1] }), totalMs, peakRam, totalRam, at)

    /** «VmRSS:  123456 kB» of /proc/self/status, in bytes; 0 when it is not there. */
    fun residentBytes(status: String): Long = Regex("(?m)^VmRSS:\\s+(\\d+)\\s+kB").find(status)?.groupValues?.get(1)?.toLongOrNull()?.times(1024) ?: 0

    fun toJson(list: List<BenchResult>): String = JSONArray(list.take(MAX_RESULTS).map { r ->
        JSONObject().put("model", r.model).put("size", r.sizeBytes).put("pp", r.config.pp).put("tg", r.config.tg)
            .put("pl", r.config.pl).put("nr", r.config.nr).put("threads", r.threads)
            .put("pp_mean", r.prompt.mean).put("pp_sd", r.prompt.deviation).put("tg_mean", r.generation.mean).put("tg_sd", r.generation.deviation)
            .put("total_ms", r.totalMs).put("peak", r.peakRamBytes).put("ram", r.totalRamBytes).put("at", r.at)
    }).toString()

    /** What [toJson] wrote; a damaged entry is dropped, never the list. */
    fun fromJson(text: String?): List<BenchResult> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                BenchResult(o.getString("model"), o.optLong("size"), BenchConfig(o.getInt("pp"), o.getInt("tg"), o.optInt("pl", 1), o.optInt("nr", 1)),
                    o.optInt("threads"), Speed(o.getDouble("pp_mean"), o.optDouble("pp_sd", 0.0)), Speed(o.getDouble("tg_mean"), o.optDouble("tg_sd", 0.0)),
                    o.optLong("total_ms"), o.optLong("peak"), o.optLong("ram"), o.optLong("at"))
            }.getOrNull()
        }.take(MAX_RESULTS)
    }.getOrDefault(emptyList())
}

/** The device card: cores and what the CPU can do, read from /proc/cpuinfo. Pure. */
data class CpuFeatures(val cores: Int, val fp16: Boolean, val dotProd: Boolean, val sve: Boolean, val i8mm: Boolean) {
    companion object {
        fun parse(cpuinfo: String, cores: Int): CpuFeatures {
            val flags = Regex("(?m)^Features\\s*:\\s*(.+)$").findAll(cpuinfo).flatMap { it.groupValues[1].split(' ') }.toSet()
            return CpuFeatures(cores, "fphp" in flags || "asimdhp" in flags, "asimddp" in flags, "sve" in flags, "i8mm" in flags)
        }
    }
}
