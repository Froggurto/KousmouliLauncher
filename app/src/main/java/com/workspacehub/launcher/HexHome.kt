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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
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

/** The blank center hexagon with six around it, which lean and wobble toward your finger. */
@Composable
fun HexHome(
    tiles: HomeTiles,
    apps: List<AppEntry>?,
    icons: Map<String, HexIcon>,
    choosing: Choosing?,
    onOpen: (Tile) -> Unit,
    onAdd: (Int) -> Unit,
    onChoose: (Int) -> Unit,
    onCancel: () -> Unit,
    onMenu: (Int) -> Unit,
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
    val radius = minOf(width / 6.3f, height / 7.4f, with(density) { 84.dp.toPx() })
    val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var target by remember { mutableStateOf<Int?>(null) }

    val current by rememberUpdatedState(tiles)
    val waiting by rememberUpdatedState(choosing)
    val open by rememberUpdatedState(onOpen)
    val add by rememberUpdatedState(onAdd)
    val pick by rememberUpdatedState(onChoose)
    val menu by rememberUpdatedState(onMenu)

    fun choose(slot: Int) {
        val tile = current.slots[slot]
        if (waiting != null) pick(slot) else if (tile != null) open(tile) else add(slot)
    }

    fun leanTo(finger: Offset) {
        val raw = (finger - middle) / (radius * 2.2f)
        val far = raw.getDistance()
        scope.launch { lean.animateTo(if (far > 1) raw / far else raw, spring(.55f, 260f)) }
    }

    fun slotAt(finger: Offset) = HexPlate(radius, lean.value).slotAt(finger - middle, radius * BLOCK_HEIGHT)

    Box(
        Modifier.fillMaxSize().pointerInput(radius, middle) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var last = down.position
                var dragged = false
                var held = false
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
                            if (slot != null && current.slots[slot] != null && waiting == null) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                menu(slot)
                                break
                            }
                            continue
                        }
                        val change = event.changes.find { it.id == down.id } ?: break
                        if (change.positionChanged()) {
                            last = change.position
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

    val lifts = List(HOME_SLOTS) { slot ->
        animateFloatAsState(if (target == slot) 1f else 0f, spring(.45f, Spring.StiffnessMediumLow), label = "lift")
    }
    val painter = remember { HexPainter() }
    Canvas(Modifier.fillMaxSize()) {
        val plate = HexPlate(radius, lean.value)
        painter.outline(this, plate, Offset.Zero, Color.White.copy(alpha = .1f))
        // Farthest first, so a nearer block covers the side of the one behind it.
        for (slot in (0 until HOME_SLOTS).sortedBy { plate.center(it).y }) {
            val at = plate.center(slot)
            val lift = lifts[slot].value
            val tile = tiles.slots[slot]
            if (tile != null) painter.tile(this, plate, at, lift, tile, icons, measurer) else {
                val faint = Color.White.copy(alpha = if (choosing != null) .6f else .17f)
                painter.outline(this, plate, at, lerp(faint, Color.White, lift.coerceIn(0f, 1f) * .4f))
            }
        }
    }

    // The finger covers the icon while dragging, so the name shows clear of it.
    val named = target?.let { tiles.slots[it] }
    Column(Modifier.fillMaxWidth().padding(top = 28.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (choosing != null) ChoosingHint(choosing, onCancel) else if (named != null) {
            Text(tileName(named, apps), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        }
    }

    // Invisible, for screen readers: the drawing itself means nothing to them.
    val rest = HexPlate(radius)
    val box = with(density) { (radius * 1.6f).toDp() }
    tiles.slots.forEachIndexed { slot, tile ->
        val at = middle + rest.center(slot) - Offset(radius * .8f, radius * .8f)
        Box(
            Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(box).semantics {
                contentDescription = tile?.let { tileName(it, apps) } ?: "Empty hexagon ${slot + 1}"
                role = Role.Button
                onClick { choose(slot); true }
                if (tile != null) onLongClick("Options") { onMenu(slot); true }
            }
        )
    }
}

@Composable
fun ChoosingHint(choosing: Choosing, onCancel: () -> Unit) =
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (choosing.moving != null) "Tap where it should go" else "Tap a hexagon to fill")
            TextButton(onCancel) { Text("Cancel") }
        }
    }
