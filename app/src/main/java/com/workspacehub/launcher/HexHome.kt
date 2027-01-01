package com.workspacehub.launcher

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The blank center hexagon with one or two rings around it, which lean and wobble toward your finger. */
@Composable
fun HexHome(
    tiles: HomeTiles,
    apps: List<AppEntry>?,
    icons: Map<String, HexIcon>,
    choosing: Choosing?,
    slots: Int,
    backdrop: Boolean,
    onOpen: (Tile) -> Unit,
    onAdd: (Int) -> Unit,
    onChoose: (Int) -> Unit,
    onCancel: () -> Unit,
    /** A hexagon was held. The second is where it is in the window. */
    onMenu: (Int, Rect) -> Unit,
    onGesture: (Gesture) -> Unit,
    modifier: Modifier = Modifier,
    /** The widgets on this tab, by the hexagons of [homeCell]. */
    widgets: Field = Field(side = 3),
    placing: Placing? = null,
    onSelect: (Set<Cell>) -> Unit = {},
    onPlace: () -> Unit = {},
    onWidget: (Cell, across: Float) -> Unit = { _, _ -> },
    onWidgetMenu: (Cell, Rect) -> Unit = { _, _ -> },
    /** The held thing is being dragged, so its menu should go. */
    onDrag: () -> Unit = {},
    /** Something was dragged from one place to another, [into] what is there if it was held over it. */
    onMove: (from: Cell, to: Cell, into: Boolean) -> Unit = { _, _, _ -> },
    onMiddle: () -> Unit = {},
    /** Whether letting go over an app opens it, and whether the app a finger rests on comes to the middle. */
    slides: Boolean = true,
    snaps: Boolean = false,
) = BoxWithConstraints(modifier) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val middle = Offset(width / 2, height / 2)
    // The plate is about 5.7 radii wide; the rest is room to lean.
    val two = slots > HOME_SLOTS
    val radius = minOf(width / if (two) 9.9f else 6.3f, height / if (two) 10.5f else 7.4f, with(density) { 84.dp.toPx() }) * Feel.now.size * 1.09f / HexPlate.GAP
    fun plate(lean: Offset = Offset.Zero) = HexPlate(radius, lean, radius * if (two) 15 else 9)
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var target by remember { mutableStateOf<Int?>(null) }
    /** How far everything is moved to have an app in the middle. */
    var pan by remember(radius, middle) { mutableStateOf(Offset.Zero) }
    val centering = remember(radius, middle) { Centering(scope, { pan }, { scope.launch { lean.animateTo(Offset.Zero, spring(.7f, 200f)) } }) { pan = it } }
    val opens by rememberUpdatedState(slides)
    val centers by rememberUpdatedState(snaps || !slides)

    val current by rememberUpdatedState(tiles)
    val waiting by rememberUpdatedState(choosing)
    val open by rememberUpdatedState(onOpen)
    val add by rememberUpdatedState(onAdd)
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(hint) { if (hint) { kotlinx.coroutines.delay(2_500); hint = false } }
    val pick by rememberUpdatedState(onChoose)
    val menu by rememberUpdatedState(onMenu)
    val gesture by rememberUpdatedState(onGesture)
    val startDrag by rememberUpdatedState(onDrag)
    val move by rememberUpdatedState(onMove)
    fun swipe(way: Int) = gesture(if (way > 0) Gesture.Left else Gesture.Right)
    /** What is being dragged, and when an empty place was last tapped. */
    var carried by remember { mutableStateOf<Carried?>(null) }
    val into = rememberInto(carried?.takeIf { it.widget == null && it.tile !is Tile.Folder }?.over?.takeIf { it != carried?.from && slotOf(it)?.let { slot -> tiles.slots[slot] } != null })
    val inside by rememberUpdatedState(into)
    val tapped = remember { longArrayOf(0) }
    /** Whether what comes next was just dropped there, so it needn't rise again. */
    val dropped = remember { booleanArrayOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }

    fun choose(slot: Int) {
        val tile = current.slots[slot]
        if (waiting != null) pick(slot) else if (tile != null) open(tile) else hint = true
    }

    fun leanTo(finger: Offset) {
        val raw = (finger - middle) / (radius * if (two) 4f else 2.2f)
        val far = raw.getDistance()
        scope.launch { lean.animateTo((if (far > 1) raw / far else raw) * Feel.now.lean, spring(.55f, 260f)) }
    }

    fun slotAt(finger: Offset) = plate(lean.value).slotAt(centering.at(finger) - middle - centering.goal, radius * BLOCK_HEIGHT, slots)

    /** The room a hexagon takes in the window. */
    fun boxOf(cells: List<Cell>) = boxAround(cells.map { origin + middle + plate().project(it.center.x * radius * HexPlate.GAP + pan.x, it.center.y * radius * HexPlate.GAP + pan.y, radius * BLOCK_HEIGHT) }, radius)

    /** A cell's radius, which is a little more than a block's. */
    val cell = radius * HexPlate.GAP
    val side = if (two) 3 else 2
    val dp = with(density) { CELL_DP.dp.toPx() }
    fun toGrid(finger: Offset) = (plate(lean.value).unproject(finger - middle) - pan) / cell
    val shown = widgets.widgets.filter { (at, widget) -> at != placing?.from && widget.cells(at).all { it.ring < side } }
    val covered = shown.flatMap { (at, widget) -> widget.cells(at) }.toSet()
    val field by rememberUpdatedState(widgets)
    val there by rememberUpdatedState(covered)
    val area by rememberUpdatedState(placing)
    val select by rememberUpdatedState(onSelect)
    val useWidget by rememberUpdatedState(onWidget)
    val widgetMenu by rememberUpdatedState(onWidgetMenu)
    val center by rememberUpdatedState(onMiddle)
    val hosted = LocalPhoneWidgets.current
    val minute = currentMinute()

    val lifts = List(slots) { slot ->
        animateFloatAsState(if (target == slot) 1f else 0f, spring(.45f, Spring.StiffnessMediumLow), label = "lift")
    }
    // Each block rises out of the plate when it arrives.
    val rises = List(slots) { slot -> key(slot, tiles.slots[slot]) { remember { Animatable(if (dropped[0]) 1f else 0f) }.also { LaunchedEffect(Unit) { kotlinx.coroutines.delay(60L + slot * 35); it.animateTo(1f, spring(.55f, 170f)) } } } }
    val painter = rememberPainter()
    // The outlines shift from one of the wallpaper's colors to the other down the screen.
    val outlines = LocalSkin.current.outlines ?: MaterialTheme.colorScheme.run { Blend(primary.toArgb(), tertiary.toArgb(), 180) }
    val spread = (radius * if (two) 8 else 5).let { Size(it, it) }
    fun ink(at: Offset) = outlines.at(.5f + at.x / spread.width, .5f + at.y / spread.height, spread)
    val behind = if (backdrop) MaterialTheme.colorScheme.surface.copy(alpha = .28f) else Color.Transparent
    val skin = LocalSkin.current
    val art = shown.associate { (at, widget) -> key(at) {
        at to if (widget.data["picture"] != null || widget.kind == WidgetKind.Phone) null
        else widgetArt(widget.tinted(skin.widgets, at.center, 7f), minute, cell * 1.1f)
    } }
    val grown by animateFloatAsState(if (shown.isEmpty()) 0f else 1f, spring(.55f, 170f), label = "widgets")
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val plate = plate(lean.value)
        if (Cell(0, 0) !in covered) painter.outline(this, plate, pan, ink(Offset.Zero).copy(alpha = if (backdrop) .5f else .16f), behind)
        for ((at, widget) in shown.sortedBy { plate.depth(it.first.center) }) {
            val picture = art[at] ?: widget.data["picture"]?.let { icons["file:$it"] }
            painter.block(this, plate, at.center * cell + pan, (grown - 1) * 1.8f, picture?.color ?: groundOf(widget, hosted).middle, picture, joinedOutline(widget.cells(at), at), cell, fill = groundOf(widget, hosted))
        }
        // Farthest first, so a nearer block covers the side of the one behind it.
        for (slot in (0 until slots).sortedBy { plate.depth(plate.center(it)) }) {
            if (homeCell(slot) in covered) continue
            val at = plate.center(slot) + pan
            val lift = lifts[slot].value - (1 - rises[slot].value) * 1.8f
            val tile = tiles.slots[slot].takeIf { carried?.let { it.from == homeCell(slot) && it.widget == null } != true }
            if (tile != null) painter.tile(this, plate, at, lift, tile, icons, measurer) else {
                val ink = ink(at - pan)
                val faint = ink.copy(alpha = if (choosing != null) (if (backdrop) .95f else .6f) else if (backdrop) .75f else .28f)
                painter.outline(this, plate, at, lerp(faint, ink, lift.coerceIn(0f, 1f) * .4f), behind)
            }
        }
        carried?.let { held ->
            val at = plate.unproject(held.at - middle)
            if (held.tile != null) painter.tile(this, plate, at, 1.3f, held.tile, icons, measurer)
            // A widget goes to the nearest gap, so it shows where that is for.
            if (held.widget != null) for (c in held.widget.shape) painter.outline(this, plate, at + c.center * cell, ink(at), Color(0xFF6FB2FF).copy(alpha = .35f))
        }
        for (c in placing?.cells.orEmpty()) {
            val shape = Path().apply { HexPlate.outline.forEachIndexed { i, p -> (middle + plate.project((c.center.x + p.x * .93f) * cell + pan.x, (c.center.y + p.y * .93f) * cell + pan.y, radius * BLOCK_HEIGHT)).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
            drawPath(shape, Color(0xFF6FB2FF).copy(alpha = .5f))
            drawPath(shape, ink(c.center * cell), style = Stroke(1.5.dp.toPx()))
        }
    }
    WidgetLayer(shown, minute, { GridView(middle, dp, cell / dp, pan, plate(lean.value)) }, { lean.value }, { onWidget(it, .5f) }, { onWidgetMenu(it, boxOf(widgets.items[it].let { one -> (one as FieldItem.Widget).cells(Cell(0, 0)) }.map { c -> c + it })) })

    Box(
        Modifier.fillMaxSize().pointerInput(radius, middle, slots) {
            awaitEachGesture {
                val down = awaitFirstDown()
                dropped[0] = false
                centering.begin(down.position)
                fun cellAt(finger: Offset) = Cell.at(toGrid(finger), side)
                val first = cellAt(down.position)
                val shaping = area
                if (shaping != null) {
                    // The first hexagon touched decides whether this stroke adds to the widget's area or takes away.
                    val adding = first !in shaping.cells
                    var chosen = shaping.cells
                    var at = down.position
                    while (true) {
                        cellAt(at)?.let { c ->
                            if (!adding) chosen = chosen - c
                            else if ((c !in there || field.owner(c) == shaping.from) && slotOf(c).let { it == null || current.slots[it] == null }) chosen = chosen + c
                        }
                        select(chosen)
                        val change = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                        at = change.position
                        change.consume()
                        if (!change.pressed) break
                    }
                    return@awaitEachGesture
                }
                if (first != null && first in there) {
                    val owner = field.owner(first)
                    val widget = field.items[owner] as FieldItem.Widget
                    val relay = relayTo(hosted, owner, widget, dp, ::toGrid)
                    val list = relay?.scrolls(down.position) == true
                    var moved = Offset.Zero
                    var passing = false
                    leanTo(down.position)
                    try {
                        while (true) {
                            val event = try {
                                if (moved.getDistance() > viewConfiguration.touchSlop) awaitPointerEvent()
                                else withTimeout(maxOf(1L, viewConfiguration.longPressTimeoutMillis - (currentEvent.changes[0].uptimeMillis - down.uptimeMillis))) { awaitPointerEvent() }
                            } catch (_: PointerEventTimeoutCancellationException) {
                                if (waiting == null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    widgetMenu(owner, boxOf(widget.cells(owner)))
                                    val grip = (plate(lean.value).unproject(down.position - middle) - pan) / cell - owner.center
                                    carry(down, { startDrag(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }) { finger ->
                                        leanTo(finger)
                                        val corner = finger - grip * cell
                                        carried = Carried(owner, null, widget, corner, Cell.nearest(toGrid(corner)))
                                    }?.let { carried?.let { held -> if (held.over != owner) { dropped[0] = true; move(owner, held.over!!, false) } } }
                                    carried = null
                                }
                                break
                            }
                            val change = event.changes.find { it.id == down.id } ?: break
                            moved = change.position - down.position
                            val far = moved.getDistance() > viewConfiguration.touchSlop
                            if (list && !passing && far && Relay.mostlyDown(moved)) { passing = true; relay?.begin(down.position) }
                            if (change.isConsumed) { if (passing) relay?.cancel(down.position); break }
                            if (!change.pressed) {
                                val box = contentBox(widget.shape)
                                if (passing) relay?.end(change.position)
                                else if (waiting != null) Unit
                                else if (sideways(moved)) swipe(if (moved.x < 0) 1 else -1)
                                else if (!far) { if (relay != null) relay.tap(down.position) else useWidget(owner, ((toGrid(down.position).x - owner.center.x - box.left) / box.width).coerceIn(0f, 1f)) }
                                break
                            }
                            if (passing) relay?.move(change.position) else leanTo(change.position)
                            change.consume()
                        }
                    } finally { carried = null; scope.launch { lean.animateTo(Offset.Zero, spring(Feel.now.calm, 190f)) } }
                    return@awaitEachGesture
                }
                var last = down.position
                var dragged = false
                var held = false
                val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                // From the middle, a quick move onto an app means that app.
                val fromMiddle = (down.position - middle).getDistance() < radius
                target = slotAt(last)
                var stay = false
                val fromApp = target?.let { current.slots[it] } != null
                leanTo(last)
                try {
                    while (true) {
                        val event = try {
                            if (dragged || held) awaitPointerEvent() else {
                                val waited = currentEvent.changes[0].uptimeMillis - down.uptimeMillis
                                withTimeout(maxOf(1L, viewConfiguration.longPressTimeoutMillis - waited)) { awaitPointerEvent() }
                            }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            held = true
                            val slot = target
                            if (slot != null && waiting == null) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val tile = current.slots[slot]
                                if (tile == null) { add(slot); break }
                                val from = homeCell(slot)
                                menu(slot, boxOf(listOf(from)))
                                carry(down, { startDrag(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }) { finger ->
                                    leanTo(finger)
                                    target = slotAt(finger)?.takeIf { it != slot }
                                    carried = Carried(from, tile, null, finger, slotAt(finger)?.let(::homeCell))
                                }?.let { carried?.over?.let { to -> if (to != from && to !in there) { dropped[0] = true; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); move(from, to, inside) } } }
                                break
                            }
                            if (first == Cell(0, 0) && waiting == null) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                center()
                                break
                            }
                            continue
                        }
                        val change = event.changes.find { it.id == down.id } ?: break
                        // Something above took the finger over, such as pulling everything away.
                        if (change.isConsumed) { target = null; break }
                        if (change.positionChanged()) {
                            last = change.position
                            speed.addPosition(change.uptimeMillis, last)
                            if ((last - down.position).getDistance() > viewConfiguration.touchSlop) dragged = true
                            leanTo(centering.at(last))
                            val over = slotAt(last)
                            if (dragged && centers && waiting == null) centering.rest(last, viewConfiguration.touchSlop, middle) { target?.takeIf { current.slots[it] != null }?.let { plate().center(it) } }
                            if (over != target) {
                                target = over
                                if (over != null && current.slots[over] != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        if (!change.pressed) {
                            val slot = target
                            speed.addPosition(change.uptimeMillis, change.position)
                            val moved = last - down.position
                            val onApp = slot != null && current.slots[slot] != null
                            val way = if (waiting == null && !held) swipeOf(moved, speed.calculateVelocity(), onApp, fromApp, fromMiddle) else null
                            if (way != null) { gesture(way); break }
                            if (waiting == null && !held && !dragged && !onApp) {
                                val again = change.uptimeMillis - tapped[0] < viewConfiguration.doubleTapTimeoutMillis
                                tapped[0] = if (again) 0 else change.uptimeMillis
                                if (again) { hint = false; gesture(Gesture.Twice); break }
                            }
                            if (dragged && onApp && !opens && waiting == null) { stay = true; centering.center(plate().center(slot!!)); break }
                            // A drag that ends on an empty hexagon is a change of mind, not a request to fill it.
                            if (slot != null && (!dragged || current.slots[slot] != null || waiting != null)) choose(slot)
                            break
                        }
                        change.consume()
                    }
                } finally {
                    target = null
                    carried = null
                    centering.end(stay)
                    // Loosely sprung, so it rocks a few times before it settles.
                    scope.launch { lean.animateTo(Offset.Zero, spring(Feel.now.calm, 190f)) }
                }
            }
        }
    )


    // The finger covers the icon while dragging, so the name shows clear of it.
    val named = target?.let { tiles.slots[it] }.takeIf { carried == null }
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = TOP_CONTROLS + 12.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Hint(choosing != null) { ChoosingHint(onCancel) }
        DropHint(carried, into, carried?.over?.let { slotOf(it) }?.let { tiles.slots[it] }, apps)
        Hint(hint && choosing == null) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) { Text("Hold a hexagon to add something", Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) }
        }
        if (named != null && choosing == null && !hint) Surface(shape = CircleShape, color = if (backdrop) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent) {
            Text(tileName(named, apps), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        }
    }

    // Invisible, for screen readers: the drawing itself means nothing to them.
    val rest = plate()
    val box = with(density) { (radius * 1.6f).toDp() }
    tiles.slots.take(slots).forEachIndexed { slot, tile ->
        if (homeCell(slot) in covered) return@forEachIndexed
        val at = middle + rest.center(slot) - Offset(radius * .8f, radius * .8f)
        Box(
            Modifier.offset { IntOffset((at.x + pan.x).roundToInt(), (at.y + pan.y).roundToInt()) }.size(box).semantics {
                contentDescription = tile?.let { tileName(it, apps) } ?: "Empty hexagon ${slot + 1}"
                role = Role.Button
                onClick { if (tile == null && waiting == null) onAdd(slot) else choose(slot); true }
                onLongClick(if (tile != null) "Options" else "Add") { if (tile != null) onMenu(slot, boxOf(listOf(homeCell(slot)))) else onAdd(slot); true }
            }
        )
    }
    PlacingBar(placing, Modifier.align(Alignment.BottomCenter), onCancel, onPlace)
}

/** The place of a home hexagon on a grid around the middle one: the inner six clockwise from the upper right, then the outer twelve from the top. */
fun homeCell(slot: Int): Cell = homeCells[slot]
/** The home hexagon at a place, or null for the middle one. */
fun slotOf(cell: Cell): Int? = homeCells.indexOf(cell).takeIf { it >= 0 }

private val homeCells = listOf(1 to -1, 1 to 0, 0 to 1, -1 to 1, -1 to 0, 0 to -1, 1 to -2, 2 to -2, 2 to -1, 2 to 0, 1 to 1, 0 to 2, -1 to 2, -2 to 2, -2 to 1, -2 to 0, -1 to -1, 0 to -2).map { Cell(it.first, it.second) }

@Composable
fun ChoosingHint(onCancel: () -> Unit) =
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tap where it should go")
            TextButton(onCancel) { Text("Cancel") }
        }
    }
