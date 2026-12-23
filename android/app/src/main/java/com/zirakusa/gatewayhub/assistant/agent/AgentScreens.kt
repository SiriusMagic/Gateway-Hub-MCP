package com.zirakusa.gatewayhub.assistant.agent

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.GoldButton
import com.zirakusa.gatewayhub.assistant.Hint
import com.zirakusa.gatewayhub.assistant.SettingSwitch
import com.zirakusa.gatewayhub.assistant.SettingsCard
import com.zirakusa.gatewayhub.assistant.local.McpTool
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.PocketDialog
import java.time.DayOfWeek
import java.time.format.TextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The four pages of Arka 1.0's «agent» features: Memoria, Tareas programadas, Habilidades and Servidores MCP. Everything
// on them is the person's: a model can't add, change or delete any of it. Cards in PocketPal's style (SettingsCard).

@Composable private fun Page(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) =
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp), content = content)

@Composable private fun RowSwitch(on: Boolean, change: (Boolean) -> Unit) =
    Switch(on, change, colors = SwitchDefaults.colors(checkedTrackColor = HubColors.Gold, checkedThumbColor = HubColors.Background,
        checkedBorderColor = HubColors.Gold, uncheckedTrackColor = HubColors.Background, uncheckedThumbColor = HubColors.Muted,
        uncheckedBorderColor = HubColors.Muted))

@Composable private fun Confirm(text: String, onYes: () -> Unit, onNo: () -> Unit) = PocketDialog(onNo) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, color = HubColors.Text, fontSize = 16.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onNo) { Text(stringResource(R.string.agent_cancel)) }
            TextButton(onYes) { Text(stringResource(R.string.agent_delete), color = HubColors.Bad) }
        }
    }
}

@Composable private fun Delete(label: String, onClick: () -> Unit) =
    IconButton(onClick) { Icon(Icons.Outlined.DeleteOutline, label, tint = HubColors.Muted) }

// ---------------------------------------------------------------- Memoria

@Composable fun MemoryScreen() {
    val store = AgentStore.get(LocalContext.current)
    var draft by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Fact?>(null) }
    var deleting by remember { mutableStateOf<Fact?>(null) }
    var clearing by remember { mutableStateOf(false) }
    Page {
        item {
            SettingsCard {
                SettingSwitch(stringResource(R.string.memory_on), stringResource(R.string.memory_on_hint), store.memoryOn, store::switchMemory)
                Hint(stringResource(R.string.memory_privacy))
            }
        }
        item {
            SettingsCard(stringResource(R.string.memory_add)) {
                OutlinedTextField(draft, { draft = it.take(MemoryRules.MAX_CHARS) }, Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.memory_add_hint)) }, maxLines = 4)
                message?.let { Hint(stringResource(it)) }
                GoldButton(stringResource(R.string.agent_save)) {
                    message = when (store.remember(draft)) {
                        is MemoryRules.Change.Done -> { draft = ""; null }
                        MemoryRules.Change.Full -> R.string.memory_full
                        MemoryRules.Change.Same -> R.string.memory_same
                        MemoryRules.Change.Empty -> R.string.memory_empty
                    }
                }
            }
        }
        if (store.facts.isEmpty()) item { Hint(stringResource(R.string.memory_none)) }
        items(store.facts, key = { it.id }) { f ->
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.text, Modifier.weight(1f), color = HubColors.Text, fontSize = 15.sp)
                    IconButton({ editing = f }) { Icon(Icons.Outlined.Edit, stringResource(R.string.agent_edit), tint = HubColors.Muted) }
                    Delete(stringResource(R.string.agent_delete)) { deleting = f }
                }
            }
        }
        if (store.facts.isNotEmpty()) item {
            TextButton({ clearing = true }) { Text(stringResource(R.string.memory_clear), color = HubColors.Bad) }
        }
    }
    editing?.let { f ->
        var text by remember(f.id) { mutableStateOf(f.text) }
        PocketDialog({ editing = null }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(text, { text = it.take(MemoryRules.MAX_CHARS) }, Modifier.fillMaxWidth(), maxLines = 4)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ editing = null }) { Text(stringResource(R.string.agent_cancel)) }
                    TextButton({ if (store.editFact(f.id, text) is MemoryRules.Change.Done) editing = null }) { Text(stringResource(R.string.agent_save)) }
                }
            }
        }
    }
    deleting?.let { f -> Confirm(stringResource(R.string.memory_delete_ask, f.text), { store.forget(f.id); deleting = null }, { deleting = null }) }
    if (clearing) Confirm(stringResource(R.string.memory_clear_ask), { store.forgetAll(); clearing = false }, { clearing = false })
}

// ---------------------------------------------------------------- Habilidades

private fun displayName(context: android.content.Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull() ?: "skill.md"

@Composable fun SkillsScreen() {
    val context = LocalContext.current
    val store = AgentStore.get(context)
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<Skill?>(null) }
    var open by remember { mutableStateOf<Long?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (out.size() <= SkillRules.MAX_FILE_BYTES) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
                        out.toByteArray() to displayName(context, uri)
                    }
                }.getOrNull()
            }
            message = if (read == null) R.string.skills_unreadable else when (store.importSkill(read.first, read.second)) {
                null -> R.string.skills_added
                SkillRules.Refusal.EMPTY -> R.string.skills_empty
                SkillRules.Refusal.TOO_BIG -> R.string.skills_too_big
                SkillRules.Refusal.BINARY -> R.string.skills_binary
                SkillRules.Refusal.FULL -> R.string.skills_full
                SkillRules.Refusal.SAME_NAME -> R.string.skills_same
            }
        }
    }
    Page {
        item {
            SettingsCard {
                Hint(stringResource(R.string.skills_hint))
                message?.let { Hint(stringResource(it), HubColors.Text) }
                GoldButton(stringResource(R.string.skills_import)) { pick.launch(arrayOf("text/*", "application/octet-stream")) }
            }
        }
        if (store.skills.isEmpty()) item { Hint(stringResource(R.string.skills_none)) }
        items(store.skills, key = { it.id }) { s ->
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = HubColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        if (s.description.isNotEmpty()) Hint(s.description)
                    }
                    RowSwitch(s.on) { store.setSkillOn(s.id, it) }
                    Delete(stringResource(R.string.agent_delete)) { deleting = s }
                }
                TextButton({ open = if (open == s.id) null else s.id }) {
                    Text(stringResource(if (open == s.id) R.string.skills_hide else R.string.skills_show))
                }
                if (open == s.id) Text(s.body, color = HubColors.Muted, fontSize = 13.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
    }
    deleting?.let { s -> Confirm(stringResource(R.string.skills_delete_ask, s.name), { store.deleteSkill(s.id); deleting = null }, { deleting = null }) }
}

// ---------------------------------------------------------------- Tareas programadas

@OptIn(ExperimentalLayoutApi::class)
@Composable fun TasksScreen() {
    val context = LocalContext.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val store = AgentStore.get(context)
    var editing by remember { mutableStateOf<ScheduledTask?>(null) }
    var deleting by remember { mutableStateOf<ScheduledTask?>(null) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    Page {
        item {
            SettingsCard {
                Hint(stringResource(R.string.tasks_hint))
                Hint(stringResource(R.string.tasks_api_only))
                GoldButton(stringResource(R.string.tasks_new)) { editing = ScheduledTask(0, "", "", 8, 0) }
            }
        }
        if (store.tasks.isEmpty()) item { Hint(stringResource(R.string.tasks_none)) }
        items(store.tasks.sortedBy { it.hour * 60 + it.minute }, key = { it.id }) { t ->
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, color = HubColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Hint(when {
                            t.days.isEmpty() -> stringResource(R.string.tasks_once, "%02d:%02d".format(t.hour, t.minute), t.date?.toString() ?: "")
                            t.days.size == 7 -> stringResource(R.string.tasks_daily, "%02d:%02d".format(t.hour, t.minute))
                            else -> "%02d:%02d · ".format(t.hour, t.minute) + t.days.sorted().joinToString(" ") { d -> d.getDisplayName(TextStyle.SHORT, locale) }
                        })
                    }
                    RowSwitch(t.on) { store.setTaskOn(t.id, it); if (it) askNotifications() }
                    IconButton({ editing = t }) { Icon(Icons.Outlined.Edit, stringResource(R.string.agent_edit), tint = HubColors.Muted) }
                    Delete(stringResource(R.string.agent_delete)) { deleting = t }
                }
                if (t.lastAnswer.isNotEmpty()) Text(t.lastAnswer, color = HubColors.Muted, fontSize = 13.sp, maxLines = 6)
            }
        }
    }
    editing?.let { start ->
        var t by remember(start.id) { mutableStateOf(start) }
        var hour by remember(start.id) { mutableStateOf("%02d".format(start.hour)) }
        var minute by remember(start.id) { mutableStateOf("%02d".format(start.minute)) }
        var problems by remember(start.id) { mutableStateOf(emptyList<ScheduleRules.Problem>()) }
        PocketDialog({ editing = null }) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(if (start.id == 0L) R.string.tasks_new else R.string.agent_edit), color = HubColors.Text, fontSize = 18.sp)
                OutlinedTextField(t.title, { t = t.copy(title = it.take(ScheduleRules.MAX_TITLE)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.tasks_title_field)) }, singleLine = true, isError = ScheduleRules.Problem.TITLE in problems)
                OutlinedTextField(t.prompt, { t = t.copy(prompt = it.take(ScheduleRules.MAX_PROMPT)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.tasks_prompt_field)) }, minLines = 3, maxLines = 8, isError = ScheduleRules.Problem.PROMPT in problems)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(hour, { hour = it.filter(Char::isDigit).take(2) }, Modifier.width(80.dp), label = { Text(stringResource(R.string.tasks_hour)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = ScheduleRules.Problem.TIME in problems)
                    Text(" : ", color = HubColors.Text)
                    OutlinedTextField(minute, { minute = it.filter(Char::isDigit).take(2) }, Modifier.width(80.dp), label = { Text(stringResource(R.string.tasks_minute)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = ScheduleRules.Problem.TIME in problems)
                }
                Hint(stringResource(R.string.tasks_days_hint))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayOfWeek.entries.forEach { d ->
                        val on = d in t.days
                        FilterChip(on, { t = t.copy(days = if (on) t.days - d else t.days + d, date = null) },
                            { Text(d.getDisplayName(TextStyle.SHORT, locale)) }, shape = RoundedCornerShape(12.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = HubColors.Gold, selectedLabelColor = HubColors.Background))
                    }
                }
                // Before saving: each run is a question to the person's API (it may cost money), with memory and skills.
                Hint(pluralStringResource(R.plurals.tasks_runs, ScheduleRules.runsPerMonth(t), ScheduleRules.runsPerMonth(t)), HubColors.Text)
                Text(stringResource(R.string.tasks_cost), color = HubColors.Muted, fontSize = 13.sp)
                if (ScheduleRules.Problem.FULL in problems) Hint(stringResource(R.string.tasks_full), HubColors.Bad)
                if (ScheduleRules.Problem.PAST in problems) Hint(stringResource(R.string.tasks_past), HubColors.Bad)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ editing = null }) { Text(stringResource(R.string.agent_cancel)) }
                    TextButton({
                        // A one-time task is due the next time its hour comes (the date is worked out again).
                        val ready = t.copy(hour = hour.toIntOrNull() ?: -1, minute = minute.toIntOrNull() ?: -1, lastRun = 0, on = true, date = null)
                        problems = store.saveTask(ready)
                        if (problems.isEmpty()) { editing = null; askNotifications() }
                    }) { Text(stringResource(R.string.agent_save)) }
                }
            }
        }
    }
    deleting?.let { t -> Confirm(stringResource(R.string.tasks_delete_ask, t.title), { store.deleteTask(t.id); deleting = null }, { deleting = null }) }
}

// ---------------------------------------------------------------- Servidores MCP

private fun problemText(p: ServerRules.Problem) = when (p) {
    ServerRules.Problem.NAME -> R.string.servers_bad_name
    ServerRules.Problem.URL -> R.string.servers_bad_url
    ServerRules.Problem.NOT_HTTPS -> R.string.servers_not_https
    ServerRules.Problem.CREDENTIALS_IN_URL -> R.string.servers_credentials
    ServerRules.Problem.HEADER -> R.string.servers_bad_header
    ServerRules.Problem.SECRET -> R.string.servers_bad_secret
    ServerRules.Problem.FULL -> R.string.servers_full
    ServerRules.Problem.SAME_URL -> R.string.servers_same
}

@Composable fun ServersScreen() {
    val context = LocalContext.current
    val store = AgentStore.get(context)
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<RemoteServer?>(null) }
    var deleting by remember { mutableStateOf<RemoteServer?>(null) }
    var tools by remember { mutableStateOf<Map<Long, List<McpTool>>>(emptyMap()) }
    var failure by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var loading by remember { mutableStateOf<Long?>(null) }
    Page {
        item {
            SettingsCard {
                Hint(stringResource(R.string.servers_hint))
                Hint(stringResource(R.string.servers_confirm_hint))
                GoldButton(stringResource(R.string.servers_add)) { editing = RemoteServer(0, "", "https://") }
            }
        }
        if (store.servers.isEmpty()) item { Hint(stringResource(R.string.servers_none)) }
        items(store.servers, key = { it.id }) { s ->
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = HubColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(s.url, color = HubColors.Muted, fontSize = 12.sp, maxLines = 1)
                    }
                    RowSwitch(s.on) { store.setServerOn(s.id, it) }
                    IconButton({ editing = s }) { Icon(Icons.Outlined.Edit, stringResource(R.string.agent_edit), tint = HubColors.Muted) }
                    Delete(stringResource(R.string.agent_delete)) { deleting = s }
                }
                TextButton({
                    loading = s.id
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { RemoteMcp(context, s, { store.headerValue(s) }).tools() } }
                        result.onSuccess { tools = tools + (s.id to it); failure = failure - s.id }
                            .onFailure { failure = failure + (s.id to ((it as? RemoteMcpRules.Failed)?.code ?: "FAILED")) }
                        loading = null
                    }
                }, enabled = loading == null) { Text(stringResource(if (loading == s.id) R.string.servers_loading else R.string.servers_tools)) }
                failure[s.id]?.let { Hint(stringResource(R.string.servers_failed, it), HubColors.Bad) }
                tools[s.id]?.let { list ->
                    if (list.isEmpty()) Hint(stringResource(R.string.servers_no_tools))
                    list.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, color = HubColors.Text, fontSize = 14.sp)
                                Text(t.description.take(140), color = HubColors.Muted, fontSize = 12.sp, maxLines = 2)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.servers_trusted), color = HubColors.Muted, fontSize = 12.sp)
                            RowSwitch(t.name in s.trusted) { on -> store.trust(s.id, t.name, on) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { start ->
        var s by remember(start.id) { mutableStateOf(start) }
        var secret by remember(start.id) { mutableStateOf("") }
        var problems by remember(start.id) { mutableStateOf(emptyList<ServerRules.Problem>()) }
        PocketDialog({ editing = null }) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(if (start.id == 0L) R.string.servers_add else R.string.agent_edit), color = HubColors.Text, fontSize = 18.sp)
                OutlinedTextField(s.name, { s = s.copy(name = it.take(ServerRules.MAX_NAME)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.servers_name)) }, singleLine = true)
                OutlinedTextField(s.url, { s = s.copy(url = it.take(ServerRules.MAX_URL)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.servers_url)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(s.header, { s = s.copy(header = it.take(60)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.servers_header)) }, placeholder = { Text("Authorization") }, singleLine = true)
                if (s.header.isNotBlank()) OutlinedTextField(secret, { secret = it.take(ServerRules.MAX_SECRET) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.servers_secret)) },
                    placeholder = { Text(stringResource(if (start.id != 0L && start.header.isNotEmpty()) R.string.servers_secret_kept else R.string.servers_secret_hint)) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (ServerRules.privateHost(s.url)) Hint(stringResource(R.string.servers_private), HubColors.Bad)
                problems.forEach { Hint(stringResource(problemText(it)), HubColors.Bad) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ editing = null }) { Text(stringResource(R.string.agent_cancel)) }
                    TextButton({ problems = store.saveServer(s, secret); if (problems.isEmpty()) editing = null }) { Text(stringResource(R.string.agent_save)) }
                }
            }
        }
    }
    deleting?.let { s -> Confirm(stringResource(R.string.servers_delete_ask, s.name), { store.deleteServer(s.id); deleting = null }, { deleting = null }) }
}
