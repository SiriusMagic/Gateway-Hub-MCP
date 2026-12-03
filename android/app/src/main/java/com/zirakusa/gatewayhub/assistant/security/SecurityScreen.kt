package com.zirakusa.gatewayhub.assistant.security

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the screen needs: knock on ports (full or quick) and read the family's access logs (fakes in tests). */
internal class SecuritySource(
    val scan: suspend (full: Boolean, progress: (Float) -> Unit) -> List<PortFinding>,
    val logs: suspend () -> List<AccessEntry>,
    val now: () -> Long = System::currentTimeMillis,
)

/**
 * Arka › MCP › «Puertos y accesos»: the phone's open ports (who they are for, whether only the phone or the whole Wi‑Fi can
 * reach them, and how risky that is) and the family's access history, with the origins that keep failing on top.
 */
@Composable internal fun SecurityScreen(source: SecuritySource) {
    var ports by remember { mutableStateOf<List<PortFinding>?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var logs by remember { mutableStateOf<List<AccessEntry>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) { logs = source.logs() }
    fun scan(full: Boolean) {
        job?.cancel(); progress = 0f; scanning = true
        job = scope.launch { try { ports = source.scan(full) { progress = it } } finally { scanning = false } }
    }
    LaunchedEffect(Unit) { scan(false) }
    LazyColumn(Modifier.fillMaxSize().background(HubColors.Background).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Title(stringResource(R.string.security_ports)) }
        item {
            HubCard {
                Text(stringResource(R.string.security_ports_hint), color = HubColors.Muted, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ scan(false) }, enabled = !scanning) { Text(stringResource(R.string.security_scan_quick)) }
                    OutlinedButton({ scan(true) }, enabled = !scanning) { Text(stringResource(R.string.security_scan_full)) }
                }
                if (scanning) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), color = HubColors.Gold)
                ports?.let { found ->
                    val network = found.count { it.exposure == Exposure.NETWORK }
                    Text(if (found.isEmpty()) stringResource(R.string.security_ports_none)
                        else stringResource(R.string.security_ports_summary, found.size, network),
                        color = if (found.any { it.risk == Risk.HIGH }) HubColors.Bad else HubColors.Good, fontSize = 15.sp)
                }
            }
        }
        items(ports.orEmpty(), key = { "p" + it.port }) { PortRow(it) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Title(stringResource(R.string.security_access), Modifier.weight(1f))
                TextButton({ reload++ }) { Text(stringResource(R.string.refresh)) }
            }
        }
        val entries = logs
        if (entries == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else {
            item { AccessSummary(AccessStats.of(entries, source.now())) }
            items(entries.take(100), key = { "a" + it.app + it.at + it.status + it.from }) { AccessRow(it) }
        }
    }
}

@Composable private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 8.dp), color = HubColors.Text, fontSize = 18.sp)

private fun riskColor(r: Risk): Color = when (r) { Risk.OK -> HubColors.Good; Risk.WATCH -> HubColors.Gold; Risk.HIGH -> HubColors.Bad }

@Composable private fun PortRow(p: PortFinding) = HubCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(p.port.toString(), Modifier.weight(1f), color = HubColors.Text, fontSize = 17.sp)
        Text(stringResource(when (p.risk) { Risk.OK -> R.string.security_risk_ok; Risk.WATCH -> R.string.security_risk_watch; Risk.HIGH -> R.string.security_risk_high }),
            color = riskColor(p.risk), fontSize = 14.sp)
    }
    Text(p.known?.name ?: stringResource(R.string.security_port_unknown), color = HubColors.Muted, fontSize = 14.sp)
    Text(stringResource(if (p.exposure == Exposure.NETWORK) R.string.security_exposure_network else R.string.security_exposure_phone),
        color = if (p.exposure == Exposure.NETWORK) HubColors.Bad else HubColors.Muted, fontSize = 13.sp)
    if (p.risk == Risk.HIGH) Text(stringResource(if (p.known?.family == true) R.string.security_family_open else R.string.security_close_it),
        color = HubColors.Bad, fontSize = 13.sp)
}

@Composable private fun AccessSummary(s: AccessStats) = HubCard {
    Text(stringResource(if (s.alarm) R.string.security_alarm else R.string.security_calm), color = if (s.alarm) HubColors.Bad else HubColors.Good, fontSize = 16.sp)
    Text(stringResource(R.string.security_access_summary, s.total, s.refused, s.refusedToday), color = HubColors.Muted, fontSize = 14.sp)
    s.suspects.take(5).forEach { (from, n) -> Text(stringResource(R.string.security_suspect, from, n), color = HubColors.Bad, fontSize = 14.sp) }
    if (s.total == 0) Text(stringResource(R.string.security_access_empty), color = HubColors.Muted, fontSize = 13.sp)
}

@Composable private fun AccessRow(e: AccessEntry) = Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
    Row {
        Text(e.app, Modifier.weight(1f), color = HubColors.Text, fontSize = 15.sp)
        Text(DateUtils.getRelativeTimeSpanString(e.at).toString(), color = HubColors.Muted, fontSize = 12.sp)
    }
    Text(stringResource(R.string.security_access_line, if (e.via == AccessVia.RELAY) stringResource(R.string.security_via_relay, e.from)
        else stringResource(R.string.security_via_phone), e.status, e.what.ifBlank { "—" }),
        color = if (e.refused) HubColors.Bad else HubColors.Muted, fontSize = 13.sp)
}
