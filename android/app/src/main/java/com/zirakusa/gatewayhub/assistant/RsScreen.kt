package com.zirakusa.gatewayhub.assistant

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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

/** RS's quick filters: one category and one language (null: all) and/or only the phrases a model wrote. */
internal data class RsFilter(val lang: String? = null, val generated: Boolean = false, val category: String? = null) {
    /** Whether the canonical phrases (Spanish, written by hand) pass. */
    val canonical get() = !generated && (lang == null || lang == "es")
}

/**
 * One rule in RS: the canonical phrase, its intent, its [category] ([overridden] when the person moved it), the dataset
 * phrases and the phrases saved from DeepSeek ([saved]) shown under it; [dimmed]: filtered out itself.
 */
internal data class RsRule(val rule: Examples.Rule, val intent: String?, val phrases: List<DatasetPhrase>, val dimmed: Boolean,
    val category: String = Categories.ofApp(rule.app), val overridden: Boolean = false, val saved: List<DatasetPhrase> = emptyList()) {
    /** What the rule is shown as: its template when it has variables («llama a {contacto}»), else its phrase. */
    val shown get() = intent?.let(DatasetIntents::template)?.takeIf(Templates::has) ?: rule.phrase
}

/** One group of the RS page: a functional category (Sistema, Cámara, Música, Vídeo) or one other family app. */
internal data class RsGroup(val category: String, val rules: List<RsRule>) {
    val key get() = category
    /** The app «Abrir» opens (Sistema has none). */
    val app get() = Categories.app(category)
    val extra get() = rules.sumOf { it.phrases.size + it.saved.size }
}

/**
 * RS's groups for [query] (phrase or what it does, accents and case ignored) and [filter], by category ([learned] holds
 * the person's changes), with the [dataset] phrases and the saved ones under each rule. A rule stays while it or one of
 * its phrases passes; empty groups are left out. Pure.
 */
internal fun rsGroups(query: String, dataset: IntentDataset = IntentDataset.EMPTY, filter: RsFilter = RsFilter(),
    learned: LearnedRules = LearnedRules.EMPTY): List<RsGroup> {
    val q = Words.normalize(query).trim()
    fun hit(text: String) = q.isEmpty() || Words.normalize(text).contains(q)
    fun rule(r: Examples.Rule): RsRule? {
        val intent = DatasetIntents.of(r)
        val category = intent?.let(learned::category) ?: Categories.ofApp(r.app)
        if (filter.category != null && category != filter.category) return null
        val own = hit(r.phrase + " " + intent?.let(DatasetIntents::template).orEmpty() + " " + (r.label ?: r.tool.orEmpty()))
        fun passes(p: DatasetPhrase) = (filter.lang == null || p.lang == filter.lang) && (!filter.generated || p.generated) && (own || hit(p.text))
        val phrases = intent?.let(dataset::of).orEmpty().filter(::passes)
        val saved = intent?.let(learned.phrases::of).orEmpty().filter(::passes)
        val shown = filter.canonical && own
        return if (shown || phrases.isNotEmpty() || saved.isNotEmpty()) {
            RsRule(r, intent, phrases, dimmed = !shown, category, intent != null && learned.overridden(intent), saved)
        } else null
    }
    val rules = Examples.rules.mapNotNull(::rule)
    return (Categories.all + rules.map { it.category }).distinct().map { c -> RsGroup(c, rules.filter { it.category == c }) }
        .filter { it.rules.isNotEmpty() }
}

/** The intents of Lucía's volume orders (their target follows what is playing, see [VolumeContext]). */
private val VOLUME = setOf("lucia.volume_up", "lucia.volume_set")

/**
 * «RS» (Regla de Sentimiento), its own page in the side menu, apart from MCP: every phrase Lucía's rules understand and
 * what it does, grouped by category (Sistema, Cámara, Música, Vídeo, then each other app), with the dataset's and the
 * saved phrases under each one. A search, quick filters (category, language, «Generadas») and «Ampliar con IA» per
 * group, per rule and for every category at once. Nothing floats over the list: the cards' header
 * and buttons are always reachable, and the list ends with room to spare above the system bars.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun RsScreen(interpreter: Interpreter, data: DatasetControls? = null, missed: MissedLog? = null,
    recovery: RecoveryControls? = null, learned: LearnedControls? = null, openApp: ((FamilyApp) -> Boolean)? = null) {
    val context = LocalContext.current
    val open = openApp ?: remember(context) { AndroidHands(context)::open }
    var query by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var generated by rememberSaveable { mutableStateOf(false) }
    var showMissed by rememberSaveable { mutableStateOf(false) }
    val dataset = data?.dataset ?: IntentDataset.EMPTY
    val rules = learned?.learned ?: LearnedRules.EMPTY
    val filter = RsFilter(lang, generated, category)
    // Every category with the other filters (for the counts on the chips), then only the chosen one.
    val everyCategory = rsGroups(query, dataset, filter.copy(category = null), rules)
    val groups = if (category == null) everyCategory else everyCategory.filter { it.category == category }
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
        data?.let { d -> item { DatasetCard(d) { rsGroups("", d.dataset, RsFilter(), rules) } } }
        item {
            OutlinedTextField(query, { query = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text(stringResource(R.string.rs_search)) })
        }
        item {
            val languages = (listOf("es", "en") + dataset.languages).distinct()
            fun count(c: String?) = everyCategory.filter { c == null || it.category == c }.sumOf { it.rules.size }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // By category: Todas, Sistema, Cámara, Música, Vídeo (the counts follow the search and the other filters).
                ChipGrid(listOf(ChipItem(stringResource(R.string.rs_cat_all, count(null)), category == null) { category = null }) +
                    Categories.functional.map { c ->
                        ChipItem(stringResource(R.string.rs_cat_count, categoryName(c), count(c)), category == c) { category = if (category == c) null else c }
                    }, columns = 3)
                // By language: Todas, ES, EN (and any other the dataset has).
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
            items(groups, key = { it.key }) { group -> RsGroupCard(group, filtering, open, data, learned) }
        }
    }
}

/** A category's name: Sistema, Cámara, Música, Vídeo, or the app's own. */
@Composable internal fun categoryName(c: String) = when (c) {
    Categories.SISTEMA -> stringResource(R.string.rs_cat_sistema)
    Categories.CAMARA -> stringResource(R.string.rs_cat_camara)
    Categories.MUSICA -> stringResource(R.string.rs_cat_musica)
    Categories.VIDEO -> stringResource(R.string.rs_cat_video)
    else -> Catalog.apps.firstOrNull { it.id == c }?.name ?: c
}

/** What «Ampliar con IA» asks for a rule: its intent, its phrase or template and what it does. */
private fun ask(r: RsRule, res: android.content.res.Resources): DatasetAsk? = r.intent?.let {
    DatasetAsk(it, r.shown, r.rule.label ?: Talk.label(Parser.parse(r.rule.phrase, LocalDate.now()).action, res))
}

@Composable private fun languageName(code: String) = when (code) {
    else -> code.uppercase()
}

/**
 * «Ampliar reglas con IA»: where the dataset lives, the DeepSeek key, importing a `.lucia` file, «Ampliar todas las
 * categorías» ([all]: every group, unfiltered) and the last result.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun DatasetCard(data: DatasetControls, all: () -> List<RsGroup>) {
    var asking by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(data::import) }
    val res = LocalResources.current
    HubCard {
        Text(stringResource(R.string.dataset_title), color = HubColors.Text, fontSize = 17.sp)
        Hint(stringResource(R.string.dataset_hint))
        Text(pluralStringResource(R.plurals.dataset_total, data.dataset.size, data.dataset.size), color = HubColors.Gold, fontSize = 13.sp)
        val where = data.where
        if (where != null) Text(stringResource(R.string.dataset_where, where + IntentDataset.FILE), color = HubColors.Muted, fontSize = 13.sp)
        else Hint(stringResource(R.string.dataset_private), HubColors.Bad)
        Text(stringResource(if (data.hasKey) R.string.dataset_key_ready else R.string.dataset_key_missing),
            color = if (data.hasKey) HubColors.Good else HubColors.Muted, fontSize = 13.sp)
        data.note?.let { note ->
            Text(noteText(note), color = if (note is DatasetNote.Failed) HubColors.Bad else HubColors.Good, fontSize = 13.sp)
            val openModels = LocalOpenModels.current
            if (note is DatasetNote.Failed && note.noLocal && openModels != null) {
                TextButton(openModels) { Text(stringResource(R.string.recovery_use_local), color = HubColors.Gold) }
            }
        }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ asking = true }) { Text(stringResource(R.string.dataset_key)) }
            OutlinedButton({ pick.launch(arrayOf("application/octet-stream", "application/json", "text/plain", "*/*")) }) {
                Text(stringResource(R.string.dataset_import))
            }
        }
        val busy = data.expanding == ALL
        OutlinedButton({ data.expandAll(all().map { g -> g.key to g.rules.mapNotNull { ask(it, res) } }) }, Modifier.fillMaxWidth(),
            enabled = data.expanding == null) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = HubColors.Gold, strokeWidth = 2.dp)
            else Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = HubColors.Gold)
            Text(stringResource(if (busy) R.string.dataset_expanding else R.string.dataset_expand_all), Modifier.padding(start = 6.dp))
        }
    }
    if (asking) KeyDialog(data) { asking = false }
}

@Composable private fun noteText(note: DatasetNote) = when (note) {
    is DatasetNote.Added -> pluralStringResource(R.plurals.dataset_added, note.added, note.added, note.dropped) +
        (note.local?.let { " " + stringResource(R.string.dataset_added_local, note.notice?.let { r -> reasonCause(r) } ?: "", it) } ?: "")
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
    }) + if (note.noLocal) " " + stringResource(R.string.recovery_no_local) else ""
}

@Composable private fun reasonCause(r: DatasetNote.Reason) = causeText(when (r) {
    DatasetNote.Reason.NO_KEY -> RecoveryFailure.NO_KEY
    DatasetNote.Reason.KEY -> RecoveryFailure.KEY
    DatasetNote.Reason.BALANCE -> RecoveryFailure.BALANCE
    DatasetNote.Reason.BUSY -> RecoveryFailure.BUSY
    else -> RecoveryFailure.NETWORK
})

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
@Composable private fun RsGroupCard(group: RsGroup, open: Boolean, openApp: (FamilyApp) -> Boolean, data: DatasetControls?,
    learned: LearnedControls?) {
    var expanded by rememberSaveable(group.key) { mutableStateOf(false) }
    var openFailed by remember(group.key) { mutableStateOf(false) }
    val res = LocalResources.current
    HubCard {
        val name = categoryName(group.category)
        val app = group.app
        Text(if (app != null && app.name != name) stringResource(R.string.rs_cat_title, name, app.name) else name, color = HubColors.Text, fontSize = 17.sp)
        val count = pluralStringResource(R.plurals.rs_count, group.rules.size, group.rules.size)
        val extra = group.extra.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.dataset_group_extra, it, it) }
        Text(listOfNotNull(count, extra).joinToString(" · "), color = HubColors.Muted, fontSize = 13.sp)
        // The card's own buttons, on their own line (they wrap instead of being squeezed or covered). While searching or
        // filtering, every group with a match is shown open. «Abrir» opens the app itself; Sistema has none.
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            app?.let { a -> OutlinedButton({ openFailed = !openApp(a) }) { Text(stringResource(R.string.scan_open)) } }
            if (!open) TextButton({ expanded = !expanded }) { Text(stringResource(if (expanded) R.string.phone_mcp_rules_hide else R.string.rs_show)) }
            data?.let { d ->
                val busy = d.expanding == group.key
                TextButton({ d.expand(group.key, group.rules.mapNotNull { ask(it, res) }) }, enabled = d.expanding == null) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = HubColors.Gold, strokeWidth = 2.dp)
                    else Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = HubColors.Gold)
                    Text(stringResource(if (busy) R.string.dataset_expanding else R.string.dataset_expand), Modifier.padding(start = 6.dp))
                }
            }
        }
        if (openFailed) Text(stringResource(R.string.phone_mcp_open_failed), color = HubColors.Bad)
        if (expanded || open) Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) { RulesList(group.rules, data, learned) }
    }
}

/**
 * Each rule, compact: the phrase (or its template) with its action as a small label on the right; under it, on their own
 * line, its category (a quick selector) and «Ampliar con IA» for that rule alone; then the dataset's phrases and the saved
 * ones (language badge, ✦ when a model wrote it, and a way to take it out). Nothing overlaps: each control has its place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun RulesList(rules: List<RsRule>, data: DatasetControls?, learned: LearnedControls? = null) {
    val res = LocalResources.current
    val today = remember { LocalDate.now() }
    Column(Modifier.padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rules.forEach { r ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("«${r.shown}»", Modifier.weight(1f).padding(end = 8.dp), color = if (r.dimmed) HubColors.Muted else HubColors.Text,
                        fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val what = r.rule.label ?: r.rule.tool?.replace('_', ' ')
                        ?: remember(r.rule.phrase) { Talk.label(Parser.parse(r.rule.phrase, today).action, res) }
                    ActionLabel(listOfNotNull(what, if (r.rule.asks) stringResource(R.string.phone_mcp_rule_asks) else null).joinToString(" · "))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryPicker(r, learned)
                    val intent = r.intent
                    if (data != null && intent != null) {
                        val busy = data.expanding == intent
                        IconButton({ ask(r, res)?.let { data.expand(intent, listOf(it)) } }, Modifier.size(32.dp), enabled = data.expanding == null) {
                            if (busy) CircularProgressIndicator(Modifier.size(14.dp), color = HubColors.Gold, strokeWidth = 2.dp)
                            else Icon(Icons.Default.AutoAwesome, stringResource(R.string.rs_expand_rule), Modifier.size(16.dp),
                                tint = if (data.expanding == null) HubColors.Gold else HubColors.Muted)
                        }
                    }
                }
                if (r.intent in VOLUME) Hint(stringResource(R.string.rs_volume_hint))
                r.phrases.forEach { p -> PhraseRow(p, data?.let { it::remove }) }
                r.saved.forEach { p -> PhraseRow(p, learned?.let { l -> { q: DatasetPhrase -> l.remove(q.intent, q.text) } }, saved = true) }
            }
        }
    }
}

/**
 * The rule's category as a small gold chip; with `learned_intents.lucia` at hand it is a quick selector (Sistema, Cámara,
 * Música, Vídeo, and back to its default when moved). The change is saved at once and a toast says where.
 */
@Composable private fun CategoryPicker(r: RsRule, learned: LearnedControls?) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val intent = r.intent
    val canMove = learned != null && intent != null
    val shared = stringResource(R.string.rs_cat_saved, (learned?.where ?: "Descargas/model/") + LearnedRules.FILE)
    val private = stringResource(R.string.rs_cat_saved_private)
    val failed = stringResource(R.string.rs_cat_failed)
    val choose = stringResource(R.string.rs_cat_choose)
    fun move(to: String?) {
        open = false
        if (learned == null || intent == null) return
        learned.setCategory(intent, to) { saved ->
            Toast.makeText(context, when (saved) {
                LearnedControls.Saved.SHARED -> shared
                LearnedControls.Saved.PRIVATE -> private
                LearnedControls.Saved.FAILED -> failed
            }, Toast.LENGTH_SHORT).show()
        }
    }
    Box {
        val label = categoryName(r.category) + (if (r.overridden) " · " + stringResource(R.string.rs_cat_moved) else "") + if (canMove) " ▾" else ""
        Text(label, Modifier.clip(RoundedCornerShape(50)).border(1.dp, HubColors.Gold.copy(alpha = 0.6f), RoundedCornerShape(50))
            .clickable(enabled = canMove, onClickLabel = choose) { open = true }.padding(horizontal = 10.dp, vertical = 4.dp),
            color = HubColors.Gold, fontSize = 12.sp, maxLines = 1)
        DropdownMenu(open, { open = false }, containerColor = HubColors.Card) {
            Categories.functional.forEach { c ->
                DropdownMenuItem(text = { Text(categoryName(c), color = HubColors.Text) }, onClick = { move(c) },
                    leadingIcon = { if (c == r.category) Icon(Icons.Default.Check, null, tint = HubColors.Gold) })
            }
            if (r.overridden && intent != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.rs_cat_reset, categoryName(Categories.default(intent))), color = HubColors.Muted) },
                    onClick = { move(null) })
            }
        }
    }
}

/** What a rule does, as a small outlined label (gold text on the card). */
@Composable private fun ActionLabel(text: String) =
    Text(text, Modifier.border(1.dp, HubColors.Line, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
        color = HubColors.Gold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** One phrase under a rule: its language, the text, ✦ (a model wrote it) or 🔖 ([saved] in the rules), and «Quitar». */
@Composable private fun PhraseRow(p: DatasetPhrase, remove: ((DatasetPhrase) -> Unit)?, saved: Boolean = false) =
    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(p.lang.uppercase(), Modifier.clip(RoundedCornerShape(6.dp)).background(HubColors.Line).padding(horizontal = 6.dp, vertical = 1.dp),
            color = HubColors.Text, fontSize = 11.sp)
        Text(p.text, Modifier.weight(1f).padding(horizontal = 8.dp), color = HubColors.Text, fontSize = 14.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (saved) Icon(Icons.Default.Bookmark, stringResource(R.string.rs_saved_badge), Modifier.size(14.dp), tint = HubColors.Gold)
        else if (p.generated) Icon(Icons.Default.AutoAwesome, stringResource(R.string.dataset_generated_badge), Modifier.size(14.dp), tint = HubColors.Gold)
        if (remove != null) IconButton({ remove(p) }, Modifier.size(32.dp)) {
            Icon(Icons.Default.Close, stringResource(R.string.dataset_remove), Modifier.size(16.dp), tint = HubColors.Muted)
        }
    }
