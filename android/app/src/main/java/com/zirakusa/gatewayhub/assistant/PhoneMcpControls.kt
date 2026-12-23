package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.SwitchedAll
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors

/**
 * Arka › MCP, on top: the family's signed IPC. «Conexión IPC en todas» turns every app's channel on or off at once (off:
 * no app answers anyone), «Permitir MCP local» lets Lucía (and the feelings rules) use their tools on the phone. [on] of [total]
 * apps are on. [last]: what the last switch did; those only the person can switch on are listed, each opened with one tap.
 */
@Composable internal fun PhoneMcpControls(on: Int, total: Int, onIpc: (Boolean) -> Unit, local: Boolean, onLocal: (Boolean) -> Unit, last: SwitchedAll?) {
    HubCard {
        Text(stringResource(R.string.phone_mcp_control), color = HubColors.Text, fontSize = 18.sp)
        Text(stringResource(R.string.phone_mcp_control_hint), color = HubColors.Muted, fontSize = 13.sp)
        Toggle(R.string.phone_mcp_enable, R.string.phone_mcp_enable_hint, on > 0, onIpc)
        if (total > 0) Text(stringResource(R.string.phone_mcp_on_count, on, total), color = HubColors.Muted, fontSize = 13.sp)
        // Some on, some not: the switch would turn them all off, so what is missing has its own button.
        if (on in 1 until total) TextButton({ onIpc(true) }) { Text(stringResource(R.string.phone_mcp_enable_rest)) }
        last?.let { Switched(it) }
        Toggle(R.string.phone_mcp_local, R.string.phone_mcp_local_hint, local, onLocal)
    }
}

/** What «en todas» really did: how many are as asked, which wait for the person (one by one) and which did not answer. */
@Composable private fun Switched(s: SwitchedAll) {
    if (s.done.isNotEmpty()) Text(pluralStringResource(if (s.on) R.plurals.phone_mcp_all_on else R.plurals.phone_mcp_all_off, s.done.size, s.done.size), color = HubColors.Good, fontSize = 13.sp)
    if (s.person.isNotEmpty()) {
        Text(pluralStringResource(R.plurals.phone_mcp_all_person, s.person.size, s.person.size), color = HubColors.Gold, fontSize = 13.sp)
        s.person.forEach { OpenChannel(it.label, it.packageName) }
    }
    if (s.silent.isNotEmpty()) Text(stringResource(R.string.phone_mcp_all_silent, s.silent.joinToString(", ") { it.label }), color = HubColors.Bad, fontSize = 13.sp)
}

@Composable private fun Toggle(title: Int, hint: Int, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), color = HubColors.Text, fontSize = 16.sp)
            Text(stringResource(hint), color = HubColors.Muted, fontSize = 13.sp)
        }
        Switch(on, change, Modifier.padding(start = 8.dp))
    }
}
