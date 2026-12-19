package com.zirakusa.gatewayhub.assistant

import android.os.SystemClock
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
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.ArkaSegmented
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.RoundAction
import com.zirakusa.gatewayhub.ui.glass

private const val PLUS = "plus"
private const val MODELS = "models"

/** «Asistente» | «Modelo» | «API» | «Contratos»: each chat with its own answerer, as one glass track with a sliding pill. */
@Composable internal fun ChatTabs(state: AssistantState, actions: AssistantActions, enabled: Boolean) {
    val current = state.chat ?: return
    val kinds = ChatKind.entries
    ArkaSegmented(kinds.map { stringResource(chatLabel(it)) }, kinds.indexOf(current), enabled,
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { i ->
        val kind = kinds[i]
        state.openChat(kind); actions.chatChosen(kind)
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
    // The microphone: hold it to talk (release sends), tap it to start and tap again to send; a pause sends by itself.
    val mic = remember { MicGesture() }
    fun micDown() {
        if (needs) return setUp()
        when (mic.down(SystemClock.uptimeMillis(), state.listening)) {
            MicGesture.Action.START -> actions.listen()
            MicGesture.Action.FINISH -> actions.finish()
            MicGesture.Action.NONE -> Unit
        }
    }
    fun micUp() { if (mic.up(SystemClock.uptimeMillis()) == MicGesture.Action.FINISH) actions.finish() }
    // A floating glass capsule: the words on top, the controls under them.
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).glass(RoundedCornerShape(28.dp), alpha = 0.96f)
        .padding(horizontal = 8.dp, vertical = 6.dp)) {
        OutlinedTextField(state.typed, { state.typed = it.take(200) }, Modifier.fillMaxWidth(), maxLines = 4, enabled = !busy && !listening,
            placeholder = { Text(stringResource(when { needsModel -> R.string.chat_model_needed; needsApi -> R.string.chat_api_needed
                state.chat == ChatKind.MODEL && state.modelPaused -> R.string.chat_model_paused; else -> R.string.assistant_write }),
                color = HubColors.Muted) },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent, focusedTextColor = HubColors.Text, unfocusedTextColor = HubColors.Text,
                cursorColor = HubColors.Gold))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                RoundAction(Icons.Default.Add, stringResource(R.string.chat_more_options), filled = false, size = 40.dp) { menus.open = PLUS }
                ChatPopover(menus.open == PLUS, menus::close) {
                    PopoverItem(stringResource(R.string.chat_new), Icons.Default.AddComment, menus, idle && state.turns.isNotEmpty(),
                        hint = stringResource(R.string.chat_new_hint)) { state.newChat() }
                    PopoverItem(stringResource(R.string.local_models), Icons.Default.Apps, menus) { state.openModels() }
                }
            }
            ModelChip(state, menus, Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            // The microphone: a glass disc; listening, it fills with the current and a ring grows with the voice.
            RoundAction(if (listening) Icons.Default.Stop else Icons.Default.Mic, stringResource(if (listening) R.string.stop_listening else R.string.speak),
                filled = listening, enabled = !busy, energy = if (listening) state.level else 0f,
                onDown = ::micDown, onUp = ::micUp) { micDown(); micUp() }
            RoundAction(Icons.Default.ArrowUpward, stringResource(R.string.send), filled = true,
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
    Row(Modifier.clip(CircleShape).background(HubColors.Raised).clickable { menus.open = MODELS }
        .padding(start = 10.dp, end = 8.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(HubColors.Current))
        Text(name, Modifier.widthIn(max = 150.dp).padding(start = 8.dp), color = HubColors.Text, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp), tint = HubColors.Muted)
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
