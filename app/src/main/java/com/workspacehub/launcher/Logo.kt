package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.os.Build
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How one icon should look: the color around it, or null for one that suits it, and how far it is zoomed in.
 * With a [second] color, [fill] shifts into it toward [angle], in degrees clockwise from up.
 */
data class IconStyle(
    val fill: Int? = null, val zoom: Float = 1f, val second: Int? = null, val angle: Int = 180,
    /** Keeps the icon's own round or square background even on a chosen color. */
    val keep: Boolean = false,
    /** Whether its own colors go on to the sides, or null to do so where it looks right. */
    val carry: Boolean? = null,
    /** The name of a [Symbol] or the key of a [Glyph] to show instead, [ORIGINAL] for the app's own icon, or null to do as Settings says. */
    val symbol: String? = null,
    /** One color for the logo itself, or for the round shape when it has something inside. */
    val shape: Int? = null,
    /** A color for what is inside such a shape, like the lines in Spotify's circle. Null keeps its usual one. */
    val inner: Int? = null,
    /** Whether the background shows through there instead. */
    val joined: Boolean = false,
    /** A second color that [shape] shifts into, toward [shapeAngle]. */
    val shapeSecond: Int? = null, val shapeAngle: Int = 135,
    /** Whether the logo keeps its light and dark places when it is colored. */
    val shaded: Boolean = false,
    /** Colors the logo in the strongest color of its own icon instead. */
    val brand: Boolean = false,
    /** How much of the logo is drawn when it is turned into lines, from 0 to 1, or null to do as Settings says. */
    val detail: Float? = null,
) {
    override fun toString() = listOf(
        fill ?: "auto", zoom, second ?: "none", angle, keep, carry ?: "auto", symbol ?: "auto", shape ?: "auto", inner ?: "auto", joined, shapeSecond ?: "none", shapeAngle, shaded, brand, detail ?: "auto",
    ).joinToString(" ")

    /** The color or gradient for the logo itself. */
    val paint get() = shape?.let { Blend(it, shapeSecond, shapeAngle) }
    fun painted(blend: Blend?) = copy(shape = blend?.first, shapeSecond = blend?.second, shapeAngle = blend?.angle ?: shapeAngle)

    val blend get() = fill?.let { Blend(it, second, angle) }
    fun with(blend: Blend?) = copy(fill = blend?.first, second = blend?.second, angle = blend?.angle ?: angle)

    companion object {
        const val ORIGINAL = "original"
        /** Shows the app's own logo turned into lines. */
        const val LINES = "lines"
        val ZOOM = .5f..2.5f
        /** Also reads what versions before 0.8 saved, which had only the first two parts. */
        fun read(text: String?): IconStyle = runCatching {
            val parts = text!!.split(' ')
            IconStyle(
                parts[0].toIntOrNull(), parts[1].toFloat().coerceIn(ZOOM), parts.getOrNull(2)?.toIntOrNull(), (parts.getOrNull(3)?.toIntOrNull() ?: 180).mod(360),
                parts.getOrNull(4) == "true", parts.getOrNull(5)?.toBooleanStrictOrNull(), parts.getOrNull(6)?.takeIf { it != "auto" },
                parts.getOrNull(7)?.toIntOrNull(), parts.getOrNull(8)?.toIntOrNull(), parts.getOrNull(9) == "true",
                parts.getOrNull(10)?.toIntOrNull(), (parts.getOrNull(11)?.toIntOrNull() ?: 135).mod(360), parts.getOrNull(12) == "true", parts.getOrNull(13) == "true", parts.getOrNull(14)?.toFloatOrNull()?.coerceIn(0f, 1f),
            )
        }.getOrDefault(IconStyle())
    }
}

/** A picture someone chose for an icon, and how to show it. If it was [cut] from a larger one, [whole] is that one. */
class Picked(val bitmap: Bitmap, val style: IconStyle = IconStyle(), val whole: Bitmap? = null, val cut: Cut? = null)

/**
 * An icon kept whole, which can be shown at any zoom on a fill that suits it. [reach] is how many of its pixels span
 * the hexagon's radius at zoom 1, [ground] the color around it when nobody chose another, and [back] a background of its own.
 * [round] is the plate it is drawn on, if it has one, and [carries] whether that should go on to the sides.
 * A drawing in one color has an [ink], which changes when it couldn't be seen. A [full] picture has no logo to tell apart.
 */
class Logo private constructor(
    private val front: Bitmap, private val middle: Offset, private val reach: Float, val ground: Blend, private val back: Bitmap? = null,
    private val round: IconPlate? = null, val carries: Boolean = false, private val ink: Color? = null, private val full: Boolean = false,
    /** The app's own version in one color, which newer apps bring for themed icons. */
    private val plain: (() -> Bitmap)? = null,
    /** Whether it is made of lines. */
    private val drawn: Boolean = false,
    /** Its strongest color, if that came from the logo it was made from. */
    private val known: Color? = null,
) {
    /** Whether it has colors of its own that can go on to the sides. */
    val canCarry get() = round != null
    /** Whether its own background can be taken away. */
    val canCut get() = round?.bare != null

    /** Whether the logo itself can be given another color. With its shading kept, even a photo can. */
    fun canTint(shaded: Boolean) = shaded || canTint
    private val canTint get() = ink != null || round?.cover != null || round?.bare != null || round == null && !full

    /** Whether it shows as a shape with something inside, which then have a color each. */
    fun hasInner(style: IconStyle) = round?.cover != null || canCut && style.fill != null && style.keep

    /** The usual color of what is inside. */
    val innerColor: Color by lazy { if (round?.cover != null) ground.middle else round?.bare?.let(::mainColor) ?: Color.White }

    /** The strongest of its colors, which people know it by. */
    val brand: Color by lazy { known ?: colorGroups(at(IconStyle(), 144).bitmap).filter { it.second > .012f }.maxByOrNull { (color, share) -> sqrt(share) * (.06f + vivid(color)) }?.first ?: ground.middle }

    /** Whether its plate is made of pieces in different colors, such as a wheel, rather than a gradient. Then the plate is the logo. */
    private val pieced: Boolean by lazy {
        val rim = round?.rim?.toList().orEmpty().let { all -> all.filterIndexed { i, _ -> i % (all.size / 120 + 1) == 0 } }.map(::Color)
        val left = rim.toMutableList()
        var groups = 0
        while (left.isNotEmpty()) {
            // Everything that can be reached in small steps of color belongs together.
            val group = arrayListOf(left.removeAt(0))
            var i = 0
            while (i < group.size) { val from = group[i++]; val near = left.filter { apart(it, from) < .14f }; left.removeAll(near); group += near }
            if (group.size > rim.size * .09f) groups++
        }
        groups > 1
    }

    /** How much of the square around it is painted. */
    private val share: Float by lazy { front.pixels().let { all ->
        val w = front.width
        val rows = all.indices.filter { all[it] ushr 24 > 100 }
        if (rows.isEmpty()) 0f else rows.size / ((rows.maxOf { it % w } - rows.minOf { it % w } + 1f) * (rows.last() / w - rows.first() / w + 1f))
    } }

    /** This logo broken down into lines, or null if that leaves nothing. [on] is a background chosen for it. */
    fun lines(draw: SymbolDraw, line: Float, detail: Float, on: Blend? = null): Logo? {
        if (ink != null) return this
        // On another color the outline of a shield or a face matters, which its own color would otherwise run on from. A plain plate's doesn't.
        if (pieced || on != null && !full && (round == null || round.cover != null || share < .8f)) {
            val under = on?.middle ?: Color(0xFF16181C)
            LineArt.trace(front, under, draw, line, detail, under, all = true)?.takeIf { !it.messy || plain == null }?.let { return Logo(it.bitmap, Offset(LineArt.SIDE / 2f, LineArt.SIDE / 2f), LineArt.FIT / 1.08f, Blend(under), drawn = true, known = brand) }
        }
        val plate = round?.takeIf { it.cover == null && it.width > reach * .9f }
        val bare = plate?.bare
        val floor = when {
            bare == null -> if (full) null else ground
            // A plate that changes color from top to bottom goes on doing so.
            else -> plate.rim.let { rim -> Blend(averageOf(rim.take(rim.size / 3).map(::Color)).toArgb(), averageOf(rim.takeLast(rim.size / 3).map(::Color)).toArgb(), 180) }.let { if (apart(Color(it.first), Color(it.second!!)) < .16f) Blend(it.middle) else it }
        }
        // A picture that fills the hexagon counts only as far as it can be seen.
        val source = bare ?: if (!full) front else (reach * 1.8f).toInt().let { side ->
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(front, side / 2f - middle.x, side / 2f - middle.y, null) }
        }
        var art = LineArt.trace(source, floor?.middle, draw, line, detail, on?.middle)
        if ((art == null || art.messy) && plain != null) {
            val tone = readable(brand, on?.middle ?: ground.middle, 2.6f)
            val one = plain.invoke().let { shape -> Bitmap.createBitmap(shape.width, shape.height, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(shape, 0f, 0f, Paint().apply { colorFilter = PorterDuffColorFilter(tone.toArgb(), PorterDuff.Mode.SRC_IN) }) } }
            art = LineArt.trace(one, ground.middle, draw, line, detail, on?.middle)?.let { it } ?: art
        }
        if (art == null) return null
        return Logo(art.bitmap, Offset(LineArt.SIDE / 2f, LineArt.SIDE / 2f), LineArt.FIT / 1.08f, floor?.takeIf { bare != null } ?: Blend(art.ground), drawn = true, known = brand)
    }

    /** The round shape with the logo cut out of it. */
    private val stencil: Bitmap by lazy {
        front.copy(Bitmap.Config.ARGB_8888, true).also { to -> round?.bare?.let { Canvas(to).drawBitmap(it, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }) } }
    }

    /** Draws it as a square around the hexagon. With [flow] there is also a version without its background, for one that goes on across hexagons. */
    fun at(style: IconStyle, size: Int, flow: Boolean = false): HexIcon {
        val result = draw(style, size, true)
        val rims = rimColors(result)
        val spread = (style.blend ?: ground).takeIf { flow && (style.fill != null || ink != null) }
        return HexIcon(result, mainColor(result), averageOf(rims), rims, spread, if (spread != null) draw(style, size, false) else null)
    }

    private fun draw(style: IconStyle, size: Int, grounded: Boolean): Bitmap {
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        fun draw(picture: Bitmap, zoom: Float = style.zoom, tint: Blend? = null, shaded: Boolean = false) {
            val scale = size / 2f / reach * zoom
            val left = size / 2f - middle.x * scale
            val top = size / 2f - middle.y * scale
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val to = RectF(left, top, left + picture.width * scale, top + picture.height * scale)
            val simple = tint == null || tint.second == null && !shaded
            if (tint != null && simple) paint.colorFilter = PorterDuffColorFilter(tint.first, PorterDuff.Mode.SRC_IN)
            if (simple) { canvas.drawBitmap(picture, null, to, paint); return }
            // The logo first, in gray if its shading stays, and then the color over just that.
            canvas.saveLayer(null, null)
            if (shaded) paint.colorFilter = grays(mainColor(picture).luminance())
            canvas.drawBitmap(picture, null, to, paint)
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint(Paint.DITHER_FLAG).apply {
                xfermode = PorterDuffXfermode(if (shaded) PorterDuff.Mode.MULTIPLY else PorterDuff.Mode.SRC_IN)
                if (tint!!.second == null) color = tint.first else shader = slope(size, tint.angle, tint.first, tint.second, .3f * zoom.coerceAtMost(1.4f))
            })
            canvas.restore()
        }
        val own = style.fill == null
        val around = style.blend ?: ground
        // Lines in several colors say more than one of them would.
        val several = style.brand && style.shaded && drawn && colorGroups(front).count { it.second > .08f && vivid(it.first) > .2f } > 1
        val hue = if (several) null else if (style.brand) Blend(readable(brand, around.middle, 2.4f)) else style.paint
        val shaded = style.shaded && ink == null && !drawn
        if (grounded) {
            if (around.second == null) canvas.drawColor(around.first)
            else canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint(Paint.DITHER_FLAG).apply { shader = slope(size, around.angle, around.first, around.second) })
            // Its own background always reaches the sides, however far the rest is zoomed out.
            if (back != null && own) draw(back, maxOf(style.zoom, 2 * reach / back.width))
        }
        var picture = front
        if (round != null && own && style.carry ?: carries) {
            canvas.drawBitmap(round.carried(size, middle.x, middle.y, size / 2f / reach * style.zoom), 0f, 0f, null)
            picture = round.soft
        }
        if (ink != null) draw(picture, tint = hue ?: Blend(if (own) ink else style.blend!!.ink))
        else if (hue != null && pieced) draw(front, tint = hue, shaded = true)
        else if (round?.cover != null) {
            // What is inside is clear, so whatever lies under the shape gives it its color.
            if (!style.joined) draw(round.cover!!, tint = Blend(style.inner ?: ground.middle.toArgb()))
            draw(picture, tint = hue, shaded = shaded)
        } else if (round?.bare != null && hasInner(style)) {
            draw(if (style.joined) stencil else picture, tint = hue, shaded = shaded)
            if (!style.joined && (hue != null || style.inner != null)) draw(round.bare!!, tint = style.inner?.let { Blend(it) })
        } else if (round?.bare != null) {
            if (own) draw(picture)
            if (!own || hue != null) draw(round.bare!!, tint = hue, shaded = shaded)
        } else draw(picture, tint = hue.takeIf { canTint(shaded) }, shaded = shaded)
        return result
    }

    /** The colors it is made of, the most common first, for choosing a fill. */
    val colors: List<Color> by lazy { colorGroups(at(IconStyle(), 288).bitmap).filter { it.second > .012f }.take(6).map { it.first } }

    companion object {
        private const val MOST = 512

        /** Modern icons come as two oversized layers. Older ones, and modern ones with a layer missing, are finished pictures. */
        fun of(drawable: Drawable, size: Int): Logo {
            fun drawn(side: Int, vararg layers: Drawable?) = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { bitmap ->
                for (layer in layers) layer?.run { setBounds(0, 0, side, side); draw(Canvas(bitmap)) }
            }
            if (drawable !is AdaptiveIconDrawable) return ofIcon(drawn(size, drawable))
            // Enough of the layers that the part every phone promises to show fits the hexagon.
            val side = size * 5 / 4
            val back = drawn(side, drawable.background)
            val pixels = back.pixels()
            if (pixels.count { it ushr 24 > 200 } < pixels.size * .97f) return ofIcon(drawn(side, drawable.background, drawable.foreground))
            val front = drawn(side, drawable.foreground)
            val ground = mainColor(back)
            val round = IconPlate.find(front)?.takeIf { it.width > side * .4f }
            // Some phones put a finished icon on a plain background. Its colors go on if they change along its sides or nearly
            // match that background, but a plain circle on another color is meant to be one.
            val carries = round != null && round.cover == null && (round.varied > .07f || averageOf(round.rim.map(::Color)).let { maxOf(abs(it.red - ground.red), abs(it.green - ground.green), abs(it.blue - ground.blue)) } < .12f)
            val plain = if (Build.VERSION.SDK_INT >= 33) drawable.monochrome else null
            return Logo(front, Offset(side / 2f, side / 2f), size / 2f, Blend(ground), back, round, carries, full = front.pixels().let { all -> all.count { it ushr 24 > 200 } > all.size * .8f }, plain = plain?.let { { drawn(side, it) } })
        }

        /** A drawing in one color, [ink], on [ground]. */
        fun ofSymbol(drawing: Bitmap, ground: Blend, ink: Color) = Logo(drawing, Offset(drawing.width / 2f, drawing.height / 2f), drawing.width / 2f, ground, ink = ink)

        /** A loose logo, or a plate of any shape, fitted whole. */
        fun ofIcon(icon: Bitmap): Logo {
            val w = icon.width
            val h = icon.height
            val pixels = icon.pixels()
            var left = w
            var top = h
            var right = 0
            var bottom = 0
            var count = 0
            for (y in 0 until h) for (x in 0 until w) if (pixels[y * w + x] ushr 24 > 40) {
                left = minOf(left, x); top = minOf(top, y); right = maxOf(right, x + 1); bottom = maxOf(bottom, y + 1); count++
            }
            if (count == 0) return filling(icon)
            val middle = Offset((left + right) / 2f, (top + bottom) / 2f)
            var reach = 1f
            val root = sqrt(3f)
            for (y in top until bottom) for (x in left until right) if (pixels[y * w + x] ushr 24 > 40) {
                val dx = abs(x + .5f - middle.x)
                val dy = abs(y + .5f - middle.y)
                // The smallest hexagon that still holds this point.
                reach = maxOf(reach, dx * 2 / root, dy + dx / root)
            }
            val full = count > (right - left) * (bottom - top) * .87f
            val plate = if (full) {
                // It brings its own background, so carry that on to the sides.
                val inset = maxOf(1, (right - left) / 24)
                val rim = buildList {
                    for (x in left + (right - left) / 4 until right - (right - left) / 4) { add(pixels[(top + inset).coerceAtMost(h - 1) * w + x]); add(pixels[(bottom - 1 - inset).coerceAtLeast(0) * w + x]) }
                    for (y in top + (bottom - top) / 4 until bottom - (bottom - top) / 4) { add(pixels[y * w + (left + inset).coerceAtMost(w - 1)]); add(pixels[y * w + (right - 1 - inset).coerceAtLeast(0)]) }
                }
                fun middleOf(shift: Int) = rim.map { it shr shift and 255 }.sorted().let { it.getOrElse(it.size / 2) { 128 } }
                Color(middleOf(16), middleOf(8), middleOf(0))
            } else around(icon)
            val round = IconPlate.find(icon)
            return Logo(icon, middle, reach * 1.12f, Blend(plate), round = round, carries = round != null && round.cover == null, full = full)
        }

        /** A photo, which covers the hexagon. */
        fun filling(picture: Bitmap) =
            Logo(picture, Offset(picture.width / 2f, picture.height / 2f), minOf(picture.width / sqrt(3f), picture.height / 2f), Blend(mainColor(picture)), full = true)

        /** A chosen picture: logos with clear corners fit whole, photos cover the hexagon. One that was [cut] to fit is shown just so. */
        fun ofPicture(picture: Bitmap, cut: Boolean = false): Logo {
            val soft = tidy(picture)
            if (cut) return Logo(soft, Offset(soft.width / 2f, soft.height / 2f), soft.height / 2f, Blend(around(soft)), full = soft.pixels().let { all -> all.count { it ushr 24 > 200 } > all.size * .8f })
            val clear = listOf(0 to 0, soft.width - 1 to 0, 0 to soft.height - 1, soft.width - 1 to soft.height - 1).count { (x, y) -> soft.getPixel(x, y) ushr 24 < 200 }
            return if (clear >= 2) ofIcon(soft) else filling(soft)
        }

        /** A copy of a sensible size that can be read pixel by pixel. */
        fun tidy(picture: Bitmap): Bitmap {
            val soft = if (picture.config == Bitmap.Config.ARGB_8888) picture else picture.copy(Bitmap.Config.ARGB_8888, false)
            val most = maxOf(soft.width, soft.height)
            return if (most <= MOST) soft else soft.scale((soft.width * MOST / most).coerceAtLeast(1), (soft.height * MOST / most).coerceAtLeast(1))
        }

        /**
         * What fills the space around a logo. One that is mostly one color carries on in that color. Others get a darker
         * shade of their main color, and so do plain shapes, which would vanish in their own.
         */
        private fun around(icon: Bitmap): Color {
            val groups = colorGroups(icon)
            val (most, share) = groups.firstOrNull() ?: return mainColor(icon)
            if (share >= .5f && share < .93f) return most
            val main = if (share >= .93f) most else groups.maxBy { (color, part) -> part * (.08f + vivid(color)) }.first
            // Nothing is darker than black, so a black shape needs a light place to stand.
            if (share >= .93f && maxOf(main.red, main.green, main.blue) < .4f) return lerp(main, Color.White, .82f)
            var dark = lerp(main, Color.Black, .5f)
            while (dark.luminance() > .2f) dark = lerp(dark, Color.Black, .12f)
            return dark
        }
    }
}

private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

/** Takes the color out, and moves the brightness so that it averages near white whatever it was. */
private fun grays(light: Float): ColorMatrixColorFilter {
    val lift = 255 * (.97f - .9f * sqrt(light))
    val row = floatArrayOf(.9f * .3f, .9f * .59f, .9f * .11f, 0f, lift)
    return ColorMatrixColorFilter(floatArrayOf(*row, *row, *row, 0f, 0f, 0f, 1f, 0f))
}

private fun apart(a: Color, b: Color) = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

fun vivid(color: Color) = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)

/** Shifts from one color to another across the hexagon, toward [angle] in degrees clockwise from up. */
fun slope(size: Int, angle: Int, from: Int, to: Int, far: Float = .46f): Shader {
    val turn = Math.toRadians(angle.toDouble())
    val reach = size * far
    val x = sin(turn).toFloat() * reach
    val y = -cos(turn).toFloat() * reach
    val middle = size / 2f
    return LinearGradient(middle - x, middle - y, middle + x, middle + y, from, to, Shader.TileMode.CLAMP)
}

/** The colors along a hexagon's sides, just inside them, one for each point of its outline. */
private fun rimColors(bitmap: Bitmap): List<Color> {
    val half = bitmap.width / 2f
    return HexPlate.outline.map { Color(bitmap.getPixel((half * (1 + it.x * .9f)).toInt(), (half * (1 + it.y * .9f)).toInt())) }
}

private fun averageOf(colors: List<Color>) = Color(colors.map { it.red }.average().toFloat(), colors.map { it.green }.average().toFloat(), colors.map { it.blue }.average().toFloat())

/** A picture's solid pixels sorted into groups of nearly the same color, the largest first, each with its share. */
fun colorGroups(picture: Bitmap): List<Pair<Color, Float>> {
    val small = if (picture.width > 72) picture.scale(72, 72, filter = false) else picture
    class Bin(var r: Int = 0, var g: Int = 0, var b: Int = 0, var count: Int = 0)
    val bins = HashMap<Int, Bin>()
    for (p in small.pixels()) {
        if (p ushr 24 < 200) continue
        val (r, g, b) = Triple(p shr 16 and 255, p shr 8 and 255, p and 255)
        bins.getOrPut((r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)) { Bin() }.let { it.r += r; it.g += g; it.b += b; it.count++ }
    }
    val groups = ArrayList<Pair<Color, Int>>()
    for (bin in bins.values.sortedByDescending { it.count }) {
        val color = Color(bin.r / bin.count, bin.g / bin.count, bin.b / bin.count)
        val near = groups.indexOfFirst { (other, _) -> abs(other.red - color.red) + abs(other.green - color.green) + abs(other.blue - color.blue) < .31f }
        if (near >= 0) groups[near] = groups[near].run { first to second + bin.count } else groups += color to bin.count
    }
    val all = groups.sumOf { it.second }.coerceAtLeast(1)
    return groups.sortedByDescending { it.second }.map { (color, count) -> color to count / all.toFloat() }
}
