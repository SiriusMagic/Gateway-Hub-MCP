package com.zirakusa.gatewayhub.assistant

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpApp
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpStatus
import com.zirakusa.gatewayhub.data.PackageScanner
import com.zirakusa.gatewayhub.ui.EmptyState
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.LoadState
import com.zirakusa.gatewayhub.ui.SkeletonList
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PhoneMcpScreen(state: AssistantState, connectExternal: () -> Unit, openRs: () -> Unit = {}) {
    // «Puertos» is its own section of Configuración now.
    val tab = state.mcpTab.coerceIn(0, 2)
    Column {
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf(R.string.mcp_tab_general, R.string.mcp_tab_analytics, R.string.mcp_tab_diagnostics).forEachIndexed { index, label ->
                Tab(selected = index == tab, onClick = { state.mcpTab = index }, text = { Text(stringResource(label)) })
            }
        }
        when (tab) {
            0 -> GeneralMcp(state, connectExternal, openRs)
            1 -> McpAnalytics(state.diagnostics)
            else -> McpDiagnosis(state, connectExternal)
        }
    }
}

/** «Puertos»: this phone's ports, the family's access logs and each family app's ways in (read from Android). */
internal fun securitySource(context: android.content.Context, phone: com.zirakusa.gatewayhub.assistant.local.PhoneMcp?) =
    com.zirakusa.gatewayhub.assistant.security.PortScanner().let { scanner ->
        com.zirakusa.gatewayhub.assistant.security.SecuritySource(
            scan = { full, progress -> scanner.scan(if (full) com.zirakusa.gatewayhub.assistant.security.Ports.FULL
                else com.zirakusa.gatewayhub.assistant.security.Ports.QUICK, progress) },
            logs = { phone?.accessLogs().orEmpty() },
            apps = {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val rows = phone?.inventory()
                    val apps = rows?.map { it.app } ?: PackageScanner(context).installed()
                    com.zirakusa.gatewayhub.assistant.security.AppInspector(context)
                        .facts(apps, rows.orEmpty().associate { it.app.packageName to it.ipc })
                }
            },
            crashes = { com.zirakusa.gatewayhub.assistant.security.CrashLog.read(context) },
            clearCrashes = { com.zirakusa.gatewayhub.assistant.security.CrashLog.clear(context) })
    }

@Composable private fun GeneralMcp(state: AssistantState, connectExternal: () -> Unit, openRs: () -> Unit) {
    val local = state.local
    var apps by remember(local) { mutableStateOf<List<PhoneMcpApp>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(local, refresh) { apps = local?.phoneMcp?.inventory().orEmpty() }
    val inventory = apps
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var localOn by remember { mutableStateOf(prefs.localMcp) }
    var switched by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val phone = local?.phoneMcp
    LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            PhoneMcpControls(inventory.orEmpty().any { it.ipc == true }, { on ->
                scope.launch { switched = phone?.setIpcAll(on); refresh++ }
            }, localOn, { prefs.localMcp = it; localOn = it; refresh++ }, connectExternal, switched)
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.phone_mcp_apps), Modifier.weight(1f), color = HubColors.Text, fontSize = 18.sp)
                TextButton({ refresh++ }) { Text(stringResource(R.string.refresh)) }
            }
        }
        // Still reading: the cards' silhouette; none found: what to do («Actualizar»). Reading the apps never fails here.
        when (val load = LoadState.pending(inventory)) {
            LoadState.Loading, is LoadState.Failed ->
                item { SkeletonList(rows = 3) }
            LoadState.Empty -> item {
                EmptyState(Icons.Outlined.Apps, stringResource(R.string.scanner_none_title),
                    stringResource(R.string.scanner_none_hint), actionLabel = stringResource(R.string.refresh)) { refresh++ }
            }
            is LoadState.Ready -> items(load.value, key = { it.app.packageName }) { row ->
                PhoneMcpCard(row) { on -> scope.launch { phone?.setIpc(row.app, on); refresh++ } }
            }
        }
        // «Sentimientos», one more app in the list (Lucía's rules), with the same card as the others.
        item { SentimientosCard(openRs) }
    }
}

@Composable private fun PhoneMcpCard(row: PhoneMcpApp, onIpc: (Boolean) -> Unit) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var openFailed by remember { mutableStateOf(false) }
    val family = Catalog.byPackage(row.app.packageName)
    val known = Skills.every.filter { it.app == family?.id }.map { it.label }.distinct()
    HubCard {
        Text(row.app.label, color = HubColors.Text, fontSize = 18.sp)
        row.app.version.takeIf { it.isNotBlank() }?.let { Text(it, color = HubColors.Muted) }
        // «Conexión IPC con Gateway Hub» for this app alone (an app that does not say has no switch here).
        row.ipc?.let { on ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.phone_mcp_app_remote), Modifier.weight(1f), color = HubColors.Text)
                Switch(on, onIpc)
            }
        }
        Text(if (row.status == PhoneMcpStatus.LISTED) pluralStringResource(R.plurals.phone_mcp_listed, row.tools.size, row.tools.size) else stringResource(row.status.label),
            color = if (row.status == PhoneMcpStatus.READY || row.status == PhoneMcpStatus.LISTED) HubColors.Good else HubColors.Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                openFailed = try {
                    context.startActivity(Intent(PackageScanner.ACTION).addCategory(Intent.CATEGORY_DEFAULT)
                        .setPackage(row.app.packageName))
                    false
                } catch (_: ActivityNotFoundException) { true } catch (_: SecurityException) { true }
            }) { Text(stringResource(R.string.scan_open)) }
            if (known.isNotEmpty() || row.tools.isNotEmpty()) {
                TextButton({ expanded = !expanded }) { Text(stringResource(R.string.phone_mcp_tools)) }
            }
        }
        if (openFailed) Text(stringResource(R.string.phone_mcp_open_failed), color = HubColors.Bad)
        if (expanded) {
            if (row.tools.isNotEmpty()) {
                row.tools.forEach { tool ->
                    when (tool.name) {
                        "library_search" -> if (row.status == PhoneMcpStatus.READY) Text(stringResource(R.string.phone_mcp_search), color = HubColors.Text) else ToolRow(tool)
                        "player_state" -> if (row.status == PhoneMcpStatus.READY) Text(stringResource(R.string.phone_mcp_player), color = HubColors.Text) else ToolRow(tool)
                        else -> ToolRow(tool)
                    }
                }
            } else {
                Text(stringResource(R.string.phone_mcp_known), color = HubColors.Muted)
                known.forEach { Text(it, color = HubColors.Text) }
            }
        }
    }
}

/** One tool as the app lists it: its title (or name) and the first line of what it does. */
@Composable private fun ToolRow(tool: com.zirakusa.gatewayhub.assistant.local.McpTool) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Text(tool.title.ifBlank { tool.name }, color = HubColors.Text)
        tool.description.lineSequence().firstOrNull()?.take(120)?.takeIf { it.isNotBlank() }?.let { Text(it, color = HubColors.Muted, fontSize = 13.sp) }
    }
}

/**
 * «Sentimientos» as one more app of «Apps de este teléfono», with the same card: «Abrir» opens RS (its rules). It has no
 * MCP tools of its own yet, so «Herramientas» says so and what integration is missing; no tool is made up here.
 */
@Composable private fun SentimientosCard(openRs: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    HubCard {
        Text(stringResource(R.string.interpreter_feelings), color = HubColors.Text, fontSize = 18.sp)
        Text(stringResource(R.string.sentimientos_by), color = HubColors.Muted)
        Text(pluralStringResource(R.plurals.sentimientos_status, Examples.rules.size, Examples.rules.size), color = HubColors.Good)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(openRs) { Text(stringResource(R.string.scan_open)) }
            TextButton({ expanded = !expanded }) { Text(stringResource(R.string.phone_mcp_tools)) }
        }
        if (expanded) {
            Text(stringResource(R.string.sentimientos_no_tools), color = HubColors.Muted, fontSize = 13.sp)
            Text(stringResource(R.string.sentimientos_missing), color = HubColors.Muted, fontSize = 13.sp)
        }
    }
}
