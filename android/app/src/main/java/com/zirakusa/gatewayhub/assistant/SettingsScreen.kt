package com.zirakusa.gatewayhub.assistant

import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.BuildConfig
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.HubConnectionSettings
import com.zirakusa.gatewayhub.assistant.local.LocalModelSettings
import com.zirakusa.gatewayhub.assistant.local.ToneSettings
import com.zirakusa.gatewayhub.assistant.refill.DatasetCounts
import com.zirakusa.gatewayhub.assistant.refill.RefillCard
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors

/** The pages inside «Configuración»; [ASSISTANT] is the featured card on top, the rest one grouped list. */
internal enum class SettingsSection(val title: Int, val icon: ImageVector, val hint: Int) {
    ASSISTANT(R.string.cfg_assistant, Icons.Outlined.Psychology, R.string.cfg_assistant_hint),
    GENERAL(R.string.cfg_general, Icons.Outlined.Tune, R.string.cfg_general_hint),
    MODELS(R.string.cfg_models, Icons.Outlined.GraphicEq, R.string.cfg_models_hint),
    INTENTS(R.string.cfg_intents, Icons.Outlined.Psychology, R.string.cfg_intents_hint),
    API(R.string.cfg_api, Icons.Outlined.Cloud, R.string.cfg_api_hint),
    STORAGE(R.string.cfg_storage, Icons.Outlined.FolderOpen, R.string.cfg_storage_hint),
    SECURITY(R.string.cfg_security, Icons.Outlined.Shield, R.string.cfg_security_hint),
    /** «Puertos»: on its own (it was a tab of MCP); «revisa la seguridad» opens it. */
    PORTS(R.string.mcp_tab_security, Icons.Outlined.Router, R.string.cfg_review_hint),
}

/**
 * What «Buscar en Configuración» finds: the name of every setting and the page it lives on (and each page by its own
 * name). Labels with the assistant's name take it as their argument. Pure but for the [label] lookup.
 */
internal object SettingsIndex {
    val entries: List<Pair<SettingsSection, Int>> = listOf(
        SettingsSection.ASSISTANT to R.string.wake_title, SettingsSection.ASSISTANT to R.string.cfg_name,
        SettingsSection.ASSISTANT to R.string.only_charging, SettingsSection.ASSISTANT to R.string.floating_title,
        SettingsSection.ASSISTANT to R.string.cfg_personality, SettingsSection.ASSISTANT to R.string.mode_title,
        SettingsSection.ASSISTANT to R.string.interpreter_title, SettingsSection.ASSISTANT to R.string.mode_locked,
        SettingsSection.GENERAL to R.string.arka_icon_title, SettingsSection.GENERAL to R.string.default_title,
        SettingsSection.MODELS to R.string.voice_title, SettingsSection.MODELS to R.string.dictation_model,
        SettingsSection.MODELS to R.string.local_models, SettingsSection.MODELS to R.string.cfg_folder,
        SettingsSection.INTENTS to R.string.brain_title, SettingsSection.INTENTS to R.string.rs_menu,
        SettingsSection.INTENTS to R.string.rs_learn, SettingsSection.INTENTS to R.string.cfg_engine,
        SettingsSection.INTENTS to R.string.local_hub,
        SettingsSection.API to R.string.api_title, SettingsSection.API to R.string.refill_title,
        SettingsSection.API to R.string.refill_limited, SettingsSection.API to R.string.refill_unlimited_api,
        SettingsSection.API to R.string.refill_provider_custom, SettingsSection.API to R.string.refill_analytics,
        SettingsSection.API to R.string.refill_history,
        SettingsSection.STORAGE to R.string.cfg_folder, SettingsSection.STORAGE to R.string.cfg_files,
        SettingsSection.STORAGE to R.string.cfg_permissions, SettingsSection.STORAGE to R.string.appear_title,
        SettingsSection.SECURITY to R.string.cfg_apps, SettingsSection.PORTS to R.string.cfg_review,
        SettingsSection.PORTS to R.string.security_ports, SettingsSection.PORTS to R.string.security_access, SettingsSection.PORTS to R.string.security_apps, SettingsSection.PORTS to R.string.security_crashes,
    )

    /** (page, the setting's name) for every setting or page whose name holds [query] (accents and case aside). */
    fun search(query: String, label: (Int) -> String): List<Pair<SettingsSection, String>> {
        val q = Words.normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        val pages = SettingsSection.entries.map { it to label(it.title) }
        val settings = entries.map { (section, id) -> section to label(id) }
        return (pages + settings).filter { Words.normalize(it.second).contains(q) }.distinct()
    }
}

/** What the ⓘ shows: which engine resolves what the rules do not know. */
internal enum class Engine { AUTO, LOCAL, DEEPSEEK, RULES;
    companion object {
        /** Both: the phone's model first and DeepSeek when it cannot (Automático); one alone; or only the rules. */
        fun of(local: Boolean, deepSeek: Boolean) = when {
            local && deepSeek -> AUTO
            local -> LOCAL
            deepSeek -> DEEPSEEK
            else -> RULES
        }
    }
}

internal fun engineLabel(e: Engine) = when (e) {
    Engine.AUTO -> R.string.engine_auto; Engine.LOCAL -> R.string.engine_local
    Engine.DEEPSEEK -> R.string.engine_deepseek; Engine.RULES -> R.string.engine_rules
}

internal val AssistantState.engine get() = Engine.of(chatModelReady && !modelPaused, dataset?.hasKey == true || chatApiReady)

/**
 * «Configuración»: ← , the title centered and the round ⓘ (Arka's state); on top the featured «Personalizar asistente»;
 * under it one grouped list (General, Modelos y Voz, Reconocimiento de intenciones y Harness, API externa y límites,
 * Almacenamiento y permisos SAF, Seguridad y apps conectadas, Puertos), each opening its own page, plus the pages that
 * left the side menu (Reconocimiento de intenciones, Carpeta de modelos, Apps del ecosistema); and, fixed at the bottom,
 * «Buscar en Configuración», which filters every setting and page as one types.
 */
@Composable internal fun SettingsScreen(state: AssistantState, actions: AssistantActions) {
    val section = state.settingsSection
    var query by rememberSaveable { mutableStateOf("") }
    var info by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(HubColors.Background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        CenteredTopBar(stringResource(section?.title ?: R.string.settings_title), Icons.AutoMirrored.Filled.ArrowBack,
            stringResource(R.string.cfg_back), onNav = { if (section != null) state.settingsSection = null else state.page = AssistantPage.CHAT },
            info = stringResource(R.string.cfg_info), onInfo = { info = true })
        Box(Modifier.weight(1f)) {
            when (section) {
                null -> SettingsHome(state, query) { query = ""; state.settingsSection = it }
                SettingsSection.PORTS -> PortsPage(state)
                else -> SectionPage(state, actions, section)
            }
        }
        if (section == null) PillSearch(query, { query = it }, stringResource(R.string.cfg_search))
    }
    if (info) StatusDialog(state) { info = false }
}

@Composable private fun SettingsHome(state: AssistantState, query: String, open: (SettingsSection) -> Unit) {
    val res = LocalResources.current
    val name = state.name.shown
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (query.isNotBlank()) {
            val hits = SettingsIndex.search(query) { res.getString(it, name) }
            item {
                if (hits.isEmpty()) Text(stringResource(R.string.cfg_no_results), Modifier.padding(8.dp), color = HubColors.Muted)
                else GroupedCard {
                    hits.forEachIndexed { i, (section, label) ->
                        if (i > 0) GroupDivider()
                        GroupRow(section.icon, label, stringResource(section.title)) { open(section) }
                    }
                }
            }
            return@LazyColumn
        }
        item { AssistantCard(state) { open(SettingsSection.ASSISTANT) } }
        // The pages that were in the side menu (it only keeps «Chat»): ← brings back here.
        item {
            GroupedCard {
                listOf(AssistantPage.RS, AssistantPage.MODELS, AssistantPage.MCP).forEachIndexed { i, p ->
                    if (i > 0) GroupDivider()
                    GroupRow(p.icon, stringResource(p.label), p.detail?.let { stringResource(it) }) {
                        if (p == AssistantPage.RS) state.rsCategory = null
                        state.page = p
                    }
                }
            }
        }
        item {
            GroupedCard {
                SettingsSection.entries.drop(1).forEachIndexed { i, s ->
                    if (i > 0) GroupDivider()
                    GroupRow(s.icon, stringResource(s.title), stringResource(s.hint)) { open(s) }
                }
            }
        }
    }
}

/** «Personalizar asistente»: the featured card, with the active name, its personality and how it answers. */
@Composable private fun AssistantCard(state: AssistantState, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(HubColors.Card).clickable(onClick = open)
        .padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(HubColors.Gold), contentAlignment = Alignment.Center) {
            Text(state.name.shown.take(1), color = HubColors.Background, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.cfg_assistant), color = HubColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            val tone = state.local?.takeIf { it.models.supported }?.let { stringResource(toneLabel(it.tone)) }
            Text(listOfNotNull(state.name.shown, tone, stringResource(modeLabel(state.mode))).joinToString(" · "),
                color = HubColors.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = HubColors.Muted)
    }

private fun toneLabel(t: com.zirakusa.gatewayhub.assistant.local.ConversationTone) = when (t) {
    com.zirakusa.gatewayhub.assistant.local.ConversationTone.NATURAL -> R.string.local_natural
    com.zirakusa.gatewayhub.assistant.local.ConversationTone.WARM -> R.string.local_warm
    com.zirakusa.gatewayhub.assistant.local.ConversationTone.DIRECT -> R.string.local_direct
}

private fun modeLabel(m: AnswerMode) = when (m) {
    AnswerMode.RULES -> R.string.cfg_mode_rules; AnswerMode.MODEL -> R.string.cfg_mode_model; AnswerMode.BOTH -> R.string.cfg_mode_both
}

/** One page of «Configuración», its cards stacked; nothing else on screen. */
@Composable private fun SectionPage(state: AssistantState, actions: AssistantActions, section: SettingsSection) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val name = state.name.shown
        when (section) {
            SettingsSection.ASSISTANT -> {
                SettingsCard(stringResource(R.string.cfg_name)) {
                    Text(name, color = HubColors.Gold, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    Hint(stringResource(R.string.wake_name_only, name))
                    SettingSwitch(stringResource(R.string.wake_title, name), stringResource(R.string.wake_hint, name), state.wake, actions.setWake)
                    SettingSwitch(stringResource(R.string.only_charging), stringResource(R.string.only_charging_hint), state.onlyCharging,
                        actions.setOnlyCharging)
                    SettingSwitch(stringResource(R.string.floating_title), stringResource(R.string.floating_hint, name), state.floating, actions.setFloating)
                    if (state.floating && !state.canAppear) {
                        Hint(stringResource(R.string.floating_needs_appear))
                        GoldButton(stringResource(R.string.appear_go), actions.allowAppear)
                    }
                }
                SettingsCard(stringResource(R.string.cfg_personality)) {
                    val local = state.local?.takeIf { it.models.supported }
                    Hint(stringResource(if (local != null) R.string.cfg_personality_hint else R.string.cfg_personality_none))
                    local?.let { ToneSettings(it) }
                }
                state.local?.takeIf { it.models.supported }?.let { local -> AnswerCard(state, actions, name, local.models.hasModel) }
            }
            SettingsSection.GENERAL -> {
                com.zirakusa.gatewayhub.ArkaIconCard()
                SettingsCard(stringResource(R.string.default_title)) {
                    Hint(stringResource(if (state.isDefault) R.string.default_yes else R.string.default_hint))
                    if (!state.isDefault) GoldButton(stringResource(R.string.default_go), actions.makeDefault)
                }
            }
            SettingsSection.MODELS -> {
                SettingsCard(stringResource(R.string.voice_title)) {
                    Hint(stringResource(if (state.modelReady) R.string.voice_ready else R.string.voice_loading))
                    state.speechModels?.let { DictationSettings(it, state.listening) }
                    if (!state.offlineVoiceReady) {
                        Hint(stringResource(R.string.local_voice_missing))
                        GoldButton(stringResource(R.string.local_voice_install), actions.installVoice)
                    }
                }
                state.local?.let { HubCard { LocalModelSettings(it) } }
            }
            SettingsSection.INTENTS -> {
                GroupedCard {
                    GroupRow(Icons.Outlined.Psychology, stringResource(R.string.rs_menu), stringResource(R.string.cfg_intents_open)) {
                        state.rsCategory = null; state.page = AssistantPage.RS
                    }
                    GroupDivider()
                    GroupRow(Icons.Outlined.Hub, stringResource(R.string.brain_title),
                        stringResource(R.string.brain_hint, name)) { state.brainOpen = true }
                }
                SettingsCard(stringResource(R.string.cfg_engine)) {
                    Text(stringResource(engineLabel(state.engine)), color = HubColors.Gold, fontSize = 16.sp)
                    Hint(stringResource(R.string.cfg_engine_hint))
                    SettingSwitch(stringResource(R.string.rs_learn), stringResource(R.string.rs_learn_hint), state.learnIntents, state::setLearn)
                }
                SettingsCard(stringResource(R.string.cfg_mcp)) {
                    SettingSwitch(stringResource(R.string.cfg_mcp_model), stringResource(R.string.cfg_mcp_model_hint), state.modelMcp) { state.setMcp(model = it) }
                    SettingSwitch(stringResource(R.string.cfg_mcp_api), stringResource(R.string.cfg_mcp_api_hint), state.apiMcp) { state.setMcp(api = it) }
                    Hint(stringResource(R.string.cfg_mcp_hint))
                }
                state.local?.takeIf { it.models.supported }?.let { local -> HubCard { HubConnectionSettings(local) } }
            }
            SettingsSection.API -> {
                state.dataset?.let { ApiCard(it) }
                RefillCard(state.dataset?.dataset?.let { d -> remember(d) { DatasetCounts.of(d.phrases.map { Triple(it.intent, it.lang, it.generated) }) } })
            }
            SettingsSection.STORAGE -> {
                state.speechModels?.let { SettingsCard(stringResource(R.string.cfg_folder)) { ModelFolderField(it, state.listening) } }
                SettingsCard(stringResource(R.string.cfg_files)) {
                    val shared = state.dataset?.where
                    FileLine(IntentDataset.FILE, shared?.let { it + IntentDataset.FILE } ?: stringResource(R.string.cfg_inside))
                    FileLine(LearnedRules.FILE, state.learned?.where?.let { it + LearnedRules.FILE } ?: stringResource(R.string.cfg_inside))
                    FileLine(stringResource(R.string.drawer_recent), stringResource(R.string.cfg_inside))
                    Hint(stringResource(R.string.cfg_files_hint))
                }
                SettingsCard(stringResource(R.string.cfg_permissions)) {
                    PermissionLine(stringResource(R.string.appear_title), state.canAppear)
                    if (!state.canAppear) GoldButton(stringResource(R.string.appear_go), actions.allowAppear)
                    PermissionLine(stringResource(R.string.default_title), state.isDefault)
                    if (!state.isDefault) GoldButton(stringResource(R.string.default_go), actions.makeDefault)
                }
            }
            SettingsSection.SECURITY -> {
                ConnectedApps()
                GroupedCard {
                    GroupRow(Icons.Outlined.Router, stringResource(R.string.cfg_review), stringResource(R.string.cfg_review_hint)) {
                        state.settingsSection = SettingsSection.PORTS
                    }
                    GroupDivider()
                    GroupRow(Icons.Outlined.Apps, stringResource(R.string.drawer_apps),
                        stringResource(R.string.cfg_apps_open)) { state.mcpTab = 0; state.page = AssistantPage.MCP }
                }
            }
            SettingsSection.PORTS -> Unit   // a page of its own (PortsPage)
        }
    }

/** Configuración › Puertos: this phone's ports, the family's access logs, each app's ways in and Arka's errors. */
@Composable private fun PortsPage(state: AssistantState) {
    val phone = state.local?.phoneMcp
    val context = androidx.compose.ui.platform.LocalContext.current
    val source = remember(phone) { securitySource(context, phone) }
    com.zirakusa.gatewayhub.assistant.security.SecurityScreen(source)
}

@Composable private fun FileLine(name: String, where: String) = Column {
    Text(name, color = HubColors.Text, fontSize = 15.sp)
    Text(where, color = HubColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable private fun PermissionLine(name: String, granted: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), color = HubColors.Text, fontSize = 15.sp)
    Text(stringResource(if (granted) R.string.cfg_granted else R.string.cfg_not_granted), color = if (granted) HubColors.Good else HubColors.Muted,
        fontSize = 13.sp)
}

/** The family apps Arka talks to: installed or not and, when installed, whether they share Arka's signature. */
@Composable private fun ConnectedApps() {
    val context = LocalContext.current
    val rows = remember {
        val pm = context.packageManager
        Catalog.apps.distinctBy { it.packages.first() }.map { app ->
            val pkg = app.packages.firstOrNull { p -> runCatching { pm.getPackageInfo(p, 0) }.isSuccess }
            Triple(app.name, pkg != null, pkg?.let { pm.checkSignatures(context.packageName, it) == PackageManager.SIGNATURE_MATCH })
        }.sortedByDescending { it.second }
    }
    SettingsCard(stringResource(R.string.cfg_apps)) {
        Hint(stringResource(R.string.cfg_apps_hint))
        rows.forEach { (name, installed, signed) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), color = if (installed) HubColors.Text else HubColors.Muted, fontSize = 15.sp)
                Text(stringResource(when {
                    !installed -> R.string.cfg_app_missing
                    signed == true -> R.string.cfg_app_signed
                    else -> R.string.cfg_app_other_signature
                }), color = when {
                    !installed -> HubColors.Muted
                    signed == true -> HubColors.Good
                    else -> HubColors.Bad
                }, fontSize = 13.sp)
            }
        }
    }
}

/**
 * The ⓘ: Arka's state at a glance. The engine (Automático, Local, DeepSeek or only the rules), the shared folder it is
 * linked to, the voice without internet, listening for the name, and the version.
 */
@Composable internal fun StatusDialog(state: AssistantState, close: () -> Unit) = AlertDialog(onDismissRequest = close,
    containerColor = HubColors.Card,
    title = { Text(stringResource(R.string.cfg_info), color = HubColors.Text) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusLine(stringResource(R.string.cfg_engine), stringResource(engineLabel(state.engine)))
            StatusLine(stringResource(R.string.cfg_folder), state.dataset?.where ?: stringResource(R.string.cfg_inside))
            StatusLine(stringResource(R.string.cfg_status_model), state.local?.models?.currentName?.let {
                if (state.modelPaused) stringResource(R.string.cfg_status_paused, it) else it
            } ?: stringResource(R.string.cfg_status_none))
            StatusLine(stringResource(R.string.cfg_status_voice), stringResource(if (state.offlineVoiceReady) R.string.cfg_granted else R.string.cfg_not_granted))
            StatusLine(stringResource(R.string.wake_title, state.name.shown), stringResource(if (state.wake) R.string.cfg_on else R.string.cfg_off))
            StatusLine(stringResource(R.string.cfg_status_version), BuildConfig.VERSION_NAME)
        }
    },
    confirmButton = { TextButton(close) { Text(stringResource(R.string.refill_close), color = HubColors.Gold) } })

@Composable private fun StatusLine(label: String, value: String) = Column {
    Text(label, color = HubColors.Muted, fontSize = 13.sp)
    Text(value, color = HubColors.Text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    }
