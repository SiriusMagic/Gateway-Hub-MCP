package com.zirakusa.gatewayhub.assistant

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Environment
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** What one RS recognition produced + what Gosbi did with it. */
private data class ContractsEntry(
    val input: String,
    val rsLabel: String,
    val gosbiApp: String?,
    val gosbiCommand: JSONObject?,
    val result: String,
)

/** All Gosbi apps this Arka instance can send commands to. */
private data class ContractStatus(
    val app: String,
    val title: String,
    val itemCount: Int,
    val lastModified: Long,
    val lastDoneResult: String?,
)

private val GOSBI_APPS = mapOf(
    "stone" to "Stone (música)",
)

private fun fmtTime(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))

private fun gosbiBase() = File(
    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "model/gosbi"
)

private fun readStatuses(): List<ContractStatus> = GOSBI_APPS.map { (app, title) ->
    val dir = File(gosbiBase(), app)
    val lib = File(dir, "library.json")
    val done = File(dir, "command.done.json")
    val count = if (lib.exists()) runCatching { JSONArray(lib.readText()).length() }.getOrDefault(0) else -1
    val doneResult = if (done.exists()) runCatching {
        val o = JSONObject(done.readText())
        "result=${o.optString("result")} id=${o.optString("id", "—")}"
    }.getOrNull() else null
    ContractStatus(app, title, count, if (lib.exists()) lib.lastModified() else 0L, doneResult)
}

/** Maps a parsed [Command] to (appName, GosbiJSON) or null if no Gosbi contract covers it. */
private fun commandToGosbi(cmd: Command): Pair<String, JSONObject>? {
    val id = "g_${System.currentTimeMillis()}"
    return when {
        cmd.action == Action.PLAY_MUSIC -> {
            val query = cmd["query"]?.takeIf { it.isNotBlank() } ?: return null
            "stone" to JSONObject().put("id", id).put("action", "play").put("query", query)
        }
        cmd.action == Action.MEDIA -> when (cmd["key"]) {
            MediaKey.PAUSE.name, "PAUSE" -> "stone" to JSONObject().put("id", id).put("action", "toggle")
            MediaKey.RESUME.name, "RESUME" -> "stone" to JSONObject().put("id", id).put("action", "toggle")
            MediaKey.NEXT.name, "NEXT" -> "stone" to JSONObject().put("id", id).put("action", "next")
            MediaKey.PREVIOUS.name, "PREVIOUS" -> "stone" to JSONObject().put("id", id).put("action", "previous")
            else -> null
        }
        else -> null
    }
}

/** Human-readable label for a [Command], shown in the RS section. */
private fun commandLabel(cmd: Command): String = when (cmd.action) {
    Action.PLAY_MUSIC -> "▶ play · query=\"${cmd["query"] ?: "?"}\""
    Action.MEDIA -> when (cmd["key"]) {
        MediaKey.PAUSE.name -> "⏸ pause"
        MediaKey.RESUME.name -> "▶ resume"
        MediaKey.NEXT.name -> "⏭ next"
        MediaKey.PREVIOUS.name -> "⏮ previous"
        MediaKey.RESTART.name -> "↩ restart"
        else -> "⏯ media · ${cmd["key"]}"
    }
    Action.UNKNOWN -> ""
    else -> cmd.action.name.lowercase().replace('_', ' ')
}

/**
 * Actually executes the command on the device: opens Stone with a search query,
 * or sends a media key event to the active media session.
 * Must be called on the Main thread (startActivity).
 */
private fun executeCommand(ctx: Context, cmd: Command) {
    when (cmd.action) {
        Action.PLAY_MUSIC -> {
            val query = cmd["query"]?.takeIf { it.isNotBlank() } ?: return
            val pm = ctx.packageManager
            @Suppress("DEPRECATION")
            val pkg = listOf("com.zirakusa.stone", "com.zirakusa.stone.kotlin.preview")
                .firstOrNull { runCatching { pm.getPackageInfo(it, 0) }.isSuccess } ?: return
            runCatching {
                ctx.startActivity(Intent("android.media.action.MEDIA_PLAY_FROM_SEARCH").apply {
                    setPackage(pkg)
                    putExtra(SearchManager.QUERY, query)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
        Action.MEDIA -> {
            val keyCode = when (cmd["key"]) {
                MediaKey.PAUSE.name, MediaKey.RESUME.name -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                MediaKey.NEXT.name -> KeyEvent.KEYCODE_MEDIA_NEXT
                MediaKey.PREVIOUS.name -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                else -> return
            }
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            @Suppress("DEPRECATION")
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            @Suppress("DEPRECATION")
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        else -> {}
    }
}

private fun writeGosbi(app: String, json: JSONObject) {
    val dir = File(gosbiBase(), app)
    if (!dir.exists()) dir.mkdirs()
    val part = File(dir, "command.json.part")
    part.writeText(json.toString())
    part.renameTo(File(dir, "command.json"))
}

/**
 * The «Contratos» chat: RS on top (shows what intent was recognised), Gosbi below (live contract state).
 * Input box at the bottom. The user types natural language; the RS maps it to a command; the command maps
 * to a Gosbi JSON and is written atomically to Downloads/gosbi/<app>/command.json.
 */
@Composable internal fun ContractsChatScreen(state: AssistantState) {
    var typed by rememberSaveable { mutableStateOf("") }
    var entries by remember { mutableStateOf(emptyList<ContractsEntry>()) }
    var statuses by remember { mutableStateOf(emptyList<ContractStatus>()) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    fun reload() { scope.launch { statuses = withContext(Dispatchers.IO) { readStatuses() } } }
    LaunchedEffect(Unit) { reload() }

    fun send() {
        val raw = typed.trim().ifBlank { return }
        typed = ""
        scope.launch {
            // Parse on IO, then execute on Main (startActivity requires main thread)
            val cmd = withContext(Dispatchers.IO) { Parser.parse(raw, LocalDate.now()) }
            val rsLabel = commandLabel(cmd).ifEmpty { null }
            val gosbi = commandToGosbi(cmd)
            withContext(Dispatchers.IO) {
                if (gosbi != null) writeGosbi(gosbi.first, gosbi.second)
            }
            // Actually trigger the action: open Stone or send a media key event
            executeCommand(ctx, cmd)
            val result = when {
                gosbi != null -> "→ ${gosbi.first} · ${gosbi.second.optString("action")}"
                rsLabel != null -> "RS reconoció pero sin contrato Gosbi"
                else -> "No reconocido"
            }
            entries = listOf(ContractsEntry(raw, rsLabel ?: "?", gosbi?.first, gosbi?.second, result)) + entries.take(19)
            if (gosbi != null) {
                kotlinx.coroutines.delay(650)
                reload()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(HubColors.Background).statusBarsPadding().navigationBarsPadding()
    ) {
        // ── Scrollable body ──
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ── RS section ──
            item {
                SectionLabel(stringResource(R.string.contracts_rs_section))
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.contracts_rs_none),
                        color = HubColors.Muted, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            } else {
                items(entries) { e -> RsEntryCard(e) }
            }

            // ── Gosbi section ──
            item { Spacer(Modifier.height(4.dp)); SectionLabel(stringResource(R.string.contracts_gosbi_section)) }
            items(statuses) { s -> ContractStatusCard(s) }
            item { Spacer(Modifier.height(4.dp)) }
        }

        // ── Input bar ──
        ContractsInput(typed, { typed = it }, onSend = ::send)
    }
}

@Composable private fun SectionLabel(text: String) = Text(
    text, color = HubColors.Gold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
)

@Composable private fun RsEntryCard(e: ContractsEntry) {
    HubCard {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("\"${e.input}\"", color = HubColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            if (e.rsLabel == "?") {
                Text(stringResource(R.string.contracts_rs_unknown), color = HubColors.Bad, fontSize = 12.sp)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("RS →", color = HubColors.Muted, fontSize = 12.sp)
                    Text(e.rsLabel, color = HubColors.Good, fontSize = 12.sp)
                }
                Spacer(Modifier.height(2.dp))
                if (e.gosbiApp != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Gosbi →", color = HubColors.Muted, fontSize = 12.sp)
                        Text(e.result, color = HubColors.Gold, fontSize = 12.sp)
                    }
                } else {
                    Text(stringResource(R.string.contracts_no_app), color = HubColors.Muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable private fun ContractStatusCard(s: ContractStatus) {
    HubCard {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(s.title, color = HubColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            if (s.itemCount < 0) {
                Text("library.json no existe — abre la app.", color = HubColors.Bad, fontSize = 12.sp)
            } else {
                Text(
                    "${s.itemCount} elementos · ${if (s.lastModified > 0) fmtTime(s.lastModified) else "—"}",
                    color = HubColors.Good, fontSize = 12.sp
                )
            }
            s.lastDoneResult?.let {
                Spacer(Modifier.height(2.dp))
                Text("↩ $it", color = HubColors.Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable private fun ContractsInput(value: String, onValueChange: (String) -> Unit, onSend: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(24.dp))
            .background(HubColors.Card).padding(8.dp)
    ) {
        OutlinedTextField(
            value, onValueChange = { onValueChange(it.take(200)) },
            Modifier.fillMaxWidth(), maxLines = 3,
            placeholder = { Text(stringResource(R.string.contracts_placeholder), color = HubColors.Muted) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent
            )
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (value.isNotBlank()) GoldButton(stringResource(R.string.send)) { onSend() }
        }
    }
}
