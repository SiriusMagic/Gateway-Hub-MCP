package com.zirakusa.gatewayhub.assistant

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import java.time.LocalDate

/** RS's quick filters: one language (null: all) and/or only the phrases a model wrote. */
internal data class RsFilter(val lang: String? = null, val generated: Boolean = false) {
    /** Whether the canonical phrases (Spanish, written by hand) pass. */
    val canonical get() = !generated && (lang == null || lang == "es")
}

/** One rule in RS: the canonical phrase, its intent and the dataset phrases shown under it; [dimmed]: filtered out itself. */
internal data class RsRule(val rule: Examples.Rule, val intent: String?, val phrases: List<DatasetPhrase>, val dimmed: Boolean)

/** One group of the RS page: Lucía's own rules (no app) or one family app's. */
internal data class RsGroup(val app: FamilyApp?, val rules: List<RsRule>) {
    val key get() = app?.id ?: LUCIA
    val extra get() = rules.sumOf { it.phrases.size }
    companion object { const val LUCIA = "lucia" }
}

/**
 * RS's groups for [query] (phrase or what it does, accents and case ignored) and [filter], with the [dataset] phrases
 * under each rule. A rule stays while it or one of its phrases passes; empty groups are left out. Pure.
 */
internal fun rsGroups(query: String, dataset: IntentDataset = IntentDataset.EMPTY, filter: RsFilter = RsFilter()): List<RsGroup> {
    val q = Words.normalize(query).trim()
    fun hit(text: String) = q.isEmpty() || Words.normalize(text).contains(q)
    fun rule(r: Examples.Rule): RsRule? {
        val intent = DatasetIntents.of(r)
        val own = hit(r.phrase + " " + (r.label ?: r.tool.orEmpty()))
        val phrases = intent?.let(dataset::of).orEmpty()
            .filter { (filter.lang == null || it.lang == filter.lang) && (!filter.generated || it.generated) && (own || hit(it.text)) }
        val shown = filter.canonical && own
        return if (shown || phrases.isNotEmpty()) RsRule(r, intent, phrases, dimmed = !shown) else null
    }
    return (listOf(null as FamilyApp?) + Catalog.apps).map { app -> RsGroup(app, Examples.rulesFor(app?.id).mapNotNull(::rule)) }
        .filter { it.rules.isNotEmpty() }
}

/**
 * «RS» (Regla de Sentimiento), its own page in the side menu, apart from MCP: every phrase Lucía's rules understand and
 * what it does, with the dataset's other ways of saying it (other words, idioms, languages) under each one. A search,
 * quick filters (language, «Generadas») and «Ampliar con IA» per group. Nothing floats over the list: the cards' header
 * and buttons are always reachable, and the list ends with room to spare above the system bars.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun RsScreen(interpreter: Interpreter, data: DatasetControls? = null, missed: MissedLog? = null,
    recovery: RecoveryControls? = null, openApp: ((FamilyApp) -> Boolean)? = null) {
    val context = LocalContext.current
    val open = openApp ?: remember(context) { AndroidHands(context)::open }
    var query by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf<String?>(null) }
    var generated by rememberSaveable { mutableStateOf(false) }
    var showMissed by rememberSaveable { mutableStateOf(false) }
    val dataset = data?.dataset ?: IntentDataset.EMPTY
    val filter = RsFilter(lang, generated)
    val groups = rsGroups(query, dataset, filter)
    val filtering = query.isNotBlank() || filter != RsFilter()
    LazyColumn(Modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            HubCard {
                Text(stringResource(R.string.rs_title), color = HubColors.Text, fontSize = 18.sp)
                Hint(stringResource(R.string.rs_intro))
                Text(pluralStringResource(R.plurals.phone_mcp_rules_total, Examples.rules.size, Examples.rules.size, Examples.rulesFor(null).size), color = HubColors.Muted, fontSize = 13.sp)
                Text(stringResource(R.string.rs_interpreter, stringResource(when (interpreter) {
                    Interpreter.FEELINGS -> R.string.interpreter_feelings; Interpreter.MCP -> R.string.interpreter_mcp; Interpreter.AUTO -> R.string.interpreter_auto
                })), color = if (interpreter == Interpreter.MCP) HubColors.Muted else HubColors.Good, fontSize = 13.sp)
            }
        }
        data?.let { item { DatasetCard(it) } }
        item {
            OutlinedTextField(query, { query = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text(stringResource(R.string.rs_search)) })
        }
        item {
            val languages = (listOf("es", "en") + dataset.languages).distinct()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipGrid(listOf(ChipItem(stringResource(R.string.dataset_all), lang == null) { lang = null }) +
                    languages.map { code -> ChipItem(languageName(code), lang == code) { lang = if (lang == code) null else code } }, columns = 3)
                ChipGrid(listOf(ChipItem("✦ " + stringResource(R.string.dataset_generated), generated) { generated = !generated }), columns = 1)
                missed?.let { m ->
                    ChipGrid(listOf(ChipItem(stringResource(R.string.missed_chip, m.items.size), showMissed) { showMissed = !showMissed }), columns = 1)
                }
            }
        }
        if (missed != null && showMissed) {
            // «No reconocidas»: what Lucía did not understand, each with «Enviar a DeepSeek» and «Eliminar».
            item { MissedHeader(missed, recovery) }
            items(missed.items, key = { "missed:" + IntentDataset.key(it.said) }) { MissedCard(it, missed, recovery) }
        } else {
            if (groups.isEmpty()) item { Text(stringResource(R.string.rs_none), color = HubColors.Muted) }
            items(groups, key = { it.key }) { group -> RsGroupCard(group, filtering, open, data) }
        }
    }
}

@Composable private fun languageName(code: String) = when (code) {
    "es" -> stringResource(R.string.dataset_lang_es)
    "en" -> stringResource(R.string.dataset_lang_en)
    else -> code.uppercase()
}

/** «Ampliar reglas con IA»: where the dataset lives, the DeepSeek key, importing a `.lucia` file and the last result. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun DatasetCard(data: DatasetControls) {
    var asking by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(data::import) }
    HubCard {
        Text(stringResource(R.string.dataset_title), color = HubColors.Text, fontSize = 17.sp)
        Hint(stringResource(R.string.dataset_hint))
        Text(pluralStringResource(R.plurals.dataset_total, data.dataset.size, data.dataset.size), color = HubColors.Gold, fontSize = 13.sp)
        val where = data.where
        if (where != null) Text(stringResource(R.string.dataset_where, where + IntentDataset.FILE), color = HubColors.Muted, fontSize = 13.sp)
        else Hint(stringResource(R.string.dataset_private), HubColors.Bad)
        Text(stringResource(if (data.hasKey) R.string.dataset_key_ready else R.string.dataset_key_missing),
            color = if (data.hasKey) HubColors.Good else HubColors.Muted, fontSize = 13.sp)
        data.note?.let { Text(noteText(it), color = if (it is DatasetNote.Failed) HubColors.Bad else HubColors.Good, fontSize = 13.sp) }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ asking = true }) { Text(stringResource(R.string.dataset_key)) }
            OutlinedButton({ pick.launch(arrayOf("application/octet-stream", "application/json", "text/plain", "*/*")) }) {
                Text(stringResource(R.string.dataset_import))
            }
        }
    }
    if (asking) KeyDialog(data) { asking = false }
}

@Composable private fun noteText(note: DatasetNote) = when (note) {
    is DatasetNote.Added -> pluralStringResource(R.plurals.dataset_added, note.added, note.added, note.dropped)
    is DatasetNote.Imported -> pluralStringResource(R.plurals.dataset_imported, note.added, note.added, note.dropped)
    is DatasetNote.Failed -> stringResource(when (note.reason) {
        DatasetNote.Reason.NO_KEY -> R.string.dataset_fail_no_key
        DatasetNote.Reason.KEY -> R.string.dataset_fail_key
        DatasetNote.Reason.BALANCE -> R.string.dataset_fail_balance
        DatasetNote.Reason.BUSY -> R.string.dataset_fail_busy
        DatasetNote.Reason.NETWORK -> R.string.dataset_fail_network
        DatasetNote.Reason.FORMAT -> R.string.dataset_fail_format
        DatasetNote.Reason.NOT_A_DATASET -> R.string.dataset_fail_file
        DatasetNote.Reason.STORAGE -> R.string.dataset_fail_storage
    })
}

/** The key is typed here, hidden, and only ever sealed in the Keystore; it is never shown again. */
@Composable private fun KeyDialog(data: DatasetControls, close: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        containerColor = HubColors.Card,
        title = { Text(stringResource(R.string.dataset_key_title), color = HubColors.Text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.dataset_key_body), color = HubColors.Muted, fontSize = 14.sp)
                OutlinedTextField(key, { key = it.take(200); invalid = false }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.dataset_key_field)) }, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false), isError = invalid)
                if (invalid) Text(stringResource(R.string.dataset_key_invalid), color = HubColors.Bad, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton({ if (data.saveKey(key)) close() else invalid = true }, enabled = key.isNotBlank()) {
                Text(stringResource(R.string.dataset_key_save), color = HubColors.Gold)
            }
        },
        dismissButton = {
            Row {
                if (data.hasKey) TextButton({ data.forgetKey(); close() }) { Text(stringResource(R.string.dataset_key_forget), color = HubColors.Bad) }
                TextButton(close) { Text(stringResource(R.string.dataset_cancel), color = HubColors.Muted) }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun RsGroupCard(group: RsGroup, open: Boolean, openApp: (FamilyApp) -> Boolean, data: DatasetControls?) {
    var expanded by rememberSaveable(group.key) { mutableStateOf(false) }
    var openFailed by remember(group.key) { mutableStateOf(false) }
    val res = LocalResources.current
    HubCard {
        Text(group.app?.name ?: stringResource(R.string.lucia), color = HubColors.Text, fontSize = 17.sp)
        val count = pluralStringResource(if (group.app == null) R.plurals.rs_own else R.plurals.rs_count, group.rules.size, group.rules.size)
        val extra = group.extra.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.dataset_group_extra, it, it) }
        Text(listOfNotNull(count, extra).joinToString(" · "), color = HubColors.Muted, fontSize = 13.sp)
        // The card's own buttons, on their own line (they wrap instead of being squeezed or covered). While searching or
        // filtering, every group with a match is shown open. «Abrir» opens the app itself; Lucía's own rules have none.
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            group.app?.let { app -> OutlinedButton({ openFailed = !openApp(app) }) { Text(stringResource(R.string.scan_open)) } }
            if (!open) TextButton({ expanded = !expanded }) { Text(stringResource(if (expanded) R.string.phone_mcp_rules_hide else R.string.rs_show)) }
            data?.let { d ->
                val busy = d.expanding == group.key
                TextButton({
                    d.expand(group.key, group.rules.mapNotNull { r ->
                        r.intent?.let { DatasetAsk(it, r.rule.phrase, r.rule.label ?: Talk.label(Parser.parse(r.rule.phrase, LocalDate.now()).action, res)) }
                    })
                }, enabled = d.expanding == null) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = HubColors.Gold, strokeWidth = 2.dp)
                    else Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = HubColors.Gold)
                    Text(stringResource(if (busy) R.string.dataset_expanding else R.string.dataset_expand), Modifier.padding(start = 6.dp))
                }
            }
        }
        if (openFailed) Text(stringResource(R.string.phone_mcp_open_failed), color = HubColors.Bad)
        if (expanded || open) Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) { RulesList(group.rules, data?.let { it::remove }) }
    }
}

/**
 * Each rule, compact: the phrase with its action as a small label on the right, then the dataset's phrases for it
 * (language badge, ✦ when a model wrote it, and a way to take it out).
 */
@Composable internal fun RulesList(rules: List<RsRule>, remove: ((DatasetPhrase) -> Unit)?) {
    val res = LocalResources.current
    val today = remember { LocalDate.now() }
    Column(Modifier.padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rules.forEach { r ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("«${r.rule.phrase}»", Modifier.weight(1f).padding(end = 8.dp), color = if (r.dimmed) HubColors.Muted else HubColors.Text,
                        fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val what = r.rule.label ?: r.rule.tool?.replace('_', ' ')
                        ?: remember(r.rule.phrase) { Talk.label(Parser.parse(r.rule.phrase, today).action, res) }
                    ActionLabel(listOfNotNull(what, if (r.rule.asks) stringResource(R.string.phone_mcp_rule_asks) else null).joinToString(" · "))
                }
                r.phrases.forEach { p -> PhraseRow(p, remove) }
            }
        }
    }
}

/** What a rule does, as a small outlined label (gold text on the card). */
@Composable private fun ActionLabel(text: String) =
    Text(text, Modifier.border(1.dp, HubColors.Line, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
        color = HubColors.Gold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable private fun PhraseRow(p: DatasetPhrase, remove: ((DatasetPhrase) -> Unit)?) =
    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(p.lang.uppercase(), Modifier.clip(RoundedCornerShape(6.dp)).background(HubColors.Line).padding(horizontal = 6.dp, vertical = 1.dp),
            color = HubColors.Text, fontSize = 11.sp)
        Text(p.text, Modifier.weight(1f).padding(horizontal = 8.dp), color = HubColors.Text, fontSize = 14.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (p.generated) Icon(Icons.Default.AutoAwesome, stringResource(R.string.dataset_generated_badge), Modifier.size(14.dp), tint = HubColors.Gold)
        if (remove != null) IconButton({ remove(p) }, Modifier.size(32.dp)) {
            Icon(Icons.Default.Close, stringResource(R.string.dataset_remove), Modifier.size(16.dp), tint = HubColors.Muted)
        }
    }
