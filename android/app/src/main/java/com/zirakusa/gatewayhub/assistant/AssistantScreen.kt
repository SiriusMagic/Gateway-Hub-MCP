package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.ArkaOrb
import com.zirakusa.gatewayhub.ui.GreetingHero
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.ReplyBubbleShape
import com.zirakusa.gatewayhub.ui.SuggestionTile
import com.zirakusa.gatewayhub.ui.TypingDots
import com.zirakusa.gatewayhub.ui.aurora
import com.zirakusa.gatewayhub.ui.glass

/** What the screen asks of the phone. */
class AssistantActions(val listen: () -> Unit = {}, val finish: () -> Unit = {}, val makeDefault: () -> Unit = {},
    val setVoice: (Boolean) -> Unit = {}, val installVoice: () -> Unit = {},
    val manageHub: () -> Unit = {}, val setMode: (AnswerMode) -> Unit = {}, val setRulesWhenLocked: (Boolean) -> Unit = {},
    val setInterpreter: (Interpreter) -> Unit = {},
    /** The chat just opened («Asistente» or «Modelo»), to open it again next time. */
    val chatChosen: (ChatKind) -> Unit = {})

/** «Asistente»: the conversation and a box to write or the microphone to speak; the brain's map is in her settings. */
@Composable fun AssistantScreen(state: AssistantState, actions: AssistantActions = AssistantActions(), counting: CountActions = CountActions()) {
    if (state.tally != null) return CountScreen(state, counting)
    if (state.brainOpen) {
        androidx.activity.compose.BackHandler { state.brainOpen = false }
        return com.zirakusa.gatewayhub.assistant.node.NodeScreen(state) { state.brainOpen = false }
    }
    AssistantWorkspace(state, actions) { showMenu -> Talking(state, actions, showMenu) }
    state.local?.pending?.let { pending ->
        AlertDialog(
            onDismissRequest = { state.confirmHub(false) },
            title = { Text(stringResource(R.string.local_hub_review)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(pending.title)
                    Text(pending.arguments)
                }
            },
            confirmButton = { TextButton({ state.confirmHub(true) }) { Text(stringResource(R.string.local_hub_confirm)) } },
            dismissButton = { TextButton({ state.confirmHub(false) }) { Text(stringResource(R.string.local_cancel)) } }
        )
    }
}

@Composable private fun Talking(state: AssistantState, actions: AssistantActions, showMenu: () -> Unit) =
    Column(Modifier.fillMaxSize().aurora().statusBarsPadding().navigationBarsPadding().imePadding()) {
        val menus = remember { ChatMenus() }
        val local = state.local
        val apiBusy = state.api?.busy == true
        val busy = local?.busy == true || state.executingStone || apiBusy
        val idle = !busy && local?.pending == null && !state.listening
        ChatTopBar(state, actions, menus, showMenu, idle)
        ChatTabs(state, actions, idle)
        // «API» talks to DeepSeek (or the person's own server): «Sin conexión» on top while there is no internet.
        if (state.chat == ChatKind.API) com.zirakusa.gatewayhub.ui.OfflineBanner()
        if (state.chat == ChatKind.CONTRACTS) { ContractsChatScreen(state); return@Column }
        val showModelSetup = local?.models?.supported == true && !local.models.hasModel && state.chat == ChatKind.MODEL
        val showIntro = state.turns.isEmpty() || showModelSetup
        val introCount = if (showIntro) 1 else 0
        val list = rememberLazyListState()
        LaunchedEffect(state.last, busy) {
            if (busy) list.scrollToItem(state.turns.size + introCount)
            else if (state.turns.isNotEmpty()) list.animateScrollToItem(state.turns.lastIndex + introCount)
        }
        // A DeepSeek result just asked for comes into view under its answer.
        LaunchedEffect(state.deepSeekTurns.size) {
            val asked = state.deepSeekTurns.lastOrNull() ?: return@LaunchedEffect
            val i = state.turns.indexOfFirst { it === asked }
            if (i >= 0) list.animateScrollToItem(i + introCount)
        }
        // A popover never floats over a history that moves under it: scrolling closes it.
        LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (it) menus.close() } }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (showIntro) item {
                if (showModelSetup) {
                    Button({ state.openModels() }) { Text(stringResource(R.string.assistant_choose_model)) }
                }
                if (state.turns.isEmpty()) Examples(state, actions.makeDefault)
            }
            itemsIndexed(state.turns) { i, t ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UserMessage(t, "u$i", state, menus, idle)
                    ReplyMessage(t, "r$i", state, menus, idle)
                    state.recovery?.takeIf { state.deepSeekTurns.any { it === t } }?.let { DeepSeekChatCard(t.said, it) }
                }
            }
            if (busy) item {
                // Working: her orb turns faster in the top bar; here, three dots and whatever she has written so far.
                Row(verticalAlignment = Alignment.Top) {
                    ArkaOrb(Modifier.padding(top = 2.dp, end = 8.dp), size = 28.dp, busy = true)
                    Column(Modifier.widthIn(max = 290.dp).glass(ReplyBubbleShape, alpha = 0.9f).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TypingDots()
                        Text((if (apiBusy) null else local?.draft).orEmpty().ifBlank { stringResource(R.string.local_working) },
                            color = HubColors.Text, fontSize = 15.sp, lineHeight = 21.sp)
                    }
                }
                if (apiBusy) TextButton({ state.api?.stop() }, Modifier.padding(start = 30.dp)) { Text(stringResource(R.string.local_stop)) }
                else if (local?.canStop == true) TextButton(local::stop, Modifier.padding(start = 30.dp)) { Text(stringResource(R.string.local_stop)) }
            }
        }
        // What she is hearing, live, just above the box.
        if (state.partial.isNotBlank()) Text(state.partial, Modifier.padding(horizontal = 24.dp), color = HubColors.Gold, fontSize = 16.sp,
            fontWeight = FontWeight.Medium, lineHeight = 22.sp)
        ChatBar(state, actions, menus, busy, idle)
    }

/** Before the first order: her big orb, a greeting and a grid of things to try (tap one to send it). */
@Composable private fun Examples(state: AssistantState, makeDefault: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    GreetingHero(stringResource(R.string.design_greeting, state.name.shown), stringResource(R.string.design_greeting_hint),
        energy = if (state.listening) state.level else 0f)
    Text(stringResource(R.string.assistant_try), Modifier.padding(start = 4.dp), color = HubColors.Muted, fontSize = 13.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp)
    EXAMPLES.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (id, icon, tint) ->
                val phrase = stringResource(id)
                SuggestionTile(icon, phrase, tint, Modifier.weight(1f)) { state.send(phrase, byVoice = false) }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Row(Modifier.padding(top = 6.dp).clip(CircleShape).clickable(onClick = makeDefault).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.PowerSettingsNew, null, Modifier.size(18.dp), tint = HubColors.Gold)
        Text(stringResource(R.string.assistant_default), Modifier.padding(start = 8.dp), color = HubColors.Gold, fontSize = 14.sp,
            fontWeight = FontWeight.Medium)
    }
}

/** The suggestions, each with its icon and its tone (mint, cyan or the amber spark). */
private val EXAMPLES: List<Triple<Int, ImageVector, Color>> = listOf(
    Triple(R.string.ex_music, Icons.Default.MusicNote, HubColors.Gold),
    Triple(R.string.ex_volume, Icons.AutoMirrored.Filled.VolumeUp, HubColors.Cyan),
    Triple(R.string.ex_recommended, Icons.Default.AutoAwesome, HubColors.Amber),
    Triple(R.string.ex_alarm, Icons.Default.Alarm, HubColors.Gold),
    Triple(R.string.ex_timer, Icons.Default.Timer, HubColors.Cyan),
    Triple(R.string.ex_weather, Icons.Default.WbSunny, HubColors.Amber),
    Triple(R.string.ex_count, Icons.Default.Tag, HubColors.Gold),
    Triple(R.string.ex_call, Icons.Default.Call, HubColors.Cyan),
    Triple(R.string.ex_open, Icons.Default.PhotoCamera, HubColors.Gold),
)
