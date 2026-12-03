package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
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
import com.zirakusa.gatewayhub.ui.HubColors

/** Pieces shared by every card in Ajustes: dark cards, gold accents, hints of at most two lines. */

/** A settings card (tarjeta) with an optional title. */
@Composable internal fun SettingsCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(HubColors.Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        title?.let { Text(it, color = HubColors.Text, fontSize = 17.sp) }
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
        Switch(on, change, colors = SwitchDefaults.colors(checkedTrackColor = HubColors.Gold))
    }

/** The gold pill button. */
@Composable internal fun GoldButton(text: String, onClick: () -> Unit) =
    Text(text, Modifier.clip(RoundedCornerShape(50)).background(HubColors.Gold).clickable(onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 10.dp), color = HubColors.Background, fontSize = 15.sp)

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
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = HubColors.Gold,
                            selectedLabelColor = HubColors.Background))
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
