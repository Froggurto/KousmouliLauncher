package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How many hexagons run along each side of the big hexagon. */
const val FIELD_SIDE = 10

/** One hexagon's place in the grid: [r] counts rows from the middle, [q] slants along them. */
data class Cell(val q: Int, val r: Int) {
    val inside get() = maxOf(abs(q), abs(r), abs(q + r)) < FIELD_SIDE

    /** The next hexagon across the side between corner [side] and the one after it. */
    fun neighbor(side: Int) = when (side) {
        0 -> Cell(q + 1, r - 1)
        1 -> Cell(q + 1, r)
        2 -> Cell(q, r + 1)
        3 -> Cell(q - 1, r + 1)
        4 -> Cell(q - 1, r)
        else -> Cell(q, r - 1)
    }

    /** Its center, in units of the hexagon's radius. */
    val center get() = Offset(sqrt(3f) * (q + r / 2f), 1.5f * r)

    companion object {
        val all: List<Cell> = buildList {
            for (r in -FIELD_SIDE + 1 until FIELD_SIDE) for (q in -FIELD_SIDE + 1 until FIELD_SIDE) Cell(q, r).let { if (it.inside) add(it) }
        }

        /** The hexagon under a point given in units of the radius, or null outside the big hexagon. */
        fun at(p: Offset): Cell? {
            val r = p.y / 1.5f
            val q = p.x / sqrt(3f) - r / 2
            var rq = q.roundToInt()
            var rr = r.roundToInt()
            val rs = (-q - r).roundToInt()
            val dq = abs(rq - q)
            val dr = abs(rr - r)
            val ds = abs(rs + q + r)
            if (dq > dr && dq > ds) rq = -rr - rs else if (dr > ds) rr = -rq - rs
            return Cell(rq, rr).takeIf { it.inside }
        }
    }
}

/** A hexagon's six corners at radius 1, clockwise from the top. */
val corners: List<Offset> = List(6) { val a = (it * PI / 3).toFloat(); Offset(sin(a), -cos(a)) }

/** Which of a hexagon's six triangles a point lies in, measured from the hexagon's center. */
fun triangleAt(p: Offset): Int {
    val turn = atan2(p.x, -p.y) / (PI / 3).toFloat()
    return (((turn % 6) + 6) % 6).toInt().coerceAtMost(5)
}

sealed interface FieldItem {
    data class Holds(val tile: Tile) : FieldItem
    /** Broken into six triangles, each with a color, or 0 for unpainted. */
    data class Broken(val colors: List<Int> = List(6) { 0 }) : FieldItem
    /**
     * A widget [width] hexagons wide, kept at the left end of its middle row. A [tall] one also has
     * a shorter row above and below. [data] holds whatever its kind needs.
     */
    data class Widget(
        val kind: WidgetKind, val width: Int = kind.width, val tall: Boolean = kind.rows != Rows.Bar && kind.startsTall,
        val color: Int = SLATE, val data: Map<String, String> = emptyMap(),
    ) : FieldItem {
        fun cells(at: Cell) = footprint(at, width, tall)
    }
}

/** The hexagons a widget covers. */
fun footprint(at: Cell, width: Int, tall: Boolean): List<Cell> = buildList {
    for (i in 0 until width) add(Cell(at.q + i, at.r))
    if (tall) for (i in 0 until width - 1) {
        add(Cell(at.q + 1 + i, at.r - 1))
        add(Cell(at.q + i, at.r + 1))
    }
}

/** Everything on one big hexagon grid. */
data class Field(val items: Map<Cell, FieldItem> = emptyMap()) {
    val tiles: List<Pair<Cell, Tile>> get() = items.mapNotNull { (cell, item) -> (item as? FieldItem.Holds)?.let { cell to it.tile } }
    fun tile(cell: Cell): Tile? = (items[cell] as? FieldItem.Holds)?.tile
    val widgets: List<Pair<Cell, FieldItem.Widget>> get() = items.mapNotNull { (cell, item) -> (item as? FieldItem.Widget)?.let { cell to it } }

    private val covered: Map<Cell, Cell> by lazy { widgets.flatMap { (at, widget) -> widget.cells(at).map { it to at } }.toMap() }

    /** Where the thing covering [cell] is kept: the cell itself, except under a widget. */
    fun owner(cell: Cell): Cell = covered[cell] ?: cell

    private fun with(cell: Cell, item: FieldItem?) = Field(if (item == null) items - cell else items + (cell to item))

    /** Puts a tile down, taking the place of whatever covered that hexagon. */
    fun put(cell: Cell, tile: Tile) = remove(cell).with(cell, FieldItem.Holds(tile))
    fun remove(cell: Cell) = with(owner(cell), null)

    /** Puts a widget where it fits, with its middle as close to [near] as there is room. Null if there is none. */
    fun putWidget(near: Cell, widget: FieldItem.Widget): Field? = Cell.all
        .filter { at -> widget.cells(at).all { it.inside && items[it] == null && it !in covered } }
        // Rounded, so that equally close gaps count as equal and the left one always wins.
        .minWithOrNull(compareBy({ at -> ((at.center + Offset(sqrt(3f) * (widget.width - 1) / 2, 0f) - near.center).getDistanceSquared() * 100).roundToInt() }, { it.q }))
        ?.let { with(it, widget) }

    /** Moves what is at [a] to [b]. Single hexagons trade places; widgets go to the nearest gap. */
    fun swap(a: Cell, b: Cell): Field {
        val from = owner(a)
        val moving = items[from]
        return when {
            moving is FieldItem.Widget -> remove(from).putWidget(b, moving) ?: this
            b in covered -> this
            else -> with(a, items[b]).with(b, moving)
        }
    }

    /** Changes a widget, moving it only as far as a new size needs. Null if the new size doesn't fit. */
    fun changeWidget(at: Cell, to: FieldItem.Widget): Field? {
        val old = items[at] as? FieldItem.Widget ?: return null
        if (old.width == to.width && old.tall == to.tall) return with(at, to)
        return remove(at).putWidget(Cell(at.q + old.width / 2, at.r), to)
    }

    /** Breaks an empty hexagon into triangles, or joins them back, losing their paint. Apps are left alone. */
    fun setBroken(cell: Cell, broken: Boolean): Field = if (cell in covered) this else when (items[cell]) {
        null -> if (broken) with(cell, FieldItem.Broken()) else this
        is FieldItem.Broken -> if (broken) this else remove(cell)
        else -> this
    }

    /** Paints one triangle, breaking the hexagon first if needed. Color 0 rubs paint out. */
    fun paint(cell: Cell, triangle: Int, color: Int): Field {
        if (cell in covered) return this
        val old = when (val item = items[cell]) {
            null -> if (color == 0) return this else FieldItem.Broken()
            is FieldItem.Broken -> item
            else -> return this
        }
        if (old.colors[triangle] == color) return this
        return with(cell, FieldItem.Broken(old.colors.mapIndexed { i, c -> if (i == triangle) color else c }))
    }

    fun toJson(): String = JSONArray(items.map { (cell, item) ->
        val json = when (item) {
            is FieldItem.Holds -> item.tile.toJson()
            is FieldItem.Broken -> JSONObject().put("triangles", JSONArray(item.colors))
            is FieldItem.Widget -> JSONObject().put("widget", item.kind.name).put("width", item.width).put("tall", item.tall)
                .put("color", item.color).put("data", JSONObject(item.data))
        }
        json.put("q", cell.q).put("r", cell.r)
    }).toString()

    companion object {
        /** Skips anything unreadable, so one bad entry can't lose the rest. */
        fun fromJson(text: String?): Field {
            val saved = runCatching { JSONArray(text!!) }.getOrNull() ?: return Field()
            return Field((0 until saved.length()).mapNotNull { i ->
                runCatching {
                    val json = saved.getJSONObject(i)
                    val cell = Cell(json.getInt("q"), json.getInt("r"))
                    val triangles = json.optJSONArray("triangles")
                    val item = when {
                        triangles != null -> FieldItem.Broken(List(6, triangles::getInt))
                        json.has("widget") -> {
                            val data = json.getJSONObject("data")
                            FieldItem.Widget(
                                WidgetKind.valueOf(json.getString("widget")), json.getInt("width"), json.getBoolean("tall"), json.getInt("color"),
                                data.keys().asSequence().associateWith(data::getString),
                            )
                        }
                        else -> FieldItem.Holds(Tile.fromJson(json))
                    }
                    (cell to item).takeIf { cell.inside }
                }.getOrNull()
            }.toMap())
        }
    }
}
