// Adaptado de PocketPal (MIT): ModelCard of src/screens/ModelsScreen. Copyright (c) 2024 Asghar Ghorbani. See
// assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.assistant.local

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.ui.DownloadBar
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.SoftButton
import com.zirakusa.gatewayhub.ui.SoftKind

/** What the model card's wide button does now. */
internal class CardAction(val label: String, val kind: SoftKind, val enabled: Boolean, val onClick: () -> Unit)

/**
 * One model: radius 24, 1 dp outline, no elevation. The header has its kind (text, or vision when it has a projector)
 * and its size; then the wide button, the settings and remove buttons, and the download bar while it downloads.
 */
@Composable internal fun ModelCard(name: String, size: String, vision: Boolean, action: CardAction?, progress: Float? = null,
    progressDetail: String? = null, settings: (() -> Unit)? = null, settingsLabel: String = "", remove: (() -> Unit)? = null,
    removeLabel: String = "", fit: MemoryFit.Verdict? = null) {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(shape).background(HubColors.Background).border(1.dp, HubColors.Line, shape)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (vision) Icons.Outlined.Visibility else Icons.Outlined.TextFields, null, Modifier.size(18.dp),
                tint = if (vision) HubColors.KindVision else HubColors.KindText)
            Text(name, Modifier.weight(1f).padding(start = 8.dp), color = HubColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.Memory, null, Modifier.size(14.dp), tint = HubColors.Muted)
            Text(size, Modifier.padding(start = 4.dp), color = HubColors.Muted, fontSize = 12.sp)
        }
        fit?.let { v ->
            val (text, color) = when (v) {
                MemoryFit.Verdict.FITS -> androidx.compose.ui.res.stringResource(com.zirakusa.gatewayhub.R.string.fit_yes) to HubColors.Good
                MemoryFit.Verdict.TIGHT -> androidx.compose.ui.res.stringResource(com.zirakusa.gatewayhub.R.string.fit_tight) to HubColors.Amber
                MemoryFit.Verdict.NO -> androidx.compose.ui.res.stringResource(com.zirakusa.gatewayhub.R.string.fit_no) to HubColors.Bad
            }
            Text(text, Modifier.padding(horizontal = 18.dp), color = color, fontSize = 12.sp)
        }
        if (progress != null) DownloadBar(progress, progressDetail, Modifier.padding(horizontal = 18.dp))
        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            action?.let { SoftButton(it.label, it.kind, Modifier.weight(1f), it.enabled, it.onClick) }
            settings?.let { IconSquare(Icons.Outlined.Tune, settingsLabel, HubColors.Text, it) }
            remove?.let { IconSquare(Icons.Outlined.Close, removeLabel, HubColors.Bad, it) }
        }
    }
}

/** A 40×40 icon button with radius 16 and a 1 dp outline. */
@Composable private fun IconSquare(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.size(40.dp).clip(shape).border(1.dp, HubColors.Line, shape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
    }
}
