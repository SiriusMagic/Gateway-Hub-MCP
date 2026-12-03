package com.zirakusa.gatewayhub.assistant.node

import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * «Node»: the nodes, the camera and what is being edited, as one [StateFlow]. Every change the person makes (a name, a
 * place, a new node, a removed one, a lit one) is saved through [save] as [NodeEdits] JSON; [load] gives it back.
 */
class NodeMapViewModel(centerId: String, centerName: String, branches: List<NodeLayout.Branch>,
    private val load: () -> String?, private val save: (String) -> Unit) : ViewModel() {

    /** [menu]: the node whose options are open (long press); [editing]: the node being renamed. */
    data class Ui(val nodes: List<MapNode> = emptyList(), val view: Viewport = Viewport(), val selected: String? = null,
        val editing: String? = null, val menu: String? = null, val ready: Boolean = false) {
        fun node(id: String?) = nodes.firstOrNull { it.id == id }
    }

    private val base = NodeLayout.radial(centerId, centerName, branches)
    private var edits = NodeEdits.fromJson(load())
    private val state = MutableStateFlow(Ui(NodeLayout.apply(base, edits)))
    val ui: StateFlow<Ui> = state.asStateFlow()
    private var width = 0f
    private var height = 0f

    /** The screen's size: the first time, the whole map is fitted in it. */
    fun resize(width: Float, height: Float, density: Float) {
        this.width = width; this.height = height
        state.update { if (it.ready && it.view.density == density) it else it.copy(view = Viewport.fit(it.nodes, width, height, density), ready = true) }
    }

    fun fit() = state.update { it.copy(view = Viewport.fit(it.nodes, width, height, it.view.density)) }
    fun pan(dx: Float, dy: Float) = state.update { it.copy(view = it.view.panBy(dx, dy)) }
    fun zoomAround(focus: Offset, factor: Float) = state.update { it.copy(view = it.view.zoomAround(focus, factor)) }
    /** The + and − buttons: around the middle of the screen. */
    fun zoomBy(factor: Float) = zoomAround(Offset(width / 2, height / 2), factor)
    fun zoomTo(zoom: Float) = state.update { it.copy(view = it.view.zoomAround(Offset(width / 2, height / 2), zoom / it.view.zoom)) }

    /** The node under a pixel, if any. */
    fun hit(at: Offset) = state.value.let { NodeLayout.hit(it.nodes, it.view, at) }

    /** A tap: selects the node (or clears the selection on empty canvas); a second tap on it lights it up or off. */
    fun tap(at: Offset) {
        val n = hit(at)
        when {
            n == null -> state.update { it.copy(selected = null) }
            n.id == state.value.selected && !n.central -> toggleActive(n.id)
            else -> state.update { it.copy(selected = n.id) }
        }
    }

    /** Double tap: renames a node, or zooms in on empty canvas. */
    fun doubleTap(at: Offset) {
        val n = hit(at) ?: return zoomAround(at, 1.8f)
        state.update { it.copy(selected = n.id, editing = n.id) }
    }

    fun longPress(at: Offset) { hit(at)?.let { n -> state.update { it.copy(selected = n.id, menu = n.id) } } }
    fun closeMenu() = state.update { it.copy(menu = null) }
    fun startRename(id: String) = state.update { it.copy(editing = id, menu = null) }
    fun cancelRename() = state.update { it.copy(editing = null) }

    /** Moves a node by a drag in pixels; saved when the finger lifts ([endMove]). */
    fun move(id: String, dx: Float, dy: Float) = state.update { s ->
        val k = s.view.scale
        s.copy(nodes = s.nodes.map { if (it.id == id) it.copy(x = it.x + dx / k, y = it.y + dy / k) else it }, selected = id)
    }

    fun endMove(id: String) {
        val n = state.value.node(id) ?: return
        change(edits.copy(places = edits.places + (id to (n.x to n.y))))
    }

    fun rename(id: String, name: String) {
        val clean = NodeLayout.clean(name) ?: return cancelRename()
        val added = edits.added.map { if (it.id == id) it.copy(name = clean) else it }
        change(edits.copy(names = edits.names + (id to clean), added = added))
        state.update { it.copy(editing = null) }
    }

    fun toggleActive(id: String) {
        if (state.value.node(id)?.central != false) return
        change(edits.copy(active = if (id in edits.active) edits.active - id else edits.active + id))
    }

    /** «+»: a new node hanging from the selected one (or Lucía), named at once. */
    fun add(name: String) {
        if (edits.added.size >= NodeLayout.MAX_ADDED) return
        val s = state.value
        val parent = s.node(s.selected) ?: s.nodes.first { it.central }
        val (x, y) = NodeLayout.placeFor(parent, s.nodes.count { it.parent == parent.id && it.kind == MapNode.Kind.CUSTOM })
        val id = NodeLayout.CUSTOM + (edits.added.maxOfOrNull { it.id.removePrefix(NodeLayout.CUSTOM).toIntOrNull() ?: 0 } ?: 0).plus(1)
        val node = MapNode(id, NodeLayout.clean(name) ?: return, x, y, parent.id, MapNode.Kind.CUSTOM)
        change(edits.copy(added = edits.added + node))
        state.update { it.copy(selected = id, editing = id) }
    }

    /** Removes a node and what hangs from it (Lucía stays). */
    fun delete(id: String) {
        val n = state.value.node(id) ?: return
        if (n.central) return closeMenu()
        val gone = NodeLayout.descendants(state.value.nodes, setOf(id))
        change(edits.copy(removed = edits.removed + id, added = edits.added.filter { it.id !in gone },
            active = edits.active - gone, names = edits.names - gone, places = edits.places - gone))
        state.update { it.copy(selected = null, menu = null) }
    }

    /** Back to the generated map: every name, place, addition and removal is forgotten. */
    fun reset() { change(NodeEdits()); fit() }

    private fun change(next: NodeEdits) {
        edits = next
        save(next.toJson())
        state.update { it.copy(nodes = NodeLayout.apply(base, next)) }
    }
}
