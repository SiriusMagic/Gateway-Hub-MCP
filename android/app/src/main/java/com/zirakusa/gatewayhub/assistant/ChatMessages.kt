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
import androidx.compose.material.icons.filled.AttachFile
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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PictureAsPdf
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
import com.zirakusa.gatewayhub.ui.ReasoningBlock
import com.zirakusa.gatewayhub.ui.UserBubbleShape

/** The small «⋯» next to a message: the same popover as holding the message. */
@Composable private fun ActionsButton(description: String, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(36.dp)) { Icon(Icons.Default.MoreHoriz, description, tint = HubColors.Muted) }

/** Holding the bubble opens its popover; screen readers get the same actions. */
private fun Modifier.holdToOpen(key: Any, label: String, open: () -> Unit) =
    pointerInput(key) { detectTapGestures(onLongPress = { open() }) }
        .semantics { customActions = listOf(CustomAccessibilityAction(label) { open(); true }) }

// Adaptado de PocketPal (MIT): Bubble, TextMessage and AssistantTurnFooter of src/components. Copyright (c) 2024 Asghar
// Ghorbani. See assets/licenses/PocketPal.txt.

/** What the person said (grey bubble, radius 15, right; a wave when spoken; what they attached above): Copiar, Reintentar, Editar. */
@Composable internal fun UserMessage(turn: Turn, key: String, state: AssistantState, menus: ChatMenus, idle: Boolean) {
    val open = menus.open == key
    val label = stringResource(R.string.chat_message_actions)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        ActionsButton(label) { menus.open = key }
        Box {
          Column(horizontalAlignment = Alignment.End) {
            if (turn.attachments.isNotEmpty()) AttachedNames(turn.attachments)
            Row(Modifier.widthIn(max = 320.dp).clip(UserBubbleShape).background(HubColors.UserBubble)
                .holdToOpen(key, label) { menus.open = key }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (turn.byVoice) Icon(Icons.Default.GraphicEq, null, Modifier.padding(end = 6.dp).size(16.dp), tint = HubColors.Muted)
                Text(turn.heard, color = HubColors.Text, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
            }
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

/**
 * Her answer: no bubble, almost the full width; the model's reasoning folded above it; under it the footer (copy, what
 * answered and its numbers, «⋯»): Copiar, Regenerar, Leer en voz alta, Ver origen / regla.
 */
@Composable internal fun ReplyMessage(turn: Turn, key: String, state: AssistantState, menus: ChatMenus, idle: Boolean) {
    val res = LocalResources.current
    val reply = Talk.text(turn.reply, res)
    val open = menus.open == key
    var origin by remember(open) { mutableStateOf(false) }
    val label = stringResource(R.string.chat_reply_actions)
    Column(Modifier.fillMaxWidth()) {
        turn.reasoning?.let { ReasoningBlock(it, live = false, title = stringResource(R.string.reasoning_title)) }
        Box {
            // A model's words (the phone's or the API's) in Markdown; Lucía's own answers stay plain.
            if (turn.ok && turn.reply.say == Say.GENERATED) com.zirakusa.gatewayhub.ui.MarkdownText(reply,
                Modifier.fillMaxWidth().holdToOpen(key, label) { menus.open = key })
            else Text(reply, Modifier.fillMaxWidth().holdToOpen(key, label) { menus.open = key }, color = if (turn.ok) HubColors.Text else HubColors.Bad,
                fontSize = 16.sp, lineHeight = 24.sp)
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
        // The footer: copy (16 dp icon in a 44 dp target), what answered and its numbers (10 sp), then «⋯».
        Row(verticalAlignment = Alignment.CenterVertically) {
            val copy = copyMessage(reply)
            IconButton(copy, Modifier.size(44.dp)) { Icon(Icons.Default.ContentCopy, stringResource(R.string.chat_copy), Modifier.size(16.dp), tint = HubColors.Muted) }
            Text(listOfNotNull(Talk.label(turn.command.action, res), turn.app?.name, turn.metrics?.label() ?: "${turn.millis} ms").distinct().joinToString(" · "),
                Modifier.weight(1f, fill = false), color = if (turn.ok) HubColors.Muted else HubColors.Bad, fontSize = 10.sp, lineHeight = 14.sp)
            ActionsButton(label) { menus.open = key }
        }
    }
}

/** The names of what was attached, as small chips over the person's bubble. */
@Composable private fun AttachedNames(names: List<String>) =
    Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        names.take(3).forEach { n ->
            Row(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(HubColors.Raised)
                .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AttachFile, null, Modifier.size(12.dp), tint = HubColors.Muted)
                Text(n, Modifier.widthIn(max = 120.dp), color = HubColors.Muted, fontSize = 11.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        if (names.size > 3) Text("+${names.size - 3}", color = HubColors.Muted, fontSize = 11.sp)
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
        ArkaOrb(Modifier.padding(start = 6.dp), size = 36.dp, energy = if (state.listening) state.level else 0f, busy = busy)
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(state.name.shown, color = HubColors.Text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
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
            var sheet by remember { mutableStateOf(false) }
            if (sheet) state.local?.let { GenerationSheet(it) { sheet = false } }
            CircleButton(Icons.Default.MoreVert, stringResource(R.string.chat_more), size = 42.dp) { menus.open = MORE }
            ChatPopover(menus.open == MORE, menus::close) {
                // PocketPal's «ajustes de generación»: the chosen model's sampling, context, threads and system prompt.
                if (state.chat == ChatKind.MODEL && state.local?.models?.currentId != null)
                    PopoverItem(stringResource(R.string.gen_title), Icons.Default.Tune, menus, idle) { sheet = true }
                PopoverItem(stringResource(R.string.chat_save), Icons.Default.Save, menus, save != null) { save?.invoke() }
                val pdf = rememberExportPdf(state)
                PopoverItem(stringResource(R.string.export_pdf), Icons.Default.PictureAsPdf, menus, pdf != null) { pdf?.invoke() }
                val context = androidx.compose.ui.platform.LocalContext.current
                val text = chatText(state)
                PopoverItem(stringResource(R.string.export_share), Icons.Default.Share, menus, state.turns.isNotEmpty()) { shareChat(context, text) }
                // Token use of this chat: exact for the phone's model, estimated for the API.
                val use = ChatExport.usage(state.turns)
                if (use.exact + use.estimated > 0) PopoverItem(stringResource(R.string.export_tokens, use.exact, use.estimated),
                    Icons.Default.DataUsage, menus, enabled = false) {}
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
