package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** How many hexagons run along each side of the big hexagon, unless a workspace has its own size. */
const val FIELD_SIDE = 10
val FIELD_SIDES = 2..16

/** One hexagon's place in the grid: [r] counts rows from the middle, [q] slants along them. */
data class Cell(val q: Int, val r: Int) {
    /** How many steps it is from the middle. */
    val ring get() = maxOf(abs(q), abs(r), abs(q + r))

    operator fun plus(other: Cell) = Cell(q + other.q, r + other.r)
    operator fun minus(other: Cell) = Cell(q - other.q, r - other.r)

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
        private val made = HashMap<Int, List<Cell>>()

        /** Every place in a big hexagon with [side] along each side. */
        fun all(side: Int = FIELD_SIDE): List<Cell> = made.getOrPut(side) {
            buildList { for (r in -side + 1 until side) for (q in -side + 1 until side) Cell(q, r).let { if (it.ring < side) add(it) } }
        }

        /** The hexagon under a point given in units of the radius, or null outside the big hexagon. */
        fun at(p: Offset, side: Int = FIELD_SIDE): Cell? = nearest(p).takeIf { it.ring < side }

        fun nearest(p: Offset): Cell {
            val r = p.y / 1.5f
            val q = p.x / sqrt(3f) - r / 2
            var rq = q.roundToInt()
            var rr = r.roundToInt()
            val rs = (-q - r).roundToInt()
            val dq = abs(rq - q)
            val dr = abs(rr - r)
            val ds = abs(rs + q + r)
            if (dq > dr && dq > ds) rq = -rr - rs else if (dr > ds) rr = -rq - rs
            return Cell(rq, rr)
        }
    }
}

/** A hexagon's six corners at radius 1, clockwise from the top. */
val corners: List<Offset> = List(6) { val a = (it * PI / 3).toFloat(); Offset(sin(a), -cos(a)) }

/** The hexagons of a plain bar [width] wide, or with [tall] a shorter row above and below it too. */
fun footprint(width: Int, tall: Boolean): List<Cell> = buildList {
    for (i in 0 until width) add(Cell(i, 0))
    if (tall) for (i in 0 until width - 1) {
        add(Cell(1 + i, -1))
        add(Cell(i, 1))
    }
}

/** Whether every hexagon touches the rest. */
fun joined(cells: Set<Cell>): Boolean {
    val reached = hashSetOf(cells.firstOrNull() ?: return false)
    val queue = ArrayDeque(reached)
    while (queue.isNotEmpty()) queue.removeFirst().let { cell -> for (side in 0 until 6) cell.neighbor(side).let { if (it in cells && reached.add(it)) queue += it } }
    return reached.size == cells.size
}

/** Hexagons closed in by [cells] on all sides. */
fun holes(cells: Set<Cell>, side: Int): Set<Cell> {
    val outside = Cell.all(side).filter { it.ring == side - 1 && it !in cells }.toHashSet()
    val queue = ArrayDeque(outside)
    while (queue.isNotEmpty()) queue.removeFirst().let { cell -> for (way in 0 until 6) cell.neighbor(way).let { if (it.ring < side && it !in cells && outside.add(it)) queue += it } }
    return Cell.all(side).filter { it !in cells && it !in outside }.toSet()
}

sealed interface FieldItem {
    data class Holds(val tile: Tile) : FieldItem
    data class Painted(val color: Blend) : FieldItem
    /** A widget covering [shape], given from the hexagon it is kept at. Without a [color] it has its own. [data] holds whatever its kind needs. */
    data class Widget(
        val kind: WidgetKind, val shape: List<Cell> = kind.shape, val color: Blend? = null, val data: Map<String, String> = emptyMap(),
    ) : FieldItem {
        fun cells(at: Cell) = shape.map { at + it }
        /** Whether it is only its color, without a picture drawn in it. */
        val plain get() = data["plain"] == "true"
        /** With the color that [all] widgets have, if it has none itself. A gradient spreads over the whole grid, which is [across] wide. */
        fun tinted(all: Blend?, center: Offset, across: Float) =
            if (all == null || color != null) this else copy(color = Blend(all.at(.5f + center.x / across, .5f + center.y / across, androidx.compose.ui.geometry.Size(1f, 1f))))
    }
}

/** Everything on one big hexagon grid with [side] hexagons along each side. */
data class Field(val items: Map<Cell, FieldItem> = emptyMap(), val side: Int = FIELD_SIDE) {
    /** The smallest size that still holds everything on it. */
    val smallest: Int get() = maxOf(FIELD_SIDES.first, 1 + ((items.keys + covered.keys).maxOfOrNull { it.ring } ?: 0))

    fun resized(to: Int) = copy(side = to.coerceIn(smallest, FIELD_SIDES.last))

    val tiles: List<Pair<Cell, Tile>> get() = items.mapNotNull { (cell, item) -> (item as? FieldItem.Holds)?.let { cell to it.tile } }
    fun tile(cell: Cell): Tile? = (items[cell] as? FieldItem.Holds)?.tile
    val widgets: List<Pair<Cell, FieldItem.Widget>> get() = items.mapNotNull { (cell, item) -> (item as? FieldItem.Widget)?.let { cell to it } }

    private val covered: Map<Cell, Cell> by lazy { widgets.flatMap { (at, widget) -> widget.cells(at).map { it to at } }.toMap() }

    /** Where the thing covering [cell] is kept: the cell itself, except under a widget. */
    fun owner(cell: Cell): Cell = covered[cell] ?: cell

    /** Whether there is an app, link or widget here, rather than bare grid or paint. */
    fun solid(cell: Cell) = cell in covered || items[cell] is FieldItem.Holds

    private fun with(cell: Cell, item: FieldItem?) = copy(items = if (item == null) items - cell else items + (cell to item))

    /** Puts a tile down, taking the place of whatever covered that hexagon. */
    fun put(cell: Cell, tile: Tile) = remove(cell).with(cell, FieldItem.Holds(tile))
    fun remove(cell: Cell) = with(owner(cell), null)

    /** Puts a widget over exactly these hexagons, painting included. Null if apps are in the way or they aren't one solid shape. */
    fun placeWidget(cells: Set<Cell>, widget: FieldItem.Widget): Field? {
        val all = cells + holes(cells, side)
        if (!joined(all) || all.any { it.ring >= side || solid(it) }) return null
        val at = all.minWith(compareBy({ it.r }, { it.q }))
        return copy(items = items - all + (at to widget.copy(shape = all.map { it - at })))
    }

    /** The bare spot nearest [near] where [shape] fits, or null if there is none. */
    fun gapFor(shape: List<Cell>, near: Cell): Set<Cell>? {
        val middle = shape.fold(Offset.Zero) { sum, cell -> sum + cell.center } / shape.size.toFloat()
        return Cell.all(side).filter { at -> shape.all { (at + it).let { cell -> cell.ring < side && items[cell] == null && cell !in covered } } }
            // Rounded, so that equally close gaps count as equal and the left one always wins.
            .minWithOrNull(compareBy({ ((it.center + middle - near.center).getDistanceSquared() * 100).roundToInt() }, { it.q }))
            ?.let { at -> shape.map { at + it }.toSet() }
    }

    /** Up to [count] free hexagons in one piece, starting at [from]: the nearest thing when no gap has the right shape. */
    fun roomAt(from: Cell, count: Int): Set<Cell> {
        val found = linkedSetOf<Cell>()
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty() && found.size < count) {
            val cell = queue.removeFirst()
            if (cell.ring < side && !solid(cell) && found.add(cell)) queue += (0 until 6).map(cell::neighbor)
        }
        return found
    }

    /** Moves what is at [a] to [b]. Single hexagons trade places; widgets go to the nearest gap. */
    fun swap(a: Cell, b: Cell): Field {
        val from = owner(a)
        val moving = items[from]
        return when {
            moving is FieldItem.Widget -> remove(from).run { gapFor(moving.shape, b)?.let { placeWidget(it, moving) } } ?: this
            b in covered -> this
            else -> with(a, items[b]).with(b, moving)
        }
    }

    /** Changes what a widget shows, not its shape. */
    fun updateWidget(at: Cell, to: FieldItem.Widget): Field = if (items[at] is FieldItem.Widget) with(at, to) else this

    /** Paints a bare hexagon. Null rubs paint out. Apps and widgets are left alone. */
    fun paint(cell: Cell, color: Blend?): Field =
        if (solid(cell) || (items[cell] as? FieldItem.Painted)?.color == color) this else with(cell, color?.let(FieldItem::Painted))

    fun toJson(): String = JSONArray(items.map { (cell, item) ->
        val json = when (item) {
            is FieldItem.Holds -> item.tile.toJson()
            is FieldItem.Painted -> JSONObject().put("paint", item.color.toJson())
            is FieldItem.Widget -> JSONObject().put("widget", item.kind.name).put("shape", JSONArray(item.shape.flatMap { listOf(it.q, it.r) }))
                .put("color", item.color?.toJson() ?: SLATE).put("data", JSONObject(item.data))
        }
        json.put("q", cell.q).put("r", cell.r)
    }).apply { if (side != FIELD_SIDE) put(JSONObject().put("side", side)) }.toString()

    companion object {
        /** Whether a grid was saved by a version that painted triangles, which [fromJson] turns into whole hexagons. */
        fun hasTriangles(text: String?) = text != null && "\"triangles\"" in text

        /** Skips anything unreadable, so one bad entry can't lose the rest. */
        fun fromJson(text: String?): Field {
            val saved = runCatching { JSONArray(text!!) }.getOrNull() ?: return Field()
            val side = (0 until saved.length()).firstNotNullOfOrNull { saved.optJSONObject(it)?.optInt("side")?.takeIf { side -> side in FIELD_SIDES } } ?: FIELD_SIDE
            return Field((0 until saved.length()).mapNotNull { i ->
                runCatching {
                    val json = saved.getJSONObject(i)
                    val cell = Cell(json.getInt("q"), json.getInt("r"))
                    val triangles = json.optJSONArray("triangles")
                    val item = when {
                        json.has("paint") -> FieldItem.Painted(Blend.of(json.get("paint"))!!)
                        // Six triangles become one hexagon in the color most of them had.
                        triangles != null -> List(6, triangles::getInt).filter { it != 0 }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.let { FieldItem.Painted(Blend(it.key)) }
                        json.has("widget") -> {
                            val data = json.getJSONObject("data")
                            val shape = json.optJSONArray("shape")?.let { list -> List(list.length() / 2) { Cell(list.getInt(it * 2), list.getInt(it * 2 + 1)) } }
                                ?: footprint(json.getInt("width"), json.getBoolean("tall")) // Before 0.5.
                            check(shape.all { (cell + it).ring < side } && Cell(0, 0) in shape)
                            FieldItem.Widget(WidgetKind.valueOf(json.getString("widget")), shape, Blend.of(json.opt("color")).takeIf { it != Blend(SLATE) }, data.keys().asSequence().associateWith(data::getString))
                        }
                        else -> FieldItem.Holds(Tile.fromJson(json))
                    }
                    item?.let { cell to it }?.takeIf { cell.ring < side }
                }.getOrNull()
            }.toMap(), side)
        }
    }
}
