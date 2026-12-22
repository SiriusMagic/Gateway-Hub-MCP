package com.zirakusa.gatewayhub.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.LocalModelSettings
import com.zirakusa.gatewayhub.ui.ArkaOrb
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.launch

/**
 * Arka's pages. The side menu only has «Chat»; the others open from one place in Configuración, [parent], and ← goes
 * back there. «Carpeta de modelos» is no longer a page: the folder lives in Almacenamiento, the models in Modelos y Voz.
 */
internal enum class AssistantPage(val label: Int, val icon: ImageVector, val parent: SettingsSection? = null) {
    CHAT(R.string.assistant_chat_tab, Icons.AutoMirrored.Outlined.Chat),
    /** «Modelos»: a shortcut in the side menu to Configuración › Modelos y Voz (PocketPal's «Models»). */
    MODELS(R.string.local_models, Icons.Outlined.Memory),
    /** «Benchmark»: how fast the chosen model runs on this phone (local only). */
    BENCH(R.string.bench_title, Icons.Outlined.Speed),
    /** «Memoria»: the facts the person asked Arka to remember (they see, edit and delete them). */
    MEMORY(R.string.memory_title, Icons.Outlined.Lightbulb),
    /** «Tareas programadas»: a prompt at a set time, answered in a notification. */
    TASKS(R.string.tasks_title, Icons.Outlined.Schedule),
    /** «Habilidades»: text skill files the person imported. */
    SKILLS(R.string.skills_title, Icons.Outlined.AutoStories),
    /** «Servidores MCP»: remote servers the person added by address. */
    SERVERS(R.string.servers_title, Icons.Outlined.Dns),
    /** «Reconocimiento de intenciones» (it was «RS», Regla de Sentimiento): opened from Reconocimiento de intenciones y Harness. */
    RS(R.string.rs_menu, Icons.Outlined.Psychology, SettingsSection.INTENTS),
    /** «Apps del ecosistema (IPC)»: opened from Seguridad y apps conectadas. */
    MCP(R.string.drawer_apps, Icons.Outlined.Apps, SettingsSection.SECURITY),
    /** «Contratos Gosbi»: opened from Seguridad y apps conectadas. */
    GOSBI(R.string.gosbi_title, Icons.Outlined.FolderOpen, SettingsSection.SECURITY),
    SETTINGS(R.string.settings_title, Icons.Outlined.Settings),
}

/**
 * The side menu and the page it opens. The menu, as in other chat apps: «Arka» with a round search button on top; the
 * pages with uniform outlined icons; a fine divider; «Recientes» (every conversation, one line each, newest first;
 * a long press offers «Eliminar»); and, fixed at the bottom, the «Nuevo chat» pill (mint to cyan) and a quick «Configuración».
 */
@Composable internal fun AssistantWorkspace(
    state: AssistantState,
    actions: AssistantActions,
    chat: @Composable (() -> Unit) -> Unit
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val openMenu: () -> Unit = { scope.launch { drawer.open() } }
    BackHandler(drawer.isOpen || state.page != AssistantPage.CHAT) {
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            state.page == AssistantPage.SETTINGS && state.settingsSection != null -> state.settingsSection = null
            state.page == AssistantPage.RS && state.rsCategory != null -> state.rsCategory = null
            state.page in FROM_SETTINGS -> state.openSettings(state.page.parent)
            else -> state.page = AssistantPage.CHAT
        }
    }
    CompositionLocalProvider(LocalOpenModels provides { state.openModels() }) {
        ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen, drawerContent = {
            ModalDrawerSheet(Modifier.width(320.dp), drawerContainerColor = HubColors.Card, drawerShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)) {
                DrawerContent(state, actions) { page ->
                    when (page) {
                        AssistantPage.SETTINGS -> state.openSettings()
                        AssistantPage.MODELS -> state.openModels()
                        else -> state.page = page
                    }
                    if (page == AssistantPage.RS) state.rsCategory = null
                    scope.launch { drawer.close() }
                }
            }
        }) {
            when (state.page) {
                AssistantPage.CHAT -> chat(openMenu)
                AssistantPage.SETTINGS -> SettingsScreen(state, actions)
                AssistantPage.RS -> IntentsScreen(state) { state.openSettings(SettingsSection.INTENTS) }
                else -> Column(Modifier.fillMaxSize().background(HubColors.Background).statusBarsPadding().navigationBarsPadding()) {
                    if (state.page.parent == null) CenteredTopBar(stringResource(state.page.label), Icons.Default.Menu, stringResource(R.string.assistant_menu), onNav = openMenu)
                    else CenteredTopBar(stringResource(state.page.label), Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cfg_back), onNav = { state.openSettings(state.page.parent) })
                    when (state.page) {
                        AssistantPage.BENCH -> state.bench?.let { com.zirakusa.gatewayhub.assistant.bench.BenchScreen(it, state.local?.models?.currentName) }
                        AssistantPage.MEMORY -> com.zirakusa.gatewayhub.assistant.agent.MemoryScreen()
                        AssistantPage.TASKS -> com.zirakusa.gatewayhub.assistant.agent.TasksScreen()
                        AssistantPage.SKILLS -> com.zirakusa.gatewayhub.assistant.agent.SkillsScreen()
                        AssistantPage.SERVERS -> com.zirakusa.gatewayhub.assistant.agent.ServersScreen()
                        AssistantPage.MCP -> PhoneMcpScreen(state, actions.manageHub) { state.rsCategory = null; state.page = AssistantPage.RS }
                        AssistantPage.GOSBI -> GosbiScreen()
                        else -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun DrawerContent(state: AssistantState, actions: AssistantActions, go: (AssistantPage) -> Unit) =
    Column(Modifier.fillMaxHeight().statusBarsPadding()) {
        var searching by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        // «Arka» on the left, the round search on the right (it turns into a pill field while searching).
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 16.dp, bottom = 12.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (searching) {
                PillSearch(query, { query = it }, stringResource(R.string.drawer_search_hint), Modifier.weight(1f), inset = false)
                CircleButton(Icons.Default.Close, stringResource(R.string.drawer_search_close)) { searching = false; query = "" }
            } else {
                ArkaOrb(size = 40.dp, animated = false)
                Text(stringResource(R.string.app_name), Modifier.weight(1f).padding(start = 8.dp), color = HubColors.Text, fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
                CircleButton(Icons.Default.Search, stringResource(R.string.drawer_search)) { searching = true }
            }
        }
        val q = Words.normalize(query).trim()
        // PocketPal's menu: Chat, Modelos, Benchmark; then Memoria, Tareas, Habilidades and Servidores MCP; the rest lives in Configuración (the gear at the bottom).
        val pages = listOf(AssistantPage.CHAT, AssistantPage.MODELS, AssistantPage.BENCH, AssistantPage.MEMORY,
            AssistantPage.TASKS, AssistantPage.SKILLS, AssistantPage.SERVERS).filter { q.isEmpty() || Words.normalize(stringResource(it.label)).contains(q) }
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            pages.forEach { page ->
                DrawerRow(page.icon, stringResource(page.label),
                    selected = state.page == page) { go(page) }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), thickness = 1.dp, color = HubColors.Text.copy(alpha = 0.1f))
        Text(stringResource(R.string.drawer_recent), Modifier.padding(horizontal = 24.dp, vertical = 4.dp), color = HubColors.Muted,
            fontSize = 13.sp, fontWeight = FontWeight.Medium)
        val recent = ChatHistory.search(state.history, query)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (recent.isEmpty()) item {
                Text(stringResource(if (state.history.isEmpty()) R.string.drawer_no_chats else R.string.drawer_no_match),
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp), color = HubColors.Muted, fontSize = 14.sp)
            }
            ChatHistory.groups(recent, System.currentTimeMillis()).forEach { (group, chats) ->
            item(key = "g-" + group.name) {
                Text(stringResource(group.label), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = HubColors.Muted, fontSize = 12.sp)
            }
            items(chats, key = { it.id }) { c ->
                var menu by remember(c.id) { mutableStateOf(false) }
                val open = state.page == AssistantPage.CHAT && c.id == state.currentId
                Box {
                    Row(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (open) HubColors.Raised else androidx.compose.ui.graphics.Color.Transparent)
                        .combinedClickable(onLongClickLabel = stringResource(R.string.drawer_chat_delete), onLongClick = { menu = true }) {
                            state.openSaved(c.id); actions.chatChosen(c.kind); go(AssistantPage.CHAT)
                        }
                        .semantics { selected = open }
                        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(chatIcon(c.kind), stringResource(chatLabel(c.kind)), Modifier.size(16.dp), tint = HubColors.Muted)
                        Text(c.title, Modifier.weight(1f).padding(start = 12.dp), color = HubColors.Text, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(menu, { menu = false }, containerColor = HubColors.Menu) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.drawer_chat_delete), color = HubColors.Bad) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = HubColors.Bad) },
                            onClick = { menu = false; state.deleteSaved(c.id) })
                    }
                }
            }
            }
        }
        // Fixed at the bottom: «Nuevo chat» (the current-coloured pill) and «Configuración».
        HorizontalDivider(thickness = 0.5.dp, color = HubColors.Line)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val newChat = stringResource(R.string.chat_new)
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(HubColors.Gold)
                .combinedClickable(onClickLabel = newChat, role = Role.Button) { state.newChat(); go(AssistantPage.CHAT) }
                .padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Edit, null, Modifier.size(18.dp), tint = HubColors.Background)
                Text(newChat, Modifier.padding(start = 8.dp), color = HubColors.Background, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.weight(1f))
            CircleButton(Icons.Outlined.Settings, stringResource(R.string.settings_title), selected = state.page == AssistantPage.SETTINGS,
                size = 48.dp) { go(AssistantPage.SETTINGS) }
        }
    }

/** One page in the side menu (PocketPal: 44 dp rows, a 24 dp outlined icon in the primary colour), the open one highlighted. */
@Composable private fun DrawerRow(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp))
        .background(if (selected) HubColors.Raised else androidx.compose.ui.graphics.Color.Transparent)
        .clickable(onClick = onClick).semantics { this.selected = selected; role = Role.Tab }
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = HubColors.Gold)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(label, color = HubColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

internal fun chatLabel(kind: ChatKind) = when (kind) {
    ChatKind.ASSISTANT -> R.string.chat_assistant; ChatKind.MODEL -> R.string.chat_model
    ChatKind.API -> R.string.chat_api; ChatKind.CONTRACTS -> R.string.chat_contracts
}

internal fun chatIcon(kind: ChatKind) = when (kind) {
    ChatKind.ASSISTANT -> Icons.Outlined.RecordVoiceOver; ChatKind.MODEL -> Icons.Outlined.Memory
    ChatKind.API -> Icons.Outlined.Cloud; ChatKind.CONTRACTS -> Icons.Outlined.FolderOpen
}

/** «Carpeta de modelos»: the shared folder (Descargas/model/) first, then the phone's models. */
/** «Reconocimiento de intenciones» inside Arka: its ⓘ is Arka's state, and its switch the real one. */
/** The pages opened from Configuración: their ← and the back gesture return there. */
internal val FROM_SETTINGS = AssistantPage.entries.filter { it.parent != null }.toSet()

@Composable internal fun IntentsScreen(state: AssistantState, back: () -> Unit) =
    Column(Modifier.fillMaxSize().background(HubColors.Background).statusBarsPadding().navigationBarsPadding()) {
        // «Ampliar con IA» and «Enviar a DeepSeek» need internet: «Sin conexión» on top while there is none.
        com.zirakusa.gatewayhub.ui.OfflineBanner()
        Box(Modifier.weight(1f)) { RsScreen(state.interpreter, state.dataset, missed = state.missed, recovery = state.recovery, learned = state.learned,
            learn = state.learnIntents, setLearn = state::setLearn, nav = state.rsNav, openMenu = back, back = true,
            info = { close -> StatusDialog(state, close) }) }
    }
