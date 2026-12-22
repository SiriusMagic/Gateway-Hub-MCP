package com.zirakusa.gatewayhub.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Arka's presence: a small sphere of moving water. Mint, cyan and one amber spark drift inside it; it breathes while
 * idle, swells with the voice while listening ([energy], 0–1) and turns faster while thinking ([busy]).
 * [animated] = false draws one still frame (the avatar next to every answer, so a long chat runs no animations).
 */
@Composable fun ArkaOrb(modifier: Modifier = Modifier, size: Dp = 40.dp, energy: Float = 0f, busy: Boolean = false,
    animated: Boolean = true) {
    val level by animateFloatAsState(energy.coerceIn(0f, 1f), tween(140), label = "orb-energy")
    if (!animated) {
        Canvas(modifier.size(size)) { drawOrb(turn = 35f, breath = 0.5f, energy = level) }
        return
    }
    val t = rememberInfiniteTransition(label = "orb")
    val slow by t.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "orb-slow")
    val fast by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "orb-fast")
    val breath by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "orb-breath")
    Canvas(modifier.size(size)) { drawOrb(turn = if (busy) fast else slow, breath = breath, energy = level) }
}

// The sphere follows the palette (PocketPal's light and dark): deep water at night, a pale glass by day.
private val Deep get() = if (ArkaAppearance.dark) Color(0xFF06222A) else HubColors.Raised
private val Abyss get() = if (ArkaAppearance.dark) Color(0xFF030A0C) else HubColors.Line

private fun DrawScope.drawOrb(turn: Float, breath: Float, energy: Float) {
    val c = Offset(size.width / 2, size.height / 2)
    val half = min(size.width, size.height) / 2
    val r = half * 0.64f * (1f + 0.05f * breath + 0.2f * energy)
    // The glow around it: stronger when someone speaks.
    drawCircle(Brush.radialGradient(listOf(HubColors.Gold.copy(alpha = 0.22f + 0.35f * energy),
        HubColors.Cyan.copy(alpha = 0.08f + 0.1f * energy), Color.Transparent), c, half), half, c)
    val sphere = Path().apply { addOval(Rect(c, r)) }
    clipPath(sphere) {
        drawCircle(Brush.radialGradient(listOf(Deep, Abyss), c, r), r, c)
        // Three currents orbiting the centre, each at its own distance and size.
        blob(c, r, turn, 0.42f, 0.95f, HubColors.Gold)
        blob(c, r, turn * -1.3f + 130f, 0.5f, 0.85f, HubColors.Cyan)
        blob(c, r, turn * 0.8f + 250f, 0.55f, 0.5f, HubColors.Amber.copy(alpha = 0.85f))
        // Depth: darker towards the edge.
        drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, Abyss.copy(alpha = 0.55f)), c, r), r, c)
        // The light on the glass, top left.
        val hl = Offset(c.x - r * 0.62f, c.y - r * 0.72f)
        drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
            Offset(hl.x + r * 0.35f, hl.y + r * 0.2f), r * 0.4f), hl, Size(r * 0.7f, r * 0.42f))
    }
    drawCircle(HubColors.Gold.copy(alpha = 0.28f + 0.3f * energy), r, c, style = Stroke(width = maxOf(1f, r * 0.03f)))
}

private fun DrawScope.blob(c: Offset, r: Float, angle: Float, distance: Float, radius: Float, color: Color) {
    val a = Math.toRadians(angle.toDouble())
    val at = Offset(c.x + (r * distance * cos(a)).toFloat(), c.y + (r * distance * sin(a)).toFloat())
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), at, r * radius), r * radius, at)
}
