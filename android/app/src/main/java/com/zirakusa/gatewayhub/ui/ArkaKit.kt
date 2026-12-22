package com.zirakusa.gatewayhub.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Adaptado de PocketPal (MIT): bubbles, cards, loading dots and buttons of src/components/*. Copyright (c) 2024 Asghar
// Ghorbani. See assets/licenses/PocketPal.txt.
/*
 * Arka's building blocks in PocketPal's design. Plain Compose only (no Android resources), so they can be drawn and
 * checked anywhere.
 */

/** What the person says: radius 15 on all four corners, no tail. */
val UserBubbleShape = RoundedCornerShape(15.dp)
/** What Arka answers has no bubble (transparent); the shape stays for the few places that frame it. */
val ReplyBubbleShape = RoundedCornerShape(15.dp)

/** A flat card: the surface colour with a 1 dp outline (the old «glass»; [alpha] is kept for callers and ignored). */
@Suppress("UNUSED_PARAMETER")
fun Modifier.glass(shape: Shape, alpha: Float = 1f, color: Color = HubColors.Card): Modifier =
    clip(shape).background(color).border(1.dp, HubColors.Line, shape)

/** A screen's backdrop: plain background (PocketPal has no gradients). */
fun Modifier.aurora(): Modifier = background(HubColors.Background)

/** An icon on a tinted rounded square (settings rows, suggestions). */
@Composable fun IconBadge(icon: ImageVector, tint: Color = HubColors.Gold, size: Dp = 36.dp) =
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.56f), tint = tint)
    }

/**
 * Tabs as one glass track with a sliding current‑coloured pill under the chosen one. The chosen tab is not clickable
 * again; while [enabled] is false none is.
 */
@Composable fun ArkaSegmented(labels: List<String>, selected: Int, enabled: Boolean, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) =
    BoxWithConstraints(modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).background(HubColors.Raised).padding(3.dp)) {
        val each = maxWidth / labels.size.coerceAtLeast(1)
        val x by animateDpAsState(each * selected, spring(dampingRatio = 0.78f, stiffness = 420f), label = "tab")
        Box(Modifier.offset(x = x).width(each).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(HubColors.Background)
            .border(1.dp, HubColors.Line, RoundedCornerShape(10.dp)))
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled && !on) { onSelect(i) }
                    .semantics { this.selected = on; role = Role.Tab }, contentAlignment = Alignment.Center) {
                    Text(label, color = if (on) HubColors.Text else HubColors.Muted.copy(alpha = if (enabled) 1f else 0.5f),
                        fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

/** A thing to try: glass tile, tinted icon, the phrase. Tapping sends it. */
@Composable fun SuggestionTile(icon: ImageVector, text: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Column(modifier.height(104.dp).glass(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        IconBadge(icon, tint, 34.dp)
        Text(text, color = HubColors.Text, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }

/** The welcome: the big orb, a greeting and one line under it. */
@Composable fun GreetingHero(title: String, subtitle: String, energy: Float = 0f, busy: Boolean = false, modifier: Modifier = Modifier) =
    Column(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ArkaOrb(size = 148.dp, energy = energy, busy = busy)
        Text(title, Modifier.padding(top = 8.dp), color = HubColors.Text, fontSize = 30.sp, lineHeight = 40.sp,
            fontFamily = Fraunces, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Text(subtitle, Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp), color = HubColors.Muted, fontSize = 15.sp,
            lineHeight = 21.sp, textAlign = TextAlign.Center)
    }

/** Three 6 dp dots whose opacity pulses (500 ms, 0/200/400 ms apart): Arka is working on it. */
@Composable fun TypingDots(color: Color = HubColors.Text) {
    val t = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(500, delayMillis = i * 200, easing = FastOutSlowInEasing),
                RepeatMode.Reverse), label = "dot$i")
            Box(Modifier.size(6.dp).clip(CircleShape).background(color.copy(alpha = a)))
        }
    }
}

/** The main action: PocketPal's primary button (size l: 24×8 padding, radius 12, 14 sp medium). */
@Composable fun CurrentPill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) =
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(HubColors.Gold).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(18.dp), tint = HubColors.Background) }
        Text(text, Modifier.padding(start = if (icon != null) 8.dp else 0.dp), color = HubColors.Background, fontSize = 14.sp,
            fontWeight = FontWeight.Medium)
    }

/**
 * A round action button. [filled]: the current behind dark ink (send, the microphone while listening); otherwise a soft
 * glass disc. [energy] (0–1) adds a ring that grows with the voice.
 */
@Composable fun RoundAction(icon: ImageVector, label: String, filled: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true,
    energy: Float = 0f, size: Dp = 44.dp, onDown: (() -> Unit)? = null, onUp: (() -> Unit)? = null, onClick: () -> Unit) =
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (energy > 0f) Box(Modifier.size(size).scale(1f + 0.35f * energy).clip(CircleShape)
            .background(HubColors.Gold.copy(alpha = 0.12f + 0.2f * energy)))
        val shape = CircleShape
        val base = Modifier.size(size).clip(shape)
        // With [onDown] and [onUp] the press itself is the action (hold, release, tap); the plain tap stays for the rest.
        val press = if (onDown != null && onUp != null) Modifier.holdable(enabled, label, onDown, onUp, onClick)
            else Modifier.clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
        Box((if (filled) base.background(HubColors.Current, alpha = if (enabled) 1f else 0.35f)
            else base.background(HubColors.Raised.copy(alpha = if (enabled) 1f else 0.5f)))
            .then(press), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = when {
                filled -> HubColors.Background
                enabled -> HubColors.Text
                else -> HubColors.Muted
            })
        }
    }

/**
 * A press that is more than a tap: [onDown] when the finger lands, [onUp] when it lifts or is cancelled. TalkBack's
 * double tap calls [tap] (the whole press, once). Disabled, it takes no presses.
 */
@Composable private fun Modifier.holdable(enabled: Boolean, label: String, onDown: () -> Unit, onUp: () -> Unit, tap: () -> Unit): Modifier {
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    return (if (enabled) semantics { role = Role.Button; onClick(label = label, action = { tap(); true }) } else this)
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                awaitFirstDown()
                down()
                waitForUpOrCancellation()
                up()
            }
        }
}
