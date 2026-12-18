package com.zirakusa.gatewayhub.assistant

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.SettingsInputAntenna
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors
import java.time.LocalDate

/**
 * RS's quick filters: one category and one language (null: all), only the phrases a model wrote, and/or only the rules
 * with variables («llama a {contacto}»).
 */
internal data class RsFilter(val lang: String? = null, val generated: Boolean = false, val category: String? = null,
    val variables: Boolean = false) {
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
        if (filter.variables && intent?.let(DatasetIntents::template)?.let(Templates::has) != true) return null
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

/** The intents of Mocos' volume orders (their target follows what is playing, see [VolumeContext]). */
private val VOLUME = setOf("lucia.volume_up", "lucia.volume_set")

/** «No reconocidas / Pendientes» as a category of the list. */
internal const val RS_PENDING = "@pendientes"

/** Where «Reconocimiento de intenciones» is: its main list, or one category's own page ([category]). */
internal class RsNav(initial: String? = null) { var category by mutableStateOf(initial) }

/** The hero's three numbers: the base rules, the variants (dataset and saved ones) and what is still pending. */
internal data class RsTotals(val base: Int, val variants: Int, val pending: Int) {
    companion object {
        fun of(dataset: IntentDataset, learned: LearnedRules, missed: MissedLog?) =
            RsTotals(Examples.rules.size, dataset.size + learned.phrases.size, missed?.items?.size ?: 0)
    }
}

/** A canonical phrase with its variables («llama a {contacto}») marked, for the gold highlight. Pure. */
internal fun templateParts(text: String): List<Pair<String, Boolean>> {
    val out = mutableListOf<Pair<String, Boolean>>()
    var at = 0
    Regex("\\{[a-z_]+\\}").findAll(text).forEach { m ->
        if (m.range.first > at) out += text.substring(at, m.range.first) to false
        out += m.value to true
        at = m.range.last + 1
    }
    if (at < text.length) out += text.substring(at) to false
    return out
}

@Composable private fun highlighted(text: String) = buildAnnotatedString {
    templateParts(text).forEach { (part, variable) ->
        if (variable) withStyle(SpanStyle(color = HubColors.Gold, fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
    }
}

/** The outlined icon of a category in the list. */
internal fun categoryIcon(c: String): ImageVector = when (c) {
    Categories.SISTEMA -> Icons.Outlined.Tune
    Categories.CAMARA -> Icons.Outlined.PhotoCamera
    Categories.MUSICA -> Icons.Outlined.MusicNote
    Categories.VIDEO -> Icons.Outlined.Movie
    "telefono" -> Icons.Outlined.Call
    "contactos" -> Icons.Outlined.Contacts
    "notas" -> Icons.Outlined.Description
    "calculadora" -> Icons.Outlined.Calculate
    "reloj" -> Icons.Outlined.Alarm
    "calendario" -> Icons.Outlined.CalendarMonth
    "clima" -> Icons.Outlined.WbSunny
    "sms" -> Icons.Outlined.Sms
    "redes" -> Icons.Outlined.Wifi
    "grabadora" -> Icons.Outlined.Mic
    "walkie" -> Icons.Outlined.SettingsInputAntenna
    "filem" -> Icons.Outlined.Folder
    RS_PENDING -> Icons.AutoMirrored.Outlined.HelpOutline
    else -> Icons.Outlined.Apps
}

/** The row's name: «Música (Stone)», «Vídeo (Stone Video)», or the app's own. */
@Composable internal fun categoryRowName(c: String): String {
    val name = categoryName(c)
    val app = Categories.app(c)
    return if (app != null && app.name != name) stringResource(R.string.rs_cat_row, name, app.name) else name
}

/**
 * «Reconocimiento de intenciones», compact: ☰, the title centered and the ⓘ (engine and linked folder) on top; a hero
 * card with the totals, «Aprender intenciones nuevas» and «Ampliar todas las categorías» (progress per batch and
 * «Cancelar»); every category in one grouped list (icon, name, rules · variants, >), «No reconocidas / Pendientes» last;
 * and «Buscar frase o intención…» fixed at the bottom, filtering every category as one types. A row opens the category's
 * own page ([CategoryPage]). [openApp] is last so tests can pass it as a trailing lambda.
 */
@Composable internal fun RsScreen(interpreter: Interpreter, data: DatasetControls? = null, missed: MissedLog? = null,
    recovery: RecoveryControls? = null, learned: LearnedControls? = null, learn: Boolean = true, setLearn: ((Boolean) -> Unit)? = null,
    nav: RsNav = remember { RsNav() }, openMenu: () -> Unit = {}, info: (@Composable (() -> Unit) -> Unit)? = null,
    /** Opened from Configuración: ← (to [openMenu]) instead of ☰. */
    back: Boolean = false,
    openApp: ((FamilyApp) -> Boolean)? = null) {
    val context = LocalContext.current
    val open = openApp ?: remember(context) { AndroidHands(context)::open }
    var query by rememberSaveable { mutableStateOf("") }
    var showInfo by remember { mutableStateOf(false) }
    val dataset = data?.dataset ?: IntentDataset.EMPTY
    val rules = learned?.learned ?: LearnedRules.EMPTY
    val category = nav.category
    Column(Modifier.fillMaxSize().background(HubColors.Background).imePadding()) {
        CenteredTopBar(
            title = category?.let { if (it == RS_PENDING) stringResource(R.string.rs_pending) else categoryRowName(it) } ?: stringResource(R.string.rs_title),
            navIcon = if (category == null && !back) Icons.Default.Menu else Icons.AutoMirrored.Filled.ArrowBack,
            navDescription = stringResource(if (category == null && !back) R.string.assistant_menu else R.string.cfg_back),
            onNav = { if (category == null) openMenu() else nav.category = null },
            info = stringResource(R.string.rs_info), onInfo = { showInfo = true })
        Box(Modifier.weight(1f)) {
            when (category) {
                null -> RsHome(interpreter, data, missed, rules, learn, setLearn, query, nav, dataset, learned)
                RS_PENDING -> missed?.let { m ->
                    LazyColumn(Modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { MissedHeader(m, recovery) }
                        items(m.items, key = { "missed:" + IntentDataset.key(it.said) }) { MissedCard(it, m, recovery) }
                    }
                }
                else -> CategoryPage(category, dataset, rules, data, learned, open)
            }
        }
        if (category == null) PillSearch(query, { query = it }, stringResource(R.string.rs_search_pill))
    }
    if (showInfo) {
        val close = { showInfo = false }
        info?.invoke(close) ?: EngineDialog(interpreter, data, close)
    }
}

@Composable private fun RsHome(interpreter: Interpreter, data: DatasetControls?, missed: MissedLog?, rules: LearnedRules, learn: Boolean,
    setLearn: ((Boolean) -> Unit)?, query: String, nav: RsNav, dataset: IntentDataset, learned: LearnedControls?) {
    val groups = rsGroups(query, dataset, RsFilter(), rules)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (query.isNotBlank()) {
            // Searching: the matching rules of every category, under their category's name.
            if (groups.isEmpty()) item { Text(stringResource(R.string.rs_none), Modifier.padding(8.dp), color = HubColors.Muted) }
            items(groups, key = { "search:" + it.key }) { g ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(categoryRowName(g.category), Modifier.padding(start = 4.dp), color = HubColors.Muted, fontSize = 13.sp)
                    GroupedCard {
                        g.rules.forEachIndexed { i, r ->
                            if (i > 0) GroupDivider()
                            IntentRow(r, data, learned, startOpen = true)
                        }
                    }
                }
            }
            return@LazyColumn
        }
        item { HeroCard(interpreter, data, RsTotals.of(dataset, rules, missed), learn, setLearn) { rsGroups("", dataset, RsFilter(), rules) } }
        item {
            GroupedCard {
                groups.forEachIndexed { i, g ->
                    if (i > 0) GroupDivider()
                    GroupRow(categoryIcon(g.category), categoryRowName(g.category),
                        count = stringResource(R.string.rs_row_count, g.rules.size, g.extra)) { nav.category = g.key }
                }
                if (missed != null) {
                    if (groups.isNotEmpty()) GroupDivider()
                    GroupRow(categoryIcon(RS_PENDING), stringResource(R.string.rs_pending), count = missed.items.size.toString()) {
                        nav.category = RS_PENDING
                    }
                }
            }
        }
    }
}

/**
 * The hero card: base rules, variants and pending as three numbers; «Aprender intenciones nuevas»; where the dataset is
 * kept; «Ampliar todas las categorías» in gold (batch n of m with a bar and «Cancelar» while it runs) and, smaller, the
 * DeepSeek key and «Importar .lucia».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun HeroCard(interpreter: Interpreter, data: DatasetControls?, totals: RsTotals, learn: Boolean,
    setLearn: ((Boolean) -> Unit)?, all: () -> List<RsGroup>) {
    var asking by remember { mutableStateOf(false) }
    val res = LocalResources.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(HubColors.Card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Total(totals.base, stringResource(R.string.rs_total_base), Modifier.weight(1f))
            Total(totals.variants, stringResource(R.string.rs_total_variants), Modifier.weight(1f))
            Total(totals.pending, stringResource(R.string.rs_total_pending), Modifier.weight(1f))
        }
        Text(stringResource(R.string.rs_interpreter, stringResource(when (interpreter) {
            Interpreter.FEELINGS -> R.string.interpreter_feelings; Interpreter.MCP -> R.string.interpreter_mcp; Interpreter.AUTO -> R.string.interpreter_auto
        })), color = HubColors.Muted, fontSize = 13.sp)
        if (setLearn != null) SettingSwitch(stringResource(R.string.rs_learn), stringResource(R.string.rs_learn_hint), learn, setLearn)
        if (data != null) {
            val where = data.where
            Hint(if (where != null) stringResource(R.string.dataset_where, where + IntentDataset.FILE) else stringResource(R.string.dataset_private),
                if (where != null) HubColors.Muted else HubColors.Bad)
            val progress = data.progress
            if (data.expanding == ALL) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(progress?.let { stringResource(R.string.rs_batch, it.done + 1, it.total) } ?: stringResource(R.string.dataset_expanding),
                            Modifier.weight(1f), color = HubColors.Text, fontSize = 15.sp)
                        TextButton(data::cancel) { Text(stringResource(R.string.dataset_cancel), color = HubColors.Bad) }
                    }
                    if (progress != null) LinearProgressIndicator(progress = { progress.fraction }, Modifier.fillMaxWidth(),
                        color = HubColors.Gold, trackColor = HubColors.Line)
                    else LinearProgressIndicator(Modifier.fillMaxWidth(), color = HubColors.Gold, trackColor = HubColors.Line)
                }
            } else {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(if (data.expanding == null) HubColors.Gold else HubColors.Line)
                    .clickable(enabled = data.expanding == null) { data.expandAll(all().map { g -> g.key to g.rules.mapNotNull { ask(it, res) } }) }
                    .padding(vertical = 13.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = HubColors.Background)
                    Text(stringResource(R.string.dataset_expand_all), Modifier.padding(start = 8.dp), color = HubColors.Background,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
            }
            data.note?.let { note ->
                Text(noteText(note), color = if (note is DatasetNote.Failed) HubColors.Bad else HubColors.Good, fontSize = 13.sp)
                val openModels = LocalOpenModels.current
                if (note is DatasetNote.Failed && note.noLocal && openModels != null) {
                    TextButton(openModels) { Text(stringResource(R.string.recovery_use_local), color = HubColors.Gold) }
                }
            }
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(data::import) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ asking = true }) {
                    Text(stringResource(if (data.hasKey) R.string.rs_key_ready else R.string.dataset_key), color = HubColors.Text, fontSize = 13.sp)
                }
                OutlinedButton({ pick.launch(arrayOf("application/octet-stream", "application/json", "text/plain", "*/*")) }) {
                    Text(stringResource(R.string.dataset_import), color = HubColors.Text, fontSize = 13.sp)
                }
            }
        }
    }
    if (asking && data != null) KeyDialog(data) { asking = false }
}

@Composable private fun Total(n: Int, label: String, modifier: Modifier) =
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(HubColors.Background).padding(horizontal = 12.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) {}) {
        Text(n.toString(), color = HubColors.Gold, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = HubColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** The ⓘ of this page alone (tests, previews): the engine and where the dataset is linked. */
@Composable private fun EngineDialog(interpreter: Interpreter, data: DatasetControls?, close: () -> Unit) = AlertDialog(onDismissRequest = close,
    containerColor = HubColors.Card,
    title = { Text(stringResource(R.string.rs_info), color = HubColors.Text) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(engineLabel(Engine.of(false, data?.hasKey == true))), color = HubColors.Gold, fontSize = 16.sp)
            Text(stringResource(R.string.rs_interpreter, stringResource(when (interpreter) {
                Interpreter.FEELINGS -> R.string.interpreter_feelings; Interpreter.MCP -> R.string.interpreter_mcp; Interpreter.AUTO -> R.string.interpreter_auto
            })), color = HubColors.Text, fontSize = 14.sp)
            Text(data?.where?.let { stringResource(R.string.dataset_where, it + IntentDataset.FILE) } ?: stringResource(R.string.dataset_private),
                color = HubColors.Muted, fontSize = 14.sp)
        }
    },
    confirmButton = { TextButton(close) { Text(stringResource(R.string.refill_close), color = HubColors.Gold) } })

/** The quick filters of a category's page. */
internal enum class RsChip(val label: Int) { ALL(R.string.dataset_all), ES(R.string.rs_chip_es), EN(R.string.rs_chip_en), VARIABLES(R.string.rs_chip_variables);
    fun filter(category: String) = when (this) {
        ALL -> RsFilter(category = category)
        ES -> RsFilter(lang = "es", category = category)
        EN -> RsFilter(lang = "en", category = category)
        VARIABLES -> RsFilter(category = category, variables = true)
    }
}

/**
 * One category's page: «Ampliar con IA» for the whole category (and «Abrir» its app), the chips Todas / ES / EN / Con
 * variables, and each intent as a clean row ([IntentRow]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun CategoryPage(category: String, dataset: IntentDataset, rules: LearnedRules, data: DatasetControls?,
    learned: LearnedControls?, openApp: (FamilyApp) -> Boolean) {
    var chip by rememberSaveable(category) { mutableStateOf(RsChip.ALL) }
    var openFailed by remember(category) { mutableStateOf(false) }
    val res = LocalResources.current
    val group = rsGroups("", dataset, chip.filter(category), rules).firstOrNull()
    val whole = rsGroups("", dataset, RsFilter(category = category), rules).firstOrNull()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (data != null && whole != null) {
                    val busy = data.expanding == category
                    Row(Modifier.clip(RoundedCornerShape(50)).background(if (data.expanding == null) HubColors.Gold else HubColors.Line)
                        .clickable(enabled = data.expanding == null) { data.expand(category, whole.rules.mapNotNull { ask(it, res) }) }
                        .padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = HubColors.Background, strokeWidth = 2.dp)
                        else Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = HubColors.Background)
                        Text(stringResource(if (busy) R.string.dataset_expanding else R.string.dataset_expand), Modifier.padding(start = 8.dp),
                            color = HubColors.Background, fontSize = 15.sp)
                    }
                }
                Categories.app(category)?.let { a -> OutlinedButton({ openFailed = !openApp(a) }) { Text(stringResource(R.string.scan_open), color = HubColors.Text) } }
            }
            if (openFailed) Text(stringResource(R.string.phone_mcp_open_failed), color = HubColors.Bad)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RsChip.entries.forEach { c ->
                    FilterChip(chip == c, { chip = c }, label = { Text(stringResource(c.label), maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = HubColors.Gold, selectedLabelColor = HubColors.Background,
                            labelColor = HubColors.Text))
                }
            }
        }
        item {
            if (group == null || group.rules.isEmpty()) com.zirakusa.gatewayhub.ui.EmptyState(Icons.Outlined.Tune,
                stringResource(R.string.rs_none_title), stringResource(if (chip == RsChip.ALL) R.string.rs_none else R.string.rs_none_hint),
                actionLabel = if (chip == RsChip.ALL) null else stringResource(R.string.rs_none_all), onAction = { chip = RsChip.ALL })
            else GroupedCard {
                group.rules.forEachIndexed { i, r ->
                    if (i > 0) GroupDivider()
                    IntentRow(r, data, learned, startOpen = chip == RsChip.ES || chip == RsChip.EN)
                }
            }
        }
    }
}

/**
 * One intent: its canonical phrase with the variables in gold, what it does, the variants as a counter that opens them
 * (each with its language, ✦ or 🔖, and «Quitar»), and ⋮ with «Reasignar categoría», «Regenerar variantes» and
 * «Eliminar variantes». Every change is saved at once in Descargas/model/ (a toast says where).
 */
@Composable private fun IntentRow(r: RsRule, data: DatasetControls?, learned: LearnedControls?, startOpen: Boolean = false) {
    var open by rememberSaveable(r.intent ?: r.rule.phrase, startOpen) { mutableStateOf(startOpen) }
    var menu by remember { mutableStateOf(false) }
    var reassign by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val res = LocalResources.current
    val context = LocalContext.current
    val today = remember { LocalDate.now() }
    val variants = r.phrases.size + r.saved.size
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(highlighted(r.shown), color = if (r.dimmed) HubColors.Muted else HubColors.Text, fontSize = 15.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                val what = r.rule.label ?: r.rule.tool?.replace('_', ' ')
                    ?: remember(r.rule.phrase) { Talk.label(Parser.parse(r.rule.phrase, today).action, res) }
                Text(listOfNotNull(what, if (r.rule.asks) stringResource(R.string.phone_mcp_rule_asks) else null,
                    if (r.overridden) categoryName(r.category) + " · " + stringResource(R.string.rs_cat_moved) else null).joinToString(" · "),
                    color = HubColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (variants > 0) {
                val label = stringResource(R.string.rs_variants, variants)
                Row(Modifier.clip(RoundedCornerShape(50)).background(HubColors.Line).clickable(onClickLabel = label) { open = !open }
                    .padding(start = 10.dp, end = 4.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(variants.toString(), color = HubColors.Gold, fontSize = 12.sp)
                    Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, label, Modifier.size(16.dp), tint = HubColors.Muted)
                }
            }
            val intent = r.intent
            if (intent != null && (data != null || learned != null)) Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.rs_intent_menu), tint = HubColors.Muted) }
                DropdownMenu(menu && !reassign, { menu = false }, containerColor = HubColors.Card) {
                    if (learned != null) DropdownMenuItem(text = { Text(stringResource(R.string.rs_reassign), color = HubColors.Text) },
                        leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null, tint = HubColors.Gold) }, onClick = { reassign = true })
                    if (data != null) DropdownMenuItem(text = { Text(stringResource(R.string.rs_regenerate), color = HubColors.Text) },
                        leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = HubColors.Gold) }, enabled = data.expanding == null,
                        onClick = { menu = false; ask(r, res)?.let { data.expand(intent, listOf(it)) } })
                    if (variants > 0) DropdownMenuItem(text = { Text(stringResource(R.string.rs_delete_variants), color = HubColors.Bad) },
                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = HubColors.Bad) }, onClick = { menu = false; confirm = true })
                }
                DropdownMenu(menu && reassign, { menu = false; reassign = false }, containerColor = HubColors.Card) {
                    val shared = stringResource(R.string.rs_cat_saved, (learned?.where ?: "Descargas/model/") + LearnedRules.FILE)
                    val private = stringResource(R.string.rs_cat_saved_private)
                    val failed = stringResource(R.string.rs_cat_failed)
                    fun move(to: String?) {
                        menu = false; reassign = false
                        learned?.setCategory(intent, to) { saved ->
                            Toast.makeText(context, when (saved) {
                                LearnedControls.Saved.SHARED -> shared
                                LearnedControls.Saved.PRIVATE -> private
                                LearnedControls.Saved.FAILED -> failed
                            }, Toast.LENGTH_SHORT).show()
                        }
                    }
                    Categories.functional.forEach { c ->
                        DropdownMenuItem(text = { Text(categoryName(c), color = HubColors.Text) }, onClick = { move(c) },
                            leadingIcon = { if (c == r.category) Icon(Icons.Default.Check, null, tint = HubColors.Gold) })
                    }
                    if (r.overridden) DropdownMenuItem(text = { Text(stringResource(R.string.rs_cat_reset, categoryName(Categories.default(intent))),
                        color = HubColors.Muted) }, onClick = { move(null) })
                }
            }
        }
        if (open) Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (r.intent in VOLUME) Hint(stringResource(R.string.rs_volume_hint))
            r.phrases.forEach { p -> PhraseRow(p, data?.let { it::remove }) }
            r.saved.forEach { p -> PhraseRow(p, learned?.let { l -> { q: DatasetPhrase -> l.remove(q.intent, q.text) } }, saved = true) }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, containerColor = HubColors.Card,
        title = { Text(stringResource(R.string.rs_delete_variants), color = HubColors.Text) },
        text = { Text(stringResource(R.string.rs_delete_variants_body, variants, r.shown), color = HubColors.Muted) },
        confirmButton = {
            TextButton({
                confirm = false
                data?.removeAll(r.phrases)
                learned?.let { l -> r.saved.forEach { l.remove(it.intent, it.text) } }
            }) { Text(stringResource(R.string.rs_delete_confirm), color = HubColors.Bad) }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.dataset_cancel), color = HubColors.Muted) } })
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

@Composable private fun noteText(note: DatasetNote) = when (note) {
    is DatasetNote.Added -> pluralStringResource(R.plurals.dataset_added, note.added, note.added, note.dropped) +
        (note.local?.let { " " + stringResource(R.string.dataset_added_local, note.notice?.let { r -> reasonCause(r) } ?: "", it) } ?: "")
    is DatasetNote.Imported -> pluralStringResource(R.plurals.dataset_imported, note.added, note.added, note.dropped)
    is DatasetNote.Cancelled -> stringResource(R.string.rs_cancelled, note.added)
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
