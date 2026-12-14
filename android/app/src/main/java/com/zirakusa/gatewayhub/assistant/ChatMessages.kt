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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.ArkaOrb
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.ReplyBubbleShape
import com.zirakusa.gatewayhub.ui.UserBubbleShape
import com.zirakusa.gatewayhub.ui.glass

/** The small «⋯» next to a message: the same popover as holding the message. */
@Composable private fun ActionsButton(description: String, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(36.dp)) { Icon(Icons.Default.MoreHoriz, description, tint = HubColors.Muted) }

/** Holding the bubble opens its popover; screen readers get the same actions. */
private fun Modifier.holdToOpen(key: Any, label: String, open: () -> Unit) =
    pointerInput(key) { detectTapGestures(onLongPress = { open() }) }
        .semantics { customActions = listOf(CustomAccessibilityAction(label) { open(); true }) }

/** What the person said (current‑coloured bubble, right; a wave when spoken): Copiar, Reenviar / Reintentar, Editar. */
@Composable internal fun UserMessage(turn: Turn, key: String, state: AssistantState, menus: ChatMenus, idle: Boolean) {
    val open = menus.open == key
    val label = stringResource(R.string.chat_message_actions)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        ActionsButton(label) { menus.open = key }
        Box {
            Row(Modifier.widthIn(max = 290.dp).clip(UserBubbleShape).background(HubColors.Current)
                .holdToOpen(key, label) { menus.open = key }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (turn.byVoice) Icon(Icons.Default.GraphicEq, null, Modifier.padding(end = 6.dp).size(16.dp), tint = HubColors.Background)
                Text(turn.heard, color = HubColors.Background, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
            }
            ChatPopover(open, menus::close) {
                PopoverItem(stringResource(R.string.chat_copy), Icons.Default.ContentCopy, menus, onClick = copyMessage(turn.said))
                PopoverItem(stringResource(R.string.chat_retry), Icons.Default.Replay, menus, idle) { state.retry(turn) }
                PopoverItem(stringResource(R.string.chat_edit), Icons.Default.Edit, menus) { state.edit(turn) }
                DeepSeekItem(turn, state, menus)
            }
        }
    }
}

/** Her answer (glass bubble next to her still orb, left): Copiar, Regenerar, Leer en voz alta, Ver origen / regla. */
@Composable internal fun ReplyMessage(turn: Turn, key: String, state: AssistantState, menus: ChatMenus, idle: Boolean) {
    val res = LocalResources.current
    val reply = Talk.text(turn.reply, res)
    val open = menus.open == key
    var origin by remember(open) { mutableStateOf(false) }
    val label = stringResource(R.string.chat_reply_actions)
    Row(verticalAlignment = Alignment.Top) {
      // Her orb (still: a long chat runs no animations) next to a glass bubble.
      ArkaOrb(Modifier.padding(top = 2.dp, end = 8.dp), size = 28.dp, animated = false)
      Column {
        Box {
            Column(Modifier.widthIn(max = 290.dp).glass(ReplyBubbleShape, alpha = 0.9f)
                .holdToOpen(key, label) { menus.open = key }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(reply, color = if (turn.ok) HubColors.Text else HubColors.Bad, fontSize = 15.sp, lineHeight = 21.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (turn.ok) HubColors.Gold else HubColors.Bad))
                    Text(listOfNotNull(Talk.label(turn.command.action, res), turn.app?.name, "${turn.millis} ms").distinct().joinToString(" · "),
                        Modifier.padding(start = 6.dp), color = HubColors.Muted, fontSize = 11.sp, letterSpacing = 0.2.sp)
                }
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
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(Icons.Default.Menu, stringResource(R.string.assistant_menu), size = 42.dp, onClick = showMenu)
        // Her living orb: it swells while she listens and turns faster while she works.
        val busy = state.local?.busy == true || state.executingStone || state.api?.busy == true
        ArkaOrb(Modifier.padding(start = 6.dp), size = 44.dp, energy = if (state.listening) state.level else 0f, busy = busy)
        Column(Modifier.weight(1f).padding(start = 2.dp)) {
            Text(state.name.shown, color = HubColors.Text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            val h = state.health
            Text(if (h.total == 0) stringResource(R.string.assistant_hint)
                else pluralStringResource(R.plurals.assistant_health, h.total, h.total, h.understood, h.done, h.averageMs),
                color = HubColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Box {
            CircleButton(Icons.Default.AutoAwesome, stringResource(R.string.chat_quick), size = 42.dp, tint = HubColors.Gold) { menus.open = QUICK }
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
            CircleButton(Icons.Default.MoreVert, stringResource(R.string.chat_more), size = 42.dp) { menus.open = MORE }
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
