package com.zirakusa.gatewayhub.assistant.node

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.Action
import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.Graph
import com.zirakusa.gatewayhub.assistant.ResultMark
import com.zirakusa.gatewayhub.assistant.Talk
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.launch

/** The branches around Lucía, from her brain's tree: her own actions first, then every app with what it does. */
internal fun branches(labels: (Action) -> String): List<NodeLayout.Branch> {
    val tree = Graph.tree()
    val own = tree.first().second.map { NodeLayout.Branch(it.id, it.action?.let(labels) ?: it.label, MapNode.Kind.ACTION) }
    val apps = tree.drop(1).map { (app, children) ->
        NodeLayout.Branch(app.first, app.second, MapNode.Kind.APP, children.map { it.id to (it.action?.let(labels) ?: it.label) })
    }
    return own + apps
}

/**
 * «Node» (it was «Mapa de Lucía»): an endless dark canvas with Lucía in the middle and lines out to everything she can
 * do. Drag to move around, pinch / the wheel / + − to zoom (0,3×–3×), double tap to zoom in. Tap a node to select it and
 * again to light it up; double tap renames it; a long press opens Renombrar / Activar / Eliminar; drag a node to move it.
 * «Nuevo nodo» adds one under the selected node. The last order lights its path. Everything is kept on the phone.
 */
@Composable fun NodeScreen(state: AssistantState, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val res = LocalResources.current
    val vm: NodeMapViewModel = viewModel(key = "node-${state.name}", factory = viewModelFactory {
        initializer {
            val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            NodeMapViewModel(Graph.LUCIA, state.name.shown, branches { Talk.label(it, res) }, { prefs.getString(KEY, null) },
                { json -> prefs.edit { putString(KEY, json) } })
        }
    })
    val ui by vm.ui.collectAsState()
    val newName = stringResource(R.string.node_new)
    val scope = rememberCoroutineScope()
    val lit = state.last?.path.orEmpty().toSet()
    fun zoomStep(factor: Float) = scope.launch {
        animate(ui.view.zoom, (ui.view.zoom * factor).coerceIn(Viewport.MIN, Viewport.MAX), animationSpec = tween(220)) { v, _ -> vm.zoomTo(v) }
    }
    Box(Modifier.fillMaxSize().background(HubColors.Background)) {
        NodeCanvas(ui, lit, vm, Modifier.fillMaxSize())
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(HubColors.Background, HubColors.Background.copy(alpha = 0.92f),
            HubColors.Background.copy(alpha = 0f)))).statusBarsPadding().padding(bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = HubColors.Text) }
                Text(stringResource(R.string.brain_title), Modifier.weight(1f), color = HubColors.Text, fontSize = 22.sp)
                ResultMark(state.last)
            }
            Text(stringResource(R.string.node_hint), Modifier.padding(horizontal = 20.dp), color = HubColors.Muted, fontSize = 13.sp)
        }
        Column(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp), horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Round("+", stringResource(R.string.node_zoom_in)) { zoomStep(1.4f) }
            Round("−", stringResource(R.string.node_zoom_out)) { zoomStep(1 / 1.4f) }
            Round("⌂", stringResource(R.string.node_fit)) { vm.fit() }
            ExtendedFloatingActionButton(text = { Text(stringResource(R.string.node_add)) }, icon = { Icon(Icons.Filled.Add, null) },
                onClick = { vm.add(newName) }, containerColor = HubColors.Gold, contentColor = HubColors.Background)
        }
        ui.node(ui.selected)?.takeIf { ui.menu == null && ui.editing == null }?.let { n -> SelectedBar(n, vm, Modifier.align(Alignment.BottomStart)) }
        ui.node(ui.editing)?.let { RenameCard(it, vm, Modifier.align(Alignment.BottomCenter)) }
    }
    ui.node(ui.menu)?.let { NodeMenu(it, vm) }
}

@Composable private fun Round(text: String, label: String, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).background(HubColors.Card).clickable(onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text(text, color = HubColors.Gold, fontSize = 22.sp)
    }

/** The selected node at the bottom: its name and what can be done with it. */
@Composable private fun SelectedBar(n: MapNode, vm: NodeMapViewModel, modifier: Modifier) =
    Column(modifier.navigationBarsPadding().padding(start = 16.dp, bottom = 16.dp, end = 170.dp).clip(RoundedCornerShape(20.dp))
        .background(HubColors.Card).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(n.name, color = HubColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Row {
            TextButton({ vm.startRename(n.id) }) { Text(stringResource(R.string.node_rename), color = HubColors.Gold) }
            if (!n.central) TextButton({ vm.toggleActive(n.id) }) {
                Text(stringResource(if (n.active) R.string.node_deactivate else R.string.node_activate), color = HubColors.Gold)
            }
        }
    }

/** The endless canvas: gestures in, nodes and lines out. Drawn in world units under one transform (pan, then zoom). */
@Composable private fun NodeCanvas(ui: NodeMapViewModel.Ui, lit: Set<String>, vm: NodeMapViewModel, modifier: Modifier) {
    val density = LocalDensity.current.density
    val text = rememberTextMeasurer(cacheSize = 400)
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0f, 1f, infiniteRepeatable(tween(1_200), RepeatMode.Reverse), label = "pulse")
    val names = ui.nodes.joinToString(", ") { it.name }
    Canvas(modifier.onSizeChanged { vm.resize(it.width.toFloat(), it.height.toFloat(), density) }
        .pointerInput(Unit) { detectTapGestures(onTap = vm::tap, onDoubleTap = vm::doubleTap, onLongPress = vm::longPress) }
        .pointerInput(Unit) { dragAndPinch(vm) }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type == PointerEventType.Scroll) e.changes.firstOrNull()?.let { c ->
                        vm.zoomAround(c.position, if (c.scrollDelta.y > 0) 1 / 1.15f else 1.15f); c.consume()
                    }
                }
            }
        }
        .semantics { contentDescription = names }) {
        val v = ui.view
        dots(v)
        withTransform({ translate(v.panX, v.panY); scale(v.scale, v.scale, Offset.Zero) }) {
            val byId = ui.nodes.associateBy { it.id }
            val visible = visibleWorld(v)
            ui.nodes.forEach { n ->
                val p = byId[n.parent] ?: return@forEach
                val hot = n.id in lit && p.id in lit
                val near = ui.selected == n.id || ui.selected == p.id
                drawLine(HubColors.Gold.copy(alpha = if (hot) 0.85f else if (near) 0.55f else 0.16f), Offset(p.x, p.y), Offset(n.x, n.y),
                    if (hot) 3f else 1.2f)
            }
            ui.nodes.forEach { n -> if (visible.inside(n)) node(n, n.id in lit, n.id == ui.selected, pulse, v.zoom, text, density) }
        }
    }
}

/** One finger drags a node (or the canvas when there is none under it); two fingers pan and pinch-zoom together. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.dragAndPinch(vm: NodeMapViewModel) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    var node = vm.hit(down.position)?.id
    var moving = false; var moved = false; var travelled = 0f
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) break
        if (pressed.size > 1) {
            node = null; moving = true
            vm.pan(event.calculatePan().x, event.calculatePan().y)
            event.calculateZoom().takeIf { it != 1f }?.let { vm.zoomAround(event.calculateCentroid(), it) }
            event.changes.forEach { it.consume() }
            continue
        }
        val c = pressed.first(); val d = c.positionChange()
        if (!moving) { travelled += d.getDistance(); if (travelled < viewConfiguration.touchSlop) continue; moving = true }
        node?.let { vm.move(it, d.x, d.y); moved = true } ?: vm.pan(d.x, d.y)
        c.consume()
    }
    if (moved) node?.let(vm::endMove)
}

private class World(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun inside(n: MapNode) = n.x + n.radius + 120 >= left && n.x - n.radius - 120 <= right && n.y + n.radius + 60 >= top && n.y - n.radius - 60 <= bottom
}

private fun DrawScope.visibleWorld(v: Viewport): World {
    val a = v.toWorld(Offset.Zero); val b = v.toWorld(Offset(size.width, size.height))
    return World(a.x, a.y, b.x, b.y)
}

/** The dotted floor (it moves with the canvas), only while the dots are far enough apart to be seen. */
private fun DrawScope.dots(v: Viewport) {
    val step = 40f * v.scale
    if (step < 14f) return
    val dot = HubColors.Line.copy(alpha = 0.55f)
    var x = v.panX % step; while (x < size.width) {
        var y = v.panY % step; while (y < size.height) { drawCircle(dot, 1.2f * v.density, Offset(x, y)); y += step }
        x += step
    }
}

/** A node: gold circle (Lucía bigger, with her name inside), green glow when lit up by the person, white ring when selected. */
private fun DrawScope.node(n: MapNode, lit: Boolean, selected: Boolean, pulse: Float, zoom: Float, text: TextMeasurer, density: Float) {
    val c = Offset(n.x, n.y)
    val gold = HubColors.Gold
    if (n.active || lit) drawCircle((if (n.active) HubColors.Good else gold).copy(alpha = 0.28f), n.radius * 1.9f, c)
    val fill = when {
        n.active -> HubColors.Good
        n.kind == MapNode.Kind.ACTION -> gold.copy(alpha = if (lit) 1f else 0.78f)
        else -> gold
    }
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), fill, fill), Offset(c.x - n.radius * 0.35f, c.y - n.radius * 0.35f), n.radius * 1.6f), n.radius, c)
    if (n.kind == MapNode.Kind.CUSTOM) drawCircle(Color.White.copy(alpha = 0.7f), n.radius, c, style = Stroke(1.5f))
    if (selected) drawCircle(Color.White.copy(alpha = 0.6f + 0.4f * pulse), n.radius + 5f + 3f * pulse, c, style = Stroke(2f))
    // Names: always for Lucía and the apps; the small ones only when close enough to read.
    if (n.kind == MapNode.Kind.ACTION && zoom < 0.55f && !selected && !lit) return
    val size = when (n.kind) { MapNode.Kind.CENTER -> 17f; MapNode.Kind.APP -> 14f; else -> 12f }
    val style = TextStyle(color = if (n.central) HubColors.Background else HubColors.Text, fontSize = (size / density).sp,
        fontWeight = if (n.kind == MapNode.Kind.ACTION) FontWeight.Normal else FontWeight.SemiBold)
    val label = text.measure(n.name, style, maxLines = 2)
    val top = if (n.central) c.y - label.size.height / 2f else c.y + n.radius + 4f
    drawText(label, topLeft = Offset(c.x - label.size.width / 2f, top))
}

private const val PREFS = "node_map"
private const val KEY = "edits"
