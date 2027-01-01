package com.workspacehub.launcher

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Job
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

/** The hexagons of the home tab in rings around a middle one, which lean and wobble toward your finger. */
@Composable
fun HexHome(
    tiles: HomeTiles,
    apps: List<AppEntry>?,
    icons: Map<String, HexIcon>,
    choosing: Choosing?,
    look: Look,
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
    /** Whether this is the page on show, rather than one that is leaving. */
    here: Boolean = true,
    /** A swipe down that is set to hide everything let go this far along, from 0 to 1, for what goes on from there. */
    onPull: (Float) -> Unit = {},
) = BoxWithConstraints(modifier) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight.toFloat()
    val middle = Offset(width / 2, height / 2)
    val slots = remember(look.rings) { look.slots }
    val outer = look.outer
    // Widgets cover hexagons of several rings, so as long as there are any the rings line up evenly.
    val even = widgets.widgets.isNotEmpty() || placing != null
    fun gapOf(ring: Int) = if (even) 1f else look.gapOf(ring)
    fun sizeOf(ring: Int) = if (even) 1f else look.sizeOf(ring)
    /** How far the hexagons reach from the middle, in steps from one to the next. */
    val reach = look.rings.maxOf { it * gapOf(it) }.coerceAtLeast(.3f)
    // The plate with one ring is about 5.7 radii wide; the rest is room to lean.
    val radius = minOf(width / maxOf(3.6f * reach + 2.7f, 3.85f * reach + 2.2f), height / (3.1f * reach + 4.3f), with(density) { 84.dp.toPx() }) * Feel.now.size * 1.09f / HexPlate.GAP
    val eye = radius * (3 + 6 * reach.coerceAtLeast(1f))
    fun plate(lean: Offset = Offset.Zero) = HexPlate(radius, lean, eye)
    /** Where a hexagon is on the plate. */
    fun placeOf(slot: Int) = homeCell(slot).let { it.center * (radius * HexPlate.GAP * gapOf(it.ring)) }
    fun ringOf(slot: Int) = homeCell(slot).ring
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var target by remember { mutableStateOf<Int?>(null) }
    /** How far everything is moved to have an app in the middle. */
    var pan by remember(radius, middle) { mutableStateOf(Offset.Zero) }
    val centering = remember(radius, middle) { Centering(scope, { pan }, { scope.launch { lean.animateTo(Offset.Zero, spring(.7f, 200f)) } }) { pan = it } }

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
    val setting by rememberUpdatedState(look)
    val onPage by rememberUpdatedState(here)
    val pull by rememberUpdatedState(onPull)
    /** How far a swipe has pulled the page along, and how much of it a pull down has faded, from 0 to 1. */
    val travel = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val faded = remember { Animatable(0f) }
    LaunchedEffect(here) { if (here) travel.animateTo(Offset.Zero, spring(.8f, 300f)) }
    /** Lets go of the page again, unless a swipe led away from it. */
    fun release() = scope.launch {
        withFrameNanos { }
        if (onPage) { launch { travel.animateTo(Offset.Zero, spring(.72f, 320f)) }; faded.animateTo(0f, tween(Feel.ms(220))) }
    }
    /** Where a finger on its way up starts to take the hexagons along. */
    val line by rememberUpdatedState(middle.y + (slots.minOfOrNull { placeOf(it).y - radius * sizeOf(ringOf(it)) } ?: 0f) - with(density) { look.dragLine.dp.toPx() })
    fun swipe(way: Int) = gesture(if (way > 0) Gesture.Left else Gesture.Right)
    // The hexagons come in when the page does.
    val cue = remember(slots, look.showHome) { Cue(look.showHome, slots.map { homeCell(it).center }) }
    val reel = remember { Animatable(0f) }
    var coming by remember { mutableStateOf<Job?>(null) }
    suspend fun comeIn() { reel.snapTo(0f); reel.animateTo(1f, tween(Feel.ms(cue.total.toInt()), easing = LinearEasing)) }
    LaunchedEffect(look.showHome) { coming = scope.launch { comeIn() } }
    /** Back from an app they are there from the first frame, and at most grow into place. This is set while nobody looks, so that it never jumps. */
    val near = remember { Animatable(1f) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { scope.launch { reel.snapTo(1f); near.snapTo(if (setting.showAgain) .9f else 1f) } }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { scope.launch { near.animateTo(1f, tween(Feel.ms(200))) } }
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
        val raw = (finger - middle) / (radius * (.4f + 1.8f * reach))
        val far = raw.getDistance()
        scope.launch { lean.animateTo((if (far > 1) raw / far else raw) * Feel.now.lean, spring(.55f, 260f)) }
    }

    fun slotAt(finger: Offset) = plate(lean.value).let { plate -> slots.find { plate.sized(sizeOf(ringOf(it))).covers(centering.at(finger) - middle, placeOf(it) + centering.goal) } }
    fun boxOfSlot(slot: Int) = boxAround(listOf(origin + middle + (placeOf(slot) + pan).let { plate().project(it.x, it.y, radius * BLOCK_HEIGHT) }), radius * sizeOf(ringOf(slot)))

    /** The room a hexagon takes in the window. */
    fun boxOf(cells: List<Cell>) = boxAround(cells.map { origin + middle + plate().project(it.center.x * radius * HexPlate.GAP + pan.x, it.center.y * radius * HexPlate.GAP + pan.y, radius * BLOCK_HEIGHT) }, radius)

    /** A cell's radius, which is a little more than a block's. */
    val cell = radius * HexPlate.GAP
    val side = outer + 1
    val dp = with(density) { CELL_DP.dp.toPx() }
    fun toGrid(finger: Offset) = (plate(lean.value).unproject(finger - middle) - pan) / cell
    val shown = widgets.widgets.filter { (at, widget) -> at != placing?.from && widget.cells(at).all { it.ring in look.rings } }
    val covered = shown.flatMap { (at, widget) -> widget.cells(at) }.toSet()
    val field by rememberUpdatedState(widgets)
    val there by rememberUpdatedState(covered)
    val area by rememberUpdatedState(placing)
    val select by rememberUpdatedState(onSelect)
    val useWidget by rememberUpdatedState(onWidget)
    val widgetMenu by rememberUpdatedState(onWidgetMenu)
    val hosted = LocalPhoneWidgets.current
    val minute = currentMinute()

    val lifts = slots.associateWith { slot -> key(slot) {
        animateFloatAsState(if (target == slot) 1f else 0f, spring(.45f, Spring.StiffnessMediumLow), label = "lift")
    } }
    // What is put there later rises out of the plate.
    val rises = slots.associateWith { slot -> key(slot, tiles.slots[slot]) { remember { Animatable(if (dropped[0] || reel.value < 1f) 1f else 0f) }.also { LaunchedEffect(Unit) { it.animateTo(1f, spring(.55f, 170f)) } } } }
    val painter = rememberPainter()
    // The outlines shift from one of the wallpaper's colors to the other down the screen.
    val outlines = LocalSkin.current.outlines ?: MaterialTheme.colorScheme.run { Blend(primary.toArgb(), tertiary.toArgb(), 180) }
    val spread = (radius * (2 + 3 * reach)).let { Size(it, it) }
    fun ink(at: Offset) = outlines.at(.5f + at.x / spread.width, .5f + at.y / spread.height, spread)
    val behind = if (backdrop) MaterialTheme.colorScheme.surface.copy(alpha = .28f) else Color.Transparent
    val skin = LocalSkin.current
    val art = shown.associate { (at, widget) -> key(at) {
        at to if (widget.data["picture"] != null || widget.kind == WidgetKind.Phone) null
        else widgetArt(widget.tinted(skin.widgets, at.center, 7f), minute, cell * 1.1f)
    } }
    val grown by animateFloatAsState(if (shown.isEmpty()) 0f else 1f, spring(.55f, 170f), label = "widgets")
    val ghost = remember { Paint() }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }.graphicsLayer { translationX = travel.value.x; translationY = travel.value.y; scaleX = near.value; scaleY = near.value; alpha = 1 - faded.value.coerceIn(0f, 1f) }) {
    Canvas(Modifier.fillMaxSize()) {
        val plate = plate(lean.value)
        val far = maxOf(width, height) / 2 + radius
        for ((at, widget) in shown.sortedBy { plate.depth(it.first.center) }) {
            val picture = art[at] ?: widget.data["picture"]?.let { icons["file:$it"] }
            painter.block(this, plate, at.center * cell + pan, (grown - 1) * 1.8f, picture?.color ?: groundOf(widget, hosted).middle, picture, joinedOutline(widget.cells(at), at), cell, fill = groundOf(widget, hosted))
        }
        // Farthest first, so a nearer block covers the side of the one behind it.
        for (i in slots.indices.sortedWith(compareBy({ cue.of(it, reel.value) < 1f }, { plate.depth(placeOf(slots[it])) }))) {
            val slot = slots[i]
            if (homeCell(slot) in covered) continue
            val t = cue.of(i, reel.value)
            if (t <= 0f) continue
            val now = look.showHome.style.at(t, placeOf(slot), far).let { it.copy(at = it.at + pan) }
            if (now.scale <= .02f) continue
            val own = plate.sized(sizeOf(ringOf(slot)) * now.scale)
            val lift = lifts.getValue(slot).value - (1 - rises.getValue(slot).value) * 1.8f + now.lift
            val tile = tiles.slots[slot].takeIf { carried?.let { it.from == homeCell(slot) && it.widget == null } != true }
            fun paint() = if (tile != null) painter.tile(this, own, now.at, lift, tile, icons, measurer) else {
                val ink = ink(now.at - pan)
                val faint = ink.copy(alpha = if (choosing != null) (if (backdrop) .95f else .6f) else if (backdrop) .75f else .28f)
                painter.outline(this, own, now.at, lerp(faint, ink, lift.coerceIn(0f, 1f) * .4f), behind)
            }
            if (now.alpha >= 1f) paint() else {
                ghost.alpha = now.alpha.coerceIn(0f, 1f)
                val at = middle + plate.project(now.at.x, now.at.y, radius * BLOCK_HEIGHT)
                drawIntoCanvas { canvas -> canvas.saveLayer(Rect(at - Offset(own.radius * 1.6f, own.radius * 1.6f), at + Offset(own.radius * 1.6f, own.radius * 2.2f)), ghost); paint(); canvas.restore() }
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
    }

    Box(
        Modifier.fillMaxSize().pointerInput(radius, middle, slots, even) {
            awaitEachGesture {
                val down = awaitFirstDown()
                dropped[0] = false
                if (reel.isRunning) { coming?.cancel(); scope.launch { reel.snapTo(1f) } }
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
                            else if (c.ring in setting.rings && (c !in there || field.owner(c) == shaping.from) && slotOf(c).let { it == null || current.slots[it] == null }) chosen = chosen + c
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
                                else if (sideways(moved, setting.swipe)) swipe(if (moved.x < 0) 1 else -1)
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
                val looks = setting.slideHome || setting.snap
                val fromMiddle = (down.position - middle).getDistance() < radius && looks && 0 in setting.rings
                /** Whether this is a swipe, which takes the page along, and if so whether a sideways one. Null until that is clear. */
                var swiping: Boolean? = null
                var across = false
                /** How far a swipe that hides everything has come. */
                var pulled = 0f
                target = slotAt(last)
                var stay = false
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
                                menu(slot, boxOfSlot(slot))
                                carry(down, { startDrag(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }) { finger ->
                                    leanTo(finger)
                                    target = slotAt(finger)?.takeIf { it != slot }
                                    carried = Carried(from, tile, null, finger, slotAt(finger)?.let(::homeCell))
                                }?.let { carried?.over?.let { to -> if (to != from && to !in there) { dropped[0] = true; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); move(from, to, inside) } } }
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
                            val went = last - down.position
                            if (!dragged && went.getDistance() > viewConfiguration.touchSlop) {
                                dragged = true
                                // A finger that rests first wants to look around. One that is off at once wants to go somewhere.
                                swiping = waiting == null && !held && !fromMiddle && (!looks || slots.isEmpty() || change.uptimeMillis - down.uptimeMillis <= REST || target == null)
                                across = kotlin.math.abs(went.x) > kotlin.math.abs(went.y)
                            }
                            leanTo(centering.at(last))
                            if (swiping == true) {
                                target = null
                                val to = setting.deed(if (across) (if (went.x < 0) Gesture.Left else Gesture.Right) else if (went.y < 0) Gesture.Up else Gesture.Down)
                                val give = if (to == "none") .25f else 1f
                                pulled = if (!across && to == "hide" && went.y > 0) (went.y / (height * PULL)).coerceIn(0f, 1f) else 0f
                                // The disk stays where it is, except that it goes up with the finger once that is past the line above it.
                                val along = when {
                                    across -> if (setting.dragSide) Offset(follow(went.x * give, width), 0f) else Offset.Zero
                                    went.y > 0 -> if (!setting.dragDown) Offset.Zero else Offset(0f, if (pulled > 0) pulled * height * PULL else follow(went.y * give, height * .35f))
                                    else -> Offset(0f, follow(pastLine(down.position.y, last.y, line) * give, height))
                                }
                                // Pulling down lets them fade as far as you pull.
                                val faint = if (pulled > 0) pulled * 1.1f else if (!across && went.y > 0 && to != "none") went.y / (150.dp.toPx() / setting.swipe) else 0f
                                scope.launch { travel.snapTo(along) }
                                scope.launch { faded.snapTo(faint.coerceIn(0f, 1f)) }
                                change.consume()
                                if (change.pressed) continue
                            }
                            val over = if (swiping == true || dragged && !looks) null else slotAt(last)
                            if (dragged && swiping != true && setting.snap && waiting == null) centering.rest(last, viewConfiguration.touchSlop, middle) { target?.takeIf { current.slots[it] != null }?.let(::placeOf) }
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
                            if (swiping == true || waiting == null && !held && dragged && !onApp && fromMiddle) {
                                val fast = speed.calculateVelocity()
                                if (across && carried(moved.x, fast.x, setting.swipe)) swipe(if (moved.x < 0) 1 else -1)
                                else if (!across && carried(moved.y, fast.y, setting.swipe)) {
                                    // From here on everything goes away together.
                                    if (pulled > 0) { pull(pulled); scope.launch { travel.snapTo(Offset.Zero) }; scope.launch { faded.snapTo(0f) } }
                                    gesture(if (moved.y < 0) Gesture.Up else Gesture.Down)
                                }
                                break
                            }
                            if (waiting == null && !held && !dragged && !onApp) {
                                val again = change.uptimeMillis - tapped[0] < viewConfiguration.doubleTapTimeoutMillis
                                tapped[0] = if (again) 0 else change.uptimeMillis
                                if (again) { hint = false; gesture(Gesture.Twice); break }
                            }
                            if (dragged && onApp && !setting.slideHome && waiting == null) { stay = true; centering.center(placeOf(slot!!)); break }
                            // A drag that ends on an empty hexagon is a change of mind, not a request to fill it.
                            if (slot != null && (!dragged || current.slots[slot] != null || waiting != null)) choose(slot)
                            break
                        }
                        change.consume()
                    }
                } finally {
                    target = null
                    carried = null
                    if (swiping == true) release()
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
            Bubble { Text("Hold a hexagon to add something") }
        }
        if (named != null && choosing == null && !hint) Surface(shape = PillShape, color = if (backdrop) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent) {
            FitText(tileName(named, apps), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
        }
    }

    // Invisible, for screen readers: the drawing itself means nothing to them.
    val box = with(density) { (radius * 1.6f).toDp() }
    for (slot in slots) {
        val tile = tiles.slots[slot]
        if (homeCell(slot) in covered) continue
        val at = middle + placeOf(slot) - Offset(radius * .8f, radius * .8f)
        Box(
            Modifier.offset { IntOffset((at.x + pan.x).roundToInt(), (at.y + pan.y).roundToInt()) }.size(box).semantics {
                contentDescription = tile?.let { tileName(it, apps) } ?: if (slot == CENTER_SLOT) "Empty middle hexagon" else "Empty hexagon ${slot + 1}"
                role = Role.Button
                onClick { if (tile == null && waiting == null) onAdd(slot) else choose(slot); true }
                onLongClick(if (tile != null) "Options" else "Add") { if (tile != null) onMenu(slot, boxOfSlot(slot)) else onAdd(slot); true }
            }
        )
    }
    PlacingBar(placing, Modifier.align(Alignment.BottomCenter), onCancel, onPlace)
}

/** How far something moves for a finger that came down at [from] and is now at [to], if only the way above [line] counts. Up is less than nothing. */
fun pastLine(from: Float, to: Float, line: Float) = minOf(0f, to - minOf(from, line))

/** The place of a home hexagon on a grid around the middle one: the inner six clockwise from the upper right, then each further ring from the top, and last the middle one itself. */
fun homeCell(slot: Int): Cell = homeCells[slot]
/** The home hexagon at a place, or null outside the rings. */
fun slotOf(cell: Cell): Int? = homeCells.indexOf(cell).takeIf { it >= 0 }

/** The home hexagons on these rings, from the inside out and the middle one last. */
fun slotsOf(rings: Set<Int>): List<Int> = homeCells.indices.filter { homeCells[it].ring in rings }

private val homeCells = (1..HOME_RINGS).flatMap(::ring) + Cell(0, 0)

@Composable
fun ChoosingHint(onCancel: () -> Unit) =
    Bubble {
        Text("Tap where it should go")
        WordButton(onCancel) { Text("Cancel") }
    }
