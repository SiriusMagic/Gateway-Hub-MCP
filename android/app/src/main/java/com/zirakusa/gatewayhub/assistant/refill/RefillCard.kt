package com.zirakusa.gatewayhub.assistant.refill

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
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
 * «Rellenado» in Ajustes: the switch, «Limitado (tu API)» / «Ilimitado (local)», what the last charge did and the failure
 * history (orders Lucía did not understand, MCP calls that failed, steps of the «Rellenado»). Reads and writes its own
 * preferences ([RefillStore]); the work itself is [RefillJob].
 */
@Composable internal fun RefillCard() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(RefillStore.on(context)) }
    var mode by remember { mutableStateOf(RefillStore.mode(context)) }
    var history by remember { mutableStateOf<FailureLog?>(null) }
    val report = remember { RefillStore.report(context) }
    SettingsCard(stringResource(R.string.refill_title)) {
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
        GoldButton(stringResource(R.string.refill_history)) { history = RefillStore.failures(context) }
    }
    history?.let { log -> FailureHistory(log, close = { history = null }) { history = RefillStore.changeFailures(context) { it.clear() } } }
}

/** Whose API the API modes use: DeepSeek (its key in Modelos y API) or the person's own OpenAI‑compatible server. */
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
    ), columns = 2)
    if (provider == ApiProvider.DEEPSEEK) {
        Hint(stringResource(if (RefillStore.api(context) != null) R.string.refill_deepseek_ready else R.string.refill_deepseek_missing))
        return
    }
    val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = HubColors.Gold, unfocusedBorderColor = HubColors.Line,
        focusedTextColor = HubColors.Text, unfocusedTextColor = HubColors.Text, focusedLabelColor = HubColors.Gold, unfocusedLabelColor = HubColors.Muted)
    OutlinedTextField(url, { url = it.take(CustomApi.MAX_URL); saved = null }, Modifier.fillMaxWidth(), singleLine = true, colors = colors,
        label = { Text(stringResource(R.string.refill_custom_url)) }, placeholder = { Text("https://mi-servidor.com/v1") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        isError = url.isNotBlank() && CustomApi.endpoint(url) == null)
    OutlinedTextField(model, { model = it.take(100); saved = null }, Modifier.fillMaxWidth(), singleLine = true, colors = colors,
        label = { Text(stringResource(R.string.refill_custom_model)) }, placeholder = { Text("llama3.1:70b") })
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
