package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors

/** The small «⋯» next to a message: the same popover as holding the message. */
@Composable private fun ActionsButton(description: String, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(36.dp)) { Icon(Icons.Default.MoreHoriz, description, tint = HubColors.Muted) }

/** Holding the bubble opens its popover; screen readers get the same actions. */
private fun Modifier.holdToOpen(key: Any, label: String, open: () -> Unit) =
    pointerInput(key) { detectTapGestures(onLongPress = { open() }) }
        .semantics { customActions = listOf(CustomAccessibilityAction(label) { open(); true }) }

/** What the person said (gold bubble, right): Copiar, Reenviar / Reintentar, Editar. */
@Composable internal fun UserMessage(turn: Turn, key: String, state: AssistantState, menus: ChatMenus, idle: Boolean) {
    val open = menus.open == key
    val label = stringResource(R.string.chat_message_actions)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        ActionsButton(label) { menus.open = key }
        Box {
            Text((if (turn.byVoice) "🎙 " else "") + turn.heard,
                Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(18.dp)).background(HubColors.Gold)
                    .holdToOpen(key, label) { menus.open = key }.padding(horizontal = 14.dp, vertical = 8.dp),
                color = HubColors.Background, fontSize = 15.sp)
            ChatPopover(open, menus::close) {
                PopoverItem(stringResource(R.string.chat_copy), Icons.Default.ContentCopy, menus, onClick = copyMessage(turn.said))
                PopoverItem(stringResource(R.string.chat_retry), Icons.Default.Replay, menus, idle) { state.retry(turn) }
                PopoverItem(stringResource(R.string.chat_edit), Icons.Default.Edit, menus) { state.edit(turn) }
                DeepSeekItem(turn, state, menus)
            }
        }
    }
}

/** Her answer (dark bubble, left): Copiar, Regenerar, Leer en voz alta, Ver origen / regla. */
@Composable internal fun ReplyMessage(turn: Turn, key: String, state: AssistantState, menus: ChatMenus, idle: Boolean) {
    val res = LocalResources.current
    val reply = Talk.text(turn.reply, res)
    val open = menus.open == key
    var origin by remember(open) { mutableStateOf(false) }
    val label = stringResource(R.string.chat_reply_actions)
    Column {
        Box {
            Column(Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(HubColors.Card)
                .holdToOpen(key, label) { menus.open = key }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(reply, color = if (turn.ok) HubColors.Text else HubColors.Bad, fontSize = 15.sp)
                Text(listOfNotNull(Talk.label(turn.command.action, res), turn.app?.name, "${turn.millis} ms").distinct().joinToString(" · "),
                    color = HubColors.Muted, fontSize = 11.sp)
            }
            ChatPopover(open, menus::close) {
                if (origin) OriginPanel(turn, state.name.shown, state.memory?.where, state.dataset?.where)
                else {
                    PopoverItem(stringResource(R.string.chat_copy), Icons.Default.ContentCopy, menus, onClick = copyMessage(reply))
                    PopoverItem(stringResource(R.string.chat_regenerate), Icons.Default.Refresh, menus, idle) { state.regenerate(turn) }
                    DeepSeekItem(turn, state, menus)
                    PopoverItem(stringResource(R.string.chat_read), Icons.AutoMirrored.Filled.VolumeUp, menus) { state.read(turn) }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_origin), color = HubColors.Text, fontSize = 15.sp) },
                        onClick = { origin = true },
                        leadingIcon = { Icon(Icons.Default.Info, null, tint = HubColors.Gold) },
                    )
                }
            }
        }
        ActionsButton(label) { menus.open = key }
    }
}

/** «Regenerar con DeepSeek»: only when DeepSeek is set up in Arka (the key is checked when tapped). */
@Composable private fun DeepSeekItem(turn: Turn, state: AssistantState, menus: ChatMenus) {
    val recovery = state.recovery ?: return
    PopoverItem(stringResource(R.string.chat_deepseek), Icons.Default.AutoAwesome, menus, recovery.of(turn.said) !is Recovery.Working,
        hint = stringResource(R.string.chat_deepseek_hint)) { state.deepSeek(turn) }
}

/**
 * The top bar: hamburger menu, her name and health, then just two buttons. «Acciones rápidas» (Nuevo chat, Regenerar
 * último turno) and «Más opciones» (Guardar chat, Respuestas en voz), each in its own popover.
 */
@Composable internal fun ChatTopBar(state: AssistantState, actions: AssistantActions, menus: ChatMenus, showMenu: () -> Unit, idle: Boolean) =
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(showMenu) { Icon(Icons.Default.Menu, stringResource(R.string.assistant_menu), tint = HubColors.Text) }
        Column(Modifier.weight(1f)) {
            Text(state.name.shown, color = HubColors.Text, fontSize = 24.sp)
            val h = state.health
            Text(if (h.total == 0) stringResource(R.string.assistant_hint)
                else pluralStringResource(R.plurals.assistant_health, h.total, h.total, h.understood, h.done, h.averageMs),
                color = HubColors.Muted, fontSize = 12.sp, maxLines = 1)
        }
        Box {
            IconButton({ menus.open = QUICK }) { Icon(Icons.Default.AutoAwesome, stringResource(R.string.chat_quick), tint = HubColors.Gold) }
            ChatPopover(menus.open == QUICK, menus::close) {
                PopoverItem(stringResource(R.string.chat_new), Icons.Default.AddComment, menus, idle && state.turns.isNotEmpty(),
                    hint = stringResource(R.string.chat_new_hint)) { state.newChat() }
                PopoverItem(stringResource(R.string.chat_regenerate_last), Icons.Default.Refresh, menus, idle && state.last != null) {
                    state.regenerateLast()
                }
            }
        }
        Box {
            val save = rememberSaveChat(state)
            IconButton({ menus.open = MORE }) { Icon(Icons.Default.MoreVert, stringResource(R.string.chat_more), tint = HubColors.Muted) }
            ChatPopover(menus.open == MORE, menus::close) {
                PopoverItem(stringResource(R.string.chat_save), Icons.Default.Save, menus, save != null) { save?.invoke() }
                // Only in «Modelo»: the phone's model stops answering and leaves memory until «Reanudar modelo».
                if (state.chat == ChatKind.MODEL) PopoverItem(stringResource(if (state.modelPaused) R.string.chat_model_resume else R.string.chat_model_pause),
                    if (state.modelPaused) Icons.Default.PlayArrow else Icons.Default.Pause, menus,
                    hint = stringResource(if (state.modelPaused) R.string.chat_model_paused_hint else R.string.chat_model_pause_hint)) {
                    state.pauseModel(!state.modelPaused)
                }
                PopoverItem(stringResource(R.string.chat_voice), if (state.voiceAnswers) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                    menus, hint = stringResource(if (state.voiceAnswers) R.string.voice_on else R.string.voice_off)) {
                    actions.setVoice(!state.voiceAnswers)
                }
            }
        }
    }

private const val QUICK = "quick"
private const val MORE = "more"
