package com.zirakusa.gatewayhub.assistant.refill

import android.content.SharedPreferences
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.ChipGrid
import com.zirakusa.gatewayhub.assistant.ChipItem
import com.zirakusa.gatewayhub.assistant.GoldButton
import com.zirakusa.gatewayhub.assistant.Hint
import com.zirakusa.gatewayhub.assistant.SettingSwitch
import com.zirakusa.gatewayhub.assistant.SettingsCard
import com.zirakusa.gatewayhub.ui.HubColors

/**
 * «Rellenado» in Ajustes: whether it is on and filling right now (and what), the switch, «Limitado (tu API)» /
 * «Ilimitado (local)», «Analítica» (every charge added up, the last ones as bars, today's API calls, the failure history
 * and the phrase [dataset] in numbers) and the failure history (orders Mocos did not understand, MCP calls that failed,
 * steps of the «Rellenado»). Reads and writes its own preferences ([RefillStore]); the work itself is [RefillJob].
 */
@Composable internal fun RefillCard(dataset: DatasetCounts? = null) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(RefillStore.on(context)) }
    var mode by remember { mutableStateOf(RefillStore.mode(context)) }
    var history by remember { mutableStateOf<FailureLog?>(null) }
    val report = remember { RefillStore.report(context) }
    // The job runs apart (while charging): each step it writes reaches the card at once while it is shown.
    var now by remember { mutableStateOf(RefillStore.now(context)) }
    var step by remember { mutableStateOf(RefillStore.step(context)) }
    DisposableEffect(Unit) {
        val prefs = RefillStore.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> now = RefillStore.now(context); step = RefillStore.step(context) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    SettingsCard(stringResource(R.string.refill_title)) {
        RefillState(now, step)
        var asked by remember { mutableStateOf(false) }
        LaunchedEffect(now) { if (now == RefillNow.RUNNING) asked = false }
        if (RefillStatus.canStart(now)) {
            GoldButton(stringResource(R.string.refill_start_now)) { asked = RefillStore.startNow(context) }
            Hint(stringResource(if (asked) R.string.refill_start_asked else R.string.refill_start_hint), if (asked) HubColors.Good else HubColors.Muted)
        }
        SettingSwitch(stringResource(R.string.refill_switch), stringResource(R.string.refill_hint), on) {
            on = it; RefillStore.set(context, on = it)
        }
        if (on) {
            fun pick(m: RefillMode) { mode = m; RefillStore.set(context, mode = m) }
            ChipGrid(listOf(
                ChipItem(stringResource(R.string.refill_limited), mode == RefillMode.LIMITED_API,
                    detail = stringResource(R.string.refill_limited_detail, Refill.API_PER_DAY)) { pick(RefillMode.LIMITED_API) },
                ChipItem(stringResource(R.string.refill_unlimited_api), mode == RefillMode.UNLIMITED_API,
                    detail = stringResource(R.string.refill_unlimited_api_detail)) { pick(RefillMode.UNLIMITED_API) },
                ChipItem(stringResource(R.string.refill_unlimited), mode == RefillMode.UNLIMITED_LOCAL,
                    detail = stringResource(R.string.refill_unlimited_detail)) { pick(RefillMode.UNLIMITED_LOCAL) },
            ), columns = 1)
            Hint(stringResource(when (mode) {
                RefillMode.LIMITED_API -> R.string.refill_what_api
                RefillMode.UNLIMITED_API -> R.string.refill_what_unlimited_api
                RefillMode.UNLIMITED_LOCAL -> R.string.refill_what_local
            }))
            if (mode.usesApi) ApiChoice()
        }
        if (on) Text(stringResource(R.string.refill_does), color = HubColors.Muted, fontSize = 14.sp, lineHeight = 20.sp)
        report?.let { r ->
            Text(stringResource(R.string.refill_last, DateUtils.getRelativeTimeSpanString(r.at).toString(), r.transcribed, r.lyrics,
                r.genres, r.learned, r.newFunctions) + if (r.stopped) " " + stringResource(R.string.refill_stopped) else "",
                color = HubColors.Muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
        Analytics(remember(report) { RefillStore.stats(context) }, mode, remember(report, history) { FailureCounts.of(RefillStore.failures(context)) },
            RefillStore.apiUsed(context), dataset)
        GoldButton(stringResource(R.string.refill_history)) { history = RefillStore.failures(context) }
    }
    history?.let { log -> FailureHistory(log, close = { history = null }) { history = RefillStore.changeFailures(context) { it.clear() } } }
}

/** «Rellenando ahora: …» (a moving bar), «Activo: espera la próxima carga» or «Apagado», with its colored dot. */
@Composable private fun RefillState(now: RefillNow, step: RefillStep?) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val (color, text) = when (now) {
        RefillNow.RUNNING -> HubColors.Good to stringResource(R.string.refill_now_running, stringResource(stepLabel(step ?: RefillStep.RECORDINGS)))
        RefillNow.WAITING -> HubColors.Gold to stringResource(R.string.refill_now_waiting)
        RefillNow.OFF -> HubColors.Muted to stringResource(R.string.refill_now_off)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(text, color = HubColors.Text, fontSize = 15.sp)
    }
    if (now == RefillNow.RUNNING) LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)), color = HubColors.Good, trackColor = HubColors.Line)
}

private fun stepLabel(s: RefillStep) = when (s) {
    RefillStep.RECORDINGS -> R.string.refill_step_recordings
    RefillStep.SONGS -> R.string.refill_step_songs
    RefillStep.ORDERS -> R.string.refill_step_orders
    RefillStep.TOOLS -> R.string.refill_step_tools
}

/**
 * «Analítica»: what every charge did (cargas, reglas, transcripciones, letras, etiquetas, funciones nuevas), the last
 * charges as bars, today's API calls (of the daily limit in «Limitado»), the failure history and the phrase dataset.
 */
@Composable private fun Analytics(stats: RefillStats, mode: RefillMode, fails: FailureCounts, apiUsed: Int, dataset: DatasetCounts?) =
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.refill_analytics), color = HubColors.Text, fontSize = 16.sp)
        val tiles = listOf(
            R.string.refill_stat_charges to stats.charges, R.string.refill_stat_learned to stats.learned,
            R.string.refill_stat_transcribed to stats.transcribed, R.string.refill_stat_lyrics to stats.lyrics,
            R.string.refill_stat_tags to stats.genres, R.string.refill_stat_new to stats.newFunctions,
        )
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, n) -> Tile(stringResource(label), n, Modifier.weight(1f)) }
            }
        }
        if (stats.recent.isNotEmpty()) {
            Text(stringResource(R.string.refill_recent), color = HubColors.Muted, fontSize = 13.sp)
            Bars(stats)
        }
        Text(if (mode == RefillMode.LIMITED_API) stringResource(R.string.refill_api_today_limited, apiUsed, Refill.API_PER_DAY)
            else stringResource(R.string.refill_api_today, apiUsed), color = HubColors.Muted, fontSize = 14.sp)
        Text(stringResource(R.string.refill_fail_counts, fails.pending, fails.learned, fails.newFunctions, fails.gaveUp),
            color = HubColors.Muted, fontSize = 14.sp, lineHeight = 20.sp)
        dataset?.let { d ->
            Text(stringResource(R.string.refill_dataset, d.phrases, d.intents, d.generated) +
                d.languages.joinToString("") { (lang, n) -> " · $lang: $n" }, color = HubColors.Muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }

@Composable private fun Tile(label: String, n: Int, modifier: Modifier) =
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(HubColors.Line.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 8.dp)
        .semantics(mergeDescendants = true) {}) {
        Text(n.toString(), color = HubColors.Gold, fontSize = 20.sp)
        Text(label, color = HubColors.Muted, fontSize = 12.sp, maxLines = 1)
    }

/** The last charges, oldest on the left: one bar each, as tall as what it filled in; a cut charge in muted color. */
@Composable private fun Bars(stats: RefillStats) {
    val described = stringResource(R.string.refill_recent_bars, stats.bars.joinToString(", "))
    Row(Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = described },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        stats.recent.forEach { r ->
            val f = (r.work.toFloat() / stats.top).coerceIn(0.06f, 1f)
            Box(Modifier.weight(1f).fillMaxHeight(f).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                .background(if (r.stopped) HubColors.Muted else HubColors.Gold))
        }
        repeat(RefillStats.RECENT - stats.recent.size) { Spacer(Modifier.weight(1f)) }
    }
}

/**
 * Whose API the API modes use: DeepSeek (its key in Modelos y API), the person's own OpenAI‑compatible server, or Claude
 * (only the «API» chat; its key typed here, sealed with the Keystore and never shown again).
 */
@Composable private fun ApiChoice() {
    val context = LocalContext.current
    var provider by remember { mutableStateOf(RefillStore.provider(context)) }
    var url by remember { mutableStateOf(RefillStore.customUrl(context)) }
    var model by remember { mutableStateOf(RefillStore.customModel(context)) }
    var key by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<Boolean?>(null) }
    ChipGrid(listOf(
        ChipItem(stringResource(R.string.refill_provider_deepseek), provider == ApiProvider.DEEPSEEK) { provider = ApiProvider.DEEPSEEK; RefillStore.setProvider(context, provider) },
        ChipItem(stringResource(R.string.refill_provider_custom), provider == ApiProvider.CUSTOM) { provider = ApiProvider.CUSTOM; RefillStore.setProvider(context, provider) },
        ChipItem(stringResource(R.string.refill_provider_claude), provider == ApiProvider.CLAUDE) { provider = ApiProvider.CLAUDE; RefillStore.setProvider(context, provider) },
    ), columns = 2)
    if (provider == ApiProvider.DEEPSEEK) {
        Hint(stringResource(if (RefillStore.api(context) != null) R.string.refill_deepseek_ready else R.string.refill_deepseek_missing))
        return
    }
    val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = HubColors.Gold, unfocusedBorderColor = HubColors.Line,
        focusedTextColor = HubColors.Text, unfocusedTextColor = HubColors.Text, focusedLabelColor = HubColors.Gold, unfocusedLabelColor = HubColors.Muted)
    if (provider == ApiProvider.CLAUDE) {
        ClaudeKey(colors)
        return
    }
    OutlinedTextField(url, { url = it.take(CustomApi.MAX_URL); saved = null }, Modifier.fillMaxWidth(), singleLine = true, colors = colors,
        label = { Text(stringResource(R.string.refill_custom_url)) }, placeholder = { Text("https://mi-servidor.com/v1") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        isError = url.isNotBlank() && CustomApi.endpoint(url) == null)
    com.zirakusa.gatewayhub.ui.FieldError(stringResource(R.string.refill_custom_url_invalid).takeIf { url.isNotBlank() && CustomApi.endpoint(url) == null })
    OutlinedTextField(model, { model = it.take(100); saved = null }, Modifier.fillMaxWidth(), singleLine = true, colors = colors,
        label = { Text(stringResource(R.string.refill_custom_model)) }, placeholder = { Text("llama3.1:70b") },
        isError = model.isNotBlank() && !CustomApi.validModel(model))
    com.zirakusa.gatewayhub.ui.FieldError(stringResource(R.string.refill_custom_model_invalid).takeIf { model.isNotBlank() && !CustomApi.validModel(model) })
    OutlinedTextField(key, { key = it; saved = null }, Modifier.fillMaxWidth(), singleLine = true, colors = colors,
        label = { Text(stringResource(if (RefillStore.customKey(context).present) R.string.refill_custom_key_saved else R.string.refill_custom_key)) },
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    GoldButton(stringResource(R.string.refill_custom_save)) { saved = RefillStore.saveCustom(context, url, model, key); if (saved == true) key = "" }
    when (saved) {
        true -> Hint(stringResource(R.string.refill_custom_saved), HubColors.Good)
        false -> Hint(stringResource(R.string.refill_custom_invalid), HubColors.Bad)
        null -> Hint(stringResource(R.string.refill_custom_hint))
    }
}

/** Claude's key: typed hidden, saved in the Keystore, then only «guardada» is shown. */
@Composable private fun ClaudeKey(colors: androidx.compose.material3.TextFieldColors) {
    val context = LocalContext.current
    var key by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<Boolean?>(null) }
    var present by remember { mutableStateOf(RefillStore.claudeKey(context).present) }
    OutlinedTextField(key, { key = it.take(250); saved = null }, Modifier.fillMaxWidth(), singleLine = true, colors = colors,
        label = { Text(stringResource(if (present) R.string.refill_claude_key_saved else R.string.refill_claude_key)) },
        placeholder = { Text("sk-ant-…") }, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), isError = saved == false)
    GoldButton(stringResource(R.string.dataset_key_save)) {
        saved = RefillStore.saveClaude(context, key)
        if (saved == true) { key = ""; present = true }
    }
    when (saved) {
        true -> Hint(stringResource(R.string.refill_claude_saved), HubColors.Good)
        false -> Hint(stringResource(R.string.refill_claude_invalid), HubColors.Bad)
        null -> Hint(stringResource(R.string.refill_claude_hint))
    }
    if (present) TextButton({ RefillStore.claudeKey(context).clear(); present = false; saved = null }) {
        Text(stringResource(R.string.dataset_key_forget), color = HubColors.Bad)
    }
}

@Composable private fun FailureHistory(log: FailureLog, close: () -> Unit, clear: () -> Unit) = AlertDialog(onDismissRequest = close,
    title = { Text(stringResource(R.string.refill_history)) },
    text = {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (log.items.isEmpty()) Text(stringResource(R.string.refill_history_empty), color = HubColors.Muted)
            log.items.forEach { f ->
                Column {
                    Text(if (f.kind == FailureKind.ORDER) "«${f.subject}»" else f.subject, color = HubColors.Text, fontSize = 15.sp)
                    Text(stringResource(R.string.refill_failure_line, stringResource(kindLabel(f.kind)), f.code, f.times,
                        stringResource(stateLabel(f.state)), f.note), color = if (f.state == FailureState.NEW_FUNCTION) HubColors.Gold else HubColors.Muted,
                        fontSize = 13.sp)
                }
            }
        }
    },
    confirmButton = { TextButton(close) { Text(stringResource(R.string.refill_close)) } },
    dismissButton = { if (log.items.isNotEmpty()) TextButton(clear) { Text(stringResource(R.string.refill_clear), color = HubColors.Bad) } })

private fun kindLabel(k: FailureKind) = when (k) {
    FailureKind.ORDER -> R.string.refill_kind_order
    FailureKind.MCP -> R.string.refill_kind_mcp
    FailureKind.REFILL -> R.string.refill_kind_refill
}

private fun stateLabel(s: FailureState) = when (s) {
    FailureState.PENDING -> R.string.refill_state_pending
    FailureState.LEARNED -> R.string.refill_state_learned
    FailureState.NEW_FUNCTION -> R.string.refill_state_new
    FailureState.GAVE_UP -> R.string.refill_state_gave_up
}
