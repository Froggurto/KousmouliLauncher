package com.workspacehub.launcher

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The solid round or square shape that many icons are drawn on, found in a finished picture. It can carry its own
 * colors on past its sides, and be taken away from behind the logo on it.
 */
class IconPlate private constructor(
    private val w: Int, private val h: Int, private val pixels: IntArray,
    private val left: IntArray, private val right: IntArray, private val upper: IntArray, private val lower: IntArray,
    private val top: Int, private val bottom: Int, private val first: Int, private val last: Int,
    /** Clear places inside it, such as the lines in Spotify's circle. */
    private val holes: BooleanArray?,
) {
    private enum class Way { Rows, Columns, Nearest }

    /** The outermost pixels are often shaded or blurred, so colors are read from a little further in. */
    private val inset = maxOf(1, (last - first) / 22)
    val width get() = last - first

    /** Its colors, with any clear places in the color around them. */
    private val colors = if (holes == null) pixels else IntArray(pixels.size).also { to ->
        for (y in top until bottom) for (x in left[y] until right[y]) (y * w + x).let { at -> to[at] = if (holes[at] && x > left[y]) to[at - 1] else pixels[at] or (255 shl 24) }
    }

    private fun rowEnds(y: Int) = y.coerceIn(top + inset, bottom - 1 - inset).let { at -> at * w + (left[at] + inset).coerceAtMost(right[at] - 1) to at * w + (right[at] - 1 - inset).coerceAtLeast(left[at]) }
    private fun columnEnds(x: Int) = x.coerceIn(first + inset, last - 1 - inset).let { at -> (upper[at] + inset).coerceAtMost(lower[at] - 1) * w + at to (lower[at] - 1 - inset).coerceAtLeast(upper[at]) * w + at }

    /** The colors just inside its sides. */
    val rim: List<Int> = (0..24).flatMap { i ->
        val (a, b) = rowEnds(top + (bottom - 1 - top) * i / 24)
        val (c, d) = columnEnds(first + (last - 1 - first) * i / 24)
        listOf(colors[a], colors[b], colors[c], colors[d])
    }

    /** How much its color changes along its sides, from 0 to 1. */
    val varied = listOf(16, 8, 0).maxOf { shift -> rim.map { it shr shift and 255 }.sorted().let { it[it.size * 19 / 20] - it[it.size / 20] } } / 255f

    /** A picture whose left and right sides match goes on in rows, such as a sky over a sea. */
    private val way = run {
        fun mismatch(ends: List<Pair<Int, Int>>) = ends.sumOf { (a, b) -> apart(colors[a], colors[b]) } / ends.size
        val across = mismatch((1..23).map { rowEnds(top + (bottom - top) * it / 24) })
        val down = mismatch((1..23).map { columnEnds(first + (last - first) * it / 24) })
        if (minOf(across, down) > 45) Way.Nearest else if (across <= down) Way.Rows else Way.Columns
    }

    /** Its color carried on to a square of [size] around the hexagon, where one of its pixels is [scale] wide and [x], [y] is in the middle. */
    fun carried(size: Int, x: Float, y: Float, scale: Float): Bitmap {
        val out = IntArray(size * size)
        fun from(at: Int, middle: Float) = middle + (at + .5f - size / 2f) / scale
        when (way) {
            Way.Rows -> for (row in 0 until size) {
                val (a, b) = rowEnds(from(row, y).toInt())
                for (i in 0 until size) out[row * size + i] = blend(colors[a], colors[b], (from(i, x) - a % w) / maxOf(1, b - a))
            }
            Way.Columns -> for (i in 0 until size) {
                val (a, b) = columnEnds(from(i, x).toInt())
                for (row in 0 until size) out[row * size + i] = blend(colors[a], colors[b], (from(row, y) - a / w) / maxOf(1, (b - a) / w))
            }
            Way.Nearest -> {
                // Where the side is in each direction. Every color goes straight outward from there.
                val cx = (first + last) / 2f
                val cy = (top + bottom) / 2f
                val spokes = IntArray(SPOKES) { spoke ->
                    val turn = spoke * 2 * Math.PI / SPOKES
                    val dx = cos(turn).toFloat()
                    val dy = sin(turn).toFloat()
                    var reach = 0f
                    while (depth((cx + dx * (reach + 1)).toInt(), (cy + dy * (reach + 1)).toInt()) >= inset) reach++
                    colors[(cy + dy * reach).toInt() * w + (cx + dx * reach).toInt()]
                }
                for (row in 0 until size) for (i in 0 until size) {
                    val turn = (atan2((from(row, y) - cy).toDouble(), (from(i, x) - cx).toDouble()) / (2 * Math.PI) + 1) * SPOKES
                    out[row * size + i] = blend(spokes[turn.toInt() % SPOKES], spokes[(turn.toInt() + 1) % SPOKES], (turn - turn.toInt()).toFloat())
                }
            }
        }
        return Bitmap.createBitmap(out, size, size, Bitmap.Config.ARGB_8888)
    }

    /** How many pixels in from its nearest side a point is, or below zero outside. */
    private fun depth(x: Int, y: Int): Int =
        if (x < first || x >= last || y < top || y >= bottom) -1 else minOf(minOf(x - left[y], right[y] - 1 - x), minOf(y - upper[x], lower[x] - 1 - y))

    private fun picture(pixels: IntArray = this.pixels, alpha: (at: Int, depth: Int) -> Float): Bitmap {
        val out = IntArray(w * h)
        for (y in top until bottom) for (x in first until last) {
            val at = y * w + x
            val share = alpha(at, depth(x, y)).coerceIn(0f, 1f)
            out[at] = (pixels[at] and 0xFFFFFF) or (((pixels[at] ushr 24) * share).toInt() shl 24)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** The picture with its sides faded out, to lie on its own [carried] colors without a seam. */
    val soft: Bitmap by lazy { picture { _, depth -> (depth - inset * .5f) / inset } }

    /** Solid wherever the plate has or surrounds clear places, to lie under it. Null if it has none. */
    val cover: Bitmap? by lazy {
        if (holes == null) null else IntArray(w * h).let { out ->
            for (y in top until bottom) for (x in first until last) if (depth(x, y) > 1) out[y * w + x] = -1
            Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        }
    }

    /** Only the logo on the plate, or null when nothing can be told apart from it. */
    val bare: Bitmap? by lazy {
        if (holes != null) return@lazy null
        // The plate's color spreads in from every side, over slow changes but not over an edge.
        val seed = IntArray(w * h)
        val gone = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var end = 0
        var all = 0
        for (y in top until bottom) for (x in first until last) {
            val depth = depth(x, y)
            if (depth < 0) continue
            all++
            if (depth <= inset) (y * w + x).let { gone[it] = true; seed[it] = pixels[it]; if (depth == inset) queue[end++] = it }
        }
        var next = 0
        while (next < end) {
            val at = queue[next++]
            for (step in intArrayOf(-1, 1, -w, w)) {
                val to = at + step
                if (to !in gone.indices || gone[to] || depth(to % w, to / w) < 0) continue
                if (apart(pixels[at], pixels[to]) > 20 || apart(seed[at], pixels[to]) > 130) continue
                gone[to] = true
                seed[to] = seed[at]
                queue[end++] = to
            }
        }
        val kept = all - gone.count { it }
        if (kept < all * .01f || kept > all * .82f) return@lazy null
        // The blurred edge of the logo still has some of the plate's color in it. It gets the color found further in, as
        // see-through as it was mixed.
        val clean = pixels.copyOf()
        val share = FloatArray(w * h) { 1f }
        val steps = intArrayOf(-1, 1, -w, w, -2, 2, -2 * w, 2 * w)
        for (y in top until bottom) for (x in first until last) {
            val at = y * w + x
            if (gone[at] || depth(x, y) < 0) continue
            val step = steps.firstOrNull { at + it in gone.indices && gone[at + it] } ?: continue
            val ground = seed[at + step]
            val inner = (at - step * 2 / maxOf(1, if (step % w == 0) abs(step / w) else abs(step))).takeIf { it in gone.indices && !gone[it] } ?: at
            share[at] = (apart(ground, pixels[at]) / maxOf(60, apart(ground, pixels[inner])).toFloat()).coerceAtMost(1f)
            if (apart(ground, pixels[inner]) > apart(ground, pixels[at])) clean[at] = pixels[inner]
        }
        picture(clean) { at, depth -> if (depth < 0 || gone[at]) 0f else share[at] }
    }

    companion object {
        private const val SPOKES = 360

        /** How different two colors are, from 0 to 765. */
        private fun apart(a: Int, b: Int) = abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))

        private fun blend(a: Int, b: Int, by: Float): Int {
            if (a == b) return a or (255 shl 24)
            val t = by.coerceIn(0f, 1f)
            fun part(shift: Int) = ((a shr shift and 255) * (1 - t) + (b shr shift and 255) * t + .5f).toInt() shl shift
            return 255 shl 24 or part(16) or part(8) or part(0)
        }

        /** Finds a circle, square or anything between that takes up most of [icon]'s drawing. Logos of other shapes give null. */
        fun find(icon: Bitmap): IconPlate? {
            val w = icon.width
            val h = icon.height
            val pixels = IntArray(w * h).also { icon.getPixels(it, 0, w, 0, 0, w, h) }
            val left = IntArray(h) { w }
            val right = IntArray(h)
            val upper = IntArray(w) { h }
            val lower = IntArray(w)
            var count = 0
            for (y in 0 until h) for (x in 0 until w) if (pixels[y * w + x] ushr 24 > 200) {
                left[y] = minOf(left[y], x); right[y] = maxOf(right[y], x + 1); upper[x] = minOf(upper[x], y); lower[x] = maxOf(lower[x], y + 1); count++
            }
            val top = left.indexOfFirst { it < w }
            val first = upper.indexOfFirst { it < h }
            if (top < 0) return null
            val bottom = left.indexOfLast { it < w } + 1
            val last = upper.indexOfLast { it < h } + 1
            val wide = last - first
            val high = bottom - top
            if (wide < 24 || abs(wide - high) > wide * .05f || count < wide * high * .5f) return null
            // Solid all the way across, and the same on every side.
            if ((top until bottom).any { left[it] >= right[it] } || (first until last).any { upper[it] >= lower[it] }) return null
            val whole = (top until bottom).sumOf { right[it] - left[it] }
            if (whole < wide * high * .74f) return null
            val holes = if (count < whole * .985f) enclosed(pixels, w, h) else null
            if (holes != null && (count < whole * .68f || count + holes.count { it } < whole * .97f)) return null
            val lopsided = (0 until high).sumOf { i ->
                val near = left[top + i] - first
                abs(near - (last - right[top + i])) + abs(near - (left[bottom - 1 - i] - first))
            } / high.toFloat()
            if (lopsided > wide * .05f) return null
            // A circle is the least round shape that counts: nothing may be cut in deeper than one.
            val deepest = (0 until high).maxOf { i ->
                val y = (i + .5f) / high * 2 - 1
                left[top + i] - first - wide / 2f * (1 - sqrt(maxOf(0f, 1 - y * y)))
            }
            if (deepest > wide * .07f) return null
            return IconPlate(w, h, pixels, left, right, upper, lower, top, bottom, first, last, holes)
        }

        /** The places that aren't solid and can't be reached from outside. */
        private fun enclosed(pixels: IntArray, w: Int, h: Int): BooleanArray {
            val inside = BooleanArray(w * h) { pixels[it] ushr 24 <= 200 }
            val queue = IntArray(w * h)
            var end = 0
            fun reach(at: Int) { if (inside[at]) { inside[at] = false; queue[end++] = at } }
            for (x in 0 until w) { reach(x); reach((h - 1) * w + x) }
            for (y in 0 until h) { reach(y * w); reach(y * w + w - 1) }
            var next = 0
            while (next < end) {
                val at = queue[next++]
                if (at % w > 0) reach(at - 1)
                if (at % w < w - 1) reach(at + 1)
                if (at >= w) reach(at - w)
                if (at < w * (h - 1)) reach(at + w)
            }
            return inside
        }
    }
}
