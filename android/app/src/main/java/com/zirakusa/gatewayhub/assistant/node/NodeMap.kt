package com.zirakusa.gatewayhub.assistant.node

import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A node on «Node»: Lucía in the middle, her apps and own actions around her, what each app does further out. */
data class MapNode(val id: String, val name: String, val x: Float, val y: Float, val parent: String?, val kind: Kind, val active: Boolean = false) {
    enum class Kind { CENTER, APP, ACTION, CUSTOM }
    val central get() = kind == Kind.CENTER
    /** Size on the canvas (world units, dp at zoom 1). */
    val radius get() = when (kind) { Kind.CENTER -> 54f; Kind.APP -> 30f; Kind.ACTION -> 15f; Kind.CUSTOM -> 18f }
}

/**
 * The camera over the endless canvas: world point × [zoom] × [density] + pan = pixel. Zoom stays between [MIN] and [MAX]
 * and always turns around a point (the fingers, the wheel or the middle of the screen), so what is under it stays put.
 */
data class Viewport(val panX: Float = 0f, val panY: Float = 0f, val zoom: Float = 1f, val density: Float = 1f) {
    val scale get() = zoom * density
    fun toScreen(x: Float, y: Float) = Offset(x * scale + panX, y * scale + panY)
    fun toWorld(p: Offset) = Offset((p.x - panX) / scale, (p.y - panY) / scale)
    fun panBy(dx: Float, dy: Float) = copy(panX = panX + dx, panY = panY + dy)
    fun zoomAround(focus: Offset, factor: Float): Viewport {
        val z = (zoom * factor).coerceIn(MIN, MAX)
        val f = z / zoom
        return copy(panX = focus.x - (focus.x - panX) * f, panY = focus.y - (focus.y - panY) * f, zoom = z)
    }

    companion object {
        const val MIN = 0.3f
        const val MAX = 3f

        /** The whole map in a [width] × [height] px screen, centred, with room for the names. */
        fun fit(nodes: List<MapNode>, width: Float, height: Float, density: Float): Viewport {
            if (nodes.isEmpty() || width <= 0 || height <= 0) return Viewport(width / 2, height / 2, 1f, density)
            val pad = 70f
            val left = nodes.minOf { it.x - it.radius } - pad; val right = nodes.maxOf { it.x + it.radius } + pad
            val top = nodes.minOf { it.y - it.radius } - pad; val bottom = nodes.maxOf { it.y + it.radius } + pad
            val zoom = min(width / ((right - left) * density), height / ((bottom - top) * density)).coerceIn(MIN, MAX)
            val s = zoom * density
            return Viewport(width / 2 - (left + right) / 2 * s, height / 2 - (top + bottom) / 2 * s, zoom, density)
        }
    }
}

/** What the person changed, saved apart from the generated map: so a new app or action still appears in its place. */
data class NodeEdits(val names: Map<String, String> = emptyMap(), val places: Map<String, Pair<Float, Float>> = emptyMap(),
    val added: List<MapNode> = emptyList(), val removed: Set<String> = emptySet(), val active: Set<String> = emptySet()) {
    fun toJson(): String = JSONObject()
        .put("names", JSONObject(names))
        .put("places", JSONObject().apply { places.forEach { (k, v) -> put(k, JSONArray(listOf(v.first.toDouble(), v.second.toDouble()))) } })
        .put("added", JSONArray(added.map { JSONObject().put("id", it.id).put("name", it.name).put("parent", it.parent).put("x", it.x.toDouble()).put("y", it.y.toDouble()) }))
        .put("removed", JSONArray(removed.toList())).put("active", JSONArray(active.toList())).toString()

    companion object {
        /** Anything unreadable is ignored (the map is shown as generated), never a crash. */
        fun fromJson(text: String?): NodeEdits = runCatching {
            val o = JSONObject(text ?: return NodeEdits())
            val names = o.optJSONObject("names")?.let { n -> n.keys().asSequence().mapNotNull { k -> NodeLayout.clean(n.optString(k))?.let { k to it } }.toMap() }.orEmpty()
            val places = o.optJSONObject("places")?.let { p ->
                p.keys().asSequence().mapNotNull { k -> p.optJSONArray(k)?.takeIf { it.length() == 2 }?.let { k to (it.getDouble(0).toFloat() to it.getDouble(1).toFloat()) } }.toMap()
            }.orEmpty()
            val added = o.optJSONArray("added")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { n ->
                    val name = NodeLayout.clean(n.optString("name")) ?: return@let null
                    MapNode(n.optString("id").takeIf { it.startsWith(NodeLayout.CUSTOM) } ?: return@let null, name,
                        n.optDouble("x").toFloat(), n.optDouble("y").toFloat(), n.optString("parent").ifBlank { null }, MapNode.Kind.CUSTOM)
                } }
            }.orEmpty()
            fun set(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
            NodeEdits(names, places, added.take(NodeLayout.MAX_ADDED), set("removed"), set("active"))
        }.getOrDefault(NodeEdits())
    }
}

/** The map's shape and the person's changes on top of it. Pure; the screen only draws. */
object NodeLayout {
    const val CUSTOM = "custom:"
    const val MAX_ADDED = 200
    private const val GAP = 26f          // arc length per action on the outer ring (two staggered rows)
    private const val ROW = 70f

    /** A branch around Lucía: an app with what it does, or one of her own actions (no children). */
    data class Branch(val id: String, val name: String, val kind: MapNode.Kind, val children: List<Pair<String, String>> = emptyList())

    /**
     * Lucía in the middle; her own actions (Mi día, Volumen, Linterna…) on a small ring around her; her apps on a wider
     * ring, each with a share of the circle as big as what it does; each app's actions fan out behind it on an outer
     * ring, in two staggered rows so the names have room.
     */
    fun radial(centerId: String, centerName: String, branches: List<Branch>): List<MapNode> {
        val out = mutableListOf(MapNode(centerId, centerName, 0f, 0f, null, MapNode.Kind.CENTER))
        val own = branches.filter { it.kind != MapNode.Kind.APP }
        val apps = branches.filter { it.kind == MapNode.Kind.APP }
        val ring0 = max(170f, (own.size * 74f / (2 * PI)).toFloat())
        own.forEachIndexed { i, b ->
            val a = -PI / 2 + 2 * PI * (i + 0.5) / own.size
            out += MapNode(b.id, b.name, (ring0 * cos(a)).toFloat(), (ring0 * sin(a)).toFloat(), centerId, b.kind)
        }
        val weights = apps.map { max(1, it.children.size) }
        val total = weights.sum().coerceAtLeast(1)
        val outer = max(ring0 + 330f, (total * GAP / (2 * PI)).toFloat())
        val inner = max(ring0 + 140f, outer - 200f)
        var start = -PI / 2
        apps.forEachIndexed { i, b ->
            val sector = 2 * PI * weights[i] / total
            val mid = start + sector / 2
            out += MapNode(b.id, b.name, (inner * cos(mid)).toFloat(), (inner * sin(mid)).toFloat(), centerId, b.kind)
            b.children.forEachIndexed { j, (id, name) ->
                val a = start + sector * (j + 0.5) / b.children.size
                val r = outer + (j % 2) * ROW
                out += MapNode(id, name, (r * cos(a)).toFloat(), (r * sin(a)).toFloat(), b.id, MapNode.Kind.ACTION)
            }
            start += sector
        }
        return out
    }

    /** The generated map with the person's names, places, removals (with what hangs from them), additions and lit nodes. */
    fun apply(base: List<MapNode>, edits: NodeEdits): List<MapNode> {
        val all = base + edits.added.filter { a -> base.none { it.id == a.id } }
        val gone = descendants(all, edits.removed.filter { id -> all.none { it.id == id && it.central } }.toSet())
        return all.filter { it.id !in gone }.map { n ->
            val at = edits.places[n.id]
            n.copy(name = edits.names[n.id] ?: n.name, x = at?.first ?: n.x, y = at?.second ?: n.y, active = n.id in edits.active)
        }
    }

    /** [roots] and everything that hangs from them. */
    fun descendants(nodes: List<MapNode>, roots: Set<String>): Set<String> {
        val out = roots.toMutableSet()
        var grew = true
        while (grew) { grew = false; nodes.forEach { if (it.parent in out && out.add(it.id)) grew = true } }
        return out
    }

    /** The node under a pixel: the closest one whose circle (plus a finger's margin) contains it. */
    fun hit(nodes: List<MapNode>, view: Viewport, at: Offset, finger: Float = 14f): MapNode? {
        val w = view.toWorld(at)
        return nodes.filter { hypot(it.x - w.x, it.y - w.y) <= it.radius + finger / view.zoom }
            .minByOrNull { hypot(it.x - w.x, it.y - w.y) - it.radius }
    }

    /** Where a new node goes: beside its parent, outwards from Lucía, a little further for each sibling it already has. */
    fun placeFor(parent: MapNode, siblings: Int): Pair<Float, Float> {
        val len = hypot(parent.x, parent.y)
        val (dx, dy) = if (len < 1f) 0f to 1f else parent.x / len to parent.y / len
        val turn = (siblings % 6 - 2.5f) * 0.35f
        val ax = dx * cos(turn) - dy * sin(turn); val ay = dx * sin(turn) + dy * cos(turn)
        val d = 130f + 40f * (siblings / 6)
        return parent.x + ax * d to parent.y + ay * d
    }

    /** A name: trimmed, one line, at most 40 characters; null when empty. */
    fun clean(name: String?): String? = name?.replace(Regex("\\s+"), " ")?.trim()?.take(40)?.takeIf { it.isNotEmpty() }
}
