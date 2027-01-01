package com.workspacehub.launcher

import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Where a grid of hexagons is on screen right now: [unit] pixels to a cell's radius at normal zoom, seen through [plate] from [middle]. */
class GridView(val middle: Offset, val unit: Float, val zoom: Float, val pan: Offset, val plate: HexPlate) {
    fun place(p: Offset) = middle + plate.project(p.x * unit * zoom + pan.x, p.y * unit * zoom + pan.y, plate.radius * BLOCK_HEIGHT)
}

/** What a widget is called in menus and by screen readers. */
val FieldItem.Widget.name get() = data["name"]?.takeIf { kind == WidgetKind.Phone } ?: kind.title

/** Passes touches to the view of another app's widget, or null if it isn't one. [toGrid] turns a point on screen into units of the grid. */
fun relayTo(widgets: PhoneWidgets?, cell: Cell, widget: FieldItem.Widget, cellPixels: Float, toGrid: (Offset) -> Offset): Relay? {
    val view = widget.phoneId?.let { widgets?.viewOf(it) } ?: return null
    val corner = cell.center + widget.place().topLeft
    return Relay(view) { (toGrid(it) - corner) * (cellPixels / widget.shrink()) }
}

/** What the widgets say, laid over their blocks and leaning with them. [lean] is how far the plate leans, and [view] where it is. */
@Composable
fun WidgetLayer(
    widgets: List<Pair<Cell, FieldItem.Widget>>, minute: State<LocalDateTime>, view: () -> GridView, lean: () -> Offset,
    onPress: (Cell) -> Unit, onMenu: (Cell) -> Unit, corner: Float = Feel.now.corner,
) {
    for ((cell, widget) in widgets) key(cell) {
        val phone = widget.kind == WidgetKind.Phone
        val box = if (phone) widget.place() else contentBox(widget.shape)
        val shrink = if (phone) widget.shrink() else 1f
        val (wide, high) = box.width * CELL_DP / shrink to box.height * CELL_DP / shrink
        val at = cell.center + box.center
        val outline = remember(widget.shape, corner) { joinedOutline(widget.shape, Cell(0, 0), corner) }
        val round = widget.data["round"]?.toFloatOrNull() ?: 16f
        val modifier = Modifier.graphicsLayer {
            val now = view()
            val p = now.place(at)
            translationX = p.x - size.width / 2
            translationY = p.y - size.height / 2
            scaleX = now.zoom * shrink
            scaleY = scaleX
            rotationY = lean().x * 17
            rotationX = -lean().y * 17
            if (phone) {
                clip = true
                shape = if (widget.fit == WidgetFit.Whole) RoundedCornerShape((round / shrink).dp) else GenericShape { size, _ ->
                    outline.forEachIndexed { i, p -> val (x, y) = (p.x - box.left) / box.width * size.width to (p.y - box.top) / box.height * size.height; if (i == 0) moveTo(x, y) else lineTo(x, y) }
                    close()
                }
            }
        }.requiredSize(wide.dp, high.dp).semantics(mergeDescendants = true) {
            contentDescription = widget.name
            role = Role.Button
            onClick { onPress(cell); true }
            onLongClick("Options") { onMenu(cell); true }
        }
        if (phone) PhoneFace(widget, wide, high, modifier) else WidgetContent(widget, minute, wide, high, modifier)
    }
}

/** Another app's widget, just as that app draws it. */
@Composable
private fun PhoneFace(widget: FieldItem.Widget, wide: Float, high: Float, modifier: Modifier) {
    val widgets = LocalPhoneWidgets.current
    val context = LocalContext.current
    val id = widget.phoneId
    val there = remember(id) { id != null && widgets?.infoOf(id) != null }
    if (!there || widgets == null) return Box(modifier, Alignment.Center) { Text("This widget is gone. Hold it to remove it.", Modifier.padding(8.dp), Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall) }
    val theme = LocalSkin.current.theme
    val tint = when (widget.data["tint"]) { null -> null; "theme" -> theme.solid.middle.toArgb(); else -> widget.data["tint"]!!.toIntOrNull() }
    Box(modifier) {
        // Touches come through the grid, which also has to tell a tap from a drag.
        AndroidView({ FrameLayout(it) }, Modifier.fillMaxSize()) { frame ->
            if (frame.childCount == 0) widgets.view(id!!, context)?.let { frame.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)) }
            (frame.getChildAt(0) as View?)?.let { PhoneWidgets.tint(it, tint) }
            widgets.fit(id!!, wide.roundToInt(), high.roundToInt())
        }
    }
}

/** The bar for choosing the hexagons of a widget. */
@Composable
fun PlacingBar(placing: Placing?, modifier: Modifier, onCancel: () -> Unit, onPlace: () -> Unit) = RisingBar(placing, modifier.fillMaxWidth()) { shown ->
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Drag over the hexagons it should cover")
                    Text("${shown.cells.size} chosen. Start on a chosen one to take away.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                WordButton(onCancel) { Text("Cancel") }
                MainButton(onPlace, enabled = shown.cells.isNotEmpty()) { Text("Done") }
            }
        }
    }
}
