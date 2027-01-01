package com.workspacehub.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How many rings of hexagons hold [count] things around a middle one. */
fun ringsFor(count: Int): Int = generateSequence(1) { it + 1 }.first { 3 * it * (it + 1) >= count }

/** The hexagons around a middle one, ring by ring, each clockwise from the upper right. */
fun around(rings: Int): List<Cell> = Cell.all(rings + 1).filter { it.ring > 0 }.sortedWith(compareBy({ it.ring }, { cell -> cell.center.let { (Math.toDegrees(atan2(it.x, -it.y).toDouble()) + 359.9) % 360 } }))

/**
 * An open folder: a honeycomb that grows out of its own hexagon, [from] where you touched it. The middle is the folder itself, which closes it again.
 * Holding the middle or something in it offers more.
 */
@Composable
fun FolderView(
    folder: Tile.Folder, from: Offset?, apps: List<AppEntry>?, icons: Map<String, HexIcon>, onClose: () -> Unit, onOpen: (Tile) -> Unit, onTakeOut: (Tile) -> Unit, onEdit: () -> Unit, onAdd: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val grown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, spring(.66f, 240f * Feel.now.speed)) }
    /** What was held, and where it is. Null for the folder itself. */
    var held by remember { mutableStateOf<Pair<Tile?, Rect>?>(null) }
    val painter = rememberPainter()
    val measurer = rememberTextMeasurer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = (grown.value * 1.6f).coerceIn(0f, 1f) }.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close folder", onClick = onClose).semantics { paneTitle = folder.name }) {
        Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black.copy(alpha = .78f)) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().onGloballyPositioned { origin = it.positionInRoot() }) {
        val wide = constraints.maxWidth.toFloat()
        val high = constraints.maxHeight.toFloat()
        val rings = ringsFor(folder.tiles.size)
        val density = LocalDensity.current
        // As large as on the home tab, unless there are too many.
        val cell = minOf(with(density) { 54.dp.toPx() }, (wide - with(density) { 20.dp.toPx() }) / (sqrt(3f) * (2 * rings + 1)), high / (3 * rings + 3))
        val cells = remember(rings) { around(rings) }
        val reach = Offset(cell * sqrt(3f) * (rings + .5f), cell * (1.5f * rings + 1)) + Offset(8f, 8f)
        // Around its own hexagon, as far as the screen has room.
        val middle = (from?.minus(origin) ?: Offset(wide / 2, high / 2)).let { Offset(it.x.coerceIn(reach.x, maxOf(reach.x, wide - reach.x)), it.y.coerceIn(reach.y, maxOf(reach.y, high - reach.y))) }
        val start = from?.minus(origin) ?: middle
        fun grownAt(ring: Int) = ((grown.value * 1.3f - .15f * ring).coerceAtLeast(0f) / (1.3f - .15f * ring))
        val line = MaterialTheme.colorScheme.onSurface
        Canvas(Modifier.fillMaxSize()) {
            val out = cells.withIndex().groupBy { it.value.ring }
            fun put(ring: Int, draw: (HexPlate, (Offset) -> Offset) -> Unit) {
                val g = grownAt(ring)
                if (g <= .02f) return
                val plate = HexPlate(cell / HexPlate.GAP * g.coerceAtLeast(.05f))
                draw(plate) { at -> plate.unproject(start + (middle + at * cell - start) * g - size.center) }
            }
            // From the top down, since each one covers the sides of those above it.
            val all = out.toSortedMap().values.flatten().sortedBy { it.value.center.y }
            for ((i, place) in all) put(place.ring) { plate, spot ->
                val at = spot(place.center)
                val tile = folder.tiles.getOrNull(i)
                if (tile != null) painter.tile(this, plate, at, 0f, tile, icons, measurer) else {
                    val shape = Path().apply { HexPlate.outline.forEachIndexed { k, p -> (size.center + plate.project(at.x + p.x * plate.radius * .96f, at.y + p.y * plate.radius * .96f, plate.radius * BLOCK_HEIGHT)).let { if (k == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
                    val c = size.center + plate.project(at.x, at.y, plate.radius * BLOCK_HEIGHT)
                    val room = Offset(plate.radius, plate.radius)
                    drawPath(shape, folder.color.clear(folder.color.alpha * .2f).brushIn(c - room, c + room))
                    // The first empty one is for adding.
                    if (i == folder.tiles.size) for (way in listOf(Offset(1f, 0f), Offset(0f, 1f))) drawLine(Color.White.copy(alpha = .8f), c - way * plate.radius * .24f, c + way * plate.radius * .24f, 2.dp.toPx(), StrokeCap.Round)
                }
            }
            val plate = HexPlate(cell / HexPlate.GAP)
            painter.block(this, plate, plate.unproject(start + (middle - start) * grownAt(0) - size.center), .35f, folder.color.middle, null, fill = folder.color)
        }
        /** A place to touch. */
        @Composable fun Touch(at: Offset, name: String, label: String, onHold: (() -> Unit)?, onTap: () -> Unit, content: @Composable () -> Unit = {}) {
            val side = with(density) { (cell * 1.66f).toDp() }
            Box(
                Modifier.offset { (at - Offset(cell, cell) * .83f).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }.size(side).clipHex()
                    .combinedClickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = label, onLongClickLabel = "Options", onLongClick = onHold, onClick = onTap).semantics(mergeDescendants = true) { contentDescription = name }, Alignment.Center,
            ) { content() }
        }
        fun box(at: Offset) = (at + origin).let { Rect(it.x - cell * .8f, it.y - cell * .9f, it.x + cell * .8f, it.y + cell * .9f) }
        Touch(middle, "Close ${folder.name}", "Close", { held = null to box(middle) }, onClose) {
            Text(
                folder.name, Modifier.fillMaxWidth(.82f).graphicsLayer { alpha = grown.value.coerceIn(0f, 1f); translationY = -cell * .06f }, folder.color.on(LocalGlass.current.tone).ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge,
                // Small enough that its longest word stays whole.
                fontSize = (with(density) { cell.toDp() }.value * 1.9f / (folder.name.split(' ').maxOf { it.length }).coerceAtLeast(7)).coerceAtMost(14f).let { (it / density.fontScale).sp }, lineHeight = 1.15.em,
            )
        }
        for ((i, place) in cells.withIndex()) {
            val at = middle + place.center * cell
            val tile = folder.tiles.getOrNull(i)
            if (tile != null) key(i) { Touch(at, tileName(tile, apps), "Open", { held = tile to box(at) }, { onOpen(tile) }) }
            else if (i == folder.tiles.size) key(i) { Touch(at, "Add to ${folder.name}", "Add", null, onAdd) }
        }
    }
    held?.let { (tile, at) ->
        if (tile == null) PopMenu(folder.name, at, { held = null }) {
            MenuAction("Name and color", "palette") { held = null; onEdit() }
            MenuAction("Add to it", "plus") { held = null; onAdd() }
        } else if (tile in folder.tiles) PopMenu(tileName(tile, apps), at, { held = null }) { MenuAction("Take it out", "archive") { held = null; onTakeOut(tile) } }
    }
}

/** Names a folder and chooses its color. */
@Composable
fun FolderForm(old: Tile.Folder, onClose: () -> Unit, onSave: (Tile.Folder) -> Unit) = PopMenu("Folder", null, onClose, wide = true) {
    var name by remember { mutableStateOf(old.name) }
    var color by remember { mutableStateOf(old.color) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        BlendChoice(color, null, null, title = "Fill color") { to -> to?.let { color = it } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClose) { Text("Cancel") }
            MainButton({ onSave(old.copy(name = name.trim(), color = color)) }, enabled = name.isNotBlank()) { Text("Save") }
        }
    }
}
