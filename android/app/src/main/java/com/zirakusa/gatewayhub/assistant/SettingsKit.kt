package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.ui.CurrentPill
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.IconBadge
import com.zirakusa.gatewayhub.ui.glass

// Adaptado de PocketPal (MIT): the settings cards and switch rows of src/screens/SettingsScreen. Copyright (c) 2024
// Asghar Ghorbani. See assets/licenses/PocketPal.txt.
/** Pieces shared by every card in Ajustes (PocketPal's design): flat cards, radius 12, hints of at most two lines. */

/** A settings card (tarjeta) with an optional title: the background colour, radius 12, 1 dp outline, no elevation. */
@Composable internal fun SettingsCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(12.dp), color = HubColors.Background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        title?.let { Text(it, color = HubColors.Text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium) }
        content()
    }

/** A card's description: never more than two lines. */
@Composable internal fun Hint(text: String, color: androidx.compose.ui.graphics.Color = HubColors.Muted) =
    Text(text, color = color, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)

/** A row with a switch (interruptor); the whole row toggles it. */
@Composable internal fun SettingSwitch(title: String, hint: String, on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { change(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = HubColors.Text, fontSize = 16.sp)
            Hint(hint)
        }
        Switch(on, change, colors = SwitchDefaults.colors(checkedTrackColor = HubColors.Gold, checkedThumbColor = HubColors.Background,
            checkedBorderColor = HubColors.Gold, uncheckedTrackColor = HubColors.Background, uncheckedThumbColor = HubColors.Muted,
            uncheckedBorderColor = HubColors.Muted))
    }

/** The main pill button, filled with the current (the name stays from the gold days). */
@Composable internal fun GoldButton(text: String, onClick: () -> Unit) = CurrentPill(text, onClick = onClick)

internal class ChipItem(val label: String, val selected: Boolean, val enabled: Boolean = true, val detail: String? = null, val onClick: () -> Unit)

/** Chips in a uniform grid: every chip the same width, so none is left alone on its own line. */
@Composable internal fun ChipGrid(items: List<ChipItem>, columns: Int) =
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item ->
                    FilterChip(item.selected, item.onClick, enabled = item.enabled, modifier = Modifier.weight(1f),
                        label = {
                            Column(Modifier.fillMaxWidth().padding(vertical = if (item.detail != null) 6.dp else 0.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(item.label, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, fontSize = if (item.detail != null) 13.sp else TextUnit.Unspecified)
                                item.detail?.let {
                                    Text(it, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = HubColors.Gold,
                            selectedLabelColor = HubColors.Background, containerColor = HubColors.Raised, labelColor = HubColors.Text))
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

/**
 * One choice in its own box, like PocketPal's «Set up voice input» sheet: 1 dp border, round corners, the name and below it
 * «modelo · tamaño». The chosen one has its border marked in gold; [download] shows that it is not on the phone yet.
 */
@Composable internal fun OptionBox(item: ChipItem, download: Boolean = false) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HubColors.Raised)
        .border(if (item.selected) 2.dp else 1.dp, if (item.selected) HubColors.Gold else HubColors.Line, RoundedCornerShape(12.dp))
        .selectable(item.selected, enabled = item.enabled, role = Role.RadioButton, onClick = item.onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.label, color = if (item.enabled) HubColors.Text else HubColors.Muted, fontSize = 16.sp)
            item.detail?.let { Text(it, color = HubColors.Muted, fontSize = 13.sp) }
        }
        val icon = if (item.selected) Icons.Default.Check
            else if (download) Icons.Default.Download else return@Row
        Icon(icon, null, Modifier.padding(start = 8.dp), tint = if (item.selected) HubColors.Gold else HubColors.Muted)
    }

/** One elevated dark container for a list of rows, with fine dividers between them (iOS‑style grouped list). */
@Composable internal fun GroupedCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(12.dp), color = HubColors.Background), content = content)

/** The thin line between two rows of a [GroupedCard], starting after the icon. */
@Composable internal fun GroupDivider() =
    androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 68.dp), thickness = 0.5.dp, color = HubColors.Line)

/**
 * A row of a [GroupedCard]: outlined icon, title (and an optional one-line [subtitle]), an optional compact [count] and
 * the chevron (>) that opens its own page.
 */
@Composable internal fun GroupRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String? = null,
    count: String? = null, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text(title, color = HubColors.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, Modifier.padding(top = 2.dp), color = HubColors.Muted, fontSize = 13.sp, lineHeight = 17.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        count?.let { Text(it, Modifier.padding(end = 4.dp), color = HubColors.Muted, fontSize = 13.sp, maxLines = 1) }
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
            tint = HubColors.Muted)
    }

/** A round icon button on a glass disc (menu, search, ⓘ, settings); [selected] fills it with the current. */
@Composable internal fun CircleButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String,
    selected: Boolean = false, size: androidx.compose.ui.unit.Dp = 40.dp, tint: androidx.compose.ui.graphics.Color = HubColors.Text,
    onClick: () -> Unit) =
    androidx.compose.foundation.layout.Box((if (selected) Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(HubColors.Current)
        else Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape))
        .clickable(onClickLabel = description, onClick = onClick)
        .semantics { contentDescription = description; role = Role.Button }, contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(icon, null, Modifier.size(20.dp), tint = if (selected) HubColors.Background else tint)
    }

/**
 * A page's top bar: one button on the left (☰ or ←), the title centered, and the round ⓘ on the right.
 */
@Composable internal fun CenteredTopBar(title: String, navIcon: androidx.compose.ui.graphics.vector.ImageVector, navDescription: String,
    onNav: () -> Unit, info: String? = null, onInfo: () -> Unit = {}) =
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp)) {
        androidx.compose.material3.IconButton(onNav, Modifier.align(Alignment.CenterStart)) {
            androidx.compose.material3.Icon(navIcon, navDescription, tint = HubColors.Text)
        }
        Text(title, Modifier.align(Alignment.Center).padding(horizontal = 56.dp).semantics { heading() }, color = HubColors.Text,
            fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        info?.let { d ->
            androidx.compose.foundation.layout.Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
                CircleButton(androidx.compose.material.icons.Icons.Outlined.Info, d, onClick = onInfo)
            }
        }
    }

/**
 * The pill search field fixed at the bottom of a page («Buscar en Configuración»): a magnifier, the words and ✕ to clear.
 * It filters as one types.
 */
@Composable internal fun PillSearch(query: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier,
    inset: Boolean = true) =
    Row(modifier.fillMaxWidth().padding(horizontal = if (inset) 16.dp else 0.dp, vertical = if (inset) 10.dp else 0.dp).padding(end = if (inset) 0.dp else 8.dp).clip(RoundedCornerShape(50))
        .glass(RoundedCornerShape(50)).padding(start = 16.dp, end = 6.dp)
        .height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = HubColors.Muted)
        androidx.compose.foundation.layout.Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (query.isEmpty()) Text(placeholder, color = HubColors.Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            androidx.compose.foundation.text.BasicTextField(query, { onChange(it.take(60)) }, Modifier.fillMaxWidth()
                .semantics { contentDescription = placeholder }, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = HubColors.Text, fontSize = 15.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(HubColors.Gold))
        }
        if (query.isNotEmpty()) androidx.compose.material3.IconButton({ onChange("") }) {
            androidx.compose.material3.Icon(Icons.Default.Close,
                androidx.compose.ui.res.stringResource(com.zirakusa.gatewayhub.R.string.search_clear), tint = HubColors.Muted)
        }
    }
