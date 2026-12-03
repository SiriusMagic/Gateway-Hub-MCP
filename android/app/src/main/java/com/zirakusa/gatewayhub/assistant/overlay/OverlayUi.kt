package com.zirakusa.gatewayhub.assistant.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What the bubble shows; the session writes it, the composables read it (Compose state, main thread). */
class OverlayState(name: String) {
    var name by mutableStateOf(name)
    var phase by mutableStateOf(Phase.LISTENING)
    /** The words as they are heard (live), then the order that was sent. */
    var words by mutableStateOf("")
    /** Lucía's answer, or what went wrong. */
    var answer by mutableStateOf("")
    /** 0–1, already eased ([OverlayRules.loudness]). */
    var loudness by mutableFloatStateOf(0f)
    /** False while fading out; the window is removed after the animation. */
    var visible by mutableStateOf(false)

    fun hear(level: Float) { loudness = OverlayRules.loudness(loudness, level) }
}

/** What the buttons and gestures ask the session for. */
class OverlayActions(val cancel: () -> Unit = {}, val send: () -> Unit = {}, val retry: () -> Unit = {},
    val openLucia: () -> Unit = {}, val drag: (Float) -> Unit = {})

private val Listening = Color(0xFF7C6BFF)
private val Loud = HubColors.Gold
private val Thinking = Color(0xFF4FC3F7)
private val Problem = HubColors.Bad

/**
 * The floating bubble: a dark glass card at the bottom with the orb, the words as they are heard and «Cancelar» /
 * «Enviar». It comes in and goes out with a fade and a small scale; the orb can be dragged up a little.
 */
@Composable fun OverlayPanel(state: OverlayState, actions: OverlayActions) =
    AnimatedVisibility(state.visible, enter = fadeIn(tween(220)) + scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.85f),
        exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.9f)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).clip(RoundedCornerShape(32.dp))
            .background(Brush.verticalGradient(listOf(Color(0xE6181622), Color(0xF20E0D14)))).padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title(state), color = HubColors.Muted, fontSize = 14.sp)
            Text(state.words.ifBlank { stringResource(R.string.overlay_say_something) }, Modifier.fillMaxWidth().heightIn(min = 28.dp),
                color = if (state.words.isBlank()) HubColors.Muted.copy(alpha = 0.6f) else HubColors.Text,
                fontSize = 22.sp, lineHeight = 28.sp, textAlign = TextAlign.Center, maxLines = 4)
            if (state.answer.isNotBlank()) Text(state.answer, Modifier.fillMaxWidth(), color = if (state.phase == Phase.ERROR) Problem else HubColors.Gold,
                fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, maxLines = 5)
            Orb(state.phase, state.loudness, Modifier.size(150.dp).pointerInput(Unit) {
                detectDragGestures { change, drag -> change.consume(); actions.drag(drag.y) }
            }.semantics { contentDescription = state.name })
            Buttons(state, actions)
        }
    }

@Composable private fun title(state: OverlayState) = when (state.phase) {
    Phase.LISTENING -> stringResource(R.string.overlay_listening, state.name)
    Phase.PROCESSING -> stringResource(R.string.overlay_thinking)
    Phase.ANSWER -> state.name
    Phase.ERROR -> stringResource(R.string.overlay_problem)
}

@Composable private fun Buttons(state: OverlayState, actions: OverlayActions) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
        val gold = ButtonDefaults.buttonColors(HubColors.Gold, Color(0xFF1B1724))
        when (state.phase) {
            Phase.LISTENING -> {
                OutlinedButton(actions.cancel) { Text(stringResource(R.string.overlay_cancel), color = HubColors.Text) }
                Button(actions.send, enabled = state.words.isNotBlank(), colors = gold) { Text(stringResource(R.string.overlay_send)) }
            }
            Phase.ERROR -> {
                OutlinedButton(actions.openLucia) { Text(stringResource(R.string.overlay_open, state.name), color = HubColors.Text) }
                Button(actions.retry, colors = gold) { Text(stringResource(R.string.overlay_retry)) }
            }
            else -> OutlinedButton(actions.cancel) { Text(stringResource(R.string.overlay_close), color = HubColors.Text) }
        }
    }

/**
 * The orb: a glowing core that breathes, three rings that grow out of it like ripples while listening (faster and
 * brighter the louder the voice, its colour warming from violet to gold), a slow sweep while thinking and soft particles
 * around it. Drawn with Canvas; all motion comes from one infinite transition.
 */
@Composable fun Orb(phase: Phase, loudness: Float, modifier: Modifier = Modifier) {
    val time = rememberInfiniteTransition(label = "orb")
    val breath by time.animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    val ripple by time.animateFloat(0f, 1f, infiniteRepeatable(tween(1_800, easing = LinearEasing)), label = "ripple")
    val spin by time.animateFloat(0f, 360f, infiniteRepeatable(tween(if (phase == Phase.PROCESSING) 1_100 else 9_000, easing = LinearEasing)), label = "spin")
    val loud by animateFloatAsState(if (phase == Phase.LISTENING) loudness else 0f, tween(120), label = "loud")
    val base by animateColorAsState(when (phase) {
        Phase.LISTENING -> lerp(Listening, Loud, loudness.coerceIn(0f, 1f))
        Phase.PROCESSING -> Thinking
        Phase.ANSWER -> Loud
        Phase.ERROR -> Problem
    }, tween(300), label = "colour")
    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2
        val core = r * (0.36f + 0.05f * breath + 0.14f * loud)
        // Glow behind everything.
        drawCircle(Brush.radialGradient(listOf(base.copy(alpha = 0.55f + 0.3f * loud), base.copy(alpha = 0f)), c, r), r, c)
        // Ripples while listening: each ring grows from the core outwards and fades.
        if (phase == Phase.LISTENING) for (i in 0 until 3) {
            val t = (ripple + i / 3f) % 1f
            val radius = core + (r - core) * t
            drawCircle(base.copy(alpha = (1 - t) * (0.35f + 0.5f * loud)), radius, c, style = Stroke((2f + 4f * loud) * density))
        }
        // Thinking: an arc that goes round.
        if (phase == Phase.PROCESSING) drawArc(Brush.sweepGradient(listOf(base.copy(alpha = 0f), base), c), spin, 270f, false,
            Offset(c.x - core * 1.35f, c.y - core * 1.35f), androidx.compose.ui.geometry.Size(core * 2.7f, core * 2.7f), style = Stroke(3f * density))
        // Soft particles on slow orbits.
        for (i in 0 until 10) {
            val a = (spin + i * 36f + 17f * sin(i.toFloat())) * PI.toFloat() / 180f
            val d = core * (1.25f + 0.35f * ((i * 37) % 10) / 10f) + 6f * density * breath
            drawCircle(Color.White.copy(alpha = 0.15f + 0.25f * loud), (1.2f + (i % 3)) * density, Offset(c.x + d * cos(a), c.y + d * sin(a)))
        }
        // The core, lit from the top left.
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), base, base.copy(alpha = 0.9f)),
            Offset(c.x - core * 0.35f, c.y - core * 0.35f), core * 1.4f), core, c)
    }
}
