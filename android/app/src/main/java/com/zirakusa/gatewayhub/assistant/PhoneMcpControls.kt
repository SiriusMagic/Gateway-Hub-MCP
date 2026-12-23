package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors

/**
 * Arka › MCP, on top: the family's signed IPC. «Conexión IPC en todas» turns every app's channel on or off at once (off:
 * no app answers anyone), «Permitir MCP local» lets Lucía (and the feelings rules) use their tools on the phone. [switched] is how many apps the last switch changed.
 */
@Composable internal fun PhoneMcpControls(ipc: Boolean, onIpc: (Boolean) -> Unit, local: Boolean, onLocal: (Boolean) -> Unit, switched: Int?) {
    HubCard {
        Text(stringResource(R.string.phone_mcp_control), color = HubColors.Text, fontSize = 18.sp)
        Text(stringResource(R.string.phone_mcp_control_hint), color = HubColors.Muted, fontSize = 13.sp)
        Toggle(R.string.phone_mcp_enable, R.string.phone_mcp_enable_hint, ipc, onIpc)
        switched?.let { Text(pluralStringResource(R.plurals.phone_mcp_switched, it, it), color = HubColors.Good, fontSize = 13.sp) }
        Toggle(R.string.phone_mcp_local, R.string.phone_mcp_local_hint, local, onLocal)
    }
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
