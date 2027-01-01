package com.workspacehub.launcher

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.WeakHashMap
import kotlin.math.sqrt

/** Whether blocks have light catching their edge, from Settings. */
val LocalShine = staticCompositionLocalOf { true }

/** A painter with the chosen shine and font. */
@Composable
fun rememberPainter(): HexPainter {
    val shine = LocalShine.current
    val font = LocalSkin.current.font
    val glass = LocalGlass.current
    return remember(shine, font, glass) { HexPainter(shine, font, glass) }
}

/** Draws hexagons, reusing its objects so that animation doesn't churn memory. */
class HexPainter(private val shine: Boolean = true, private val font: FontFamily? = null, private val glass: Glass = Glass()) {
    private val through = glass.picture?.let { BitmapShader(it, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR) }
    private val inner = Path()
    private val path = Path()
    private val wall = Path()
    private val matrix = Matrix()
    private val face = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaders = WeakHashMap<HexIcon, BitmapShader>()
    private val badges = WeakHashMap<HexIcon, BitmapShader>()

    private fun ring(plate: HexPlate, at: Offset, z: Float, shape: List<Offset>, scale: Float): List<Offset> =
        shape.map { plate.project(at.x + it.x * scale, at.y + it.y * scale, z) }

    private fun Path.trace(points: List<Offset>, center: Offset) {
        rewind()
        points.forEachIndexed { i, p ->
            if (i == 0) moveTo(center.x + p.x, center.y + p.y) else lineTo(center.x + p.x, center.y + p.y)
        }
        close()
    }

    /** An empty hexagon, level with the blocks' top faces. */
    fun outline(scope: DrawScope, plate: HexPlate, at: Offset, color: Color, behind: Color = Color.Transparent) = with(scope) {
        path.trace(ring(plate, at, plate.radius * BLOCK_HEIGHT, HexPlate.outline, plate.radius * .97f), size.center)
        drawPath(path, Color.White.copy(alpha = .015f))
        // Over a picture, a tint and a soft edge of the opposite shade keep the line visible.
        if (behind.alpha > 0) {
            drawPath(path, behind.copy(alpha = behind.alpha * .5f))
            drawPath(path, behind, style = Stroke(3.5.dp.toPx()))
        }
        drawPath(path, color, style = Stroke(1.2.dp.toPx()))
    }

    /** Whatever [tile] is, as a block. */
    fun tile(scope: DrawScope, plate: HexPlate, at: Offset, lift: Float, tile: Tile, icons: Map<String, HexIcon>, measurer: TextMeasurer) {
        val icon = tile.iconKey?.let(icons::get)
        val fill = when (tile) { is Tile.Link -> tile.color; is Tile.Folder -> tile.color; is Tile.App -> Blend(0xFF30353B.toInt()) }
        val color = icon?.color ?: fill.middle
        block(scope, plate, at, lift, color, icon, fill = fill.takeIf { icon == null })
        if (tile is Tile.Folder) {
            // One in the middle and six around it, as on the home tab, and fewer are moved to the middle together.
            val held = tile.tiles.take(7)
            val places = held.indices.map { i -> if (i == 0) Offset.Zero else ((60 * i - 30) * (Math.PI / 180)).let { Offset(kotlin.math.sin(it).toFloat(), -kotlin.math.cos(it).toFloat()) } * (plate.radius * .5f) }
            val center = places.fold(Offset.Zero) { sum, it -> sum + it } / maxOf(1, held.size).toFloat()
            return held.forEachIndexed { i, held -> small(scope, plate, at + places[i] - center, topOf(plate, lift), plate.radius * .255f, held.iconKey?.let(icons::get), if (held is Tile.Link) held.color.middle else Color(0xFF30353B), (held as? Tile.Link)?.name.orEmpty(), measurer) }
        }
        // An app that came with a preset but isn't on this phone shows its first letter, in gray.
        val name = if (tile is Tile.Link) tile.name else (tile as? Tile.App)?.label
        if (icon == null && name != null) with(scope) {
            val ink = fill.on(glass.tone).let { if (it.middle.luminance() > .6f) Color.Black else Color.White }
            val drawn = measurer.measure(name.take(1).uppercase(), TextStyle(ink, (plate.radius * .8f / density / fontScale).sp, FontWeight.Medium, fontFamily = font))
            val middle = size.center + plate.project(at.x, at.y, topOf(plate, lift))
            drawText(drawn, topLeft = middle - Offset(drawn.size.width / 2f, drawn.size.height / 2f))
        }
        val chat = (tile as? Tile.Link)?.chat ?: return
        badge(scope, plate, at + Offset(plate.radius * .52f, plate.radius * .56f), topOf(plate, lift), icons[tile.badgeKey], chat, measurer)
    }

    /** The small mark on a contact that says which app it opens. */
    private fun badge(scope: DrawScope, plate: HexPlate, at: Offset, top: Float, icon: HexIcon?, chat: ChatApp, measurer: TextMeasurer) {
        path.trace(ring(plate, at, top, HexPlate.outline, plate.radius * .33f * 1.14f), scope.size.center)
        scope.drawPath(path, Color(0xFF14171A))
        small(scope, plate, at, top, plate.radius * .33f, icon, Color(chat.color), chat.title, measurer)
    }

    /** A small flat hexagon lying on a block, with an icon or else the first letter of [name]. */
    private fun small(scope: DrawScope, plate: HexPlate, at: Offset, top: Float, r: Float, icon: HexIcon?, color: Color, name: String, measurer: TextMeasurer) = with(scope) {
        val c = size.center
        path.trace(ring(plate, at, top, HexPlate.simpleOutline, r), c)
        if (icon != null) drawIntoCanvas { canvas ->
            val shader = badges.getOrPut(icon) { BitmapShader(icon.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            val side = icon.bitmap.width.toFloat()
            val to = listOf(-r to -r, r to -r, r to r, -r to r).flatMap { (x, y) -> (c + plate.project(at.x + x, at.y + y, top)).let { listOf(it.x, it.y) } }
            matrix.setPolyToPoly(floatArrayOf(0f, 0f, side, 0f, side, side, 0f, side), 0, to.toFloatArray(), 0, 4)
            shader.setLocalMatrix(matrix)
            face.shader = shader
            canvas.nativeCanvas.drawPath(path.asAndroidPath(), face)
        } else {
            drawPath(path, color)
            val drawn = measurer.measure(name.take(1).uppercase(), TextStyle(if (color.luminance() > .6f) Color.Black else Color.White, (r / density / fontScale).sp, FontWeight.Bold, fontFamily = font))
            drawText(drawn, topLeft = c + plate.project(at.x, at.y, top) - Offset(drawn.size.width / 2f, drawn.size.height / 2f))
        }
    }

    private fun topOf(plate: HexPlate, lift: Float) = plate.radius * (BLOCK_HEIGHT + lift * .55f * if (lift > 0) BLOCK_HEIGHT.coerceAtLeast(.16f) else BLOCK_HEIGHT).coerceAtLeast(0f)

    /**
     * A solid block with [picture], or plain [color], on its top face. [shape] is its outline,
     * clockwise, where [scale] pixels make one unit.
     */
    fun block(
        scope: DrawScope, plate: HexPlate, at: Offset, lift: Float, color: Color, picture: HexIcon?,
        shape: List<Offset> = HexPlate.outline, scale: Float = plate.radius, glow: Boolean = true,
        /** A color or gradient to use in place of [color] when there is no picture. */
        fill: Blend? = null,
    ) = with(scope) {
        val single = shape === HexPlate.outline || shape === HexPlate.simpleOutline
        val r = plate.radius
        val top = topOf(plate, lift)
        val base = ring(plate, at, 0f, shape, scale)
        val rim = ring(plate, at, top, shape, scale)
        val c = size.center

        // A gradient across the screen gives each block the colors of the place it is at.
        val flow = picture?.flow
        fun across(p: Offset) = flow!!.at((c.x + p.x) / size.width, (c.y + p.y) / size.height, size)

        val left = shape.minOf { it.x } * scale
        val right = shape.maxOf { it.x } * scale
        val high = shape.minOf { it.y } * scale
        val low = shape.maxOf { it.y } * scale

        val clear = flow?.isClear ?: ((picture?.edge ?: fill?.middle ?: color).alpha < .98f)
        // A gradient of its own goes from corner to corner.
        val own = fill?.takeIf { picture == null }
        fun within(p: Offset) = own!!.at((p.x - left) / (right - left), (p.y - high) / (low - high), Size(right - left, low - high))

        // A faint pool of the block's own color on the black around it.
        if (glow && !clear) {
            val foot = c + plate.project(at.x + (left + right) / 2, at.y + (high + low) / 2 + r * .35f, 0f)
            val pool = (if (flow != null) across(rim[0]) else color).copy(alpha = .22f + .12f * lift.coerceIn(0f, 1f))
            val reach = Offset((right - left) / 2 + r * .6f, (low - high) / 2 + r * .45f)
            withTransform({ scale(reach.x / reach.y, 1f, foot) }) {
                drawCircle(Brush.radialGradient(listOf(pool, Color.Transparent), foot, reach.y), reach.y, foot)
            }
        }

        if (clear) glassy(plate, at, top, base, rim, shape, scale, flow?.middle ?: picture?.edge ?: own?.middle ?: color)
        else {
        // Sides: one thin strip per outline step, lit from the upper left. Very dark icons get
        // lighter sides, or the height would vanish against the black.
        fun sideOf(edge: Color) = if (edge.red + edge.green + edge.blue < .6f) lerp(edge, Color(0xFF9AA3AD), .3f) else edge
        val plain = sideOf(picture?.edge ?: color)
        // A single block's sides carry on the color that meets them, such as each end of a gradient.
        val rims = picture?.rims?.takeIf { single && it.isNotEmpty() }
        for (i in rim.indices) {
            val next = (i + 1) % rim.size
            val edge = rim[next] - rim[i]
            val drop = base[i] - rim[i]
            if (edge.x * drop.y - edge.y * drop.x >= 0) continue // Faces away.
            val spill = edge / edge.getDistance() * 1.5f // Overlap the next strip so no hairline shows between them.
            wall.trace(listOf(rim[i], rim[next] + spill, base[next] + spill, base[i]), c)
            val step = (shape[next] - shape[i]).let { it / it.getDistance() }
            val side = if (flow != null) sideOf(across(rim[i])) else if (own?.second != null) sideOf(within(shape[i] * scale)) else if (rims == null) plain else sideOf(rims[i * rims.size / rim.size])
            drawPath(wall, lerp(Color.Black, side, .61f - step.y * .17f + step.x * .15f))
        }
        }

        path.trace(rim, c)
        if (flow != null) drawPath(path, flow.brush)
        if (picture != null) drawIntoCanvas { canvas ->
            val shader = shaders.getOrPut(picture) { BitmapShader(picture.loose ?: picture.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            // Crop the picture evenly to the block's proportions.
            val w = picture.bitmap.width.toFloat()
            val h = picture.bitmap.height.toFloat()
            val fit = minOf(w / (right - left), h / (low - high))
            val x = (w - (right - left) * fit) / 2
            val y = (h - (low - high) * fit) / 2
            // A single hexagon's picture was drawn as a square around it, not cropped to its sides.
            val sides = if (single) floatArrayOf(-r, -r, r, r) else floatArrayOf(left, high, right, low)
            val from = if (single) floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h) else floatArrayOf(x, y, w - x, y, w - x, h - y, x, h - y)
            val to = listOf(sides[0] to sides[1], sides[2] to sides[1], sides[2] to sides[3], sides[0] to sides[3])
                .flatMap { (px, py) -> (c + plate.project(at.x + px, at.y + py, top)).let { listOf(it.x, it.y) } }
            matrix.setPolyToPoly(from, 0, to.toFloatArray(), 0, 4)
            shader.setLocalMatrix(matrix)
            face.shader = shader
            canvas.nativeCanvas.drawPath(path.asAndroidPath(), face)
        } else if (own?.second != null) drawPath(path, own.brushIn(c + plate.project(at.x + left, at.y + high, top), c + plate.project(at.x + right, at.y + low, top)))
        else drawPath(path, own?.middle ?: color)

        if (clear) gleam(plate, at, top, base, rim, scale)
        if (!shine && !clear) return@with
        // Light catching the upper edge.
        val y = c.y + plate.project(at.x, at.y, top).y
        val light = listOf(Color.White.copy(alpha = .55f), Color.White.copy(alpha = .08f))
        drawPath(path, Brush.verticalGradient(light, y + high, y + low * .7f), style = Stroke(1.2.dp.toPx()))
    }

    /** Draws the background seen through [shape], [zoom] times smaller around [center]. */
    private fun DrawScope.look(shape: Path, zoom: Float, center: Offset) {
        val shader = through ?: return
        matrix.cover(glass.picture!!, size, zoom, center)
        shader.setLocalMatrix(matrix)
        face.shader = shader
        drawIntoCanvas { it.nativeCanvas.drawPath(shape.asAndroidPath(), face) }
    }

    /**
     * What is behind a block of glass: the background, blurred, larger through the middle and bent more and more toward the edge.
     * The sides go on from where the top stops, so that both look like one piece. [tint] is the color of the sides.
     */
    private fun DrawScope.glassy(plate: HexPlate, at: Offset, top: Float, base: List<Offset>, rim: List<Offset>, shape: List<Offset>, scale: Float, tint: Color) {
        val c = size.center
        val middle = shape.fold(Offset.Zero) { sum, p -> sum + p } / shape.size.toFloat() * scale
        val center = c + plate.project(at.x + middle.x, at.y + middle.y, top)
        // All strips that can be seen, as one shape, so that no line shows between them.
        wall.rewind()
        for (i in rim.indices) {
            val next = (i + 1) % rim.size
            val edge = rim[next] - rim[i]
            val drop = base[i] - rim[i]
            if (edge.x * drop.y - edge.y * drop.x >= 0) continue
            (c + rim[i]).let { wall.moveTo(it.x, it.y) }
            for (p in listOf(rim[next], base[next], base[i])) (c + p).let { wall.lineTo(it.x, it.y) }
            wall.close()
        }
        look(wall, 1 + .95f * glass.bend, center)
        val (left, right) = c.x + rim.minOf { it.x } to c.x + rim.maxOf { it.x }
        drawPath(wall, tint)
        drawPath(wall, Brush.horizontalGradient(listOf(Color.White.copy(alpha = .16f), Color.Black.copy(alpha = .1f), Color.Black.copy(alpha = .3f)), left, right))

        path.trace(rim, c)
        if (through == null) return
        if (glass.bend == 0f) return look(path, 1f, center)
        for (step in 0..STEPS) {
            val near = 1 - .42f * step / STEPS
            val t = 1 - step / STEPS.toFloat()
            inner.trace(shape.map { p -> (middle + (p * scale - middle) * near).let { plate.project(at.x + it.x, at.y + it.y, top) } }, c)
            look(inner, 1 + glass.bend * (-.22f + .87f * t * t), center)
        }
    }

    /** Light on a block of glass: a sheen from the upper left, and bright lines where the top meets the sides and along the foot. */
    private fun DrawScope.gleam(plate: HexPlate, at: Offset, top: Float, base: List<Offset>, rim: List<Offset>, scale: Float) {
        val c = size.center
        val middle = c + plate.project(at.x, at.y, top)
        drawPath(path, Brush.linearGradient(listOf(Color.White.copy(alpha = .26f), Color.White.copy(alpha = .03f), Color.White.copy(alpha = .1f)), middle - Offset(scale, scale) * .8f, middle + Offset(scale, scale) * .8f))
        for (i in rim.indices) {
            val next = (i + 1) % rim.size
            val edge = rim[next] - rim[i]
            val drop = base[i] - rim[i]
            if (edge.x * drop.y - edge.y * drop.x >= 0) continue
            drawLine(Color.White.copy(alpha = .6f), c + rim[i], c + rim[next], 1.1.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White.copy(alpha = .22f), c + base[i], c + base[next], .9.dp.toPx(), StrokeCap.Round)
        }
    }

    /** Something flat in [fill], around [center], with the blurred background behind it if that is see-through. */
    fun flat(scope: DrawScope, shape: Path, fill: Blend, from: Offset, to: Offset) = with(scope) {
        if (fill.isClear) look(shape, 1f, center)
        drawPath(shape, fill.brushIn(from, to))
        if (fill.isClear) drawPath(shape, Color.White.copy(alpha = .22f), style = Stroke(1.dp.toPx()))
    }

    private companion object { const val STEPS = 15 }
}

/** The outline of several joined hexagons as one rounded shape, clockwise, in units of the cell radius. */
fun joinedOutline(cells: List<Cell>, from: Cell): List<Offset> = outlines.getOrPut(Triple(cells.map { Cell(it.q - from.q, it.r - from.r) }, Feel.now.gap, Feel.now.corner)) {
    if (outlines.size > 300) outlines.clear()
    val set = cells.toSet()
    val sides = cells.flatMap { cell ->
        (0 until 6).filter { cell.neighbor(it) !in set }.map { i ->
            val center = cell.center - from.center
            center + corners[i] to center + corners[(i + 1) % 6]
        }
    }.toMutableList()
    // Follow the outer sides end to end, starting from one at the very top, until they meet again.
    val loop = mutableListOf(sides.minBy { it.first.y }.also(sides::remove))
    while ((loop.last().second - loop[0].first).getDistanceSquared() > .01f)
        loop += sides.removeAt(sides.indices.minBy { (sides[it].first - loop.last().second).getDistanceSquared() })
    val points = loop.map { it.first }
    fun unit(p: Offset) = p / p.getDistance()
    fun outward(a: Offset, b: Offset) = unit(b - a).let { Offset(it.y, -it.x) }
    // Pull in by the same gap that separate hexagons leave.
    val gap = (1 - 1 / HexPlate.GAP) * sqrt(3f) / 2
    val inner = points.indices.map { i ->
        val before = outward(points[(i + points.size - 1) % points.size], points[i])
        val after = outward(points[i], points[(i + 1) % points.size])
        points[i] - (before + after) / (1 + before.x * after.x + before.y * after.y) * gap
    }
    roundCorners(inner)
}

private val outlines = HashMap<Triple<List<Cell>, Float, Float>, List<Offset>>()
