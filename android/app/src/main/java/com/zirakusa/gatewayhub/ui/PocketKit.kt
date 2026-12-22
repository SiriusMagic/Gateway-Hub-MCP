// Adaptado de PocketPal (MIT): ThinkingBubble, InputSlider, ModelCard buttons and DownloadProgressCard of src/components.
// Copyright (c) 2024 Asghar Ghorbani. See assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What the model thought: a blue card (radius 20, 1 dp border). While it is still thinking ([live]) it shows the last
 * lines in a 150 dp window that follows the text; once done it folds to one line and a chevron opens it.
 */
@Composable fun ReasoningBlock(text: String, live: Boolean, title: String, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(600), label = "chevron")
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.padding(vertical = 6.dp).fillMaxWidth().clip(shape).background(HubColors.ReasoningBack)
        .border(1.dp, HubColors.ReasoningLine, shape).animateContentSize(tween(450))) {
        Row(Modifier.fillMaxWidth().clickable(enabled = !live, role = Role.Button) { open = !open }
            .semantics { stateDescription = if (open) "abierto" else "plegado" }.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lightbulb, null, Modifier.size(14.dp), tint = HubColors.ReasoningText)
            Text(title, Modifier.weight(1f).padding(start = 6.dp), color = HubColors.ReasoningText.copy(alpha = 0.75f), fontSize = 12.sp)
            if (!live) Box(Modifier.size(28.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.ExpandMore, null, Modifier.size(16.dp).rotate(turn), tint = HubColors.ReasoningText)
            }
        }
        if (live || open) {
            val scroll = rememberScrollState()
            if (live) LaunchedEffect(text) { scroll.scrollTo(scroll.maxValue) }
            Text(text, (if (live) Modifier.heightIn(max = 150.dp).verticalScroll(scroll) else Modifier)
                .padding(start = 14.dp, end = 14.dp, bottom = 12.dp), color = HubColors.ReasoningText, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

/**
 * PocketPal's InputSlider: the name in small capitals, a grey description, the slider and a number field on its right.
 * The field accepts any text; [onValue] gets the number clamped to the range when it is one.
 */
@Composable fun InputSlider(label: String, description: String, value: Float, range: ClosedFloatingPointRange<Float>, decimals: Int,
    error: Boolean = false, onValue: (Float) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    Text(label.uppercase(), color = HubColors.Text, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp)
    Text(description, color = if (error) HubColors.Bad else HubColors.Muted, fontSize = 12.sp, lineHeight = 16.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(value.coerceIn(range.start, range.endInclusive), { onValue(round(it, decimals)) }, Modifier.weight(1f), valueRange = range,
            colors = SliderDefaults.colors(thumbColor = HubColors.Gold, activeTrackColor = HubColors.Gold, inactiveTrackColor = HubColors.Line))
        var typed by remember(value) { mutableStateOf(format(value, decimals)) }
        OutlinedTextField(typed, { t -> typed = t; t.replace(',', '.').toFloatOrNull()?.let { onValue(round(it.coerceIn(range.start, range.endInclusive), decimals)) } },
            Modifier.padding(start = 8.dp).width(84.dp), singleLine = true, isError = error,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = HubColors.Text),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    }
}

private fun round(v: Float, decimals: Int): Float {
    var f = 1f
    repeat(decimals) { f *= 10f }
    return Math.round(v * f) / f
}

private fun format(v: Float, decimals: Int) = if (decimals == 0) v.toInt().toString() else String.format(java.util.Locale.ROOT, "%.${decimals}f", v)

/** The model card's wide button (height 40, radius 16, 1 dp border): soft colours per [kind]. */
enum class SoftKind { DOWNLOAD, LOAD, READY }

@Composable fun SoftButton(text: String, kind: SoftKind, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val (back, line, ink) = when (kind) {
        SoftKind.DOWNLOAD, SoftKind.READY -> Triple(HubColors.ReadyBack, HubColors.ReadyLine, HubColors.ReadyText)
        SoftKind.LOAD -> Triple(HubColors.SoftBack, HubColors.SoftLine, HubColors.SoftText)
    }
    val shape = RoundedCornerShape(16.dp)
    Box(modifier.height(40.dp).clip(shape).background(back).border(1.dp, line, shape)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (enabled) ink else ink.copy(alpha = 0.5f), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Download progress: an 8 dp bar (radius 5) and, under it on the right, «speed · ETA» or any [detail]. */
@Composable fun DownloadBar(fraction: Float, detail: String?, modifier: Modifier = Modifier, color: Color = HubColors.Progress) =
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(5.dp)).background(HubColors.Track)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(5.dp)).background(color))
        }
        detail?.let { Text(it, Modifier.align(Alignment.End), color = HubColors.Muted, fontSize = 12.sp) }
    }

/** A dialog in PocketPal's shape: 92 % wide, radius 15, the background colour. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun PocketDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    BasicAlertDialog(onDismiss, Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(15.dp)).background(HubColors.Background)) { content() }
