package com.zirakusa.gatewayhub.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.data.HubState

/**
 * «Conectados»: who used the hub in the last 5 minutes (the owner token too) and the emergency switches: pause one link,
 * pause every link, or close the hub so that no AI is served at all. The phone's apps never go through the hub.
 */
@Composable fun ConnectedList(hub: HubState, setPaused: (String, Boolean) -> Unit, pauseAll: () -> Unit, setLockdown: (Boolean) -> Unit) {
    var confirmClose by remember { mutableStateOf(false) }
    HubCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.connected_hub), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
            if (hub.lockdown) Pill(stringResource(R.string.connected_closed), HubColors.Bad) else Pill(stringResource(R.string.connected_open), HubColors.Good)
        }
        Text(stringResource(if (hub.lockdown) R.string.connected_closed_hint else R.string.connected_open_hint),
            Modifier.padding(top = 6.dp), color = HubColors.Muted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            if (hub.lockdown) Button({ setLockdown(false) }) { Text(stringResource(R.string.connected_open_action)) }
            else Button({ confirmClose = true }, colors = ButtonDefaults.buttonColors(containerColor = HubColors.Bad)) {
                Text(stringResource(R.string.connected_close_action))
            }
        }
    }
    SectionTitle(stringResource(R.string.connected_now))
    val live = hub.connected
    if (live.isEmpty() && !hub.owner.online) EmptyState(Icons.Outlined.PeopleOutline, stringResource(R.string.connected_nobody_title),
        stringResource(R.string.connected_nobody))
    if (hub.owner.online) HubCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.connected_owner), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Pill(stringResource(R.string.connected_online), HubColors.Good)
        }
        Text(pluralStringResource(R.plurals.connected_calls_hour, hub.owner.callsHour, hub.owner.callsHour), color = HubColors.Muted, fontSize = 13.sp)
        Text(stringResource(R.string.connected_owner_hint), Modifier.padding(top = 6.dp), color = HubColors.Muted, fontSize = 13.sp)
    }
    live.forEach { agent ->
        HubCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(agent.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Pill(stringResource(R.string.connected_online), HubColors.Good)
            }
            Text(pluralStringResource(R.plurals.connected_calls_hour, agent.callsHour, agent.callsHour), color = HubColors.Muted, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                OutlinedButton({ setPaused(agent.id, true) }) { Text(stringResource(R.string.pause)) }
            }
        }
    }
    if (hub.agents.any { !it.paused }) OutlinedButton(pauseAll, Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(stringResource(R.string.connected_pause_all))
    }
    if (confirmClose) AlertDialog(onDismissRequest = { confirmClose = false },
        title = { Text(stringResource(R.string.connected_close_action)) },
        text = { Text(stringResource(R.string.connected_close_confirm)) },
        confirmButton = { TextButton({ confirmClose = false; setLockdown(true) }) { Text(stringResource(R.string.connected_close_action), color = HubColors.Bad) } },
        dismissButton = { TextButton({ confirmClose = false }) { Text(stringResource(R.string.cancel)) } })
}
