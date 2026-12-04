package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors
import kotlin.math.roundToInt

/** Opens «Modelos» (to download or choose a local model) where a notice offers it; null in screenshots without one. */
internal val LocalOpenModels = staticCompositionLocalOf<(() -> Unit)?> { null }

/** DeepSeek's result for one phrase, in the chat under her answer: a dark card with a gold border. */
@Composable internal fun DeepSeekChatCard(said: String, recovery: RecoveryControls) =
    Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp)).background(HubColors.Card)
        .border(1.dp, HubColors.Gold.copy(alpha = 0.5f), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = HubColors.Gold)
            val local = when (val r = recovery.of(said)) {
                is Recovery.Found -> r.intent.by.local
                is Recovery.Saved -> r.intent.by.local
                is Recovery.Failed -> r.intent?.by?.local
                else -> null
            }
            Text(local?.let { stringResource(R.string.recovery_title_local, it) } ?: stringResource(R.string.recovery_title),
                Modifier.padding(start = 6.dp).weight(1f), color = HubColors.Gold, fontSize = 13.sp)
            // «Guardar»: keeps the intent with the phrases that pass, also when some failed validation.
            if (savable(recovery.of(said))) {
                IconButton({ recovery.saveValid(said) }, Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.BookmarkAdd, stringResource(R.string.recovery_save_valid), Modifier.size(20.dp), tint = HubColors.Gold)
                }
            }
        }
        RecoveryResult(said, recovery, retry = true)
    }

/**
 * What DeepSeek said about [said]: asking, the intent found (app, canonical phrase, variants, confidence) with «Guardar en
 * reglas», saved, or a clear notice of why not. Nothing is shown before it was asked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun RecoveryResult(said: String, recovery: RecoveryControls, retry: Boolean = false, approve: Boolean = false) {
    when (val r = recovery.of(said) ?: return) {
        Recovery.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = HubColors.Gold, strokeWidth = 2.dp)
            Text(stringResource(R.string.recovery_working), Modifier.padding(start = 8.dp), color = HubColors.Muted, fontSize = 14.sp)
        }
        is Recovery.Found -> {
            LocalNotice(r.intent.by)
            if (approve) Approval(said, r.intent, recovery)
            else { IntentLines(r.intent); GoldButton(stringResource(R.string.recovery_save)) { recovery.save(said) } }
        }
        is Recovery.Saved -> {
            IntentLines(r.intent)
            if (r.human) Text(stringResource(R.string.human_learned), color = HubColors.Gold, fontSize = 13.sp)
            Text(r.where?.let { pluralStringResource(R.plurals.recovery_saved, r.added, r.added, it + LearnedRules.FILE) }
                ?: pluralStringResource(R.plurals.recovery_saved_private, r.added, r.added),
                color = if (r.where != null) HubColors.Good else HubColors.Gold, fontSize = 13.sp)
        }
        is Recovery.Failed -> {
            r.intent?.let { LocalNotice(it.by); if (!approve) IntentLines(it) }
            if (!approve || r.intent == null) Text(failureText(r), color = HubColors.Bad, fontSize = 14.sp)
            r.reason?.let { Text(stringResource(R.string.recovery_reason, it), color = HubColors.Muted, fontSize = 13.sp) }
            if (approve) r.intent?.let { i ->
                Text(failureText(r), color = HubColors.Bad, fontSize = 14.sp)
                Approval(said, i, recovery)
            }
            val openModels = LocalOpenModels.current
            if (r.noLocal && openModels != null) {
                TextButton(openModels) { Text(stringResource(R.string.recovery_use_local), color = HubColors.Gold) }
            }
            if (retry && r.failure in setOf(RecoveryFailure.BUSY, RecoveryFailure.NETWORK, RecoveryFailure.FORMAT, RecoveryFailure.NO_KEY)) {
                TextButton({ recovery.recover(listOf(said)) }) { Text(stringResource(R.string.recovery_retry), color = HubColors.Gold) }
            }
        }
    }
}

/** «DeepSeek sin saldo: respondió el modelo local», when it did. */
@Composable private fun LocalNotice(by: Classifier) {
    val notice = by.notice ?: return
    Text(stringResource(R.string.recovery_local_notice, causeText(notice), by.local ?: ""), color = HubColors.Gold, fontSize = 13.sp)
}

/** Why DeepSeek was not used, in a few words. */
@Composable internal fun causeText(f: RecoveryFailure) = stringResource(when (f) {
    RecoveryFailure.NO_KEY -> R.string.cause_no_key
    RecoveryFailure.KEY -> R.string.cause_key
    RecoveryFailure.BALANCE -> R.string.cause_balance
    RecoveryFailure.BUSY -> R.string.cause_busy
    else -> R.string.cause_network
})

/**
 * «Refuerzo humano» on a proposal: the variants are chips the person taps to confirm (all at first; gold = kept) and
 * «Aprobar y guardar» keeps them as a verified rule, even when the strict validator refused them.
 */
@Composable private fun Approval(said: String, i: RecoveredIntent, recovery: RecoveryControls) {
    val chosen = remember(said, i) { mutableStateListOf(*i.variants.toTypedArray()) }
    IntentLines(i, chosen) { v -> if (v in chosen) chosen.remove(v) else chosen.add(v) }
    val context = LocalContext.current
    val done = stringResource(R.string.human_learned)
    GoldButton(stringResource(R.string.human_approve)) {
        recovery.approve(said, i.intentId, i.variants.filter { it in chosen })
        if ((recovery.of(said) as? Recovery.Saved)?.human == true) Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
    }
    Text(stringResource(R.string.human_approve_hint), color = HubColors.Muted, fontSize = 12.sp)
}

/** The intent, its app, the canonical phrase, the variants as small chips and the confidence. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun IntentLines(i: RecoveredIntent, chosen: List<String>? = null, toggle: ((String) -> Unit)? = null) {
    val app = Catalog.apps.firstOrNull { it.id == i.appTarget }?.name ?: stringResource(R.string.lucia)
    Text(stringResource(R.string.recovery_intent, i.intentId, app), color = HubColors.Text, fontSize = 14.sp)
    Text(stringResource(R.string.recovery_canonical, i.canonicalPhrase), color = HubColors.Muted, fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        i.variants.forEach { v ->
            val on = chosen != null && v in chosen
            val chip = Modifier.clip(RoundedCornerShape(50)).border(1.dp, if (on) HubColors.Gold else HubColors.Line, RoundedCornerShape(50))
                .then(if (on) Modifier.background(HubColors.Gold.copy(alpha = 0.16f)) else Modifier)
                .then(if (toggle != null) Modifier.clickable { toggle(v) } else Modifier)
                .padding(horizontal = if (toggle != null) 14.dp else 10.dp, vertical = if (toggle != null) 8.dp else 3.dp)
            Text(if (on) "✓ $v" else v, chip, color = if (on) HubColors.Gold else HubColors.Text, fontSize = if (toggle != null) 14.sp else 12.sp)
        }
    }
    Text(stringResource(R.string.recovery_confidence, (i.confidence * 100).roundToInt()), color = HubColors.Muted, fontSize = 12.sp)
}

@Composable internal fun failureText(f: Recovery.Failed): String = when (f.failure) {
    RecoveryFailure.NO_KEY -> stringResource(if (f.noLocal) R.string.recovery_fail_no_key_no_local else R.string.recovery_fail_no_key)
    RecoveryFailure.KEY -> stringResource(R.string.dataset_fail_key)
    RecoveryFailure.BALANCE -> stringResource(R.string.dataset_fail_balance) + noLocal(f)
    RecoveryFailure.BUSY -> stringResource(R.string.dataset_fail_busy) + noLocal(f)
    RecoveryFailure.NETWORK -> stringResource(R.string.dataset_fail_network) + noLocal(f)
    RecoveryFailure.FORMAT -> stringResource(R.string.dataset_fail_format)
    RecoveryFailure.NO_MATCH -> stringResource(R.string.recovery_fail_no_match)
    RecoveryFailure.LOW_CONFIDENCE -> f.intent?.let { stringResource(R.string.recovery_fail_low, it.intentId, (it.confidence * 100).roundToInt()) }
        ?: stringResource(R.string.recovery_fail_no_match)
    RecoveryFailure.VARIANTS -> f.detail?.let { stringResource(R.string.recovery_fail_variant, it) } ?: stringResource(R.string.recovery_fail_variants)
    RecoveryFailure.COLLISION -> stringResource(R.string.recovery_fail_collision, f.detail ?: "")
    RecoveryFailure.NOT_ALLOWED -> stringResource(R.string.recovery_fail_not_allowed)
    RecoveryFailure.REJECTED -> f.detail?.let { stringResource(R.string.recovery_fail_rejected_one, it) } ?: stringResource(R.string.recovery_fail_rejected)
    RecoveryFailure.STORAGE -> stringResource(R.string.dataset_fail_storage)
}

@Composable private fun noLocal(f: Recovery.Failed) = if (f.noLocal) " " + stringResource(R.string.recovery_no_local) else ""
