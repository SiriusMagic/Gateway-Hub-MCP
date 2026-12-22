package com.zirakusa.gatewayhub.assistant.bench

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zirakusa.gatewayhub.assistant.local.LocalAssistant
import com.zirakusa.gatewayhub.assistant.local.LocalLanguageModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «Benchmark»: runs the chosen model like llama-bench, on the phone only, and keeps the results in Arka
 * (`benchmarks.json`). Nothing is sent anywhere: there is no «submit to leaderboard».
 */
class BenchRunner(context: Context, private val scope: CoroutineScope, private val local: LocalAssistant) {
    private val app = context.applicationContext
    private val file = File(app.filesDir, "benchmarks.json")
    var results by mutableStateOf(BenchRules.fromJson(file.takeIf { it.exists() }?.readText()))
        private set
    /** The repetition running (1…nr), or null when idle. */
    var running by mutableStateOf<Int?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var job: Job? = null

    val totalRam: Long get() = ActivityManager.MemoryInfo().also {
        (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
    }.totalMem

    fun cpu(): CpuFeatures = CpuFeatures.parse(runCatching { File("/proc/cpuinfo").readText() }.getOrDefault(""),
        Runtime.getRuntime().availableProcessors())

    fun run(config: BenchConfig) {
        if (running != null || !config.valid() || local.busy) return
        val (_, model) = local.models.current() ?: return
        val name = local.models.currentName ?: return
        val threads = local.settings().threads.takeIf { it > 0 } ?: Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        failed = false
        running = 1
        job = scope.launch {
            var peak = 0L
            val sampler = launch(Dispatchers.IO) {
                while (isActive) {
                    peak = maxOf(peak, BenchRules.residentBytes(runCatching { File("/proc/self/status").readText() }.getOrDefault("")))
                    delay(200)
                }
            }
            val start = System.currentTimeMillis()
            try {
                val runs = LocalLanguageModel.shared.bench(model, config.pp, config.tg, config.nr, threads) { i ->
                    withContext(Dispatchers.Main) { running = i }
                }
                val result = BenchRules.result(name, model.length(), config, threads, runs, System.currentTimeMillis() - start,
                    peak, totalRam, System.currentTimeMillis())
                save(listOf(result) + results)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                failed = true
            } finally {
                sampler.cancel()
                running = null
            }
        }
    }

    fun stop() { job?.cancel() }

    fun delete(result: BenchResult) = save(results - result)

    fun clear() = save(emptyList())

    private fun save(list: List<BenchResult>) {
        results = list.take(BenchRules.MAX_RESULTS)
        runCatching {
            val part = File(file.path + ".part")
            part.writeText(BenchRules.toJson(results))
            part.renameTo(file)
        }
    }
}
