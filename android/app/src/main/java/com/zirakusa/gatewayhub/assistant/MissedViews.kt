package com.zirakusa.gatewayhub.assistant

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.forLanguageTag("es"))

/** «No reconocidas» in RS: what it is, and «Analizar todo con DeepSeek» for every phrase not yet saved. */
@Composable internal fun MissedHeader(missed: MissedLog, recovery: RecoveryControls?) = HubCard {
    Text(stringResource(R.string.missed_title), color = HubColors.Text, fontSize = 17.sp)
    Hint(stringResource(R.string.missed_hint))
    recovery?.lastSaved?.let { saved ->
        Text("«${saved.intent.said}» → ${saved.intent.intentId}", color = HubColors.Good, fontSize = 13.sp)
        RecoveryResult(saved.intent.said, recovery)
    }
    if (missed.items.isEmpty()) com.zirakusa.gatewayhub.ui.EmptyState(Icons.Outlined.CheckCircle, stringResource(R.string.missed_empty_title),
        stringResource(R.string.missed_empty))
    else recovery?.let { r ->
        val pending = missed.items.map { it.said }.filter { r.of(it) !is Recovery.Saved }
        OutlinedButton({ r.recover(pending) }, Modifier.padding(top = 6.dp), enabled = !r.analyzing && pending.isNotEmpty()) {
            if (r.analyzing) CircularProgressIndicator(Modifier.size(16.dp), color = HubColors.Gold, strokeWidth = 2.dp)
            else Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = HubColors.Gold)
            Text(stringResource(if (r.analyzing) R.string.missed_analyzing else R.string.missed_all), Modifier.padding(start = 6.dp))
        }
        if (!r.hasKey) Text(stringResource(R.string.recovery_fail_no_key), color = HubColors.Bad, fontSize = 13.sp)
    }
}

/**
 * One phrase Lucía did not understand: its date and reason, «Enviar a DeepSeek», «Eliminar» and DeepSeek's result. A tap
 * on the card (or «Asignar herramienta») opens the [ToolPicker]: the chosen tool is learned at once, without tokens; a
 * proposal can be approved with «Aprobar y guardar» («refuerzo humano»).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MissedCard(item: Missed, missed: MissedLog, recovery: RecoveryControls?) = HubCard {
    var picking by rememberSaveable(item.said) { mutableStateOf(false) }
    val context = LocalContext.current
    val learned = stringResource(R.string.human_learned)
    Column(Modifier.fillMaxWidth().then(if (recovery != null) Modifier.clickable(onClickLabel = stringResource(R.string.human_assign)) { picking = true } else Modifier)) {
        Text("«${item.said}»", color = HubColors.Text, fontSize = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val date = WHEN.format(Instant.ofEpochMilli(item.at).atZone(ZoneId.systemDefault()))
        val times = if (item.times > 1) pluralStringResource(R.plurals.missed_times, item.times, item.times) else null
        Text(listOfNotNull(date, reasonText(item.reason), times).joinToString(" · "), color = HubColors.Muted, fontSize = 12.sp)
    }
    recovery?.let { RecoveryResult(item.said, it, approve = true) }
    if (picking && recovery != null) ToolPicker(item.said, pick = { c ->
        picking = false
        recovery.approve(item.said, c.intent)
        if ((recovery.of(item.said) as? Recovery.Saved)?.human == true) Toast.makeText(context, learned, Toast.LENGTH_SHORT).show()
    }, dismiss = { picking = false })
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        recovery?.let { r ->
            val busy = r.of(item.said) is Recovery.Working
            OutlinedButton({ r.recover(listOf(item.said)) }, enabled = !busy) {
                Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = HubColors.Gold)
                Text(stringResource(R.string.missed_send), Modifier.padding(start = 6.dp))
            }
        }
        if (recovery != null) TextButton({ picking = true }) {
            Icon(Icons.Default.TouchApp, null, Modifier.size(18.dp), tint = HubColors.Gold)
            Text(stringResource(R.string.human_assign), Modifier.padding(start = 6.dp), color = HubColors.Gold)
        }
        TextButton({ missed.remove(item.said) }) {
            Icon(Icons.Default.Delete, null, Modifier.size(18.dp), tint = HubColors.Muted)
            Text(stringResource(R.string.missed_delete), Modifier.padding(start = 6.dp), color = HubColors.Muted)
        }
    }
}

@Composable private fun reasonText(reason: MissReason) = stringResource(when (reason) {
    MissReason.NO_MATCH -> R.string.missed_no_match
    MissReason.UNKNOWN_APP -> R.string.missed_unknown_app
    MissReason.MODEL_ERROR -> R.string.missed_model_error
    MissReason.MODEL_NO_ORDER -> R.string.missed_model_no_order
})
