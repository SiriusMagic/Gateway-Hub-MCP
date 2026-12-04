package com.zirakusa.gatewayhub.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The popover surface: a step above the cards, with a subtle border, so it never blends into the history behind it. */
internal val PopoverColor = Color(0xFF292633)

/**
 * Which popover is open on the chat screen (one at a time). It closes when an option is chosen, on a tap outside
 * (the popup's own dismiss) and as soon as the conversation scrolls.
 */
internal class ChatMenus {
    var open by mutableStateOf<String?>(null)
    fun close() { open = null }
}

/** A floating contextual menu: dark elevated surface, rounded, subtle border. */
@Composable internal fun ChatPopover(expanded: Boolean, onDismiss: () -> Unit, offset: DpOffset = DpOffset(0.dp, 4.dp),
    content: @Composable ColumnScope.() -> Unit) =
    DropdownMenu(expanded, onDismiss, offset = offset, shape = RoundedCornerShape(16.dp), containerColor = PopoverColor,
        tonalElevation = 0.dp, shadowElevation = 12.dp, border = BorderStroke(1.dp, HubColors.Line), content = content)

/** One action in a popover; choosing it closes the popover first. */
@Composable internal fun PopoverItem(text: String, icon: ImageVector, menus: ChatMenus, enabled: Boolean = true, hint: String? = null,
    onClick: () -> Unit) =
    DropdownMenuItem(
        text = {
            Column {
                Text(text, color = if (enabled) HubColors.Text else HubColors.Muted, fontSize = 15.sp)
                hint?.let { Text(it, color = HubColors.Muted, fontSize = 12.sp) }
            }
        },
        onClick = { menus.close(); onClick() },
        enabled = enabled,
        leadingIcon = { Icon(icon, null, tint = if (enabled) HubColors.Gold else HubColors.Muted) },
    )

/** «Ver origen / regla», shown briefly inside the same popover. */
@Composable internal fun OriginPanel(turn: Turn, name: String, savedIn: String?, datasetIn: String?) =
    Column(Modifier.widthIn(max = 280.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(stringResource(R.string.origin_title), color = HubColors.Gold, fontSize = 13.sp)
        Text(originText(turn, name, savedIn, datasetIn), color = HubColors.Text, fontSize = 15.sp)
        if (turn.asked != null && turn.asked != turn.heard) {
            Text(stringResource(R.string.origin_translated, turn.asked, turn.heard), color = HubColors.Muted, fontSize = 13.sp)
        }
        val res = LocalResources.current
        Text(listOfNotNull(Talk.label(turn.command.action, res), turn.app?.name, stringResource(R.string.origin_time, turn.millis))
            .distinct().joinToString(" · "), color = HubColors.Muted, fontSize = 12.sp)
    }

@Composable private fun originText(turn: Turn, name: String, savedIn: String?, datasetIn: String?) = when (turn.source) {
    TurnSource.RULE -> stringResource(R.string.origin_rule, name)
    TurnSource.DATASET -> datasetIn?.let { stringResource(R.string.origin_dataset_shared, it + IntentDataset.FILE) }
        ?: stringResource(R.string.origin_dataset_private, IntentDataset.FILE)
    TurnSource.LEARNED -> savedIn?.let { stringResource(R.string.origin_learned_shared, it + LearnedIntents.FILE) }
        ?: stringResource(R.string.origin_learned_private)
    TurnSource.LOCAL_MODEL -> turn.model?.let { stringResource(R.string.origin_model, it) } ?: stringResource(R.string.origin_model_unknown)
    TurnSource.HUB -> stringResource(R.string.origin_hub)
    TurnSource.API -> stringResource(R.string.origin_api, turn.model ?: "API")
    TurnSource.SAVED -> datasetIn?.let { stringResource(R.string.origin_saved_shared, it + LearnedRules.FILE) }
        ?: stringResource(R.string.origin_saved_private, LearnedRules.FILE)
    TurnSource.HUMAN -> stringResource(R.string.origin_human, (datasetIn ?: "") + LearnedRules.FILE)
}

/** Copies [text] (marked as chat text); Android 13+ shows its own confirmation. */
@Composable internal fun copyMessage(text: String): () -> Unit {
    val context = LocalContext.current
    val label = stringResource(R.string.chat_copy)
    return {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(label, text))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
    }
}

/** «Guardar chat» as a text file the person places; null while there is nothing to save or a save is under way. */
@Composable internal fun rememberSaveChat(state: AssistantState): (() -> Unit)? {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var snapshot by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val chat = snapshot
        snapshot = null
        if (uri != null && chat != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val stream = context.contentResolver.openOutputStream(uri) ?: throw IOException()
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(chat) }
                    true
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            Toast.makeText(context, if (saved) R.string.chat_saved else R.string.chat_save_failed, Toast.LENGTH_SHORT).show()
        }
    }
    val speaker = state.name.shown
    val user = stringResource(R.string.chat_you)
    if (state.turns.isEmpty() || snapshot != null) return null
    return {
        snapshot = state.turns.joinToString("\n\n") { turn ->
            "$user\n" + turn.heard + "\n\n$speaker\n" + Talk.text(turn.reply, resources)
        }
        save.launch("Chat-" + speaker + "-" + java.time.LocalDate.now() + ".txt")
    }
}
