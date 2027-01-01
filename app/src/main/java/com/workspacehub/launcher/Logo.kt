package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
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
    /** The name of a [Symbol] to show instead, [ORIGINAL] for the app's own icon, or null to do as Settings says. */
    val symbol: String? = null,
) {
    override fun toString() = listOf(fill ?: "auto", zoom, second ?: "none", angle, keep, carry ?: "auto", symbol ?: "auto").joinToString(" ")

    companion object {
        const val ORIGINAL = "original"
        val ZOOM = .5f..2.5f
        /** Also reads what versions before 0.8 saved, which had only the first two parts. */
        fun read(text: String?): IconStyle = runCatching {
            val parts = text!!.split(' ')
            IconStyle(
                parts[0].toIntOrNull(), parts[1].toFloat().coerceIn(ZOOM), parts.getOrNull(2)?.toIntOrNull(), (parts.getOrNull(3)?.toIntOrNull() ?: 180).mod(360),
                parts.getOrNull(4) == "true", parts.getOrNull(5)?.toBooleanStrictOrNull(), parts.getOrNull(6)?.takeIf { it != "auto" },
            )
        }.getOrDefault(IconStyle())
    }
}

/** A picture someone chose for an icon, and how to show it. */
class Picked(val bitmap: Bitmap, val style: IconStyle = IconStyle())

/**
 * An icon kept whole, which can be shown at any zoom on a fill that suits it. [reach] is how many of its pixels span
 * the hexagon's radius at zoom 1, [plate] the color around it when nobody chose another, and [back] a background of its own.
 * [round] is the plate it is drawn on, if it has one, and [carries] whether that should go on to the sides.
 * A drawing in one color has an [ink], which changes when it couldn't be seen.
 */
class Logo private constructor(
    private val front: Bitmap, private val middle: Offset, private val reach: Float, val plate: Color, private val back: Bitmap? = null,
    private val round: IconPlate? = null, val carries: Boolean = false, private val ink: Color? = null,
) {
    /** Whether it has colors of its own that can go on to the sides. */
    val canCarry get() = round != null
    /** Whether its own background can be taken away. */
    val canCut get() = round?.bare != null

    /** Draws it as a square around the hexagon. */
    fun at(style: IconStyle, size: Int): HexIcon {
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        fun draw(picture: Bitmap, zoom: Float) {
            val scale = size / 2f / reach * zoom
            val left = size / 2f - middle.x * scale
            val top = size / 2f - middle.y * scale
            canvas.drawBitmap(picture, null, RectF(left, top, left + picture.width * scale, top + picture.height * scale), paint)
        }
        val fill = style.fill
        if (fill == null) canvas.drawColor(plate.toArgb())
        else if (style.second == null) canvas.drawColor(fill)
        else canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint(Paint.DITHER_FLAG).apply { shader = slope(size, style.angle, fill, style.second) })
        // Its own background always reaches the sides, however far the rest is zoomed out.
        if (back != null && fill == null) draw(back, maxOf(style.zoom, 2 * reach / back.width))
        if (round != null && fill == null && style.carry ?: carries) {
            canvas.drawBitmap(round.carried(size, middle.x, middle.y, size / 2f / reach * style.zoom), 0f, 0f, null)
            draw(round.soft, style.zoom)
        } else {
            if (ink != null) paint.colorFilter = PorterDuffColorFilter(inkOn(style).toArgb(), PorterDuff.Mode.SRC_IN)
            draw(if (fill != null && !style.keep) round?.bare ?: front else front, style.zoom)
        }
        val rims = rimColors(result)
        return HexIcon(result, mainColor(result), averageOf(rims), rims)
    }

    private fun inkOn(style: IconStyle): Color {
        val ground = style.fill?.let { if (style.second == null) Color(it) else lerp(Color(it), Color(style.second), .5f) } ?: return ink!!
        return if (ground.luminance() > .42f) Color(0xFF16191C) else Color.White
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
            val carries = round != null && (round.varied > .07f || averageOf(round.rim.map(::Color)).let { maxOf(abs(it.red - ground.red), abs(it.green - ground.green), abs(it.blue - ground.blue)) } < .12f)
            return Logo(front, Offset(side / 2f, side / 2f), size / 2f, ground, back, round, carries)
        }

        /** A drawing in one color, [ink], on [ground]. */
        fun ofSymbol(drawing: Bitmap, ground: Color, ink: Color) = Logo(drawing, Offset(drawing.width / 2f, drawing.height / 2f), drawing.width / 2f, ground, ink = ink)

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
            val plate = if (count > (right - left) * (bottom - top) * .87f) {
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
            return Logo(icon, middle, reach * 1.12f, plate, round = round, carries = round != null)
        }

        /** A photo, which covers the hexagon. */
        fun filling(picture: Bitmap) =
            Logo(picture, Offset(picture.width / 2f, picture.height / 2f), minOf(picture.width / sqrt(3f), picture.height / 2f), mainColor(picture))

        /** A chosen picture: logos with clear corners fit whole, photos cover the hexagon. */
        fun ofPicture(picture: Bitmap): Logo {
            val soft = tidy(picture)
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

fun vivid(color: Color) = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)

/** Shifts from one color to another across the hexagon, toward [angle] in degrees clockwise from up. */
fun slope(size: Int, angle: Int, from: Int, to: Int): Shader {
    val turn = Math.toRadians(angle.toDouble())
    val reach = size * .46f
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
