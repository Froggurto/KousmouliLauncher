package com.workspacehub.launcher

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** What is under the finger on its way to another hexagon: a tile or a widget from [from], now [at] this point on screen and [over] this hexagon. */
data class Carried(val from: Cell, val tile: Tile?, val widget: FieldItem.Widget?, val at: Offset, val over: Cell?, val finger: Offset = at)

/**
 * Follows the finger after its hold opened a menu. Once it moves, [onStart] closes that and [onMove] gets every place the finger comes to.
 * Returns where it let go, or null if it never moved or the gesture was taken away.
 */
suspend fun AwaitPointerEventScope.carry(down: PointerInputChange, onStart: () -> Unit, onMove: (Offset) -> Unit): Offset? {
    val held = currentEvent.changes.find { it.id == down.id }?.position ?: down.position
    var going = false
    while (true) {
        val change = awaitPointerEvent().changes.find { it.id == down.id } ?: return null
        // A hand is never quite still while it waits for the menu.
        if (!going && (change.position - held).getDistance() > viewConfiguration.touchSlop * 1.5f) { going = true; onStart() }
        if (change.isConsumed && !change.pressed) return null
        if (going) onMove(change.position)
        change.consume()
        if (!change.pressed) return change.position.takeIf { going }
    }
}

/** The smallest space around hexagons of this [radius]. */
fun boxAround(centers: List<Offset>, radius: Float) = Rect(centers.minOf { it.x } - radius * .87f, centers.minOf { it.y } - radius, centers.maxOf { it.x } + radius * .87f, centers.maxOf { it.y } + radius)

/** Whether something has been held over the app at [over] long enough to go into a folder with it rather than trade places. */
@Composable
fun rememberInto(over: Cell?): Boolean {
    var into by remember(over) { mutableStateOf(false) }
    LaunchedEffect(over) { if (over != null) { delay(650); into = true } }
    return into
}

/** Says what letting go would do. [there] is what is under the finger. */
@Composable
fun DropHint(carried: Carried?, into: Boolean, there: Tile?, apps: List<AppEntry>?) = Hint(carried != null) {
    val name = there?.let { tileName(it, apps) }
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Text(
            when { carried == null || carried.over == null -> "Let go to put it back"; carried.over == carried.from -> "Drag it to another hexagon"; carried.widget != null || there == null -> "Let go to put it here"
                into && there is Tile.Folder -> "Let go to put it in $name"; into -> "Let go to make a folder with $name"; else -> "Let go to trade places with $name" },
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}
