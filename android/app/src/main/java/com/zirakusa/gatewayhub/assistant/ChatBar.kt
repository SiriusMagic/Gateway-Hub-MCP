package com.zirakusa.gatewayhub.assistant

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
    fun send() { if (needs) setUp() else if (state.typed.isNotBlank() || state.attachments.isNotEmpty()) state.sendTyped() }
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
    // PocketPal's input panel: anchored at the bottom, full width, the surface colour, top corners 16; the words on top,
    // the controls under them.
    val panel = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    Column(Modifier.fillMaxWidth().clip(panel).background(HubColors.Card).border(1.dp, HubColors.Line, panel)
        .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)) {
        val pickers = com.zirakusa.gatewayhub.assistant.attach.rememberAttachPickers(state.tray)
        if (state.attachments.isNotEmpty() || state.tray.refused != null) com.zirakusa.gatewayhub.assistant.attach.AttachmentStrip(state.tray)
        OutlinedTextField(state.typed, { state.typed = it.take(2000) }, Modifier.fillMaxWidth().heightIn(max = 150.dp), maxLines = 6, enabled = !busy && !listening,
            placeholder = { Text(stringResource(when { needsModel -> R.string.chat_model_needed; needsApi -> R.string.chat_api_needed
                state.chat == ChatKind.MODEL && state.modelPaused -> R.string.chat_model_paused; else -> R.string.assistant_write }),
                color = HubColors.Muted) },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent, focusedTextColor = HubColors.Text, unfocusedTextColor = HubColors.Text,
                cursorColor = HubColors.Gold))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box {
                RoundAction(Icons.Default.Add, stringResource(R.string.chat_more_options), filled = false, size = 32.dp) { menus.open = PLUS }
                ChatPopover(menus.open == PLUS, menus::close) {
                    PopoverItem(stringResource(R.string.chat_new), Icons.Default.AddComment, menus, idle && state.turns.isNotEmpty(),
                        hint = stringResource(R.string.chat_new_hint)) { state.newChat() }
                    // Files go to «Modelo» (images only to a model that sees) and «API».
                    val takes = state.chat == ChatKind.MODEL || state.chat == ChatKind.API
                    PopoverItem(stringResource(R.string.attach_image), Icons.Default.Image, menus, idle && takes,
                        hint = stringResource(if (state.chat == ChatKind.MODEL && state.local?.models?.canSee != true) R.string.attach_image_hint_vision
                            else R.string.attach_image_hint)) { pickers.image() }
                    PopoverItem(stringResource(R.string.attach_file), Icons.Default.AttachFile, menus, idle && takes,
                        hint = stringResource(R.string.attach_file_hint)) { pickers.file() }
                    PopoverItem(stringResource(R.string.local_models), Icons.Default.Apps, menus) { state.openModels() }
                }
            }
            ModelChip(state, menus, Modifier.weight(1f, fill = false))
            if (state.chat == ChatKind.MODEL && state.chatModelReady) ThinkChip(state)
            Spacer(Modifier.weight(1f))
            // The microphone: a glass disc; listening, it fills with the current and a ring grows with the voice.
            RoundAction(if (listening) Icons.Default.Stop else Icons.Default.Mic, stringResource(if (listening) R.string.stop_listening else R.string.speak),
                filled = listening, enabled = !busy, energy = if (listening) state.level else 0f, size = 40.dp,
                onDown = ::micDown, onUp = ::micUp) { micDown(); micUp() }
            // «Enviar» turns into «Detener» while an answer is being written (PocketPal's SendButton / StopButton).
            val stoppable = busy && (state.api?.busy == true || state.local?.canStop == true)
            if (stoppable) RoundAction(Icons.Default.Stop, stringResource(R.string.local_stop), filled = true, size = 40.dp) {
                if (state.api?.busy == true) state.api?.stop() else state.local?.stop()
            }
            else RoundAction(Icons.Default.ArrowUpward, stringResource(R.string.send), filled = true, size = 40.dp,
                enabled = !busy && !listening && (state.typed.isNotBlank() || state.attachments.isNotEmpty() || needs)) { send() }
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
    Row(Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, HubColors.Line, RoundedCornerShape(16.dp)).clickable { menus.open = MODELS }
        .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (state.chat == ChatKind.MODEL && !state.chatModelReady) HubColors.Muted else HubColors.Good))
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

/**
 * «Pensar»: PocketPal's Think chip (1 dp border, radius 16, atom icon 14 + 12 sp; filled when on). It turns the chosen
 * model's thinking on or off ([com.zirakusa.gatewayhub.assistant.local.GenerationSettings.thinking]).
 */
@Composable private fun ThinkChip(state: AssistantState) {
    val local = state.local ?: return
    val id = local.models.currentId ?: return
    var on by androidx.compose.runtime.remember(id) { androidx.compose.runtime.mutableStateOf(local.settings().thinking) }
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.clip(shape).background(if (on) HubColors.Gold else Color.Transparent).border(1.dp, if (on) HubColors.Gold else HubColors.Line, shape)
        .clickable(onClickLabel = stringResource(R.string.think_chip)) {
            on = !on
            local.generation.save(id, local.settings().copy(thinking = on))
        }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Psychology, null, Modifier.size(14.dp), tint = if (on) HubColors.Background else HubColors.Text)
        Text(stringResource(R.string.think_chip), Modifier.padding(start = 4.dp), color = if (on) HubColors.Background else HubColors.Text, fontSize = 12.sp)
    }
}
