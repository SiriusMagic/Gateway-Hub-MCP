package com.zirakusa.gatewayhub.assistant

import androidx.compose.material.icons.filled.Psychology
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.HubConnectionSettings
import com.zirakusa.gatewayhub.assistant.local.LocalModelSettings
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.launch

internal enum class AssistantPage(val label: Int, val icon: ImageVector) {
    CHAT(R.string.assistant_chat_tab, Icons.AutoMirrored.Filled.Chat),
    MODELS(R.string.local_models, Icons.Default.Apps),
    MCP(R.string.phone_mcp_title, Icons.Default.Hub),
    /** «RS», Regla de Sentimiento: its own page, apart from MCP. */
    RS(R.string.rs_menu, Icons.Default.Psychology),
    SETTINGS(R.string.lucia_settings, Icons.Default.Settings),
    ADVANCED(R.string.assistant_advanced, Icons.Default.Settings)
}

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
            state.page == AssistantPage.ADVANCED -> state.page = AssistantPage.SETTINGS
            else -> state.page = AssistantPage.CHAT
        }
    }
    CompositionLocalProvider(LocalOpenModels provides { state.page = AssistantPage.MODELS }) {
        ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen, drawerContent = {
            ModalDrawerSheet(drawerContainerColor = HubColors.Card) {
                fun go(page: AssistantPage) { state.page = page; scope.launch { drawer.close() } }
                Text(state.name.shown, Modifier.padding(20.dp), color = HubColors.Gold, fontSize = 24.sp)
                // The pages (the chat is the three chats below); Ajustes lives in the profile circle at the bottom, as in other chat apps.
                AssistantPage.entries.filter { it != AssistantPage.ADVANCED && it != AssistantPage.SETTINGS && it != AssistantPage.CHAT }.forEach { page ->
                    NavigationDrawerItem(label = { Text(pageTitle(page, state.name)) }, selected = state.page == page,
                        icon = { Icon(page.icon, null) }, onClick = { go(page) }, modifier = Modifier.padding(horizontal = 12.dp))
                }
                HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = HubColors.Muted.copy(alpha = 0.3f))
                // The three chats, each answered only by its own: the rules, the phone's model, or the API.
                ChatKind.entries.forEach { kind ->
                    NavigationDrawerItem(label = { Text(stringResource(chatLabel(kind))) },
                        selected = state.page == AssistantPage.CHAT && state.chat == kind,
                        icon = { Icon(chatIcon(kind), null) },
                        onClick = { state.openChat(kind); actions.chatChosen(kind); go(AssistantPage.CHAT) },
                        modifier = Modifier.padding(horizontal = 12.dp))
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.clip(CircleShape).background(HubColors.Gold).clickable(onClickLabel = stringResource(R.string.chat_new)) {
                        state.newChat(); go(AssistantPage.CHAT)
                    }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Edit, null, tint = HubColors.Background)
                        Text(stringResource(R.string.drawer_chat), Modifier.padding(start = 8.dp), color = HubColors.Background, fontSize = 17.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    // The profile: her settings (name, voice, who understands, models and API…).
                    val profile = stringResource(R.string.drawer_profile, pageTitle(AssistantPage.SETTINGS, state.name))
                    Box(Modifier.size(52.dp).clip(CircleShape)
                        .background(if (state.page == AssistantPage.SETTINGS || state.page == AssistantPage.ADVANCED) HubColors.Gold else HubColors.Background)
                        .clickable(onClickLabel = profile) { go(AssistantPage.SETTINGS) }.semantics { contentDescription = profile },
                        contentAlignment = Alignment.Center) {
                        Text(state.name.shown.take(2).uppercase(), color = if (state.page == AssistantPage.SETTINGS) HubColors.Background else HubColors.Gold,
                            fontSize = 18.sp)
                    }
                }
            }
        }) {
            if (state.page == AssistantPage.CHAT) chat(openMenu)
            else Column(Modifier.fillMaxSize().background(HubColors.Background).statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(openMenu) { Icon(Icons.Default.Menu, stringResource(R.string.assistant_menu), tint = HubColors.Text) }
                    Text(pageTitle(state.page, state.name), color = HubColors.Text, fontSize = 22.sp)
                }
                when (state.page) {
                    AssistantPage.MODELS -> ModelPage(state)
                    AssistantPage.MCP -> PhoneMcpScreen(state, actions.manageHub) { state.page = AssistantPage.RS }
                    AssistantPage.RS -> RsScreen(state.interpreter, state.dataset, missed = state.missed, recovery = state.recovery,
                        learned = state.learned)
                    AssistantPage.SETTINGS -> LuciaSettings(state, actions)
                    AssistantPage.ADVANCED -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                        state.local?.let { HubCard { HubConnectionSettings(it) } }
                    }
                    AssistantPage.CHAT -> Unit
                }
            }
        }
    }
}

internal fun chatLabel(kind: ChatKind) = when (kind) {
    ChatKind.ASSISTANT -> R.string.chat_assistant; ChatKind.MODEL -> R.string.chat_model; ChatKind.API -> R.string.chat_api
}

private fun chatIcon(kind: ChatKind) = when (kind) {
    ChatKind.ASSISTANT -> Icons.Default.RecordVoiceOver; ChatKind.MODEL -> Icons.Default.Memory; ChatKind.API -> Icons.Default.Cloud
}

/** «Ajustes de Luna» when she is called Luna: the title follows the name chosen in her settings. */
@Composable private fun pageTitle(page: AssistantPage, name: WakeName) =
    if (page == AssistantPage.SETTINGS) stringResource(page.label, name.shown) else stringResource(page.label)

@Composable private fun ModelPage(state: AssistantState) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        state.local?.let { HubCard { LocalModelSettings(it) } }
    }
}
