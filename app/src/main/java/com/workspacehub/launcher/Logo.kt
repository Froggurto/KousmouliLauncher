package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.sqrt

/** How one icon should look: the color around it, or null for one that suits it, and how far it is zoomed in. */
data class IconStyle(val fill: Int? = null, val zoom: Float = 1f) {
    override fun toString() = "${fill ?: "auto"} $zoom"

    companion object {
        val ZOOM = .5f..2.5f
        fun read(text: String?): IconStyle = runCatching {
            val (fill, zoom) = text!!.split(' ')
            IconStyle(fill.toIntOrNull(), zoom.toFloat().coerceIn(ZOOM))
        }.getOrDefault(IconStyle())
    }
}

/** A picture someone chose for an icon, and how to show it. */
class Picked(val bitmap: Bitmap, val style: IconStyle = IconStyle())

/**
 * An icon kept whole, which can be shown at any zoom on a fill that suits it. [reach] is how many of its pixels span
 * the hexagon's radius at zoom 1, [plate] the color around it when nobody chose another, and [back] a background of its own.
 */
class Logo private constructor(private val front: Bitmap, private val middle: Offset, private val reach: Float, val plate: Color, private val back: Bitmap? = null) {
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
        canvas.drawColor(style.fill ?: plate.toArgb())
        // Its own background always reaches the sides, however far the rest is zoomed out.
        if (back != null && style.fill == null) draw(back, maxOf(style.zoom, 2 * reach / back.width))
        draw(front, style.zoom)
        return HexIcon(result, mainColor(result), rimColor(result))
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
            return Logo(drawn(side, drawable.foreground), Offset(side / 2f, side / 2f), size / 2f, mainColor(back), back)
        }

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
            return Logo(icon, middle, reach * 1.12f, plate)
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

/** The color around a hexagon's sides, just inside them. */
private fun rimColor(bitmap: Bitmap): Color {
    val half = bitmap.width / 2f
    val rim = HexPlate.simpleOutline.map { Color(bitmap.getPixel((half * (1 + it.x * .9f)).toInt(), (half * (1 + it.y * .9f)).toInt())) }
    return Color(rim.map { it.red }.average().toFloat(), rim.map { it.green }.average().toFloat(), rim.map { it.blue }.average().toFloat())
}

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
