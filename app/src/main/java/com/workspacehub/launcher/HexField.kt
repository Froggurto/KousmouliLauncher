package com.workspacehub.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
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

private enum class Tool { Brush, Erase }

/** One line of the grid, in units of the radius. [quiet] lines show only while you are editing. */
private class GridLine(val a: Offset, val b: Offset, val rim: Boolean, val quiet: Boolean)

private val madeLines = HashMap<Int, List<GridLine>>()

private fun gridLines(side: Int): List<GridLine> = madeLines.getOrPut(side) {
    // Neighbor across the side between corner i and corner i + 1.
    val across = listOf(1 to -1, 1 to 0, 0 to 1, -1 to 1, -1 to 0, 0 to -1)
    Cell.all(side).flatMap { cell ->
        (0 until 6).mapNotNull { i ->
            val other = Cell(cell.q + across[i].first, cell.r + across[i].second)
            // Shared sides are drawn once, by the hexagon on their left or top.
            if (other.ring < side && i > 2) return@mapNotNull null
            // A fixed scatter: the same few lines show every time, like a worn pattern.
            val scatter = ((cell.q * 73_856_093) xor (cell.r * 19_349_663) xor (i * 83_492_791)).mod(100)
            GridLine(cell.center + corners[i], cell.center + corners[(i + 1) % 6], other.ring >= side, scatter >= 38)
        }
    }
}

/** The big hexagon of hexagons: drag to move around, pinch to zoom, tap to open, hold to add or change. */
@Composable
fun HexField(
    field: Field,
    view: FieldView,
    apps: List<AppEntry>?,
    icons: Map<String, HexIcon>,
    choosing: Choosing?,
    placing: Placing?,
    painting: Boolean,
    backdrop: Boolean,
    canUndo: Boolean,
    onOpen: (Tile) -> Unit,
    onChoose: (Cell) -> Unit,
    onCancel: () -> Unit,
    onMenu: (Cell) -> Unit,
    onAdd: (Cell) -> Unit,
    onSelect: (Set<Cell>) -> Unit,
    onPlace: () -> Unit,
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
    val fieldWidth = 1.7321f * (2 * field.side - 1)
    val fieldHeight = 1.5f * (2 * field.side - 2) + 2
    val minZoom = minOf(width / fieldWidth, height / fieldHeight) / unit * .94f
    // A small workspace starts out filling the screen's width rather than lost in the middle of it.
    val maxZoom = maxOf(MAX_ZOOM, minZoom)
    LaunchedEffect(field.side, minZoom) { view.zoom = view.zoom.coerceIn(minZoom, maxZoom) }
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var glide by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf<Cell?>(null) }
    /** A bare hexagon being held. The grid brightens while you wait. */
    var holding by remember { mutableStateOf<Cell?>(null) }
    var tool by remember { mutableStateOf(Tool.Brush) }
    var color by remember { mutableIntStateOf(Paints[0].second) }

    val now by rememberUpdatedState(field)
    val waiting by rememberUpdatedState(choosing)
    val area by rememberUpdatedState(placing)
    val brushOn by rememberUpdatedState(painting)
    val open by rememberUpdatedState(onOpen)
    val pick by rememberUpdatedState(onChoose)
    val menu by rememberUpdatedState(onMenu)
    val add by rememberUpdatedState(onAdd)
    val select by rememberUpdatedState(onSelect)
    val useWidget by rememberUpdatedState(onWidget)
    val minute = currentMinute()
    val stroke by rememberUpdatedState(onStroke)
    val strokeEnd by rememberUpdatedState(onStrokeEnd)

    fun plate() = HexPlate(unit * view.zoom / HexPlate.GAP, lean.value, maxOf(width, height) * 2.6f, lean.value / FIELD_LEAN)

    /** A point on screen, in units of the cell radius from the big hexagon's middle. */
    fun toGrid(finger: Offset) = (plate().unproject(finger - middle) - view.pan) / (unit * view.zoom)

    /** Moves the view, keeping some of the big hexagon in the middle of the screen. */
    fun moveTo(pan: Offset) {
        val x = fieldWidth / 2 * unit * view.zoom
        val y = fieldHeight / 2 * unit * view.zoom
        view.pan = Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
    }

    /** Whether there is something here to tap, rather than bare grid or paint. */
    fun solid(cell: Cell?) = cell != null && now.solid(cell)

    fun leanTo(finger: Offset) {
        val raw = (finger - middle) / (minOf(width, height) / 2)
        val far = raw.getDistance()
        scope.launch { lean.animateTo((if (far > 1) raw / far else raw) * FIELD_LEAN, spring(.6f, 200f)) }
    }

    fun use(on: Field, at: Offset): Field = Cell.at(at, on.side)?.let { on.paint(it, if (tool == Tool.Brush) color else null) } ?: on

    Box(
        Modifier.fillMaxSize().testTag("grid").pointerInput(unit, middle) {
            awaitEachGesture {
                val down = awaitFirstDown()
                glide?.cancel()
                val shaping = area
                val drawing = brushOn || shaping != null
                val before = now
                var drawn = before
                var at = toGrid(down.position)
                // The first hexagon touched decides whether this stroke adds to a widget's area or takes away.
                val adding = Cell.at(at, before.side)?.let { it in shaping?.cells.orEmpty() } != true
                var chosen = shaping?.cells.orEmpty()
                fun draw(point: Offset) {
                    if (shaping == null) drawn = use(drawn, point)
                    else Cell.at(point, before.side)?.let { if (!adding) chosen = chosen - it else if (!before.solid(it) || before.owner(it) == shaping.from) chosen = chosen + it }
                }
                fun show() = if (shaping == null) stroke(drawn) else select(chosen)
                var moved = false
                var held = false
                var two = false
                val speed = VelocityTracker()
                val start = Cell.at(at, before.side)
                if (drawing) {
                    draw(at)
                    show()
                } else {
                    if (solid(start) || waiting != null) pressed = start?.let(now::owner) else holding = start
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
                            if (start != null && waiting == null) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (solid(start)) menu(now.owner(start)) else add(start)
                                break
                            }
                            continue
                        }
                        val fingers = event.changes.filter { it.pressed }
                        if (fingers.size > 1) {
                            if (!two && drawing) {
                                // A second finger means moving, so take back what the first one painted.
                                drawn = before
                                chosen = shaping?.cells.orEmpty()
                                show()
                            }
                            two = true
                            pressed = null
                            holding = null
                            val centroid = event.calculateCentroid(useCurrent = false) - middle
                            val old = view.zoom
                            view.zoom = (old * event.calculateZoom()).coerceIn(minZoom, maxZoom)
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
                                        val box = contentBox(item.shape)
                                        useWidget(owner, ((toGrid(down.position).x - owner.center.x - box.left) / box.width).coerceIn(0f, 1f))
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
                            for (i in 1..steps) draw(at + (next - at) * (i / steps.toFloat()))
                            at = next
                            show()
                        } else {
                            speed.addPosition(change.uptimeMillis, change.position)
                            if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                pressed = null
                                holding = null
                            }
                            if (moved) moveTo(view.pan + change.position - change.previousPosition)
                            leanTo(change.position)
                        }
                        change.consume()
                    }
                } finally {
                    pressed = null
                    holding = null
                    if (brushOn && shaping == null && drawing) strokeEnd(before)
                    scope.launch { lean.animateTo(Offset.Zero, spring(.35f, 160f)) }
                }
            }
        }
    )

    val painter = rememberPainter()
    val skin = LocalSkin.current
    val outlines = skin.outlines ?: MaterialTheme.colorScheme.run { Blend(primary.toArgb(), tertiary.toArgb()) }
    val ink = Color(outlines.first)
    val behind = MaterialTheme.colorScheme.surface
    // Everything rises out of the grid when you arrive, and what you touch rises a little more.
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, spring(.6f, 120f)) }
    var lifted by remember { mutableStateOf<Cell?>(null) }
    if (pressed != null) lifted = pressed
    val press = animateFloatAsState(if (pressed != null) 1f else 0f, spring(.5f, 380f), label = "press")
    val editing = choosing != null || painting || placing != null
    val glow = animateFloatAsState(if (holding != null) 1f else 0f, tween(if (holding != null) 450 else 200), label = "glow")
    // Widgets without a color of their own take the theme's, a gradient spreading over the whole grid.
    fun tinted(cell: Cell, widget: FieldItem.Widget) = if (skin.widgets == null || widget.color != SLATE) widget else
        (field.side * 3.6f).let { across -> widget.copy(color = skin.widgets.at(.5f + cell.center.x / across, .5f + cell.center.y / across, androidx.compose.ui.geometry.Size(1f, 1f)).toArgb()) }
    val art = field.widgets.associate { (cell, widget) -> key(cell) { cell to if (widget.data["picture"] != null) null else widgetArt(tinted(cell, widget), minute, unit * 1.3f) } }
    Canvas(Modifier.fillMaxSize()) {
        val plate = plate()
        val scale = unit * view.zoom
        val top = plate.radius * BLOCK_HEIGHT
        fun place(p: Offset) = middle + plate.project(p.x * scale + view.pan.x, p.y * scale + view.pan.y, top)
        fun visible(p: Offset) = p.x > -scale * 2 && p.y > -scale * 2 && p.x < width + scale * 2 && p.y < height + scale * 2

        val quiet = ArrayList<Offset>()
        val rim = ArrayList<Offset>()
        for (line in gridLines(field.side)) {
            if (line.quiet && !line.rim && !editing && glow.value == 0f) continue
            val a = place(line.a)
            if (!visible(a)) continue
            (if (line.rim) rim else quiet).run { add(a); add(place(line.b)) }
        }
        val thin = 1.dp.toPx()
        val bright = if (choosing != null || placing != null) .42f else if (painting) .24f else .11f + .31f * glow.value
        // Lines need more strength to show over a picture than over black.
        val strength = if (backdrop) 4.4f else 2.2f
        // A wider line of the opposite shade under each one, for pictures with both light and dark parts.
        if (backdrop) for (lines in listOf(quiet, rim)) drawPoints(lines, PointMode.Lines, behind.copy(alpha = .22f), 3.dp.toPx(), StrokeCap.Round)
        // The lines shift from one of the wallpaper's colors to the other across the screen.
        val shift = outlines.brush
        drawPoints(quiet, PointMode.Lines, shift, thin, StrokeCap.Round, alpha = (bright * strength).coerceAtMost(1f))
        drawPoints(rim, PointMode.Lines, shift, thin, StrokeCap.Round, alpha = (maxOf(bright * 1.4f, .2f) * strength).coerceAtMost(1f))

        /** A flat hexagon lying on the grid. */
        fun flat(cell: Cell) = Path().apply {
            HexPlate.simpleOutline.forEachIndexed { i, p -> place(cell.center + p * .95f).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
            close()
        }
        for ((cell, item) in field.items) if (item is FieldItem.Painted && visible(place(cell.center))) {
            val shape = flat(cell)
            val top = place(cell.center - Offset(0f, 1f)).y
            val low = place(cell.center + Offset(0f, 1f)).y
            drawPath(shape, Brush.verticalGradient(listOf(lerp(Color(item.color), Color.White, .12f), lerp(Color(item.color), Color.Black, .14f)), top, low))
        }
        holding?.let { drawPath(flat(it), ink.copy(alpha = .3f * glow.value)) }

        pressed?.takeIf { !field.solid(it) }?.let { cell ->
            painter.outline(this, plate, cell.center * scale + view.pan, ink)
        }
        val sunk = (1 - rise.value) * 1.8f
        for ((cell, item) in field.items.entries.sortedBy { plate.depth(it.key.center) }) {
            val at = cell.center * scale + view.pan
            val lift = press.value * (if (cell == lifted) 1f else 0f) - sunk
            if (item is FieldItem.Holds && visible(place(cell.center))) painter.tile(this, plate, at, lift, item.tile, icons, measurer)
            if (item is FieldItem.Widget && item.cells(cell).any { visible(place(it.center)) }) {
                if (cell == placing?.from) continue
                val picture = art[cell] ?: item.data["picture"]?.let { icons["file:$it"] }
                painter.block(this, plate, at, lift, picture?.color ?: Color(item.color), picture, joinedOutline(item.cells(cell), cell), scale)
            }
        }
        for (cell in placing?.cells.orEmpty()) flat(cell).let {
            drawPath(it, Color(0xFF6FB2FF).copy(alpha = .5f))
            drawPath(it, ink, style = Stroke(1.5.dp.toPx()))
        }
    }

    // What the widgets say, laid over their blocks and leaning with them.
    for ((cell, widget) in field.widgets) if (cell != placing?.from) key(cell) {
        val box = contentBox(widget.shape)
        val middleOf = cell.center + box.center
        WidgetContent(
            widget, minute, box.width * 40, box.height * 40,
            Modifier.graphicsLayer {
                val at = plate().project(middleOf.x * unit * view.zoom + view.pan.x, middleOf.y * unit * view.zoom + view.pan.y, unit * view.zoom / HexPlate.GAP * BLOCK_HEIGHT)
                translationX = middle.x + at.x - size.width / 2
                translationY = middle.y + at.y - size.height / 2
                scaleX = view.zoom
                scaleY = view.zoom
                rotationY = lean.value.x * 17
                rotationX = -lean.value.y * 17
            }.requiredSize((box.width * 40).dp, (box.height * 40).dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = widget.kind.title
                    role = Role.Button
                    onClick { if (choosing != null) onChoose(cell) else onWidget(cell, .5f); true }
                    onLongClick("Options") { onMenu(cell); true }
                },
        )
    }

    // Invisible, for screen readers: the drawing itself means nothing to them.
    val named = if (choosing != null) Cell.all(field.side).filter { field.owner(it) == it && field.items[it] !is FieldItem.Widget } else field.tiles.map { it.first }
    for (cell in named) key(cell) {
        val tile = field.tile(cell)
        val box = with(density) { unit.toDp() }
        Box(
            Modifier.offset {
                val p = middle + cell.center * (unit * view.zoom) + view.pan - Offset(unit / 2, unit / 2)
                IntOffset(p.x.roundToInt(), p.y.roundToInt())
            }.size(box).semantics {
                contentDescription = tile?.let { tileName(it, apps) } ?: "Empty hexagon, row ${cell.r + field.side}, place ${cell.q + minOf(field.side, field.side + cell.r)}"
                role = Role.Button
                onClick { if (choosing != null) onChoose(cell) else if (tile != null) onOpen(tile); true }
                if (tile != null) onLongClick("Options") { onMenu(cell); true }
            }
        )
    }
    // Holding a drawn hexagon can't be done with a screen reader, so it gets one button for the nearest bare one.
    if (!editing) Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = TOP_CONTROLS).size(48.dp).semantics {
        contentDescription = "Add something"
        role = Role.Button
        onClick { Cell.all(field.side).filter { !field.solid(it) }.minByOrNull { (it.center * (unit * view.zoom) + view.pan).getDistanceSquared() }?.let(onAdd); true }
    })

    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = TOP_CONTROLS + 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Hint(choosing != null) { ChoosingHint(onCancel) }
        Hint(field.items.isEmpty() && !editing) { Surface(shape = CircleShape, color = if (backdrop) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Black) {
            Text("Hold a hexagon to add something", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }

    RisingBar(Unit.takeIf { painting }, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                for (t in Tool.entries) Chip(tool == t, { tool = t }, { Text(t.name) })
                Spacer(Modifier.weight(1f))
                TextButton(onUndo, enabled = canUndo) { Text("Undo") }
                TextButton(onDonePainting) { Text("Done") }
            }
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) { ColorRow(color) { color = it; tool = Tool.Brush } }
        }
    } }
    RisingBar(placing, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { shown -> Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Drag over the hexagons it should cover")
                    Text("${shown.cells.size} chosen. Start on a chosen one to take away.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onCancel) { Text("Cancel") }
                MainButton(onPlace, enabled = shown.cells.isNotEmpty()) { Text("Done") }
            }
        }
    } }
}

@Composable
fun ColorRow(selected: Int, paints: List<Pair<String, Int>> = Paints, onPick: (Int) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
    for ((name, paint) in paints) Box(
        Modifier.size(48.dp).selectable(selected == paint, role = Role.RadioButton) { onPick(paint) }.semantics { contentDescription = name },
        Alignment.Center,
    ) {
        Box(
            Modifier.size(38.dp).clip(HexShape).then(if (selected == paint) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, HexShape).padding(5.dp) else Modifier.padding(4.dp))
                .clip(HexShape).background(Color(paint))
        )
    }
}
