package com.zirakusa.gatewayhub.assistant.refill

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
            ChipGrid(listOf(
                ChipItem(stringResource(R.string.refill_limited), mode == RefillMode.LIMITED_API,
                    detail = stringResource(R.string.refill_limited_detail, Refill.API_PER_DAY)) { mode = RefillMode.LIMITED_API; RefillStore.set(context, mode = mode) },
                ChipItem(stringResource(R.string.refill_unlimited), mode == RefillMode.UNLIMITED_LOCAL,
                    detail = stringResource(R.string.refill_unlimited_detail)) { mode = RefillMode.UNLIMITED_LOCAL; RefillStore.set(context, mode = mode) },
            ), columns = 2)
            Hint(stringResource(if (mode == RefillMode.LIMITED_API) R.string.refill_what_api else R.string.refill_what_local))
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
