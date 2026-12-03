package com.zirakusa.gatewayhub.assistant.security

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors

/** «Apps y protocolos»: one card per app, the riskiest first, with its ways in (and their protocol) and what to look at. */
internal fun LazyListScope.appsSection(reports: List<AppReport>?) {
    item { Text(stringResource(R.string.security_apps), color = HubColors.Text, fontSize = 18.sp) }
    item { Text(stringResource(R.string.security_apps_hint), color = HubColors.Muted, fontSize = 14.sp) }
    if (reports == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    else if (reports.isEmpty()) item { Text(stringResource(R.string.scanner_none), color = HubColors.Muted) }
    else items(reports, key = { "app" + it.facts.packageName }) { AppRow(it) }
}

/** Lucía's «revisa la seguridad» and the top of the page: all in order, or how many things to look at. */
@Composable internal fun CheckSummary(check: SecurityCheck) = HubCard {
    Text(stringResource(if (check.ok) R.string.security_check_ok else R.string.security_check_watch),
        color = if (check.ok) HubColors.Good else HubColors.Bad, fontSize = 16.sp)
    Text(stringResource(R.string.security_check_line, check.ports, check.network, check.apps, check.appsToWatch), color = HubColors.Muted, fontSize = 14.sp)
}

@Composable private fun AppRow(r: AppReport) = HubCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(r.facts.label, Modifier.weight(1f), color = HubColors.Text, fontSize = 17.sp)
        Text(stringResource(riskLabel(r.risk)), color = riskColor(r.risk), fontSize = 14.sp)
    }
    Text(r.facts.packageName, color = HubColors.Muted, fontSize = 12.sp)
    if (r.channels.isEmpty()) Text(stringResource(R.string.security_channels_none), color = HubColors.Good, fontSize = 13.sp)
    r.channels.take(8).forEach { (channel, where) ->
        Text("• " + stringResource(channelLabel(channel)) + " · " + channel.protocol + where.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
            color = HubColors.Muted, fontSize = 13.sp)
    }
    if (r.facts.sensitive.isNotEmpty()) Text(stringResource(R.string.security_app_permissions,
        r.facts.sensitive.joinToString(", ") { it.label }), color = HubColors.Muted, fontSize = 13.sp)
    r.issues.filter { it.risk != Risk.OK }.forEach { i ->
        Text(if (i.detail.isBlank()) stringResource(issueLabel(i.code)) else stringResource(issueLabel(i.code), i.detail),
            color = riskColor(i.risk), fontSize = 13.sp)
    }
}

internal fun riskLabel(r: Risk) = when (r) { Risk.OK -> R.string.security_risk_ok; Risk.WATCH -> R.string.security_risk_watch; Risk.HIGH -> R.string.security_risk_high }

private fun channelLabel(c: Channel) = when (c) {
    Channel.RELAY -> R.string.security_channel_relay; Channel.LOCAL_PORT -> R.string.security_channel_port
    Channel.HUB_LINK -> R.string.security_channel_hublink; Channel.SUMMARY -> R.string.security_channel_summary
    Channel.OPEN_COMPONENT -> R.string.security_channel_open
}

private fun issueLabel(code: String) = when (code) {
    "OTHER_SIGNATURE" -> R.string.security_issue_signature; "PORT_ON_NETWORK" -> R.string.security_issue_port_network
    "CLEARTEXT" -> R.string.security_issue_cleartext; "DEBUGGABLE" -> R.string.security_issue_debuggable
    "BACKUP" -> R.string.security_issue_backup; "OPEN_PROVIDER" -> R.string.security_issue_open_provider
    "REMOTE_ON" -> R.string.security_issue_remote
    else -> R.string.security_issue_other
}
