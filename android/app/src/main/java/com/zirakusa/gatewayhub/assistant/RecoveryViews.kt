package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors
import kotlin.math.roundToInt

/** DeepSeek's result for one phrase, in the chat under her answer: a dark card with a gold border. */
@Composable internal fun DeepSeekChatCard(said: String, recovery: RecoveryControls) =
    Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp)).background(HubColors.Card)
        .border(1.dp, HubColors.Gold.copy(alpha = 0.5f), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = HubColors.Gold)
            Text(stringResource(R.string.recovery_title), Modifier.padding(start = 6.dp), color = HubColors.Gold, fontSize = 13.sp)
        }
        RecoveryResult(said, recovery, retry = true)
    }

/**
 * What DeepSeek said about [said]: asking, the intent found (app, canonical phrase, variants, confidence) with «Guardar en
 * reglas», saved, or a clear notice of why not. Nothing is shown before it was asked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun RecoveryResult(said: String, recovery: RecoveryControls, retry: Boolean = false) {
    when (val r = recovery.of(said) ?: return) {
        Recovery.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = HubColors.Gold, strokeWidth = 2.dp)
            Text(stringResource(R.string.recovery_working), Modifier.padding(start = 8.dp), color = HubColors.Muted, fontSize = 14.sp)
        }
        is Recovery.Found -> {
            IntentLines(r.intent)
            GoldButton(stringResource(R.string.recovery_save)) { recovery.save(said) }
        }
        is Recovery.Saved -> {
            IntentLines(r.intent)
            Text(r.where?.let { pluralStringResource(R.plurals.recovery_saved, r.added, r.added, it + IntentDataset.FILE) }
                ?: pluralStringResource(R.plurals.recovery_saved_private, r.added, r.added),
                color = if (r.where != null) HubColors.Good else HubColors.Gold, fontSize = 13.sp)
        }
        is Recovery.Failed -> {
            Text(failureText(r), color = HubColors.Bad, fontSize = 14.sp)
            if (retry && r.failure in setOf(RecoveryFailure.BUSY, RecoveryFailure.NETWORK, RecoveryFailure.FORMAT, RecoveryFailure.NO_KEY)) {
                TextButton({ recovery.recover(listOf(said)) }) { Text(stringResource(R.string.recovery_retry), color = HubColors.Gold) }
            }
        }
    }
}

/** The intent, its app, the canonical phrase, the variants as small chips and the confidence. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun IntentLines(i: RecoveredIntent) {
    val app = Catalog.apps.firstOrNull { it.id == i.appTarget }?.name ?: stringResource(R.string.lucia)
    Text(stringResource(R.string.recovery_intent, i.intentId, app), color = HubColors.Text, fontSize = 14.sp)
    Text(stringResource(R.string.recovery_canonical, i.canonicalPhrase), color = HubColors.Muted, fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        i.variants.forEach { v ->
            Text(v, Modifier.border(1.dp, HubColors.Line, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                color = HubColors.Text, fontSize = 12.sp)
        }
    }
    Text(stringResource(R.string.recovery_confidence, (i.confidence * 100).roundToInt()), color = HubColors.Muted, fontSize = 12.sp)
}

@Composable internal fun failureText(f: Recovery.Failed): String = when (f.failure) {
    RecoveryFailure.NO_KEY -> stringResource(R.string.recovery_fail_no_key)
    RecoveryFailure.KEY -> stringResource(R.string.dataset_fail_key)
    RecoveryFailure.BALANCE -> stringResource(R.string.dataset_fail_balance)
    RecoveryFailure.BUSY -> stringResource(R.string.dataset_fail_busy)
    RecoveryFailure.NETWORK -> stringResource(R.string.dataset_fail_network)
    RecoveryFailure.FORMAT -> stringResource(R.string.dataset_fail_format)
    RecoveryFailure.NO_MATCH -> f.intent?.let { stringResource(R.string.recovery_fail_low, it.intentId, (it.confidence * 100).roundToInt()) }
        ?: stringResource(R.string.recovery_fail_no_match)
    RecoveryFailure.NOT_ALLOWED -> stringResource(R.string.recovery_fail_not_allowed)
    RecoveryFailure.REJECTED -> stringResource(R.string.recovery_fail_rejected)
    RecoveryFailure.STORAGE -> stringResource(R.string.dataset_fail_storage)
}
