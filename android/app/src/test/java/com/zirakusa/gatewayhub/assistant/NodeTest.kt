package com.zirakusa.gatewayhub.assistant

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onAllNodesWithText
import com.github.takahirom.roborazzi.captureRoboImage
import com.zirakusa.gatewayhub.assistant.node.MapNode
import com.zirakusa.gatewayhub.assistant.node.NodeEdits
import com.zirakusa.gatewayhub.assistant.node.NodeLayout
import com.zirakusa.gatewayhub.assistant.node.NodeMapViewModel
import com.zirakusa.gatewayhub.assistant.node.NodeScreen
import com.zirakusa.gatewayhub.assistant.node.Viewport
import com.zirakusa.gatewayhub.assistant.node.branches
import com.zirakusa.gatewayhub.FakeHands
import com.zirakusa.gatewayhub.ui.HubTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

/** «Node» (was «Mapa de Lucía»): the radial map, the camera, the person's edits saved and restored, and the screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w400dp-h860dp-xxhdpi")
class NodeTest {
    @get:Rule val compose = createComposeRule()

    private val tree = branches { it.name.lowercase() }
    private var saved: String? = null
    private fun vm() = NodeMapViewModel(Graph.LUCIA, "Luna", tree, { saved }, { saved = it }).apply { resize(1200f, 2400f, 3f) }
    private fun NodeMapViewModel.at(id: String) = ui.value.node(id)!!.let { ui.value.view.toScreen(it.x, it.y) }

    @Test fun radialMapFromTheBrain() {
        val nodes = NodeLayout.radial(Graph.LUCIA, "Luna", tree)
        val center = nodes.single { it.central }
        assertEquals("Luna", center.name); assertEquals(0f, center.x, 0f)
        // Every app and action of the brain is a node, each joined to one that exists, and none on top of another.
        val ids = nodes.map { it.id }.toSet()
        assertTrue("app:notas" in ids && Graph.action(Action.COUNT) in ids && "app:stone" in ids)
        assertTrue(nodes.filterNot { it.central }.all { it.parent in ids })
        assertEquals(ids.size, nodes.size)
        val apps = nodes.filter { it.kind == MapNode.Kind.APP }
        assertTrue(apps.all { it.parent == Graph.LUCIA })
        val actions = nodes.filter { it.kind == MapNode.Kind.ACTION && it.parent != Graph.LUCIA }
        assertTrue(actions.all { a -> hypot(a.x, a.y) > hypot(apps.first().x, apps.first().y) })      // further out than the apps
        val closest = actions.flatMap { a -> actions.filter { it !== a }.map { hypot(a.x - it.x, a.y - it.y) } }.min()
        assertTrue("closest $closest", closest > 20f)
    }

    @Test fun cameraZoomsAroundAPointWithinLimits() {
        val v = Viewport(100f, 50f, 1f, 2f)
        val focus = Offset(300f, 400f)
        val w = v.toWorld(focus)
        val z = v.zoomAround(focus, 2f)
        assertEquals(2f, z.zoom, 0f)
        assertEquals(focus.x, z.toScreen(w.x, w.y).x, 0.01f); assertEquals(focus.y, z.toScreen(w.x, w.y).y, 0.01f)   // the point stays put
        assertEquals(Viewport.MAX, v.zoomAround(focus, 100f).zoom, 0f)
        assertEquals(Viewport.MIN, v.zoomAround(focus, 0.001f).zoom, 0f)
        val fit = Viewport.fit(NodeLayout.radial(Graph.LUCIA, "Luna", tree), 1200f, 2400f, 3f)
        assertEquals(600f, fit.panX, 1f)                                                             // centred
        assertTrue(fit.zoom in Viewport.MIN..1f)
    }

    @Test fun editsAreSavedAndComeBack() {
        val vm = vm()
        // Tap selects, a second tap lights it up; double tap renames; Lucía herself can be renamed too.
        vm.tap(vm.at("app:notas")); assertEquals("app:notas", vm.ui.value.selected)
        vm.tap(vm.at("app:notas")); assertTrue(vm.ui.value.node("app:notas")!!.active)
        vm.doubleTap(vm.at(Graph.LUCIA)); assertEquals(Graph.LUCIA, vm.ui.value.editing)
        vm.rename(Graph.LUCIA, "  Mi   Luna  "); assertEquals("Mi Luna", vm.ui.value.node(Graph.LUCIA)!!.name); assertNull(vm.ui.value.editing)
        vm.rename("app:notas", "   "); assertEquals("Notas", vm.ui.value.node("app:notas")!!.name)    // blank: unchanged
        // Moving a node keeps its place; adding hangs the new one from the selected node.
        val before = vm.ui.value.node("app:stone")!!
        vm.move("app:stone", 90f, -30f); vm.endMove("app:stone")
        val after = vm.ui.value.node("app:stone")!!
        assertEquals(before.x + 90f / vm.ui.value.view.scale, after.x, 0.01f)
        vm.tap(vm.at("app:stone")); vm.add("Favoritas de la tarde")
        val added = vm.ui.value.nodes.single { it.kind == MapNode.Kind.CUSTOM }
        assertEquals("app:stone", added.parent); assertEquals(added.id, vm.ui.value.editing)
        // Long press → Eliminar takes what hangs from it; Lucía cannot be removed.
        vm.longPress(vm.at("app:stone")); assertEquals("app:stone", vm.ui.value.menu)
        vm.delete("app:stone")
        assertNull(vm.ui.value.node("app:stone")); assertNull(vm.ui.value.node(added.id))
        assertTrue(vm.ui.value.nodes.none { it.parent == "app:stone" })
        vm.delete(Graph.LUCIA); assertNotNull(vm.ui.value.node(Graph.LUCIA))
        // A new screen reads the same edits.
        val again = vm()
        assertEquals("Mi Luna", again.ui.value.node(Graph.LUCIA)!!.name)
        assertTrue(again.ui.value.node("app:notas")!!.active)
        assertNull(again.ui.value.node("app:stone"))
        again.reset(); assertNotNull(again.ui.value.node("app:stone")); assertEquals("Luna", again.ui.value.node(Graph.LUCIA)!!.name)
    }

    @Test fun badSavedDataIsIgnored() {
        assertEquals(NodeEdits(), NodeEdits.fromJson("{no es json"))
        assertEquals(NodeEdits(), NodeEdits.fromJson(null))
        val odd = NodeEdits.fromJson("""{"names":{"app:notas":"   "},"added":[{"id":"app:fake","name":"x","x":0,"y":0}],"places":{"a":[1]}}""")
        assertTrue(odd.names.isEmpty() && odd.added.isEmpty() && odd.places.isEmpty())
        val e = NodeEdits(mapOf("a" to "Hola"), mapOf("a" to (1.5f to -2f)), removed = setOf("b"), active = setOf("c"))
        assertEquals(e, NodeEdits.fromJson(e.toJson()))
        assertEquals("x".repeat(40), NodeLayout.clean("x".repeat(60)))
    }

    @Test fun theScreen() {
        val state = AssistantState(Brain(FakeHands())).apply { name = WakeName.MOCOS }
        state.send("vamos a contar", byVoice = true); state.endTally()
        compose.setContent { HubTheme { NodeScreen(state) {} } }
        compose.onNodeWithText("Node").assertExists()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/screenshots/node-map.png")
        compose.onNodeWithContentDescription("Acercar").performClick()
        compose.onNodeWithContentDescription("Acercar").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Nuevo nodo", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Renombrar").assertExists()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/screenshots/node-map-rename.png")
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("Rutina de la mañana")
        compose.onNodeWithText("Guardar").performClick()
        compose.onNodeWithText("Rutina de la mañana").assertExists()            // the selected bar shows the new name
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/screenshots/node-map-edit.png")
        assertFalse(compose.onAllNodesWithText("Guardar").fetchSemanticsNodes().isNotEmpty())
    }
}
