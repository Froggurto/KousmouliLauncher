package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Everything a widget's artwork depends on. The picture is drawn again only when this changes. */
data class Scene(
    /** Null for the colors it has by itself. */
    val kind: WidgetKind, val shape: List<Cell>, val color: Blend? = null,
    /** The hour from 0 to 24 for skies, in tenths. */
    val hour: Float = 12f, val month: Int = 1, val weather: Int = 0,
    /** How full something is, from 0 to 1. */
    val level: Float = 0f, val on: Boolean = false,
    /** Whether there is only the color, without a picture. */
    val plain: Boolean = false,
)

/** The largest box of text that fits inside a shape, from the middle of the hexagon it is kept at, in units of the radius. */
fun contentBox(shape: List<Cell>): Rect = boxes.getOrPut(shape) {
    val step = .2f
    val cells = shape.toSet()
    val left = shape.minOf { it.center.x } - 1
    val top = shape.minOf { it.center.y } - 1
    val across = ((shape.maxOf { it.center.x } + 1 - left) / step).toInt() + 1
    val down = ((shape.maxOf { it.center.y } + 1 - top) / step).toInt() + 1
    var best = Rect.Zero
    var most = 0f
    val heights = IntArray(across)
    for (y in 0 until down) {
        for (x in 0 until across) heights[x] = if (Cell.nearest(Offset(left + x * step, top + y * step)) in cells) heights[x] + 1 else 0
        for (x in 0 until across) {
            var high = heights[x]
            var end = x
            while (end < across && heights[end] > 0) {
                high = minOf(high, heights[end])
                val w = (end - x) * step
                val h = (high - 1) * step
                // Long thin strips hold less than their area suggests.
                val worth = minOf(w, h * 5) * minOf(h, w * 1.6f) + w * h * .1f
                if (worth > most + .001f) {
                    most = worth
                    best = Rect(left + x * step, top + (y - high + 1) * step, left + end * step, top + y * step)
                }
                end++
            }
        }
    }
    best
}

private val boxes = HashMap<List<Cell>, Rect>()

/** Draws a scene as the picture for a widget's top face, where [unit] pixels make one hexagon's radius. */
fun paintScene(scene: Scene, unit: Float): HexIcon {
    val outline = joinedOutline(scene.shape, Cell(0, 0))
    val left = outline.minOf { it.x }
    val top = outline.minOf { it.y }
    val w = outline.maxOf { it.x } - left
    val h = outline.maxOf { it.y } - top
    // Even the largest widget stays a sensible size in memory.
    val u = minOf(unit, 1400 / maxOf(w, h))
    val image = ImageBitmap((w * u).toInt().coerceAtLeast(1), (h * u).toInt().coerceAtLeast(1))
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(image.width.toFloat(), image.height.toFloat())) {
        Painting(this, scene, u, outline.map { (it - Offset(left, top)) * u }, contentBox(scene.shape).translate(-left, -top).let { Rect(it.left * u, it.top * u, it.right * u, it.bottom * u) }).draw()
    }
    val bitmap = image.asAndroidBitmap()
    return HexIcon(bitmap, mainColor(bitmap).copy(alpha = scene.color?.alpha ?: 1f))
}

private fun mix(vararg stops: Pair<Float, Color>, at: Float): Color {
    val next = stops.indexOfFirst { it.first >= at }.let { if (it == -1) stops.lastIndex else it }
    if (next == 0) return stops[0].second
    val (from, a) = stops[next - 1]
    val (to, b) = stops[next]
    return lerp(a, b, ((at - from) / (to - from)).coerceIn(0f, 1f))
}

private class Painting(private val to: DrawScope, private val scene: Scene, private val u: Float, private val edge: List<Offset>, private val text: Rect) {
    private val w = to.size.width
    private val h = to.size.height
    private val short = minOf(w, h)
    private val own = scene.color == null
    private val chosen = scene.color?.solid
    /** The color you chose, just as it is, or else the scene's own, dark enough for white words. */
    private val hue = chosen?.middle ?: Color(scene.kind.hue).let { c -> var d = c; while (d.luminance() > .26f) d = lerp(d, Color.Black, .1f); d }
    private val bright = chosen?.ink == Blend.Ink
    /** What its dark places are mixed from. On a color you chose they stay close to it, and on a bright one they are lighter. */
    private val deep = if (own) Color.Black else if (hue.luminance() > .7f) lerp(hue, Color.Black, .09f) else lerp(hue, if (bright) Color.White else Color.Black, .42f)
    /** Lines and glimmers over it. */
    private val spark = if (bright) lerp(hue, Color.Black, .55f) else Color.White
    /** Another color mixed in, far less into one you chose. */
    private fun hint(color: Color, by: Float) = lerp(hue, color, if (own) by else by * .3f)
    private val dice = Random(scene.kind.ordinal * 31 + scene.shape.size)

    fun draw() = with(to) {
        if (scene.plain && chosen != null) return@with drawRect(scene.color!!.brush)
        when (scene.kind) {
            WidgetKind.Clock, WidgetKind.Analog -> sky(scene.hour, clear = true)
            WidgetKind.Weather -> weather()
            WidgetKind.Date, WidgetKind.Month -> season()
            WidgetKind.Search -> constellation()
            WidgetKind.Events -> panes()
            WidgetKind.Note -> paper()
            WidgetKind.Todo -> progress()
            WidgetKind.Countdown -> ring()
            WidgetKind.Music -> record()
            WidgetKind.Battery -> honeycomb()
            WidgetKind.Storage -> cubes()
            WidgetKind.Torch -> beam()
            WidgetKind.Contact -> waves()
            WidgetKind.Photo, WidgetKind.Phone -> wash(lerp(hue, Color.White, .1f), hue)
        }
        // A gradient goes over all of it.
        if (chosen?.second != null) drawRect(chosen.brush, alpha = .6f)
        // A soft shadow behind the words, so they read over any part of the picture.
        if (scene.kind != WidgetKind.Note && scene.kind != WidgetKind.Torch && scene.kind != WidgetKind.Photo) {
            val reach = text.width * .62f
            drawContext.transform.scale(1f, (text.height / text.width).coerceIn(.3f, 2f), text.center)
            drawCircle(Brush.radialGradient(listOf(if (own) Color.Black.copy(alpha = .34f) else hue.copy(alpha = .5f), Color.Transparent), text.center, reach), reach, text.center)
            drawContext.transform.scale(1f, 1 / (text.height / text.width).coerceIn(.3f, 2f), text.center)
        }
        if (scene.color?.isClear == true) drawRect(Color.Black.copy(alpha = scene.color.alpha), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

    private fun wash(top: Color, bottom: Color) = to.drawRect(Brush.verticalGradient(listOf(top, bottom)))
    private fun tinted(color: Color) = if (own) color else lerp(color, hue, .84f)

    private fun hexagon(at: Offset, radius: Float) = Path().apply {
        corners.forEachIndexed { i, p -> (at + p * radius).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
        close()
    }

    private fun glow(at: Offset, radius: Float, color: Color) = to.drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), at, radius), radius, at)

    /** One line of hills, [height] up from the bottom. */
    private fun ridge(height: Float, bumps: Float, color: Color, sharp: Boolean = false) {
        val phase = dice.nextFloat() * 6
        val path = Path().apply {
            moveTo(0f, h)
            for (i in 0..60) {
                val x = i / 60f
                val wave = if (sharp) 1 - kotlin.math.abs(((x * bumps * w / h.coerceAtLeast(1f) + phase) % 2) - 1) * 2
                else sin(x * bumps * w / h * 2.4f + phase) * .6f + sin(x * bumps * w / h * 5.3f + phase * 2) * .3f
                lineTo(x * w, h - h * (height + wave * height * .32f))
            }
            lineTo(w, h)
            close()
        }
        to.drawPath(path, color)
    }

    private fun stars(count: Int, below: Float = .7f) = repeat(count) {
        to.drawCircle(Color.White.copy(alpha = .3f + dice.nextFloat() * .7f), u * (.015f + dice.nextFloat() * .025f), Offset(dice.nextFloat() * w, dice.nextFloat() * h * below))
    }

    /** A sky for the hour, with its sun or moon crossing from left to right. */
    private fun sky(hour: Float, clear: Boolean) {
        fun c(rgb: Long) = Color(0xFF000000 or rgb)
        val top = mix(0f to c(0x070B22), 5f to c(0x141A45), 6.5f to c(0x3B3F82), 9f to c(0x2470BE), 15f to c(0x2470BE), 18f to c(0x384C9A), 19.5f to c(0x2A1F55), 21f to c(0x0B0F2C), 24f to c(0x070B22), at = hour)
        val bottom = mix(0f to c(0x202A5C), 5f to c(0x3B3569), 6.5f to c(0xE8846A), 9f to c(0x74B8E6), 15f to c(0x74B8E6), 18f to c(0xF0A25E), 19.5f to c(0xC2517A), 21f to c(0x2A2F66), 24f to c(0x202A5C), at = hour)
        wash(tinted(top), tinted(bottom))
        val day = hour in 6f..19f
        if (hour < 5.8f || hour > 19.6f) stars((w * h / (u * u) * 2.2f).toInt())
        if (clear) {
            val along = if (day) (hour - 6) / 13 else ((hour + 24 - 19) % 24) / 11
            val at = Offset(w * (.1f + .8f * along), h * (.62f - .42f * sin(along * PI).toFloat()))
            val size = short * .13f
            if (day) {
                glow(at, size * 4, Color(0x88FFE3A0))
                to.drawCircle(mix(6f to c(0xFFB37A), 9f to c(0xFFF0B8), 16f to c(0xFFF0B8), 19f to c(0xFF9A62), at = hour), size, at)
            } else {
                glow(at, size * 3, Color(0x55BFD0FF))
                to.drawCircle(Color(0xFFE9EDFA), size * .8f, at)
                for ((x, y, r) in listOf(Triple(-.3f, -.2f, .2f), Triple(.25f, .15f, .26f), Triple(-.1f, .4f, .13f))) to.drawCircle(Color(0x33556080), size * .8f * r, at + Offset(x, y) * (size * .8f))
            }
        }
        val dark = lerp(tinted(bottom), if (own) Color(0xFF0C1830) else deep, if (day) .55f else .8f)
        ridge(.34f, .9f, lerp(tinted(bottom), dark, .45f))
        ridge(.22f, 1.5f, lerp(tinted(bottom), dark, .75f))
        ridge(.12f, 2.1f, dark)
    }

    private fun cloud(at: Offset, size: Float, color: Color) {
        for ((x, y, r) in listOf(Triple(-.8f, .1f, .5f), Triple(-.25f, -.25f, .68f), Triple(.4f, -.08f, .58f), Triple(.95f, .15f, .4f))) to.drawCircle(color, size * r, at + Offset(x, y) * size)
        to.drawLine(color, at + Offset(-.85f, .32f) * size, at + Offset(1f, .32f) * size, size * .52f, StrokeCap.Round)
    }

    private fun weather() = with(to) {
        val code = scene.weather
        val wet = code in 51..67 || code in 80..82 || code >= 95
        val snow = code in 71..77 || code in 85..86
        val gray = code == 3 || code in 45..48 || wet || snow
        sky(scene.hour, clear = !gray)
        if (gray) drawRect(Color(if (snow) 0xFF8FA6BF else if (code >= 95) 0xFF1D2036 else 0xFF4A5A70).copy(alpha = .62f))
        if (code != 0) repeat(if (gray) 4 else 2) { i ->
            val tone = if (gray) lerp(Color(0xFFB9C6D6), Color(0xFF5C6B80), i / 4f) else Color.White
            cloud(Offset(w * (.18f + .62f * ((i * .37f + .1f) % 1f)), h * (.14f + .1f * (i % 3))), short * (.13f + .035f * (i % 2)), tone.copy(alpha = .78f))
        }
        if (wet) repeat((w * h / (u * u) * 4).toInt()) {
            val at = Offset(dice.nextFloat() * w * 1.1f, h * (.25f + dice.nextFloat() * .75f))
            drawLine(Color(0xAAC4E0FF), at, at + Offset(-.07f, .24f) * u, u * .03f, StrokeCap.Round)
        }
        if (snow) repeat((w * h / (u * u) * 4).toInt()) { drawCircle(Color.White.copy(alpha = .5f + dice.nextFloat() * .5f), u * (.03f + dice.nextFloat() * .05f), Offset(dice.nextFloat() * w, dice.nextFloat() * h)) }
        if (code in 45..48) for (i in 0..5) drawLine(Color.White.copy(alpha = .22f), Offset(w * (i % 2) * .15f, h * (.3f + i * .12f)), Offset(w * (.8f + (i % 2) * .2f), h * (.3f + i * .12f)), h * .06f, StrokeCap.Round)
        if (code >= 95) {
            val at = Offset(w * .7f, h * .2f)
            glow(at + Offset(0f, h * .2f), short * .7f, Color(0x66FFF2B0))
            val bolt = listOf(0f to 0f, -.16f to .3f, -.02f to .3f, -.14f to .62f, .16f to .22f, .02f to .22f, .12f to 0f)
            drawPath(Path().apply { bolt.forEachIndexed { i, (x, y) -> (at + Offset(x, y) * short).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }, Color(0xFFFFE27A))
        }
    }

    /** Mountains in winter, blossom in spring, sea in summer and falling leaves in autumn. */
    private fun season() = with(to) {
        fun c(rgb: Long) = tinted(Color(0xFF000000 or rgb))
        when (scene.month) {
            12, 1, 2 -> {
                wash(c(0x274B7A), c(0x9FC1DC))
                ridge(.62f, .8f, c(0x5C7FA6), sharp = true)
                ridge(.4f, 1.3f, c(0x3F6189), sharp = true)
                ridge(.17f, 1.2f, c(0x86A3C2))
                repeat((w * h / (u * u) * 2.5f).toInt()) { drawCircle(Color.White.copy(alpha = .35f + dice.nextFloat() * .6f), u * (.02f + dice.nextFloat() * .045f), Offset(dice.nextFloat() * w, dice.nextFloat() * h)) }
            }
            in 3..5 -> {
                wash(c(0x5A86C0), c(0xF3C3CF))
                ridge(.4f, .9f, c(0x7FB58B))
                ridge(.2f, 1.6f, c(0x3E8560))
                petals(listOf(0xFFFFD3E0, 0xFFF79DB8, 0xFFFFFFFF))
            }
            in 6..8 -> {
                wash(c(0x1E7FC2), c(0xFFD08A))
                val sun = Offset(w * .74f, h * .4f)
                glow(sun, short * .75f, Color(0xAAFFE9A8))
                drawCircle(Color(0xFFFFF0BE), short * .16f, sun)
                ridge(.38f, 1.4f, c(0x1C88A8))
                ridge(.26f, 2.2f, c(0x13708F))
                ridge(.13f, 1.7f, c(0x0D5672))
            }
            else -> {
                wash(c(0x6B3557), c(0xEE9A52))
                ridge(.5f, .8f, c(0xA84E3C), sharp = true)
                ridge(.3f, 1.4f, c(0x7A3436))
                ridge(.14f, 1.9f, c(0x4C2430))
                petals(listOf(0xFFFFB347, 0xFFE8632B, 0xFFFFD873))
            }
        }
    }

    private fun petals(colors: List<Long>) = repeat((w * h / (u * u) * 1.6f).toInt()) {
        val at = Offset(dice.nextFloat() * w, dice.nextFloat() * h)
        to.drawContext.canvas.save()
        to.drawContext.transform.rotate(dice.nextFloat() * 360, at)
        to.drawOval(Color(colors[it % colors.size]).copy(alpha = .85f), at, Size(u * .17f, u * .09f))
        to.drawContext.canvas.restore()
    }

    /** Night violet with a web of joined points. */
    private fun constellation() = with(to) {
        drawRect(Brush.horizontalGradient(listOf(lerp(hue, deep, .45f), hue, hint(Color(0xFF1FB6C9), .45f))))
        glow(Offset(w * .82f, h * .2f), w * .4f, Color(0x5570F0E0))
        glow(Offset(w * .15f, h * .9f), w * .35f, Color(0x55E070FF))
        for (i in 0..(w / u * 1.3f).toInt()) drawPath(
            hexagon(Offset(dice.nextFloat() * w, dice.nextFloat() * h), u * (.2f + dice.nextFloat() * .65f)), spark.copy(alpha = .07f + dice.nextFloat() * .15f), style = Stroke(u * .025f),
        )
        stars((w * h / (u * u) * 1.6f).toInt(), 1f)
    }

    /** Overlapping see-through hexagons, like stained glass. */
    private fun panes() = with(to) {
        wash(lerp(hue, Color.White, .12f), lerp(hue, deep, .45f))
        repeat(12) { i ->
            val tone = lerp(hue, listOf(Color(0xFFFF7AB8), Color(0xFF6FD6FF), Color.White)[i % 3], if (own) .65f else .3f)
            val at = Offset(dice.nextFloat() * w, dice.nextFloat() * h)
            val shape = hexagon(at, short * (.14f + dice.nextFloat() * .28f))
            drawPath(shape, tone.copy(alpha = if (own) .16f else .35f))
            drawPath(shape, spark.copy(alpha = .16f), style = Stroke(u * .02f))
        }
    }

    private fun paper() = with(to) {
        val sheet = if (own) Color(scene.kind.hue) else hue
        wash(lerp(sheet, Color.White, if (own) .3f else .1f), sheet)
        var y = u * .35f
        while (y < h) {
            drawLine(Color(0x1F3A2A10), Offset(0f, y), Offset(w, y), u * .02f)
            y += u * .46f
        }
        drawLine(Color(0x44D0453A), Offset(text.left - u * .12f, 0f), Offset(text.left - u * .12f, h), u * .025f)
        // Tape at the top and a brush stroke along the bottom.
        drawContext.canvas.save()
        drawContext.transform.rotate(-7f, Offset(w / 2, 0f))
        drawRect(Color(0x66FFFFFF), Offset(w / 2 - u * .6f, -u * .1f), Size(u * 1.2f, u * .42f))
        drawContext.canvas.restore()
        ridge(.09f, 1.8f, lerp(sheet, Color(0xFFB5651D), .3f))
    }

    /** Fills from the left as tasks are done, and throws confetti when all are. */
    private fun progress() = with(to) {
        wash(lerp(hue, deep, if (own) .35f else .6f), lerp(hue, deep, if (own) .6f else .9f))
        val x = w * scene.level
        val wave = Path().apply {
            moveTo(0f, 0f)
            for (i in 0..30) (i / 30f).let { lineTo(x + sin(it * 7) * u * .16f * if (scene.level in .01f..<1f) 1f else 0f, it * h) }
            lineTo(0f, h)
            close()
        }
        if (scene.level > 0) drawPath(wave, Brush.verticalGradient(listOf(hint(Color(0xFF7CF0C8), .35f), hue)))
        var row = 0
        while (row * 1.5f * .3f * u < h + u) {
            var column = 0
            while (column * .52f * u < w + u) {
                drawPath(hexagon(Offset((column + row % 2 * .5f) * .52f, row * .45f) * u, u * .27f), spark.copy(alpha = .05f), style = Stroke(u * .015f))
                column++
            }
            row++
        }
        if (scene.level >= 1f) petals(listOf(0xFFFFD166, 0xFFEF476F, 0xFF6FD6FF, 0xFFFFFFFF))
    }

    /** The widget's own edge, lit as far as the time that has passed. */
    private fun ring() = with(to) {
        wash(hint(Color(0xFF4A2A9A), .4f), lerp(hue, deep, .5f))
        glow(size.center, short * .7f, lerp(hue, Color.White, .3f).copy(alpha = .5f))
        val inset = u * .3f
        // Shrunk toward the middle rather than properly offset, which is close enough for a ribbon.
        val points = edge.map { p -> size.center + (p - size.center).let { Offset(it.x * (1 - 2 * inset / w), it.y * (1 - 2 * inset / h)) } }
        val path = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
        drawPath(path, spark.copy(alpha = .2f), style = Stroke(u * .13f))
        val measure = PathMeasure().apply { setPath(path, false) }
        val lit = Path()
        if (scene.level > 0 && measure.getSegment(0f, measure.length * scene.level, lit, true)) {
            drawPath(lit, Brush.linearGradient(listOf(Color(0xFFFFD98A), Color(0xFFFF8FB8))), style = Stroke(u * .13f, cap = StrokeCap.Round))
            glow(measure.getPosition(measure.length * scene.level), u * .45f, Color(0xCCFFFFFF))
        }
    }

    private fun record() = with(to) {
        drawRect(Brush.horizontalGradient(listOf(hint(Color(0xFFFF4F8B), .45f), hue, hint(Color(0xFF2A3FD0), .5f))))
        val middle = size.center
        for (i in 1..14) drawCircle(spark.copy(alpha = if (i % 3 == 0) .16f else .07f), i * u * .28f, middle, style = Stroke(u * .03f))
        val bars = (w / (u * .2f)).toInt()
        for (i in 0 until bars) {
            val tall = h * (.08f + .3f * (sin(i * .9f) * .5f + .5f) * (.4f + dice.nextFloat() * .6f))
            drawLine(spark.copy(alpha = .2f), Offset((i + .5f) * w / bars, h), Offset((i + .5f) * w / bars, h - tall), u * .1f, StrokeCap.Round)
        }
    }

    /** Small cells over the whole face, in rows. [paint] gets each one's place from left to right, 0 to 1. */
    private fun cells(radius: Float, paint: (Offset, Float) -> Unit) {
        val across = sqrt(3f) * radius
        for (row in 0..(h / (1.5f * radius)).toInt() + 1) for (column in 0..(w / across).toInt() + 1) {
            val at = Offset((column + row % 2 * .5f) * across, row * 1.5f * radius)
            paint(at, (at.x / w).coerceIn(0f, 1f))
        }
    }

    private fun honeycomb() = with(to) {
        val full = scene.level
        val lit = if (!own) lerp(hue, Color.White, .15f) else mix(0f to Color(0xFFD9382F), .2f to Color(0xFFE0632B), .4f to Color(0xFFC99A22), .6f to Color(0xFF2FA866), at = full)
        drawRect(lerp(if (own) lit else hue, deep, .82f))
        cells(u * .25f) { at, place ->
            val on = place <= full
            drawPath(hexagon(at, u * .22f), if (on) lerp(if (own) lit else hue, Color.White, dice.nextFloat() * .28f) else spark.copy(alpha = .09f))
        }
        glow(Offset(w * full, h / 2), h * .8f, lit.copy(alpha = .55f))
    }

    /** Stacked blocks: a hexagon in three shades reads as a cube. */
    private fun cubes() = with(to) {
        drawRect(lerp(hue, deep, .75f))
        val r = u * .3f
        cells(r) { at, place ->
            val used = place <= scene.level
            val base = if (used) hint(Color(0xFF7BE0F0), place * .45f) else lerp(hue, deep, .68f)
            for ((i, tone) in listOf(lerp(base, Color.White, if (used) .32f else .06f), base, lerp(base, deep, if (own) .32f else .5f)).withIndex()) {
                val (a, b, c) = listOf(Triple(5, 0, 1), Triple(5, 4, 3), Triple(1, 2, 3))[i]
                drawPath(Path().apply { for ((k, p) in listOf(Offset.Zero, corners[a], corners[b], corners[c]).withIndex()) (at + p * r * .98f).let { if (k == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }; close() }, tone)
            }
        }
    }

    private fun beam() = with(to) {
        val on = scene.on
        val warm = if (own) Color(scene.kind.hue) else hue
        wash(if (on) lerp(warm, Color.White, .35f) else if (own) Color(0xFF2B3038) else hue, if (on) warm else if (own) Color(0xFF14171C) else lerp(hue, deep, .5f))
        val from = Offset(w / 2, h * .62f)
        for (i in 0 until 12) {
            val angle = (i / 12f * 2 * PI).toFloat()
            drawLine((if (on) Color.White else if (own) warm else spark).copy(alpha = if (on) .55f else .14f), from + Offset(cos(angle), sin(angle)) * short * .36f, from + Offset(cos(angle), sin(angle)) * short, u * .07f, StrokeCap.Round)
        }
        if (on) glow(from, short * .7f, Color(0xDDFFFFFF))
    }

    private fun waves() = with(to) {
        drawRect(Brush.linearGradient(listOf(hint(Color(0xFFFFC46B), .3f), hue, hint(Color(0xFF6A2C70), .55f))))
        val from = Offset(text.left + u * .1f, h * .5f)
        for (i in 1..12) drawCircle(spark.copy(alpha = .26f * .82f.pow(i)), i * u * .34f, from, style = Stroke(u * .05f))
    }
}

/** What a widget's artwork should show right now. */
fun sceneFor(widget: FieldItem.Widget, now: LocalDateTime, weather: Int?, charge: Charge?, space: Pair<Long, Long>?, torch: Boolean): Scene {
    val plain = Scene(widget.kind, widget.shape, widget.color, plain = widget.plain)
    fun hour(at: LocalDateTime) = (at.hour * 10 + at.minute / 6) / 10f
    return when (widget.kind) {
        WidgetKind.Clock -> plain.copy(hour = hour(timeIn(widget.data["zone"], now)))
        WidgetKind.Analog -> plain.copy(hour = hour(now))
        WidgetKind.Weather -> plain.copy(hour = hour(now), weather = weather ?: 1)
        WidgetKind.Date, WidgetKind.Month -> plain.copy(month = now.monthValue)
        WidgetKind.Todo -> readTasks(widget.data["tasks"]).let { tasks -> plain.copy(level = if (tasks.isEmpty()) 0f else tasks.count { it.done } / tasks.size.toFloat()) }
        WidgetKind.Countdown -> plain.copy(level = countdownShare(widget.data["from"], widget.data["date"], now.toLocalDate()))
        WidgetKind.Battery -> plain.copy(level = (charge?.percent ?: 0) / 100f, on = charge?.charging == true)
        WidgetKind.Storage -> plain.copy(level = space?.let { (free, all) -> if (all > 0) Math.round((1 - free.toFloat() / all) * 50) / 50f else 0f } ?: 0f)
        WidgetKind.Torch -> plain.copy(on = torch)
        else -> plain
    }
}
