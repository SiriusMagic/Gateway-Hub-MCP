package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors

/**
 * Her settings, one card (tarjeta) per subject: her map, voice activation (switch and name chips, kept in sync), Arka's
 * launcher icon, being the phone's assistant, who understands (mode and interpreter chips in uniform rows) and speech
 * recognition (model chips, shared folder and «Gestionar modelos»).
 */
@Composable fun LuciaSettings(state: AssistantState, actions: AssistantActions) =
    Column(Modifier.fillMaxSize().background(HubColors.Background).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val name = state.name.shown
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(HubColors.Card).clickable { state.brainOpen = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.brain_title), color = HubColors.Text, fontSize = 17.sp)
                Hint(stringResource(R.string.brain_hint, name))
                ResultMark(state.last)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = HubColors.Muted)
        }
        SettingsCard {
            SettingSwitch(stringResource(R.string.wake_title, name), stringResource(R.string.wake_hint, name), state.wake, actions.setWake)
            Text(stringResource(R.string.wake_name), color = HubColors.Muted, fontSize = 14.sp)
            ChipGrid(WakeName.entries.map { n -> ChipItem(n.shown, state.name == n) { actions.setName(n) } }, columns = 4)
            SettingSwitch(stringResource(R.string.only_charging), stringResource(R.string.only_charging_hint), state.onlyCharging,
                actions.setOnlyCharging)
            SettingSwitch(stringResource(R.string.floating_title), stringResource(R.string.floating_hint, name), state.floating, actions.setFloating)
            if (state.floating && !state.canAppear) {
                Hint(stringResource(R.string.floating_needs_appear))
                GoldButton(stringResource(R.string.appear_go), actions.allowAppear)
            }
        }
        com.zirakusa.gatewayhub.ArkaIconCard()
        SettingsCard(stringResource(R.string.default_title)) {
            Hint(stringResource(if (state.isDefault) R.string.default_yes else R.string.default_hint))
            if (!state.isDefault) GoldButton(stringResource(R.string.default_go), actions.makeDefault)
        }
        if (!state.isDefault) SettingsCard(stringResource(R.string.appear_title)) {
            Hint(stringResource(if (state.canAppear) R.string.appear_yes else R.string.appear_hint))
            if (!state.canAppear) GoldButton(stringResource(R.string.appear_go), actions.allowAppear)
        }
        state.local?.takeIf { it.models.supported }?.let { local -> AnswerCard(state, actions, name, local.models.hasModel) }
        state.dataset?.let { ApiCard(it) }
        SettingsCard(stringResource(R.string.voice_title)) {
            val vosk = state.speechModels?.vosk
            Hint(when {
                !state.modelReady -> stringResource(R.string.voice_loading)
                vosk != null -> stringResource(R.string.voice_ready_folder, vosk)
                else -> stringResource(R.string.voice_ready)
            })
            state.speechModels?.let { DictationSettings(it, state.listening) }
            if (!state.offlineVoiceReady) {
                Hint(stringResource(R.string.local_voice_missing))
                GoldButton(stringResource(R.string.local_voice_install), actions.installVoice)
            }
        }
    }

/** «Quién entiende lo que dices»: mode and interpreter chips, each set in one uniform row (Automático included). */
@Composable private fun AnswerCard(state: AssistantState, actions: AssistantActions, name: String, hasModel: Boolean) =
    SettingsCard(stringResource(R.string.mode_title)) {
        Hint(stringResource(when (state.mode) {
            AnswerMode.RULES -> R.string.mode_rules_hint
            AnswerMode.MODEL -> R.string.mode_model_hint
            AnswerMode.BOTH -> R.string.mode_both_hint
        }))
        val modes = listOf(AnswerMode.RULES to R.string.mode_rules, AnswerMode.MODEL to R.string.mode_model, AnswerMode.BOTH to R.string.mode_both)
        ChipGrid(modes.map { (m, label) -> ChipItem(stringResource(label), state.mode == m) { actions.setMode(m) } }, columns = 3)
        if (state.mode != AnswerMode.RULES) {
            Text(stringResource(R.string.interpreter_title), color = HubColors.Text, fontSize = 16.sp)
            Hint(stringResource(when (state.interpreter) {
                Interpreter.FEELINGS -> R.string.interpreter_feelings_hint
                Interpreter.MCP -> R.string.interpreter_mcp_hint
                Interpreter.AUTO -> R.string.interpreter_auto_hint
            }))
            val interpreters = listOf(Interpreter.FEELINGS to R.string.interpreter_feelings_short, Interpreter.MCP to R.string.interpreter_mcp,
                Interpreter.AUTO to R.string.interpreter_auto)
            ChipGrid(interpreters.map { (i, label) -> ChipItem(stringResource(label), state.interpreter == i) { actions.setInterpreter(i) } },
                columns = 3)
            if (!hasModel) Hint(stringResource(R.string.mode_needs_model), HubColors.Bad)
        }
        SettingSwitch(stringResource(R.string.mode_locked), stringResource(R.string.mode_locked_hint, name), state.rulesWhenLocked,
            actions.setRulesWhenLocked)
        GoldButton(stringResource(R.string.assistant_advanced)) { state.page = AssistantPage.ADVANCED }
    }
