package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors

private const val PLUS = "plus"
private const val MODELS = "models"

/** «Asistente» | «Modelo» | «API» | «Contratos»: each chat with its own answerer. */
@Composable internal fun ChatTabs(state: AssistantState, actions: AssistantActions, enabled: Boolean) {
    val current = state.chat ?: return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChatKind.entries.forEach { kind ->
            val on = kind == current
            Text(stringResource(when (kind) { ChatKind.ASSISTANT -> R.string.chat_assistant; ChatKind.MODEL -> R.string.chat_model; ChatKind.API -> R.string.chat_api; ChatKind.CONTRACTS -> R.string.chat_contracts }),
                Modifier.clip(CircleShape).background(if (on) HubColors.Gold else HubColors.Card)
                    .clickable(enabled = enabled && !on) { state.openChat(kind); actions.chatChosen(kind) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                color = if (on) HubColors.Background else HubColors.Text, fontSize = 14.sp)
        }
    }
}

/**
 * The box to write in and, under it, «+» (new chat, models), the model's name (a list to switch when there are several),
 * the microphone and «Enviar». In «Modelo» without a model, sending opens «Modelos» instead.
 */
@Composable internal fun ChatBar(state: AssistantState, actions: AssistantActions, menus: ChatMenus, busy: Boolean, idle: Boolean) {
    val listening = state.listening
    // «Modelo» without a model opens «Modelos»; «API» without a key opens Ajustes (DeepSeek or your own server).
    val needsModel = state.chat == ChatKind.MODEL && !state.chatModelReady
    val needsApi = state.chat == ChatKind.API && !state.chatApiReady
    val needs = needsModel || needsApi
    fun setUp() { if (needsModel) state.openModels() else state.openSettings(SettingsSection.API) }
    fun send() { if (needs) setUp() else if (state.typed.isNotBlank()) state.sendTyped() }
    Column(Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(24.dp)).background(HubColors.Card).padding(8.dp)) {
        OutlinedTextField(state.typed, { state.typed = it.take(200) }, Modifier.fillMaxWidth(), maxLines = 4, enabled = !busy && !listening,
            placeholder = { Text(stringResource(when { needsModel -> R.string.chat_model_needed; needsApi -> R.string.chat_api_needed
                state.chat == ChatKind.MODEL && state.modelPaused -> R.string.chat_model_paused; else -> R.string.assistant_write })) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                Round(Icons.Default.Add, stringResource(R.string.chat_more_options), HubColors.Background, HubColors.Text) { menus.open = PLUS }
                ChatPopover(menus.open == PLUS, menus::close) {
                    PopoverItem(stringResource(R.string.chat_new), Icons.Default.AddComment, menus, idle && state.turns.isNotEmpty(),
                        hint = stringResource(R.string.chat_new_hint)) { state.newChat() }
                    PopoverItem(stringResource(R.string.local_models), Icons.Default.Apps, menus) { state.openModels() }
                }
            }
            ModelChip(state, menus, Modifier)
            Spacer(Modifier.weight(1f))
            Box(Modifier.scale(1f + 0.2f * state.level)) {
                Round(if (listening) Icons.Default.Stop else Icons.Default.Mic, stringResource(if (listening) R.string.stop_listening else R.string.speak),
                    if (listening) HubColors.Gold else HubColors.Background, if (listening) HubColors.Background else HubColors.Text, enabled = !busy) {
                    if (needs) setUp() else if (listening) actions.stop() else actions.listen()
                }
            }
            Round(Icons.Default.ArrowUpward, stringResource(R.string.send), HubColors.Gold, HubColors.Background,
                enabled = !busy && !listening && (state.typed.isNotBlank() || needs)) { send() }
        }
    }
}

/** The model that answers: its name, and the others ready on the phone to switch to («Más…» opens «Modelos»). */
@Composable private fun ModelChip(state: AssistantState, menus: ChatMenus, modifier: Modifier) = Box(modifier) {
    val models = state.local?.models
    val name = when (state.chat) {
        ChatKind.ASSISTANT -> stringResource(R.string.chat_rules_name)
        ChatKind.API -> state.api?.takeIf { it.ready }?.name ?: stringResource(R.string.chat_no_api)
        ChatKind.CONTRACTS -> stringResource(R.string.chat_contracts_name)
        else -> (models?.currentName ?: stringResource(R.string.chat_no_model)) + if (state.modelPaused) " · " + stringResource(R.string.chat_paused) else ""
    }
    Row(Modifier.clip(CircleShape).background(HubColors.Background).clickable { menus.open = MODELS }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.widthIn(max = 170.dp), color = HubColors.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    ChatPopover(menus.open == MODELS, menus::close) {
        if (state.chat == ChatKind.API) {
            PopoverItem(stringResource(R.string.chat_api_setup), Icons.Default.Apps, menus) { state.openSettings(SettingsSection.API) }
            return@ChatPopover
        }
        models?.takeIf { it.supported }?.choices().orEmpty().forEach { m ->
            PopoverItem(m.name, if (m.selected) Icons.Default.Check else Icons.Default.Memory, menus) { models?.choose(m) }
        }
        PopoverItem(stringResource(R.string.chat_models_more), Icons.Default.Apps, menus) { state.openModels() }
    }
}

@Composable private fun Round(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, background: Color, tint: Color,
    enabled: Boolean = true, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).background(if (enabled) background else background.copy(alpha = 0.4f))
        .clickable(enabled = enabled, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint)
    }
