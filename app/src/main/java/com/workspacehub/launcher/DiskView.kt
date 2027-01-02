package com.workspacehub.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** What the middle hexagon is called among the keys of a disk. */
private const val HUB = "\u0000hub"

/** A disk on screen and how far it is rolled out, from 0 to 1. */
private class Act(val disk: Disk, show: Show, done: Float = 0f) {
    val cue = Cue(show, disk.seats.map { it.cell.center }, disk.seats.map { it.slice })
    val clock = Animatable(done)
    suspend fun play() = clock.animateTo(1f, tween(Feel.ms((cue.total * (1 - clock.value)).toInt()), easing = LinearEasing))
    suspend fun rollUp(most: Float) = clock.animateTo(0f, tween(Feel.ms((minOf(most, cue.total) * clock.value).toInt()), easing = LinearEasing))
}

private enum class Hand { Waiting, Sliding, Dragging, Pinching }

/**
 * Hexagons in rings around a middle one, which roll out when they appear. With several [disks], a drag up or down goes to the next. [tile], [name] and
 * [icons] say what is at a key. A tap opens; with [slide] so does letting go after sliding over them, which starts with a short rest.
 * [morph] moves hexagons to their new places when [disks] change instead of rolling them out again.
 */
@Composable
fun DiskView(
    disks: List<Disk>, tile: (String) -> Tile?, name: (String) -> String, icons: Map<String, HexIcon>, hub: HexIcon?, hubName: String,
    show: Show, look: DiskLook, slide: Boolean, ease: Float, backdrop: Boolean, onOpen: (String) -> Unit, onMenu: (String, Rect) -> Unit, onHub: () -> Unit, onHubHold: () -> Unit, modifier: Modifier = Modifier,
    size: Float = look.size, morph: Boolean = false, onSwipe: ((way: Int) -> Unit)? = null, onOutside: () -> Unit = {},
    /** Something to put in the middle instead of [hub]. */
    hubTile: Tile? = null,
    /** How large [hub] is next to the others, and what is written on it. */
    hubSize: Float = 1f, hubLabel: String = "",
    /** Rolls everything up and then says so. */
    leaving: Boolean = false, onGone: () -> Unit = {},
    /** Whether what a sliding finger rests on comes to the middle. Without [slide] it stays there until it is tapped. */
    snap: Boolean = false,
    /** How round its hexagons are, if not as everywhere. */
    corner: Float? = null,
) = BoxWithConstraints(modifier.clipToBounds().testTag("disk")) {
    if (disks.isEmpty()) return@BoxWithConstraints
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()

    /** The disks now in use, which the new ones replace once their change is under way. */
    var all by remember { mutableStateOf(disks) }
    var page by remember { mutableIntStateOf(0) }
    var act by remember { mutableStateOf(Act(disks[0], show)) }
    /** The disk before this one, while it rolls up. */
    var past by remember { mutableStateOf<Act?>(null) }
    var turning by remember { mutableStateOf<Job?>(null) }
    /** Where hexagons came from while they move to new places, and how far they are. */
    var before by remember { mutableStateOf<Map<String, Offset>>(emptyMap()) }
    val moving = remember { Animatable(1f) }
    /** Those that a search just left out, which shrink away. */
    var lost by remember { mutableStateOf<Map<String, Offset>>(emptyMap()) }
    val close = remember { Animatable(if (look.zoom) 1f else 0f) }

    val many = all.size > 1
    val titled = all.any { it.title.isNotEmpty() }
    val width = constraints.maxWidth.toFloat()
    val height = constraints.maxHeight - with(density) { if (titled) 34.dp.toPx() else 0f }
    val middle = Offset(width / 2, height / 2)
    // Each disk fills the space, except where the next one slides past at the same time.
    val fitted = if (look.turn == DiskTurn.Slide) all else listOf(act.disk)
    val sliced = fitted.any { it.slices.size > 1 }
    val gap = if (sliced) look.gap else 0f
    val room = gap + if (sliced && look.labels) .75f else .12f
    val rings = fitted.maxOf { it.rings }
    val across = 1.7321f * rings + .87f + room
    val down = 1.5f * rings + 1f + room
    val goal = with(density) {
        val free = width - if (many) 36.dp.toPx() else 0f
        maxOf(minOf(free / 2 / across, height / 2 / down, 46.dp.toPx()) * size, look.least.dp.toPx())
    }
    /** A cell's radius at normal zoom. */
    val unit by animateFloatAsState(goal, spring(.85f, 240f), label = "unit")

    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    /** How far the finger pulls toward another disk, or sideways toward another page. */
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var pressed by remember { mutableStateOf<String?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var glide by remember { mutableStateOf<Job?>(null) }

    val open by rememberUpdatedState(onOpen)
    val menu by rememberUpdatedState(onMenu)
    val press by rememberUpdatedState(onHub)
    val holdHub by rememberUpdatedState(onHubHold)
    val swipe by rememberUpdatedState(onSwipe)
    val outside by rememberUpdatedState(onOutside)
    val opens by rememberUpdatedState(slide)
    val centers by rememberUpdatedState(snap)
    val centering = remember { Centering(scope, { pan }, { scope.launch { lean.animateTo(Offset.Zero, spring(.7f, 200f)) } }) { pan = it } }
    val light by rememberUpdatedState(ease)
    val set by rememberUpdatedState(look)
    val how by rememberUpdatedState(show)
    val middleHolds by rememberUpdatedState(hub != null || hubTile != null)

    fun restOf(disk: Disk, seat: Seat) = (seat.cell.center + disk.shift(seat.slice, gap)) * unit
    fun placeOf(disk: Disk, seat: Seat): Offset {
        val to = restOf(disk, seat)
        return if (moving.value >= 1f) to else before[seat.key]?.let { it + (to - it) * moving.value } ?: to
    }
    fun scale() = zoom * (1 + 1.7f * close.value)
    /** How much of the disk the finger has rolled up. At either end it only gives a little. */
    fun rolledBy(): Float = if (set.turn == DiskTurn.Slide) 0f else (abs(pull.value.y) / (height * .5f)).coerceAtMost(.92f) * if (page - sign(pull.value.y).toInt() in all.indices) 1f else .3f
    fun done(one: Act) = if (one === act) one.clock.value * (1 - rolledBy()) else one.clock.value
    fun plate() = HexPlate(unit * scale() / HexPlate.GAP, lean.value, maxOf(width, height) * 2.6f, lean.value / .3f)
    fun limit() = Offset(maxOf(0f, across * unit * zoom - width / 2), maxOf(0f, down * unit * zoom - height / 2))
    fun moveTo(to: Offset) { limit().let { pan = Offset(to.x.coerceIn(-it.x, it.x), to.y.coerceIn(-it.y, it.y)) } }

    fun keyAt(finger: Offset, pan: Offset): String? {
        val at = (plate().unproject(centering.at(finger) - middle) - pan) / scale()
        if (middleHolds && at.getDistance() < unit * minOf(1f, hubSize)) return HUB
        return act.disk.seats.minByOrNull { (placeOf(act.disk, it) - at).getDistanceSquared() }?.takeIf { (placeOf(act.disk, it) - at).getDistance() < unit }?.key
    }
    fun boxOf(key: String): Rect {
        val at = act.disk.seats.find { it.key == key }?.let { placeOf(act.disk, it) } ?: Offset.Zero
        return boxAround(listOf(origin + middle + (at * scale() + pan).let { plate().project(it.x, it.y, unit * scale() * BLOCK_HEIGHT) }), unit * scale())
    }
    fun leanTo(finger: Offset) {
        val raw = (finger - middle) / (minOf(width, height) / 2)
        val far = raw.getDistance()
        scope.launch { lean.animateTo((if (far > 1) raw / far else raw) * .3f * Feel.now.lean, spring(.6f, 200f)) }
    }

    /** Rolls up what is there and rolls out [to]. */
    fun turnTo(to: Int, list: List<Disk> = all) {
        turning?.cancel()
        centering.reset()
        val next = list.getOrNull(to) ?: return
        val way = sign((to - page).toFloat())
        turning = scope.launch {
            if (set.turn == DiskTurn.Slide && list === all) {
                try { pull.animateTo(Offset(0f, -way * height), tween(Feel.ms(380), easing = FastOutSlowInEasing)) }
                // A touch halfway gets there at once.
                finally { page = to; act = Act(next, how, 1f); pan = Offset.Zero; zoom = 1f }
                pull.snapTo(Offset.Zero)
                return@launch
            }
            val old = act
            old.clock.snapTo(done(old))
            past = old; all = list; page = to; act = Act(next, how)
            pull.snapTo(Offset.Zero)
            pan = Offset.Zero; zoom = 1f
            val leaving = launch { old.rollUp(set.back); if (past === old) past = null }
            delay(Feel.ms((set.back * .45f).toInt()).toLong())
            act.play()
            leaving.join()
        }
    }

    /** Ends whatever still moves by itself, so that what you touch is where you see it. */
    suspend fun settle() {
        glide?.cancel()
        turning?.cancel()
        past = null
        act.clock.snapTo(1f)
        moving.snapTo(1f)
        close.snapTo(0f)
        pull.snapTo(Offset.Zero)
    }

    LaunchedEffect(Unit) { turning = scope.launch { act.play() }; if (look.zoom) close.animateTo(0f, tween(Feel.ms(look.zoomTime.toInt()), easing = FastOutSlowInEasing)) }
    LaunchedEffect(disks) {
        if (disks == all) return@LaunchedEffect
        if (!morph) return@LaunchedEffect turnTo(0, disks)
        turning?.cancel()
        centering.reset()
        val places = act.disk.seats.associate { it.key to placeOf(act.disk, it) }
        past = null
        moving.snapTo(0f)
        // What wasn't there before comes out of the middle.
        before = disks[0].seats.associate { it.key to (places[it.key] ?: Offset.Zero) }
        lost = places - before.keys
        all = disks; page = 0; act = Act(disks[0], show, 1f); pan = Offset.Zero; zoom = 1f
        moving.animateTo(1f, spring(.8f, 220f))
        lost = emptyMap()
    }
    LaunchedEffect(leaving) { if (leaving) { turning?.cancel(); past = null; act.rollUp(look.back); onGone() } }

    Box(Modifier.fillMaxSize().pointerInput(width, height, goal, across, down) {
        awaitEachGesture {
            val first = awaitFirstDown()
            scope.launch { settle() }
            var hand = Hand.Waiting
            var sideways = false
            var held = false
            var went = Offset.Zero
            var toward = Offset.Zero
            val speed = VelocityTracker().apply { addPosition(first.uptimeMillis, first.position) }
            var stay = false
            centering.begin(first.position)
            pressed = keyAt(first.position, pan)
            leanTo(first.position)
            try {
                while (true) {
                    val event = try {
                        if (hand != Hand.Waiting || held) awaitPointerEvent()
                        else withTimeout(maxOf(1L, viewConfiguration.longPressTimeoutMillis - (currentEvent.changes[0].uptimeMillis - first.uptimeMillis))) { awaitPointerEvent() }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        val key = pressed
                        if (key == null) { held = true; continue }
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (key == HUB) holdHub() else menu(key, boxOf(key))
                        break
                    }
                    val fingers = event.changes.filter { it.pressed }
                    // The phone took the finger over, for its own back gesture for example.
                    if (event.changes.all { it.isConsumed }) break
                    if (fingers.size > 1) {
                        if (hand != Hand.Pinching) centering.reset()
                        hand = Hand.Pinching
                        pressed = null
                        scope.launch { pull.snapTo(Offset.Zero) }
                        toward = Offset.Zero
                        val centroid = event.calculateCentroid(useCurrent = false) - middle
                        val old = zoom
                        zoom = (old * event.calculateZoom()).coerceIn(1f, maxOf(1f, 72.dp.toPx() / goal))
                        moveTo(centroid + (pan - centroid) * (zoom / old) + event.calculatePan())
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    val change = event.changes.find { it.id == first.id }
                    if (fingers.isEmpty()) {
                        change?.let { speed.addPosition(it.uptimeMillis, it.position) }
                        val fast = speed.calculateVelocity()
                        when (hand) {
                            Hand.Pinching -> Unit
                            Hand.Dragging -> {
                                val to = page - sign(toward.y).toInt()
                                if (toward.x != 0f && swipe != null && carried(toward.x, fast.x, light)) swipe?.invoke(if (toward.x < 0) 1 else -1)
                                else if (toward.y != 0f && to in all.indices && carried(toward.y, fast.y, light)) turnTo(to)
                                else {
                                    glide = scope.launch {
                                        launch { pull.animateTo(Offset.Zero, spring(.75f, 320f)) }
                                        if (toward == Offset.Zero && limit() != Offset.Zero) AnimationState(Offset.VectorConverter, pan, Offset(fast.x, fast.y)).animateDecay(exponentialDecay(1.6f)) { moveTo(value) }
                                    }
                                }
                            }
                            else -> { val key = pressed; if (held && key == null) Unit else if (key == null) { if (hand == Hand.Waiting) outside() } else if (key == HUB) { if (hand == Hand.Waiting) press() } else if (hand == Hand.Sliding && !opens) { stay = true; act.disk.seats.find { it.key == key }?.let { centering.center(restOf(act.disk, it) * scale()) } } else open(key) }
                        }
                        break
                    }
                    if (hand == Hand.Pinching || change == null) continue
                    speed.addPosition(change.uptimeMillis, change.position)
                    went = change.position - first.position
                    if (hand == Hand.Waiting && went.getDistance() > viewConfiguration.touchSlop) {
                        hand = if ((opens || centers) && change.uptimeMillis - first.uptimeMillis > REST && limit() == Offset.Zero) Hand.Sliding else Hand.Dragging
                        sideways = abs(went.x) > abs(went.y)
                        if (hand == Hand.Dragging) pressed = null
                    }
                    if (hand == Hand.Sliding) {
                        keyAt(change.position, centering.goal).let {
                            if (it != null && it != pressed) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            pressed = it
                        }
                        if (centers) centering.rest(change.position, viewConfiguration.touchSlop, middle) { pressed?.let { key -> act.disk.seats.find { it.key == key } }?.let { restOf(act.disk, it) * scale() } }
                    }
                    if (hand == Hand.Dragging) {
                        // First it moves around a disk that is larger than the screen. What is left at its edge goes toward the next.
                        val by = change.position - change.previousPosition
                        val from = pan
                        if (toward == Offset.Zero && limit() != Offset.Zero) moveTo(pan + by)
                        val rest = by - (pan - from)
                        toward += if (sideways) Offset(if (swipe == null) 0f else rest.x, 0f) else Offset(0f, if (all.size > 1) rest.y else 0f)
                        val shown = Offset(follow(toward.x, width), if (set.turn == DiskTurn.Slide) toward.y else follow(toward.y, height))
                        scope.launch { pull.snapTo(shown) }
                    }
                    leanTo(centering.at(change.position))
                    change.consume()
                }
            } finally {
                pressed = null
                // A disk larger than the screen stays where you dragged it.
                centering.end(stay || limit() != Offset.Zero || hand == Hand.Pinching)
                scope.launch { lean.animateTo(Offset.Zero, spring((Feel.now.calm + .07f).coerceAtMost(1f), 160f)) }
            }
        }
    })

    val painter = rememberPainter(corner)
    val fit = LocalSkin.current.fitText
    val font = LocalSkin.current.font
    val theme = LocalSkin.current.theme
    val colors = MaterialTheme.colorScheme
    val ghost = remember { Paint() }
    val flat = remember { Path() }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val plate = plate()
        val zoomed = scale()
        // The canvas also covers the line with the title, and blocks are drawn from its middle.
        val up = Offset(0f, (height - this.size.height) / 2)
        val simple = plate.radius < 34.dp.toPx()
        val side = Offset(pull.value.x, 0f)

        fun draw(one: Act, by: Offset) {
            val share = done(one)
            if (share <= 0f) return
            val disk = one.disk
            val reach = (maxOf(width, height) / 2 + plate.radius) / zoomed
            fun spot(p: Offset) = center + up + plate.project(p.x, p.y, plate.radius * BLOCK_HEIGHT)
            fun seen(p: Offset) = p.x > -plate.radius * 2 && p.y > -plate.radius * 2 && p.x < width + plate.radius * 2 && p.y < height + plate.radius * 3
            if (look.tint && disk.slices.size > 1) disk.seats.forEachIndexed { i, seat ->
                val t = one.cue.of(i, share)
                val at = placeOf(disk, seat) * zoomed + pan + by
                if (t <= 0f || !seen(spot(at))) return@forEachIndexed
                flat.rewind()
                painter.simpleOutline.forEachIndexed { n, p -> spot(at + p * (unit * zoomed * 1.1f)).let { if (n == 0) flat.moveTo(it.x, it.y) else flat.lineTo(it.x, it.y) } }
                flat.close()
                drawPath(flat, disk.slices[seat.slice].ground(seat.slice, disk.slices.size, theme).copy(alpha = .42f * t))
            }
            class Going(val seat: Seat, val t: Float, val now: Moment)
            val going = disk.seats.mapIndexedNotNull { i, seat -> one.cue.of(i, share).takeIf { it > 0f }?.let { t -> Going(seat, t, show.style.at(t, placeOf(disk, seat), reach)) } }
            // Those on their way pass over those that are there, and the one you touch is above all.
            val hot = pressed.takeIf { one === act }
            // Names go over everything, so that no neighbor covers them.
            val names = ArrayList<() -> Unit>()
            for (it in going.sortedWith(compareBy({ it.seat.key == hot }, { it.t < 1f }, { plate.depth(it.now.at) }))) {
                val at = it.now.at * zoomed + pan + by
                val seen = spot(at)
                if (!seen(seen) || it.now.scale <= .02f) continue
                val own = plate.sized(it.now.scale)
                val what = tile(it.seat.key) ?: continue
                val lift = it.now.lift + if (it.seat.key == hot) 1f else 0f
                fun paint() = painter.tile(this, own, at + up, lift, what, icons, measurer, if (simple) painter.simpleOutline else painter.outline, glow = it.seat.key == hot)
                if (it.now.alpha >= 1f) paint() else {
                    ghost.alpha = it.now.alpha.coerceIn(0f, 1f)
                    drawIntoCanvas { canvas -> canvas.saveLayer(Rect(seen - Offset(own.radius * 1.5f, own.radius * 1.5f), seen + Offset(own.radius * 1.5f, own.radius * 2)), ghost); paint(); canvas.restore() }
                }
                if (it.t >= 1f && it.seat.key != hot && plate.radius >= (if (look.names) 20.dp else 36.dp).toPx()) names += { label(colors, measurer, font, name(it.seat.key), seen + Offset(0f, plate.radius * if (what is Tile.Folder) .86f else .62f), plate.radius * 1.4f, if (plate.radius < 30.dp.toPx()) 7.5.dp.toPx() else 10.dp.toPx(), fit = fit) }
            }
            names.forEach { it() }
            if (look.labels && disk.slices.size > 1) disk.slices.forEachIndexed { i, slice ->
                val seats = disk.seats.filter { it.slice == i }
                val t = seats.maxOf { one.cue.of(disk.seats.indexOf(it), share) }
                if (t < 1f) return@forEachIndexed
                // Just outside the farthest hexagon that way.
                val way = disk.shift(i, 1f)
                val far = disk.seats.filter { kotlin.math.abs(it.cell.center.x * way.y - it.cell.center.y * way.x) < 1.3f }.ifEmpty { seats }.maxOf { it.cell.center.x * way.x + it.cell.center.y * way.y } + gap + 1.05f
                label(colors, measurer, font, slice.title, spot(way * (far * unit * zoomed) + pan + by), width * .5f, 12.dp.toPx(), slice.ground(i, disk.slices.size, theme), fit)
            }
        }

        val slide = if (look.turn == DiskTurn.Slide) Offset(0f, pull.value.y) else Offset.Zero
        past?.let { draw(it, side) }
        val rest = 1 - moving.value
        if (rest > .02f) for ((key, at) in lost) tile(key)?.let { painter.tile(this, plate.sized(rest), at * zoomed + pan + up, 0f, it, icons, measurer, painter.simpleOutline, glow = false) }
        draw(act, side + slide)
        // The next one follows right behind, all rolled out.
        if (slide != Offset.Zero) all.getOrNull(page - sign(slide.y).toInt())?.let { draw(Act(it, show, 1f), side + slide - Offset(0f, sign(slide.y) * height)) }
        if (hubTile != null) painter.tile(this, plate, pan + side + up, if (pressed == HUB) 1f else 0f, hubTile, icons, measurer)
        else if (hub != null) {
            val own = plate.sized(hubSize)
            painter.block(this, own, pan + side + up, if (pressed == HUB) 1f else 0f, hub.color, hub, painter.outline)
            if (hubLabel.isNotEmpty() && pressed != HUB) label(colors, measurer, font, hubLabel, center + up + (pan + side).let { plate.project(it.x, it.y, plate.radius * BLOCK_HEIGHT) } + Offset(0f, own.radius * .62f), own.radius * 1.5f, if (plate.radius < 30.dp.toPx()) 7.5.dp.toPx() else 10.dp.toPx(), fit = fit)
        }
        pressed?.takeIf { it != HUB }?.let { key -> act.disk.seats.find { it.key == key }?.let { seat ->
            val at = center + up + (placeOf(act.disk, seat) * zoomed + pan).let { plate.project(it.x, it.y, plate.radius * BLOCK_HEIGHT) }
            label(colors, measurer, font, name(key), at - Offset(0f, plate.radius + 34.dp.toPx()), width * .8f, 16.dp.toPx(), fit = fit)
        } }
    }

    // Invisible, for screen readers: the drawing itself means nothing to them.
    @Composable fun Spoken(words: String, at: Offset, click: () -> Unit, hold: () -> Unit) = Box(
        Modifier.offset { val p = middle + at * zoom + pan - Offset(unit, unit) * .5f; IntOffset(p.x.roundToInt(), p.y.roundToInt()) }.size(with(density) { unit.toDp() }).semantics {
            contentDescription = words
            role = Role.Button
            onClick { click(); true }
            onLongClick("Options") { hold(); true }
        }
    )
    if (hub != null || hubTile != null) Spoken(hubName, Offset.Zero, onHub, onHubHold)
    for (seat in act.disk.seats) key(seat.key) { Spoken(name(seat.key), restOf(act.disk, seat), { onOpen(seat.key) }) { onMenu(seat.key, boxOf(seat.key)) } }

    val ground = colors.bar(backdrop)
    if (act.disk.title.isNotEmpty()) Text(
        act.disk.title, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).background(ground, CircleShape).padding(horizontal = 14.dp, vertical = 4.dp), colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
    )
    // One dot for each disk, which is also a way to get there.
    if (many) Column(Modifier.align(Alignment.CenterEnd).width(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val each = with(density) { (height / all.size).toDp() }.coerceAtMost(24.dp)
        all.forEachIndexed { i, disk ->
            val here = i == page
            Box(Modifier.size(22.dp, each).clickable(role = Role.Tab) { if (i != page) turnTo(i) }.semantics { contentDescription = "Go to ${disk.title}"; selected = here }, Alignment.Center) {
                Box(Modifier.size(if (here) 10.dp else 6.dp).clipHex().background(if (here) colors.primary else colors.onSurface.copy(alpha = .45f)))
            }
        }
    }
}
