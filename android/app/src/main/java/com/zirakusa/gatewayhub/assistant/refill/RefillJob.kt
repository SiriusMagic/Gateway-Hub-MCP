package com.zirakusa.gatewayhub.assistant.refill

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PersistableBundle
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.assistant.AndroidHands
import com.zirakusa.gatewayhub.assistant.Catalog
import com.zirakusa.gatewayhub.assistant.Classifier
import com.zirakusa.gatewayhub.assistant.Hands
import com.zirakusa.gatewayhub.assistant.IntentRecovery
import com.zirakusa.gatewayhub.assistant.MissedIntents
import com.zirakusa.gatewayhub.assistant.Prefs
import com.zirakusa.gatewayhub.assistant.Recovery
import com.zirakusa.gatewayhub.assistant.RecoveryFailure
import com.zirakusa.gatewayhub.assistant.asr.TranscribeJob
import com.zirakusa.gatewayhub.assistant.asr.Transcriber
import com.zirakusa.gatewayhub.assistant.local.DeepSeek
import com.zirakusa.gatewayhub.assistant.local.LocalAssistant
import com.zirakusa.gatewayhub.assistant.local.SharedDocument
import com.zirakusa.gatewayhub.data.KeystoreSecret
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** The «Rellenado» switch, its mode, the last charge's report and today's API calls (Arka's own preferences). */
internal object RefillStore {
    private const val JOB_ID = 8452
    const val NOW_ID = 8453
    const val NOW = "now"
    private const val EVERY_MS = 3 * 60 * 60_000L
    const val DEEPSEEK_ENDPOINT = "https://${DeepSeek.HOST}/chat/completions"

    fun prefs(context: Context) = context.getSharedPreferences("rellenado", Context.MODE_PRIVATE)
    fun on(context: Context) = prefs(context).getBoolean("on", false)
    fun mode(context: Context) = RefillMode.entries.firstOrNull { it.name == prefs(context).getString("mode", null) } ?: RefillMode.UNLIMITED_LOCAL
    fun report(context: Context) = RefillReport.fromJson(prefs(context).getString("report", null))
    fun provider(context: Context) = ApiProvider.entries.firstOrNull { it.name == prefs(context).getString("provider", null) } ?: ApiProvider.DEEPSEEK
    fun customUrl(context: Context) = prefs(context).getString("custom_url", null).orEmpty()
    fun customModel(context: Context) = prefs(context).getString("custom_model", null).orEmpty()
    fun customKey(context: Context) = KeystoreSecret(context, "custom_api")
    /** The Claude (Anthropic) key, sealed with the Keystore; it only goes to api.anthropic.com from the «API» chat. */
    fun claudeKey(context: Context) = KeystoreSecret(context, "claude")

    /** Saves a Claude key and picks Claude; false (nothing saved) when it does not look like one. */
    fun saveClaude(context: Context, key: String): Boolean {
        val k = key.trim()
        if (!CLAUDE_KEY.matches(k) || !claudeKey(context).save(k)) return false
        setProvider(context, ApiProvider.CLAUDE)
        return true
    }
    private val CLAUDE_KEY = Regex("sk-ant-[A-Za-z0-9_-]{20,200}")

    /** The person's own server; false (nothing saved) when the address or the model is not valid. */
    fun saveCustom(context: Context, url: String, model: String, key: String?): Boolean {
        if (CustomApi.endpoint(url) == null || !CustomApi.validModel(model)) return false
        prefs(context).edit { putString("custom_url", url.trim()); putString("custom_model", model.trim()); putString("provider", ApiProvider.CUSTOM.name) }
        key?.trim()?.takeIf { it.isNotEmpty() }?.let { customKey(context).save(it) }
        return true
    }

    fun setProvider(context: Context, p: ApiProvider) = prefs(context).edit { putString("provider", p.name) }

    /**
     * Who answers in the OpenAI‑style API modes: (address, key, model); null when it is not set up. With Claude chosen,
     * Rellenado still uses the DeepSeek key (the «API» chat asks Claude itself: [claudeKey]).
     */
    fun api(context: Context): Triple<String, String?, String?>? = when (provider(context)) {
        ApiProvider.DEEPSEEK, ApiProvider.CLAUDE -> KeystoreSecret(context, "deepseek").load()?.let { Triple(DEEPSEEK_ENDPOINT, it, null) }
        ApiProvider.CUSTOM -> CustomApi.endpoint(customUrl(context))?.takeIf { CustomApi.validModel(customModel(context)) }
            ?.let { Triple(it, customKey(context).load(), customModel(context)) }
    }

    fun set(context: Context, on: Boolean = on(context), mode: RefillMode = mode(context)) {
        prefs(context).edit { putBoolean("on", on); putString("mode", mode.name) }
        schedule(context)
    }

    /** While on: every few hours, not with a low battery; Android picks the moment. */
    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!on(context)) { scheduler.cancel(JOB_ID); return }
        if (scheduler.getPendingJob(JOB_ID) != null) return
        scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, RefillJob::class.java))
            .setRequiresBatteryNotLow(true).setPeriodic(EVERY_MS).setPersisted(true).build())
    }

    /**
     * «Empezar ahora»: one run as soon as Android lets it, with or without the charger and with the switch on or off.
     * It uses the chosen mode (and its daily API limit) like a charge; a run already going is not doubled.
     */
    fun startNow(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        if (RefillJob.busy.get() || scheduler.getPendingJob(NOW_ID) != null) return false
        return scheduler.schedule(JobInfo.Builder(NOW_ID, ComponentName(context, RefillJob::class.java))
            .setOverrideDeadline(0).setExtras(PersistableBundle().apply { putBoolean(NOW, true) }).build()) == JobScheduler.RESULT_SUCCESS
    }

    /** One API call, if today still has one ([Refill.API_PER_DAY] in the limited mode; no limit otherwise). */
    @Synchronized fun takeApi(context: Context): Boolean {
        val p = prefs(context)
        val today = LocalDate.now().toString()
        if (Refill.apiLeft(mode(context), today, p.getString("api_day", null), p.getInt("api_used", 0)) <= 0) return false
        val used = if (p.getString("api_day", null) == today) p.getInt("api_used", 0) else 0
        p.edit { putString("api_day", today); putInt("api_used", used + 1) }
        return true
    }

    /** The last charge's report, added to the totals of «Analítica». */
    @Synchronized fun saveReport(context: Context, r: RefillReport) = prefs(context).edit {
        putString("report", r.toJson()); putString("stats", stats(context).plus(r).toJson())
    }

    fun stats(context: Context) = RefillStats.fromJson(prefs(context).getString("stats", null))

    /** API calls made today (they count against [Refill.API_PER_DAY] in the limited mode). */
    fun apiUsed(context: Context) = prefs(context).let { RefillStatus.apiUsed(LocalDate.now().toString(), it.getString("api_day", null), it.getInt("api_used", 0)) }

    // «Rellenando ahora»: the step a charge is on and when it last moved (null when none runs).
    fun step(context: Context) = RefillStep.entries.firstOrNull { it.name == prefs(context).getString("step", null) }
    fun beat(context: Context) = prefs(context).getLong("beat", 0L)
    fun now(context: Context) = RefillStatus.now(on(context), step(context), beat(context), System.currentTimeMillis())

    fun setStep(context: Context, step: RefillStep?) = prefs(context).edit {
        if (step == null) remove("step") else putString("step", step.name)
        putLong("beat", System.currentTimeMillis())
    }

    /** Still working on the same step (a long one): it is not stale. */
    fun beat(context: Context, step: RefillStep) = setStep(context, step)

    // The failure history, only inside Arka.
    private fun failuresFile(context: Context) = File(context.filesDir, FailureLog.FILE)

    @Synchronized fun failures(context: Context): FailureLog =
        FailureLog.fromJson(runCatching { failuresFile(context).readText().take(512 * 1024) }.getOrNull())

    @Synchronized fun changeFailures(context: Context, change: (FailureLog) -> FailureLog): FailureLog {
        val next = change(failures(context))
        val file = failuresFile(context)
        runCatching { File(file.parentFile, file.name + ".part").apply { writeText(next.toJson()) }.renameTo(file) }
        return next
    }

    fun fail(context: Context, kind: FailureKind, subject: String, app: String, code: String) {
        changeFailures(context) { it.add(Failure(kind, subject, app, code, System.currentTimeMillis())) }
    }

    // Rules the charge found, waiting for Arka to open (its rules are only written by the open app, checked again there).
    private fun rulesFile(context: Context) = File(context.filesDir, "rellenado-reglas.json")

    @Synchronized fun addRule(context: Context, said: String, content: String, model: String?) {
        val a = runCatching { JSONArray(rulesFile(context).readText()) }.getOrDefault(JSONArray())
        a.put(JSONObject().put("said", said).put("content", content).apply { model?.let { put("model", it) } })
        rulesFile(context).writeText(JSONArray((0 until a.length()).map { a.get(it) }.takeLast(100)).toString())
    }

    /** The waiting rules (and empties the list). */
    @Synchronized fun takeRules(context: Context): List<Triple<String, String, String?>> {
        val file = rulesFile(context)
        val a = runCatching { JSONArray(file.readText()) }.getOrNull() ?: return emptyList()
        file.delete()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o ->
            Triple(o.optString("said").takeIf { it.isNotBlank() } ?: return@let null, o.optString("content"), o.optString("model").ifBlank { null })
        } }
    }
}

/** One charge's work: recordings, Stone's songs, failed orders and failed MCP calls. Stops as soon as [cancelled]. */
internal class Refiller(private val context: Context, private val cancelled: AtomicBoolean, private val scope: CoroutineScope) {
    private val mode = RefillStore.mode(context)
    private val limits = Refill.limits(mode)
    private var report = RefillReport(System.currentTimeMillis())

    suspend fun run(): RefillReport {
        val steps: List<Pair<RefillStep, suspend () -> Unit>> = listOf(RefillStep.RECORDINGS to { recordings() },
            RefillStep.SONGS to { songs() }, RefillStep.ORDERS to { orders() }, RefillStep.TOOLS to { tools() })
        try {
            for ((name, step) in steps) {
                if (cancelled.get()) break
                RefillStore.setStep(context, name)
                try { step() } catch (e: CancellationException) { throw e } catch (_: Exception) { report = report.copy(failed = report.failed + 1) }
            }
        } finally {
            RefillStore.setStep(context, null)
        }
        return report.copy(stopped = cancelled.get())
    }

    /** Grabadora's recordings with no text yet: asked to it, written down with Whisper's file mode, sent back. */
    private fun recordings() {
        if (!Transcriber.hasModel(context)) return
        for (caller in RECORDERS) {
            val authority = "$caller.transcripts"
            val info = context.packageManager.resolveContentProvider(authority, 0) ?: continue
            if (info.packageName != caller || context.packageManager.checkSignatures(context.packageName, caller) != PackageManager.SIGNATURE_MATCH) continue
            val answer = runCatching {
                context.contentResolver.call("content://$authority".toUri(), "pending_transcripts", null, Bundle().apply { putInt("max", limits.recordings) })
            }.getOrNull() ?: continue
            @Suppress("DEPRECATION")
            val list = answer.getParcelableArrayList<Bundle>("recordings").orEmpty()
            list.forEach { b ->
                val id = b.getString("id") ?: return@forEach
                val uri = b.getString("uri")?.takeIf { it.startsWith("content://") } ?: return@forEach
                Transcriber.enqueue(context, TranscribeJob(id, caller, uri, b.getString("name").orEmpty().take(120)))
            }
        }
        val before = Transcriber.queue(context).read().size
        if (before == 0) return
        Transcriber.drain(context, cancelled)
        report = report.copy(transcribed = report.transcribed + (before - Transcriber.queue(context).read().size).coerceAtLeast(0))
    }

    /** Stone looks up lyrics (lrclib.net) and missing tags (iTunes) itself; it only writes what it is sure of. */
    private fun songs() {
        if (!Prefs(context).localMcp) return
        val hands = AndroidHands(context)
        val stone = Catalog.byId("stone")
        fun call(tool: String, args: JSONObject): Int = try {
            // Many songs: Stone's own background job (it paces lrclib.net and iTunes); a few: answered at once.
            hands.tool(stone, tool, args.put("limit", limits.songs).put("background", limits.songs > STONE_DIRECT))
                ?.let { it.optInt("updated", it.optInt("total")) } ?: 0
        } catch (e: Hands.ToolError) {
            if (e.code != "NOT_FOUND") RefillStore.fail(context, FailureKind.REFILL, "stone/$tool", "stone", e.code.ifBlank { "ERROR" })
            0
        } catch (_: Hands.ToolOff) { 0 }
        report = report.copy(lyrics = call("metadata_fetch_lyrics", JSONObject()))
        var tags = 0
        for (field in listOf("genre", "artist", "album")) {
            if (cancelled.get()) break
            RefillStore.beat(context, RefillStep.SONGS)
            tags += call("metadata_suggest_tags_many", JSONObject().put("onlyMissing", field).put("fields", field))
        }
        report = report.copy(genres = tags)
    }

    /**
     * «No reconocidas»: the person's API (a few a day) or the model on the phone says which order it was. A rule found
     * waits for Arka to open (checked again there); «no order does this» becomes a «.newfuncion».
     */
    private suspend fun orders() {
        val missed = MissedIntents.fromJson(runCatching { File(context.filesDir, MissedIntents.FILE).readText().take(256 * 1024) }.getOrNull())
        RefillStore.changeFailures(context) { log ->
            missed.items.fold(log) { l, m ->
                val f = Failure(FailureKind.ORDER, m.said, "", "NO_MATCH", m.at, m.times)
                val old = l.items.firstOrNull { it.key == f.key }
                if (old == null) l.add(f) else l
            }
        }
        val pending = RefillStore.failures(context).pending(FailureKind.ORDER).take(limits.orders)
        if (pending.isEmpty()) return
        val local = if (mode == RefillMode.UNLIMITED_LOCAL) localModel() else null
        val api = if (mode.usesApi) RefillStore.api(context) else null
        if (local == null && api == null) {
            RefillStore.fail(context, FailureKind.REFILL, if (mode.usesApi) "arka/api" else "arka/modelo_local", "arka",
                if (mode.usesApi) "NO_API" else "NO_LOCAL_MODEL")
            return
        }
        try {
            for (f in pending) {
                if (cancelled.get()) break
                RefillStore.beat(context, RefillStep.ORDERS)
                val content = if (local != null) {
                    runCatching { local.fallback.json(IntentRecovery.system(), IntentRecovery.user(f.subject)) }.getOrNull()
                } else {
                    if (!RefillStore.takeApi(context)) break
                    val (endpoint, key, model) = api!!
                    val body = IntentRecovery.request(f.subject).let { b -> model?.let { CustomApi.withModel(b, it) } ?: b }
                    try { withContext(Dispatchers.IO) { IntentRecovery.content(DeepSeek.post(endpoint, key, body)) } }
                    catch (e: DeepSeek.Failed) { RefillStore.fail(context, FailureKind.REFILL, "arka/api", "arka", e.failure.name); break }
                }
                if (content == null) { RefillStore.changeFailures(context) { it.tried(f.key) }; continue }
                when (val r = IntentRecovery.check(content, f.subject, Classifier(local?.fallback?.name))) {
                    is Recovery.Found -> {
                        RefillStore.addRule(context, f.subject, content, local?.fallback?.name)
                        RefillStore.changeFailures(context) { it.mark(f.key, FailureState.LEARNED, r.intent.intentId) }
                        report = report.copy(learned = report.learned + 1)
                    }
                    is Recovery.Failed -> if (r.failure == RecoveryFailure.NO_MATCH) newFunction(f, r.reason)
                        else RefillStore.changeFailures(context) { it.tried(f.key) }
                    else -> Unit
                }
            }
        } finally {
            local?.close()
        }
    }

    /** MCP calls to a tool that does not exist: a «.newfuncion» each. */
    private fun tools() {
        RefillStore.failures(context).items.filter { it.kind != FailureKind.ORDER && it.state == FailureState.PENDING && it.missingFunction }
            .forEach { if (!cancelled.get()) newFunction(it, null) }
    }

    private fun newFunction(f: Failure, guess: String?) {
        val name = NewFunction.fileName(f)
        val text = NewFunction.text(f, guess, ZoneId.systemDefault())
        val tree = context.getSharedPreferences("assistant", Context.MODE_PRIVATE).getString("model_folder", null)?.toUri()
        val shared = tree != null && SharedDocument(context.contentResolver, name, "text/plain").write(tree, text)
        if (!shared) runCatching { File(context.filesDir, "model").apply { mkdirs() }.resolve(name).writeText(text) }
        RefillStore.changeFailures(context) { it.mark(f.key, FailureState.NEW_FUNCTION, if (shared) "model/$name" else name) }
        report = report.copy(newFunctions = report.newFunctions + 1)
    }

    /** The model on the phone, once Arka has found it (the shared folder is read in the background). */
    private suspend fun localModel(): LocalAssistant? {
        val local = withContext(Dispatchers.Main) { LocalAssistant(context, scope) }
        val ready = withTimeoutOrNull(15_000) { while (local.fallback.name == null) delay(250); true }
        if (ready == null) { local.close(); return null }
        return local
    }

    companion object {
        val RECORDERS = listOf("com.zirakusa.grabadora")
        /** Stone answers up to this many songs directly (its SYNC_LIMIT). */
        const val STONE_DIRECT = 10
    }
}

/** Android runs it while the phone charges; it stops (and goes on next time) when the charger is pulled. */
class RefillJob : JobService() {
    private val cancelled = AtomicBoolean(false)
    private var scope: CoroutineScope? = null
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val now = params.extras.getBoolean(RefillStore.NOW, false)
        if (!now && !RefillStore.on(this)) return false
        if (!busy.compareAndSet(false, true)) return false          // one run at a time (a charge and «Empezar ahora»)
        cancelled.set(false)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
        running = s.launch {
            try {
                val report = withContext(Dispatchers.IO) { Refiller(this@RefillJob, cancelled, s).run() }
                RefillStore.saveReport(this@RefillJob, report)
            } finally { busy.set(false) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        cancelled.set(true)
        RefillStore.setStep(this, null)
        running?.cancel()
        scope?.cancel()
        busy.set(false)
        return false   // periodic: the next charge goes on where this one stopped
    }

    companion object {
        /** A run is going in this process. */
        internal val busy = AtomicBoolean(false)
    }
}
