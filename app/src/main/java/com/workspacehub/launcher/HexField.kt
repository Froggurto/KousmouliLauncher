package com.workspacehub.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How far the grid leans, next to the home tab's full lean. */
private const val FIELD_LEAN = .3f
private const val MAX_ZOOM = 3f

val Paints: List<Pair<String, Int>> = listOf(
    "White" to 0xFFF2F4F6, "Gray" to 0xFF7C8792, "Red" to 0xFFE5574B, "Orange" to 0xFFF08A3C, "Yellow" to 0xFFF2C84B,
    "Green" to 0xFF3DBB6C, "Teal" to 0xFF35B5B0, "Blue" to 0xFF3E8EF0, "Purple" to 0xFF8B5CF0, "Pink" to 0xFFEA6BAE,
).map { it.first to it.second.toInt() }

private enum class Tool { Brush, Erase, Break }

/** One line of the grid, in units of the radius. [quiet] lines show only while you are editing. */
private class GridLine(val a: Offset, val b: Offset, val rim: Boolean, val quiet: Boolean)

private val gridLines: List<GridLine> by lazy {
    // Neighbor across the side between corner i and corner i + 1.
    val across = listOf(1 to -1, 1 to 0, 0 to 1, -1 to 1, -1 to 0, 0 to -1)
    Cell.all.flatMap { cell ->
        (0 until 6).mapNotNull { i ->
            val other = Cell(cell.q + across[i].first, cell.r + across[i].second)
            // Shared sides are drawn once, by the hexagon on their left or top.
            if (other.inside && i > 2) return@mapNotNull null
            // A fixed scatter: the same few lines show every time, like a worn pattern.
            val scatter = ((cell.q * 73_856_093) xor (cell.r * 19_349_663) xor (i * 83_492_791)).mod(100)
            GridLine(cell.center + corners[i], cell.center + corners[(i + 1) % 6], !other.inside, scatter >= 38)
        }
    }
}

/** The big hexagon of hexagons: drag to move around, pinch to zoom, tap to open. */
@Composable
fun HexField(
    field: Field,
    view: FieldView,
    apps: List<AppEntry>?,
    icons: Map<String, HexIcon>,
    choosing: Choosing?,
    painting: Boolean,
    canUndo: Boolean,
    onOpen: (Tile) -> Unit,
    onChoose: (Cell) -> Unit,
    onCancel: () -> Unit,
    onMenu: (Cell) -> Unit,
    onWidget: (Cell, across: Float) -> Unit,
    onStroke: (Field) -> Unit,
    onStrokeEnd: (before: Field) -> Unit,
    onUndo: () -> Unit,
    onDonePainting: () -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier.clipToBounds()) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val middle = Offset(width / 2, height / 2)
    /** A grid cell's radius at normal zoom. Blocks are a little smaller, to leave a gap. */
    val unit = with(density) { 40.dp.toPx() }
    val fieldWidth = 1.7321f * (2 * FIELD_SIDE - 1)
    val fieldHeight = 1.5f * (2 * FIELD_SIDE - 2) + 2
    val minZoom = minOf(width / fieldWidth, height / fieldHeight) / unit * .94f
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var glide by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf<Cell?>(null) }
    var tool by remember { mutableStateOf(Tool.Brush) }
    var color by remember { mutableIntStateOf(Paints[0].second) }

    val now by rememberUpdatedState(field)
    val waiting by rememberUpdatedState(choosing)
    val brushOn by rememberUpdatedState(painting)
    val open by rememberUpdatedState(onOpen)
    val pick by rememberUpdatedState(onChoose)
    val menu by rememberUpdatedState(onMenu)
    val useWidget by rememberUpdatedState(onWidget)
    val minute = currentMinute()
    val stroke by rememberUpdatedState(onStroke)
    val strokeEnd by rememberUpdatedState(onStrokeEnd)

    fun plate() = HexPlate(unit * view.zoom / HexPlate.GAP, lean.value, maxOf(width, height) * 2.6f)

    /** A point on screen, in units of the cell radius from the big hexagon's middle. */
    fun toGrid(finger: Offset) = (plate().unproject(finger - middle) - view.pan) / (unit * view.zoom)

    /** Moves the view, keeping some of the big hexagon in the middle of the screen. */
    fun moveTo(pan: Offset) {
        val x = fieldWidth / 2 * unit * view.zoom
        val y = fieldHeight / 2 * unit * view.zoom
        view.pan = Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
    }

    /** Whether there is something here to tap, rather than bare grid or paint. */
    fun solid(cell: Cell?) = cell != null && now.items[now.owner(cell)].let { it is FieldItem.Holds || it is FieldItem.Widget }

    fun leanTo(finger: Offset) {
        val raw = (finger - middle) / (minOf(width, height) / 2)
        val far = raw.getDistance()
        scope.launch { lean.animateTo((if (far > 1) raw / far else raw) * FIELD_LEAN, spring(.6f, 200f)) }
    }

    fun use(on: Field, at: Offset, breaking: Boolean): Field {
        val cell = Cell.at(at) ?: return on
        return when (tool) {
            Tool.Brush -> on.paint(cell, triangleAt(at - cell.center), color)
            Tool.Erase -> on.paint(cell, triangleAt(at - cell.center), 0)
            Tool.Break -> on.setBroken(cell, breaking)
        }
    }

    Box(
        Modifier.fillMaxSize().testTag("grid").pointerInput(unit, middle) {
            awaitEachGesture {
                val down = awaitFirstDown()
                glide?.cancel()
                val drawing = brushOn
                val before = now
                var drawn = before
                var at = toGrid(down.position)
                // The first hexagon touched decides whether this stroke breaks hexagons or joins them.
                val breaking = Cell.at(at)?.let { before.items[it] } == null
                var moved = false
                var held = false
                var two = false
                val speed = VelocityTracker()
                val start = Cell.at(at)
                if (drawing) {
                    drawn = use(drawn, at, breaking)
                    stroke(drawn)
                } else {
                    if (solid(start) || waiting != null) pressed = start?.let(now::owner)
                    leanTo(down.position)
                }
                try {
                    while (true) {
                        val event = try {
                            if (drawing || moved || held || two) awaitPointerEvent()
                            else {
                                val waited = currentEvent.changes[0].uptimeMillis - down.uptimeMillis
                                withTimeout(maxOf(1L, viewConfiguration.longPressTimeoutMillis - waited)) { awaitPointerEvent() }
                            }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            held = true
                            if (start != null && solid(start) && waiting == null) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                menu(now.owner(start))
                                break
                            }
                            continue
                        }
                        val fingers = event.changes.filter { it.pressed }
                        if (fingers.size > 1) {
                            if (!two && drawing) {
                                // A second finger means moving, so take back what the first one painted.
                                drawn = before
                                stroke(before)
                            }
                            two = true
                            pressed = null
                            val centroid = event.calculateCentroid(useCurrent = false) - middle
                            val old = view.zoom
                            view.zoom = (old * event.calculateZoom()).coerceIn(minZoom, MAX_ZOOM)
                            moveTo(centroid + (view.pan - centroid) * (view.zoom / old) + event.calculatePan())
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        val change = event.changes.find { it.id == down.id }
                        if (fingers.isEmpty()) {
                            val quick = !moved && !two && !drawing
                            if (quick && start != null) {
                                val owner = now.owner(start)
                                if (waiting != null) pick(start) else when (val item = now.items[owner]) {
                                    is FieldItem.Holds -> if (!held) open(item.tile)
                                    is FieldItem.Widget -> if (!held) {
                                        val left = owner.center.x - .87f
                                        useWidget(owner, ((toGrid(down.position).x - left) / (1.7321f * item.width)).coerceIn(0f, 1f))
                                    }
                                    else -> Unit
                                }
                            }
                            if (moved && !two && !drawing) {
                                val velocity = speed.calculateVelocity()
                                glide = scope.launch {
                                    AnimationState(Offset.VectorConverter, view.pan, Offset(velocity.x, velocity.y))
                                        .animateDecay(exponentialDecay(1.6f)) { moveTo(value) }
                                }
                            }
                            break
                        }
                        // After a pinch, the finger left behind does nothing until it lifts.
                        if (two || change == null) continue
                        if (drawing) {
                            val next = toGrid(change.position)
                            // Fill in between, so a fast stroke leaves no gaps.
                            val steps = ((next - at).getDistance() / .2f).toInt() + 1
                            for (i in 1..steps) drawn = use(drawn, at + (next - at) * (i / steps.toFloat()), breaking)
                            at = next
                            stroke(drawn)
                        } else {
                            speed.addPosition(change.uptimeMillis, change.position)
                            if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                pressed = null
                            }
                            if (moved) moveTo(view.pan + change.position - change.previousPosition)
                            leanTo(change.position)
                        }
                        change.consume()
                    }
                } finally {
                    pressed = null
                    if (drawing) strokeEnd(before)
                    scope.launch { lean.animateTo(Offset.Zero, spring(.35f, 160f)) }
                }
            }
        }
    )

    val painter = remember { HexPainter() }
    val editing = choosing != null || painting
    Canvas(Modifier.fillMaxSize()) {
        val plate = plate()
        val scale = unit * view.zoom
        val top = plate.radius * BLOCK_HEIGHT
        fun place(p: Offset) = middle + plate.project(p.x * scale + view.pan.x, p.y * scale + view.pan.y, top)
        fun visible(p: Offset) = p.x > -scale * 2 && p.y > -scale * 2 && p.x < width + scale * 2 && p.y < height + scale * 2

        val quiet = ArrayList<Offset>()
        val rim = ArrayList<Offset>()
        for (line in gridLines) {
            if (line.quiet && !line.rim && !editing) continue
            val a = place(line.a)
            if (!visible(a)) continue
            (if (line.rim) rim else quiet).run { add(a); add(place(line.b)) }
        }
        val thin = 1.dp.toPx()
        drawPoints(quiet, PointMode.Lines, Color.White.copy(alpha = if (choosing != null) .42f else if (painting) .24f else .11f), thin, StrokeCap.Round)
        drawPoints(rim, PointMode.Lines, Color.White.copy(alpha = if (choosing != null) .6f else .2f), thin, StrokeCap.Round)

        val paths = HashMap<Int, Path>()
        val seams = ArrayList<Offset>()
        for ((cell, item) in field.items) {
            if (item !is FieldItem.Broken || !visible(place(cell.center))) continue
            for (i in 0 until 6) {
                val points = listOf(cell.center, cell.center + corners[i], cell.center + corners[(i + 1) % 6])
                val paint = item.colors[i]
                if (paint == 0) {
                    for (k in 0..2) { seams.add(place(points[k])); seams.add(place(points[(k + 1) % 3])) }
                } else {
                    // Pulled in slightly, so neighboring triangles read as separate facets.
                    val mid = (points[0] + points[1] + points[2]) / 3f
                    val (a, b, c) = points.map { place(mid + (it - mid) * .95f) }
                    paths.getOrPut(paint) { Path() }.apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); close() }
                }
            }
        }
        drawPoints(seams, PointMode.Lines, Color.White.copy(alpha = if (painting) .38f else .1f), thin, StrokeCap.Round)
        for ((paint, path) in paths) drawPath(path, Color(paint))

        pressed?.takeIf { field.items[it] !is FieldItem.Holds && field.items[it] !is FieldItem.Widget }?.let { cell ->
            painter.outline(this, plate, cell.center * scale + view.pan, Color.White)
        }
        for ((cell, item) in field.items.entries.sortedBy { it.key.r }) {
            val at = cell.center * scale + view.pan
            val lift = if (pressed == cell) 1f else 0f
            if (item is FieldItem.Holds && visible(place(cell.center))) painter.tile(this, plate, at, lift, item.tile, icons, measurer)
            if (item is FieldItem.Widget && item.cells(cell).any { visible(place(it.center)) }) {
                val photo = item.data["picture"]?.let { icons["file:$it"] }
                painter.block(this, plate, at, lift, photo?.color ?: Color(item.color), photo, joinedOutline(item.cells(cell), cell), scale)
            }
        }
    }

    // What the widgets say, laid over their blocks and leaning with them.
    for ((cell, widget) in field.widgets) key(cell) {
        val middleOf = cell.center + Offset(1.7321f * (widget.width - 1) / 2, 0f)
        // The largest box that stays clear of the slanted ends.
        val wide = if (widget.tall) 1.7321f * (widget.width - 1) + .1f else 1.7321f * widget.width - .55f
        WidgetContent(
            widget, minute,
            Modifier.graphicsLayer {
                val at = plate().project(middleOf.x * unit * view.zoom + view.pan.x, middleOf.y * unit * view.zoom + view.pan.y, unit * view.zoom * BLOCK_HEIGHT)
                translationX = middle.x + at.x - size.width / 2
                translationY = middle.y + at.y - size.height / 2
                scaleX = view.zoom
                scaleY = view.zoom
                rotationY = lean.value.x * 17
                rotationX = -lean.value.y * 17
            }.requiredSize(with(density) { (wide * unit).toDp() }, with(density) { ((if (widget.tall) 3.9f else 1.2f) * unit).toDp() })
                .semantics(mergeDescendants = true) {
                    contentDescription = widget.kind.title
                    role = Role.Button
                    onClick { if (choosing != null) onChoose(cell) else onWidget(cell, .5f); true }
                    onLongClick("Options") { onMenu(cell); true }
                },
        )
    }

    // Invisible, for screen readers: the drawing itself means nothing to them.
    val named = if (choosing != null) Cell.all.filter { field.owner(it) == it && field.items[it] !is FieldItem.Widget } else field.tiles.map { it.first }
    for (cell in named) key(cell) {
        val tile = field.tile(cell)
        val box = with(density) { unit.toDp() }
        Box(
            Modifier.offset {
                val p = middle + cell.center * (unit * view.zoom) + view.pan - Offset(unit / 2, unit / 2)
                IntOffset(p.x.roundToInt(), p.y.roundToInt())
            }.size(box).semantics {
                contentDescription = tile?.let { tileName(it, apps) } ?: "Empty hexagon, row ${cell.r + FIELD_SIDE}, place ${cell.q + minOf(FIELD_SIDE, FIELD_SIDE + cell.r)}"
                role = Role.Button
                onClick { if (choosing != null) onChoose(cell) else if (tile != null) onOpen(tile); true }
                if (tile != null) onLongClick("Options") { onMenu(cell); true }
            }
        )
    }

    Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (choosing != null) ChoosingHint(choosing, onCancel)
        else if (field.items.isEmpty() && !painting) Surface(shape = CircleShape, color = Color.Black) {
            Text("Tap + to add something here", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (painting) Surface(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                for (t in Tool.entries) FilterChip(tool == t, { tool = t }, { Text(t.name) })
                Spacer(Modifier.weight(1f))
                TextButton(onUndo, enabled = canUndo) { Text("Undo") }
                TextButton(onDonePainting) { Text("Done") }
            }
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) { ColorRow(color) { color = it; tool = Tool.Brush } }
        }
    }
}

@Composable
fun ColorRow(selected: Int, paints: List<Pair<String, Int>> = Paints, onPick: (Int) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
    for ((name, paint) in paints) Box(
        Modifier.size(48.dp).selectable(selected == paint, role = Role.RadioButton) { onPick(paint) }.semantics { contentDescription = name },
        Alignment.Center,
    ) {
        Box(
            Modifier.size(38.dp).clip(HexShape).then(if (selected == paint) Modifier.border(2.dp, Color.White, HexShape).padding(5.dp) else Modifier.padding(4.dp))
                .clip(HexShape).background(Color(paint))
        )
    }
}
