package com.workspacehub.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animate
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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

/** Whether an empty hexagon shows only while you are editing. A fixed scatter: the same ones show every time, like a worn pattern. */
private val Cell.quiet get() = ((q * 73_856_093) xor (r * 19_349_663)).mod(100) >= 55

/** The big hexagon of hexagons: drag to move around, pinch to zoom, tap to open, hold to add or change. */
@Composable
fun HexField(
    field: Field,
    own: FieldView,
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
    /** Something was held. The second is where it is in the window. */
    onMenu: (Cell, Rect) -> Unit,
    onAdd: (Cell) -> Unit,
    onSelect: (Set<Cell>) -> Unit,
    onPlace: () -> Unit,
    onWidget: (Cell, across: Float) -> Unit,
    onStroke: (Field) -> Unit,
    onStrokeEnd: (before: Field) -> Unit,
    onUndo: () -> Unit,
    onDonePainting: () -> Unit,
    modifier: Modifier = Modifier,
    /** The held thing is being dragged, so its menu should go. */
    onDrag: () -> Unit = {},
    onMove: (from: Cell, to: Cell, into: Boolean) -> Unit = { _, _, _ -> },
    /** How round the hexagons are here, or null for the same as everywhere. */
    corner: Float? = null,
    /** Whether it stays in the middle and works like the home tab, with the same swipes, rather than being dragged around. */
    centered: Boolean = false,
    onGesture: (Gesture) -> Unit = {},
    slides: Boolean = true,
    snaps: Boolean = false,
    /** How little it takes to swipe, as in [Look.swipe]. */
    ease: Float = 1f,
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
    // What is centered is as large as everything in it allows, with a ring to spare while you change something.
    val needed = maxOf(field.smallest + if (choosing != null || painting || placing != null) 1 else 0, 1 + (placing?.cells?.maxOfOrNull { it.ring } ?: 0)).coerceAtMost(field.side)
    val fit = minOf(width / (1.7321f * (2 * needed - 1)) * .9f, height / (1.5f * (2 * needed - 2) + 2) * .78f, width / 6.3f * 1.09f, with(density) { 84.dp.toPx() }) * Feel.now.size / unit
    val still = remember { FieldView().apply { zoom = fit } }
    val view = if (centered) still else own
    LaunchedEffect(fit) { animate(still.zoom, fit, animationSpec = spring(.85f, 200f)) { zoom, _ -> still.zoom = zoom } }
    val tilt = if (centered) .75f else FIELD_LEAN
    if (!centered) LaunchedEffect(field.side, minZoom) { view.zoom = view.zoom.coerceIn(minZoom, maxZoom) }
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var glide by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf<Cell?>(null) }
    /** A bare hexagon being held. The grid brightens while you wait. */
    var holding by remember { mutableStateOf<Cell?>(null) }
    var tool by remember { mutableStateOf(Tool.Brush) }
    var color by remember { mutableStateOf(Blend(Paints[0].second)) }

    val now by rememberUpdatedState(field)
    val waiting by rememberUpdatedState(choosing)
    val area by rememberUpdatedState(placing)
    val brushOn by rememberUpdatedState(painting)
    val open by rememberUpdatedState(onOpen)
    val pick by rememberUpdatedState(onChoose)
    val menu by rememberUpdatedState(onMenu)
    val add by rememberUpdatedState(onAdd)
    val startDrag by rememberUpdatedState(onDrag)
    val move by rememberUpdatedState(onMove)
    var carried by remember { mutableStateOf<Carried?>(null) }
    val into = rememberInto(carried?.takeIf { it.widget == null && it.tile !is Tile.Folder }?.over?.takeIf { it != carried?.from && field.tile(it) != null })
    val inside by rememberUpdatedState(into)
    var origin by remember { mutableStateOf(Offset.Zero) }
    val select by rememberUpdatedState(onSelect)
    val useWidget by rememberUpdatedState(onWidget)
    val hosted = LocalPhoneWidgets.current
    val minute = currentMinute()
    val stroke by rememberUpdatedState(onStroke)
    val strokeEnd by rememberUpdatedState(onStrokeEnd)

    fun plate() = HexPlate(unit * view.zoom / HexPlate.GAP, lean.value, maxOf(width, height) * 2.6f, lean.value / tilt)

    /** A point on screen, in units of the cell radius from the big hexagon's middle. */
    fun toGrid(finger: Offset) = (plate().unproject(finger - middle) - view.pan) / (unit * view.zoom)

    /** Moves the view, keeping some of the big hexagon in the middle of the screen. */
    fun moveTo(pan: Offset) {
        val x = fieldWidth / 2 * unit * view.zoom
        val y = fieldHeight / 2 * unit * view.zoom
        view.pan = Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
    }

    val centering = remember(view) { Centering(scope, { view.pan }, { scope.launch { lean.animateTo(Offset.Zero, spring(.7f, 200f)) } }) { if (view === still) view.pan = it else moveTo(it) } }
    val opens by rememberUpdatedState(slides)
    val centers by rememberUpdatedState(snaps)
    val light by rememberUpdatedState(ease)
    val gesture by rememberUpdatedState(onGesture)
    val tapped = remember { longArrayOf(0) }
    fun appAt(finger: Offset, pan: Offset) = Cell.at((plate().unproject(centering.at(finger) - middle) - pan) / (unit * view.zoom), now.side)?.takeIf { now.items[it] is FieldItem.Holds }

    /** The room hexagons take in the window. */
    fun boxOf(cells: List<Cell>) = boxAround(cells.map { c -> origin + middle + plate().let { it.project(c.center.x * unit * view.zoom + view.pan.x, c.center.y * unit * view.zoom + view.pan.y, it.radius * BLOCK_HEIGHT) } }, unit * view.zoom)
    fun boxAt(cell: Cell) = boxOf((now.items[cell] as? FieldItem.Widget)?.cells(cell) ?: listOf(cell))

    // Near the edge of the screen, what you drag takes the view along.
    fun push(finger: Offset): Offset {
        val edge = with(density) { 56.dp.toPx() }
        fun push(at: Float, most: Float) = if (at < edge) (edge - at) / edge else if (at > most - edge) (most - edge - at) / edge else 0f
        return Offset(push(finger.x, width), push(finger.y, height)) * with(density) { 9.dp.toPx() }
    }
    val pushing by remember(width, height, centered) { derivedStateOf { !centered && carried?.let { push(it.finger) != Offset.Zero } == true } }
    LaunchedEffect(pushing) {
        while (pushing) withFrameNanos {
            val held = carried ?: return@withFrameNanos
            moveTo(view.pan + push(held.finger))
            carried = held.copy(over = Cell.at(toGrid(held.at), now.side))
        }
    }

    /** Whether there is something here to tap, rather than bare grid or paint. */
    fun solid(cell: Cell?) = cell != null && now.solid(cell)

    fun leanTo(finger: Offset) {
        val raw = (finger - middle) / (minOf(width, height) / 2)
        val far = raw.getDistance()
        scope.launch { lean.animateTo((if (far > 1) raw / far else raw) * tilt * Feel.now.lean, spring(.6f, 200f)) }
    }

    fun use(on: Field, at: Offset): Field = Cell.at(at, on.side)?.let { on.paint(it, if (tool == Tool.Brush) color else null) } ?: on

    val painter = rememberPainter(corner)
    val round = corner ?: Feel.now.corner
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
    fun tinted(cell: Cell, widget: FieldItem.Widget) = widget.tinted(skin.widgets, cell.center, field.side * 3.6f)
    val art = field.widgets.associate { (cell, widget) -> key(cell) { cell to if (widget.data["picture"] != null || widget.kind == WidgetKind.Phone) null else widgetArt(tinted(cell, widget), minute, unit * 1.3f) } }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val plate = plate()
        val scale = unit * view.zoom
        val top = plate.radius * BLOCK_HEIGHT
        fun place(p: Offset) = middle + plate.project(p.x * scale + view.pan.x, p.y * scale + view.pan.y, top)
        fun visible(p: Offset) = p.x > -scale * 2 && p.y > -scale * 2 && p.x < width + scale * 2 && p.y < height + scale * 2

        val quiet = ArrayList<Offset>()
        val rim = ArrayList<Offset>()
        // Each hexagon has an outline of its own, in the shape chosen in Settings.
        val around = painter.simpleOutline
        for (cell in Cell.all(field.side)) {
            val edge = cell.ring == field.side - 1
            if (cell.quiet && !edge && !editing && glow.value == 0f || !visible(place(cell.center)) || field.solid(cell)) continue
            val points = around.map { place(cell.center + it * (1.01f / HexPlate.GAP)) }
            (if (edge) rim else quiet).let { lines -> for (i in points.indices) { lines.add(points[i]); lines.add(points[(i + 1) % points.size]) } }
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
            around.forEachIndexed { i, p -> place(cell.center + p * .95f).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
            close()
        }
        for ((cell, item) in field.items) if (item is FieldItem.Painted && visible(place(cell.center))) {
            val shape = flat(cell)
            val top = place(cell.center - Offset(0f, 1f)).y
            val low = place(cell.center + Offset(0f, 1f)).y
            if (item.color.isClear || item.color.second != null) place(cell.center).let { at -> painter.flat(this, shape, item.color, Offset(at.x - (low - top) * .43f, top), Offset(at.x + (low - top) * .43f, low)) }
            else drawPath(shape, Brush.verticalGradient(listOf(lerp(item.color.middle, Color.White, .12f), lerp(item.color.middle, Color.Black, .14f)), top, low))
        }
        holding?.let { drawPath(flat(it), ink.copy(alpha = .3f * glow.value)) }

        pressed?.takeIf { !field.solid(it) }?.let { cell ->
            painter.outline(this, plate, cell.center * scale + view.pan, ink)
        }
        val sunk = (1 - rise.value) * 1.8f
        for ((cell, item) in field.items.entries.sortedBy { plate.depth(it.key.center) }) {
            if (cell == carried?.from) continue
            val at = cell.center * scale + view.pan
            val lift = press.value * (if (cell == lifted) 1f else 0f) - sunk
            if (item is FieldItem.Holds && visible(place(cell.center))) painter.tile(this, plate, at, lift, item.tile, icons, measurer)
            if (item is FieldItem.Widget && item.cells(cell).any { visible(place(it.center)) }) {
                if (cell == placing?.from) continue
                val picture = art[cell] ?: item.data["picture"]?.let { icons["file:$it"] }
                painter.block(this, plate, at, lift, picture?.color ?: groundOf(item, hosted).middle, picture, joinedOutline(item.cells(cell), cell, round), scale, fill = groundOf(item, hosted))
            }
        }
        carried?.let { held ->
            val at = plate.unproject(held.at - middle)
            held.over?.let { over -> if (over != held.from) for (c in held.widget?.shape ?: listOf(Cell(0, 0))) drawPath(flat(over + c), ink.copy(alpha = if (into) .6f else .32f)) }
            if (held.tile != null) painter.tile(this, plate, at, 1.3f, held.tile, icons, measurer)
            if (held.widget != null) {
                val picture = art[held.from] ?: held.widget.data["picture"]?.let { icons["file:$it"] }
                painter.block(this, plate, at, 1f, picture?.color ?: groundOf(held.widget, hosted).middle, picture, joinedOutline(held.widget.shape, Cell(0, 0), round), scale, fill = groundOf(held.widget, hosted))
            }
        }
        for (cell in placing?.cells.orEmpty()) flat(cell).let {
            drawPath(it, Color(0xFF6FB2FF).copy(alpha = .5f))
            drawPath(it, ink, style = Stroke(1.5.dp.toPx()))
        }
    }

    WidgetLayer(
        field.widgets.filter { it.first != placing?.from && it.first != carried?.from }, minute, { GridView(middle, unit, view.zoom, view.pan, plate()) }, { lean.value }, corner = round,
        onPress = { if (choosing != null) onChoose(it) else onWidget(it, .5f) }, onMenu = { onMenu(it, boxAt(it)) },
    )

    Box(
        Modifier.fillMaxSize().testTag("grid").pointerInput(unit, middle, centered) {
            awaitEachGesture {
                val down = awaitFirstDown()
                glide?.cancel()
                centering.begin(down.position)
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
                // A list in another app's widget scrolls by itself.
                val relay = (now.items[Cell.at(at, before.side)?.let(now::owner)] as? FieldItem.Widget)?.takeIf { !drawing && waiting == null }?.let { relayTo(hosted, now.owner(Cell.at(at, before.side)!!), it, unit, ::toGrid) }
                val list = relay?.scrolls(down.position) == true
                var passing = false
                val speed = VelocityTracker()
                val start = Cell.at(at, before.side)
                val fromApp = start?.let { now.items[it] } is FieldItem.Holds
                val fromWidget = start?.let { now.items[now.owner(it)] } is FieldItem.Widget
                val fromMiddle = start == Cell(0, 0)
                var stay = false
                /** On a centered one, whether this is a swipe rather than sliding over what is there. */
                var swiping = false
                if (drawing) {
                    foldColors()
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
                                if (!solid(start)) { add(start); break }
                                val from = now.owner(start)
                                menu(from, boxAt(from))
                                val grip = (toGrid(down.position) - from.center) * (unit * view.zoom)
                                val item = now.items[from]
                                carry(down, { startDrag(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }) { finger ->
                                    pressed = null
                                    // One hexagon jumps to the finger, and a widget stays where you took hold of it.
                                    val to = if (item is FieldItem.Widget) finger - grip else finger
                                    carried = Carried(from, (item as? FieldItem.Holds)?.tile, item as? FieldItem.Widget, to, Cell.at(toGrid(to), now.side), finger)
                                }?.let { carried?.over?.let { to -> if (to != from) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); move(from, to, inside) } } }
                                break
                            }
                            continue
                        }
                        val fingers = event.changes.filter { it.pressed }
                        // The phone took the finger over, for its own back gesture for example.
                        if (event.changes.all { it.isConsumed }) { if (passing) relay?.cancel(down.position); break }
                        if (fingers.size > 1) {
                            if (passing) { relay?.cancel(down.position); passing = false }
                            if (!two && drawing) {
                                // A second finger means moving, so take back what the first one painted.
                                drawn = before
                                chosen = shaping?.cells.orEmpty()
                                show()
                            }
                            two = true
                            pressed = null
                            holding = null
                            if (centered) { event.changes.forEach { it.consume() }; continue }
                            val centroid = event.calculateCentroid(useCurrent = false) - middle
                            val old = view.zoom
                            view.zoom = (old * event.calculateZoom()).coerceIn(minZoom, maxZoom)
                            moveTo(centroid + (view.pan - centroid) * (view.zoom / old) + event.calculatePan())
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        val change = event.changes.find { it.id == down.id }
                        if (fingers.isEmpty()) {
                            // Counts the time it stayed still before letting go, after which nothing glides on.
                            event.changes.find { it.id == down.id }?.let { speed.addPosition(it.uptimeMillis, it.position) }
                            val quick = !moved && !two && !drawing
                            if (passing) relay?.end(event.changes.find { it.id == down.id }?.position ?: down.position)
                            if (quick && !held && relay != null) relay.tap(down.position)
                            else if (quick && start != null) {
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
                            if (centered && !two && !drawing && !passing && !held) {
                                val went = (event.changes.find { it.id == down.id }?.position ?: down.position) - down.position
                                val app = pressed?.takeIf { moved }
                                val fast = speed.calculateVelocity()
                                val across = kotlin.math.abs(went.x) > kotlin.math.abs(went.y)
                                val way = if (!moved || waiting != null || app != null) null else if (across) (if (went.x < 0) Gesture.Left else Gesture.Right).takeIf { carried(went.x, fast.x, light) }
                                else (if (went.y < 0) Gesture.Up else Gesture.Down).takeIf { carried(went.y, fast.y, light) }
                                if (way != null) gesture(way)
                                else if (app != null) { if (waiting != null) pick(app) else if (opens) now.tile(app)?.let(open) else { stay = true; centering.center(app.center * (unit * view.zoom)) } }
                                else if (!moved && waiting == null && !solid(start)) {
                                    val again = down.uptimeMillis - tapped[0] < viewConfiguration.doubleTapTimeoutMillis
                                    tapped[0] = if (again) 0 else down.uptimeMillis
                                    if (again) gesture(Gesture.Twice)
                                }
                            }
                            if (moved && !two && !drawing && !passing && !centered) {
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
                        if (list && !passing && !moved && (change.position - down.position).let { it.getDistance() > viewConfiguration.touchSlop && Relay.mostlyDown(it) }) {
                            passing = true
                            moved = true
                            pressed = null
                            relay?.begin(down.position)
                        }
                        if (passing) relay?.move(change.position)
                        else if (drawing) {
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
                                val looks = opens || centers
                                swiping = centered && waiting == null && !held && (fromWidget || !looks || !fromMiddle && (!fromApp || change.uptimeMillis - down.uptimeMillis <= REST))
                            }
                            if (moved && centered) {
                                val over = if (swiping || fromWidget && waiting == null) null else appAt(change.position, centering.goal)
                                if (over != pressed) { pressed = over; if (over != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            } else if (moved) moveTo(view.pan + change.position - change.previousPosition)
                            if (moved && centers && !swiping && waiting == null) centering.rest(change.position, viewConfiguration.touchSlop, middle, drags = !centered) {
                                (if (centered) pressed else appAt(change.position, view.pan))?.let { it.center * (unit * view.zoom) }
                            }
                            leanTo(centering.at(change.position))
                        }
                        change.consume()
                    }
                } finally {
                    carried = null
                    pressed = null
                    holding = null
                    centering.end(stay || !centered)
                    if (brushOn && shaping == null && drawing) strokeEnd(before)
                    scope.launch { lean.animateTo(Offset.Zero, spring((Feel.now.calm + if (centered) 0f else .07f).coerceAtMost(1f), 160f)) }
                }
            }
        }
    )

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
                if (tile != null) onLongClick("Options") { onMenu(cell, boxAt(cell)); true }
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
        DropHint(carried, into, carried?.over?.let(field::tile), apps)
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
                WordButton(onUndo, enabled = canUndo) { Text("Undo") }
                WordButton(onDonePainting) { Text("Done") }
            }
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) { Box(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) { BlendChoice(color, null, null, "Paint: ", "Paint with") { to -> to?.let { color = it; tool = Tool.Brush } } } }
        }
    } }
    PlacingBar(placing, Modifier.align(Alignment.BottomCenter), onCancel, onPlace)
}

/** The color of a widget's block: for another app's, the one it has along its own sides unless you chose one. */
fun groundOf(widget: FieldItem.Widget, hosted: PhoneWidgets?): Blend = widget.color ?: Blend(widget.takeIf { it.kind == WidgetKind.Phone }?.phoneId?.let { hosted?.edges?.get(it) } ?: SLATE)

