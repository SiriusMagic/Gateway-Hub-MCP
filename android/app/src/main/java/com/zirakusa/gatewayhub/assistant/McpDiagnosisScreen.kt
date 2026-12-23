package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.data.LocalApp
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun McpDiagnosis(state: AssistantState) {
    val diagnostics = state.diagnostics ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var local by remember { mutableStateOf<McpOrder?>(null) }
    var testing by remember { mutableStateOf(false) }
    var chooser by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(emptyList<LocalApp>()) }
    var selected by remember { mutableStateOf<LocalApp?>(null) }
    LaunchedEffect(state.local) {
        apps = state.local?.phoneMcp?.inventory().orEmpty().map { it.app }
            .filter { it.prefix != null && it.prefix != "music_" && Catalog.byPackage(it.packageName) != null }
    }
    val app = selected?.let { Catalog.byPackage(it.packageName)?.copy(packages = listOf(it.packageName)) } ?: Catalog.byId("stone")
    val prefix = selected?.prefix ?: "music_"
    LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            HubCard {
                Text(stringResource(R.string.mcp_probe_title))
                TextButton({ chooser = true }, enabled = !testing) { Text(app.name) }
                DropdownMenu(chooser, onDismissRequest = { chooser = false }) {
                    DropdownMenuItem(text = { Text("Stone") }, onClick = {
                        selected = null; chooser = false; local = null
                    })
                    apps.forEach { target ->
                        DropdownMenuItem(text = { Text(target.label) }, onClick = {
                            selected = target; chooser = false; local = null
                        })
                    }
                }
                OutlinedButton({
                    testing = true
                    scope.launch { try { local = diagnostics.probe(app, prefix) } finally { testing = false } }
                }, enabled = !testing) { Text(stringResource(R.string.mcp_probe_local)) }
                local?.let { TraceLine(it, stringResource(R.string.mcp_probe_local)) }
            }
        }
        state.lastTranscript?.let { transcript ->
            item {
                HubCard {
                    Text(stringResource(R.string.mcp_transcript))
                    Text(transcript.ifBlank { stringResource(R.string.dictation_empty) }, color = HubColors.Muted)
                    state.dictationComparison?.let { DictationResult(it) }
                }
            }
        }
        state.last?.let { turn ->
            item {
                HubCard {
                    Text(stringResource(R.string.mcp_intent))
                    Text(turn.heard)
                    val trace = turn.mcp
                    if (trace == null) {
                        Text(if (turn.command.action == Action.UNKNOWN) stringResource(R.string.mcp_intent_unknown)
                            else turn.command.action.name, color = HubColors.Muted)
                        Text(stringResource(R.string.mcp_no_call_record), color = HubColors.Muted)
                    } else {
                        Text(trace.tool, color = HubColors.Muted)
                        Text(JSONObject(trace.arguments).toString(2), color = HubColors.Muted)
                        TraceLine(trace, stringResource(R.string.mcp_result))
                        trace.response?.let { response -> Text(response, color = HubColors.Muted) }
                    }
                }
            }
        }
        diagnostics.lastFailure?.let { failure ->
            item {
                HubCard {
                    TraceLine(failure, stringResource(R.string.mcp_last_failure))
                    val target = if (failure.app == "music_") Catalog.byId("stone")
                        else apps.firstOrNull { it.prefix == failure.app }?.let { Catalog.byPackage(it.packageName) }
                    val launch = target?.packages?.firstNotNullOfOrNull(context.packageManager::getLaunchIntentForPackage)
                    if (launch != null) TextButton({ context.startActivity(launch) }) {
                        Text(stringResource(R.string.mcp_open_app, target.name))
                    }
                    var comment by remember(failure.id) { mutableStateOf(diagnostics.comment(failure.id)) }
                    OutlinedTextField(comment, { comment = it.take(300) }, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.mcp_comment)) }, maxLines = 3)
                    TextButton({ diagnostics.saveComment(failure.id, comment) }) { Text(stringResource(R.string.mcp_comment_save)) }
                }
            }
        }
        item {
            if (diagnostics.recent.isNotEmpty()) HubCard {
                Text(stringResource(R.string.mcp_recent))
                diagnostics.recent.take(10).forEach { TraceLine(it, it.tool) }
            }
        }
    }
}

@Composable private fun TraceLine(order: McpOrder, label: String) {
    Text(label)
    Text(stringResource(R.string.mcp_trace_line, order.app, order.stage, order.code, order.millis, order.id), color = HubColors.Muted)
    if (order.code != "OK") Text(
        if (order.app == "music_") StoneOrder.advice(order.code) else stringResource(when (order.code) {
            "APP_MISSING", "NOT_READY", "PROVIDER_UNAVAILABLE", "STONE_OFFLINE", "STONE_UNREACHABLE" -> R.string.mcp_open_target_retry
            "LOCAL_DISABLED" -> R.string.mcp_allow_in_target
            "NO_PERMISSION", "NOT_SAME_DEVELOPER" -> R.string.phone_mcp_signature
            else -> R.string.mcp_check_target
        }), color = HubColors.Muted)
}
