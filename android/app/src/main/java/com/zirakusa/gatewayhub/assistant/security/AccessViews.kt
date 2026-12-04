package com.zirakusa.gatewayhub.assistant.security

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors

/** The access history's summary and rows («Historial de accesos»). */
@Composable internal fun AccessSummary(s: AccessStats) = HubCard {
    Text(stringResource(if (s.alarm) R.string.security_alarm else R.string.security_calm), color = if (s.alarm) HubColors.Bad else HubColors.Good, fontSize = 16.sp)
    Text(stringResource(R.string.security_access_summary, s.total, s.refused, s.refusedToday), color = HubColors.Muted, fontSize = 14.sp)
    s.suspects.take(5).forEach { (from, n) -> Text(stringResource(R.string.security_suspect, from, n), color = HubColors.Bad, fontSize = 14.sp) }
    if (s.total == 0) Text(stringResource(R.string.security_access_empty), color = HubColors.Muted, fontSize = 13.sp)
}

@Composable internal fun AccessRow(e: AccessEntry) = Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
    Row {
        Text(e.app, Modifier.weight(1f), color = HubColors.Text, fontSize = 15.sp)
        Text(DateUtils.getRelativeTimeSpanString(e.at).toString(), color = HubColors.Muted, fontSize = 12.sp)
    }
    val from = when {
        e.byArka -> stringResource(R.string.security_from_arka)
        e.from == "?" || e.from == "local" -> stringResource(R.string.security_via_phone)
        else -> e.from
    }
    Text(if (e.switchOff) stringResource(R.string.security_switch_off, from, e.what.ifBlank { "—" })
        else stringResource(R.string.security_access_line, from, e.status, e.what.ifBlank { "—" }),
        color = if (e.refused) HubColors.Bad else HubColors.Muted, fontSize = 13.sp)
}
