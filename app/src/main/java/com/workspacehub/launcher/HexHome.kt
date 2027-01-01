package com.workspacehub.launcher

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
    onMenu: (Int) -> Unit,
    onSwipe: (way: Int) -> Unit,
    modifier: Modifier = Modifier,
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
    val radius = minOf(width / if (two) 9.9f else 6.3f, height / if (two) 10.5f else 7.4f, with(density) { 84.dp.toPx() })
    fun plate(lean: Offset = Offset.Zero) = HexPlate(radius, lean, radius * if (two) 15 else 9)
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var target by remember { mutableStateOf<Int?>(null) }

    val current by rememberUpdatedState(tiles)
    val waiting by rememberUpdatedState(choosing)
    val open by rememberUpdatedState(onOpen)
    val add by rememberUpdatedState(onAdd)
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(hint) { if (hint) { kotlinx.coroutines.delay(2_500); hint = false } }
    val pick by rememberUpdatedState(onChoose)
    val menu by rememberUpdatedState(onMenu)
    val swipe by rememberUpdatedState(onSwipe)

    fun choose(slot: Int) {
        val tile = current.slots[slot]
        if (waiting != null) pick(slot) else if (tile != null) open(tile) else hint = true
    }

    fun leanTo(finger: Offset) {
        val raw = (finger - middle) / (radius * if (two) 4f else 2.2f)
        val far = raw.getDistance()
        scope.launch { lean.animateTo(if (far > 1) raw / far else raw, spring(.55f, 260f)) }
    }

    fun slotAt(finger: Offset) = plate(lean.value).slotAt(finger - middle, radius * BLOCK_HEIGHT, slots)

    Box(
        Modifier.fillMaxSize().pointerInput(radius, middle, slots) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var last = down.position
                var dragged = false
                var held = false
                val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                // From the middle, a quick move onto an app means that app.
                val fromMiddle = (down.position - middle).getDistance() < radius
                target = slotAt(last)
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
                                if (current.slots[slot] != null) menu(slot) else add(slot)
                                break
                            }
                            continue
                        }
                        val change = event.changes.find { it.id == down.id } ?: break
                        if (change.positionChanged()) {
                            last = change.position
                            speed.addPosition(change.uptimeMillis, last)
                            if ((last - down.position).getDistance() > viewConfiguration.touchSlop) dragged = true
                            leanTo(last)
                            val over = slotAt(last)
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
                            if (waiting == null && !held && sideways(moved) && (!onApp || !fromMiddle && flicked(moved, speed.calculateVelocity().x))) {
                                swipe(if (moved.x < 0) 1 else -1)
                                break
                            }
                            // A drag that ends on an empty hexagon is a change of mind, not a request to fill it.
                            if (slot != null && (!dragged || current.slots[slot] != null || waiting != null)) choose(slot)
                            break
                        }
                        change.consume()
                    }
                } finally {
                    target = null
                    // Loosely sprung, so it rocks a few times before it settles.
                    scope.launch { lean.animateTo(Offset.Zero, spring(.28f, 190f)) }
                }
            }
        }
    )

    val lifts = List(slots) { slot ->
        animateFloatAsState(if (target == slot) 1f else 0f, spring(.45f, Spring.StiffnessMediumLow), label = "lift")
    }
    // Each block rises out of the plate when it arrives.
    val rises = List(slots) { slot -> key(slot, tiles.slots[slot]) { remember { Animatable(0f) }.also { LaunchedEffect(Unit) { kotlinx.coroutines.delay(60L + slot * 35); it.animateTo(1f, spring(.55f, 170f)) } } } }
    val painter = rememberPainter()
    // The outlines shift from one of the wallpaper's colors to the other down the screen.
    val outlines = LocalSkin.current.outlines ?: MaterialTheme.colorScheme.run { Blend(primary.toArgb(), tertiary.toArgb(), 180) }
    val spread = (radius * if (two) 8 else 5).let { Size(it, it) }
    fun ink(at: Offset) = outlines.at(.5f + at.x / spread.width, .5f + at.y / spread.height, spread)
    val behind = if (backdrop) MaterialTheme.colorScheme.surface.copy(alpha = .28f) else Color.Transparent
    Canvas(Modifier.fillMaxSize()) {
        val plate = plate(lean.value)
        painter.outline(this, plate, Offset.Zero, ink(Offset.Zero).copy(alpha = if (backdrop) .5f else .16f), behind)
        // Farthest first, so a nearer block covers the side of the one behind it.
        for (slot in (0 until slots).sortedBy { plate.depth(plate.center(it)) }) {
            val at = plate.center(slot)
            val lift = lifts[slot].value - (1 - rises[slot].value) * 1.8f
            val tile = tiles.slots[slot]
            if (tile != null) painter.tile(this, plate, at, lift, tile, icons, measurer) else {
                val ink = ink(at)
                val faint = ink.copy(alpha = if (choosing != null) (if (backdrop) .95f else .6f) else if (backdrop) .75f else .28f)
                painter.outline(this, plate, at, lerp(faint, ink, lift.coerceIn(0f, 1f) * .4f), behind)
            }
        }
    }

    // The finger covers the icon while dragging, so the name shows clear of it.
    val named = target?.let { tiles.slots[it] }
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = TOP_CONTROLS + 12.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Hint(choosing != null) { ChoosingHint(onCancel) }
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
        val at = middle + rest.center(slot) - Offset(radius * .8f, radius * .8f)
        Box(
            Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(box).semantics {
                contentDescription = tile?.let { tileName(it, apps) } ?: "Empty hexagon ${slot + 1}"
                role = Role.Button
                onClick { if (tile == null && waiting == null) onAdd(slot) else choose(slot); true }
                onLongClick(if (tile != null) "Options" else "Add") { if (tile != null) onMenu(slot) else onAdd(slot); true }
            }
        )
    }
}

@Composable
fun ChoosingHint(onCancel: () -> Unit) =
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tap where it should go")
            TextButton(onCancel) { Text("Cancel") }
        }
    }
