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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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

/*
 * «Marea»'s building blocks. Plain Compose only (no Android resources), so they can be drawn and checked anywhere.
 */

/** What the person says: a current‑coloured bubble whose corner points back at them. */
val UserBubbleShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 6.dp, bottomStart = 22.dp)
/** What Arka answers: a glass bubble whose corner points to its orb. */
val ReplyBubbleShape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp)

/** Frosted glass: a translucent card with a hairline that catches the light on top. */
fun Modifier.glass(shape: Shape, alpha: Float = 0.92f, color: Color = HubColors.Card): Modifier =
    clip(shape).background(color.copy(alpha = alpha)).border(1.dp, HubColors.Rim, shape)

/** A soft aurora behind a screen's top: two faint lights, mint and cyan, over the [HubColors.Backdrop]. */
fun Modifier.aurora(): Modifier = background(HubColors.Backdrop).drawBehind {
    val w = size.width
    drawCircle(Brush.radialGradient(listOf(HubColors.Gold.copy(alpha = 0.10f), Color.Transparent), Offset(w * 0.15f, 0f), w * 0.75f),
        w * 0.75f, Offset(w * 0.15f, 0f))
    drawCircle(Brush.radialGradient(listOf(HubColors.Cyan.copy(alpha = 0.08f), Color.Transparent), Offset(w * 0.95f, w * 0.25f), w * 0.6f),
        w * 0.6f, Offset(w * 0.95f, w * 0.25f))
}

/** An icon on a tinted rounded square (settings rows, suggestions). */
@Composable fun IconBadge(icon: ImageVector, tint: Color = HubColors.Gold, size: Dp = 36.dp) =
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.34f)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.56f), tint = tint)
    }

/**
 * Tabs as one glass track with a sliding current‑coloured pill under the chosen one. The chosen tab is not clickable
 * again; while [enabled] is false none is.
 */
@Composable fun ArkaSegmented(labels: List<String>, selected: Int, enabled: Boolean, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) =
    BoxWithConstraints(modifier.fillMaxWidth().height(46.dp).glass(CircleShape, alpha = 0.7f).padding(4.dp)) {
        val each = maxWidth / labels.size.coerceAtLeast(1)
        val x by animateDpAsState(each * selected, spring(dampingRatio = 0.78f, stiffness = 420f), label = "tab")
        Box(Modifier.offset(x = x).width(each).fillMaxHeight().clip(CircleShape).background(HubColors.Current))
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .clickable(enabled = enabled && !on) { onSelect(i) }
                    .semantics { this.selected = on; role = Role.Tab }, contentAlignment = Alignment.Center) {
                    Text(label, color = if (on) HubColors.Background else HubColors.Text.copy(alpha = if (enabled) 0.86f else 0.5f),
                        fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

/** A thing to try: glass tile, tinted icon, the phrase. Tapping sends it. */
@Composable fun SuggestionTile(icon: ImageVector, text: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Column(modifier.height(104.dp).glass(RoundedCornerShape(22.dp), alpha = 0.75f).clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        IconBadge(icon, tint, 34.dp)
        Text(text, color = HubColors.Text, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }

/** The welcome: the big orb, a greeting and one line under it. */
@Composable fun GreetingHero(title: String, subtitle: String, energy: Float = 0f, busy: Boolean = false, modifier: Modifier = Modifier) =
    Column(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ArkaOrb(size = 148.dp, energy = energy, busy = busy)
        Text(title, Modifier.padding(top = 8.dp), color = HubColors.Text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.6).sp, textAlign = TextAlign.Center)
        Text(subtitle, Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp), color = HubColors.Muted, fontSize = 15.sp,
            lineHeight = 21.sp, textAlign = TextAlign.Center)
    }

/** Three dots rising in turn: Arka is working on it. */
@Composable fun TypingDots(color: Color = HubColors.Gold) {
    val t = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(520, delayMillis = i * 160, easing = FastOutSlowInEasing),
                RepeatMode.Reverse), label = "dot$i")
            Box(Modifier.size(7.dp).scale(0.75f + 0.25f * a).clip(CircleShape).background(color.copy(alpha = a)))
        }
    }
}

/** The main action: a pill filled with the current, dark ink on it. */
@Composable fun CurrentPill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) =
    Row(modifier.clip(CircleShape).background(HubColors.Current).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, Modifier.size(18.dp).padding(end = 0.dp), tint = HubColors.Background) }
        Text(text, Modifier.padding(start = if (icon != null) 8.dp else 0.dp), color = HubColors.Background, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold)
    }

/**
 * A round action button. [filled]: the current behind dark ink (send, the microphone while listening); otherwise a soft
 * glass disc. [energy] (0–1) adds a ring that grows with the voice.
 */
@Composable fun RoundAction(icon: ImageVector, label: String, filled: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true,
    energy: Float = 0f, size: Dp = 44.dp, onDown: (() -> Unit)? = null, onUp: (() -> Unit)? = null, onClick: () -> Unit) =
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (energy > 0f) Box(Modifier.size(size).scale(1f + 0.35f * energy).clip(CircleShape)
            .background(HubColors.Gold.copy(alpha = 0.18f + 0.2f * energy)))
        val shape = CircleShape
        val base = Modifier.size(size).clip(shape)
        // With [onDown] and [onUp] the press itself is the action (hold, release, tap); the plain tap stays for the rest.
        val press = if (onDown != null && onUp != null) Modifier.holdable(enabled, label, onDown, onUp, onClick)
            else Modifier.clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
        Box((if (filled) base.background(HubColors.Current, alpha = if (enabled) 1f else 0.35f)
            else base.background(HubColors.Raised.copy(alpha = if (enabled) 1f else 0.5f)).border(1.dp, HubColors.Rim, shape))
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
