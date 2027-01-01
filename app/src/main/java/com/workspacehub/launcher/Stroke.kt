package com.workspacehub.launcher

import android.graphics.Bitmap
import kotlin.math.sqrt

/** Makes the strokes of a drawing thicker or thinner, as if it were drawn with another pen. */
object Stroke {
    private const val FAR = 1e12f

    /** [by] runs from -1, hairlines, to 1, twice as thick. What is added takes the color next to it. */
    fun change(picture: Bitmap, by: Float): Bitmap {
        val w = picture.width
        val h = picture.height
        val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
        val outside = FloatArray(w * h)
        val inside = FloatArray(w * h)
        for (i in pixels.indices) {
            // How far a half-covered pixel's edge is from its middle keeps the result as smooth as the original.
            val off = .5f - (pixels[i] ushr 24) / 255f
            outside[i] = if (off >= .5f) FAR else maxOf(0f, off).let { it * it }
            inside[i] = if (off <= -.5f) FAR else maxOf(0f, -off).let { it * it }
        }
        spread(outside, w, h)
        // Faint pixels at the edge have hardly any color left, so colors come from solid ones.
        val near = spread(FloatArray(w * h) { if (pixels[it] ushr 24 > 200) 0f else FAR }, w, h)
        spread(inside, w, h)
        // The middle of a stroke is half its width from the side, and its places are half as far on average.
        val part = IntArray(w * h)
        val sums = arrayListOf(0.0)
        val counts = arrayListOf(0)
        val queue = IntArray(w * h)
        for (start in pixels.indices) if (part[start] == 0 && pixels[start] ushr 24 > 127) {
            val mine = sums.size
            var sum = 0.0
            var end = 0
            part[start] = mine; queue[end++] = start
            var next = 0
            while (next < end) {
                val at = queue[next++]
                sum += sqrt(inside[at])
                val x = at % w
                for (to in intArrayOf(if (x > 0) at - 1 else -1, if (x < w - 1) at + 1 else -1, at - w, at + w)) if (to in pixels.indices && part[to] == 0 && pixels[to] ushr 24 > 127) { part[to] = mine; queue[end++] = to }
            }
            sums += sum; counts += end
        }
        var (left, right) = w to 0
        var (top, bottom) = h to 0
        for (i in pixels.indices) if (pixels[i] ushr 24 > 127) { left = minOf(left, i % w); right = maxOf(right, i % w); top = minOf(top, i / w); bottom = maxOf(bottom, i / w) }
        if (sums.size == 1) return picture
        val half = (2 * sums.sum() / counts.sum()).toFloat()
        val extent = maxOf(right - left, bottom - top)
        // A solid shape has no strokes, so it only grows or shrinks a little.
        // Every loose part gets thinner by its own width, or the small ones would be gone first.
        val steps = FloatArray(sums.size) { i -> if (by > 0) by * minOf(half * .9f, extent * .085f) else by * minOf((2 * sums[i] / maxOf(1, counts[i])).toFloat() * .72f, extent * .1f) }
        val side = smooth(FloatArray(w * h) { sqrt(inside[it]) - sqrt(outside[it]) }, w, h)
        val out = IntArray(w * h)
        for (i in pixels.indices) {
            val share = (side[i] + steps[if (part[i] != 0) part[i] else part[near[i]]] + .5f).coerceIn(0f, 1f)
            if (share > 0) out[i] = (pixels[if (pixels[i] ushr 24 > 200) i else near[i]] and 0xFFFFFF) or ((share * 255).toInt() shl 24)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Evens out the small steps that come from measuring from whole pixels. */
    private fun smooth(grid: FloatArray, w: Int, h: Int): FloatArray {
        var from = grid
        for (step in intArrayOf(1, w, 1, w)) from = FloatArray(w * h) { at ->
            val inner = if (step == 1) at % w in 1 until w - 1 else at / w in 1 until h - 1
            if (inner && from[at] > -200f) (from[at - step] + 2 * from[at] + from[at + step]) / 4 else from[at]
        }
        return from
    }

    /** Turns [grid] into the square of each place's distance to the nearest zero, and returns where that is. */
    private fun spread(grid: FloatArray, w: Int, h: Int): IntArray {
        val near = IntArray(w * h) { it }
        val most = maxOf(w, h)
        val line = FloatArray(most)
        val from = IntArray(most)
        val at = IntArray(most)
        val edge = FloatArray(most + 1)
        fun pass(start: Int, step: Int, count: Int) {
            for (i in 0 until count) { line[i] = grid[start + i * step]; from[i] = near[start + i * step] }
            // The lowest of many parabolas, one standing on each place.
            var k = 0
            at[0] = 0
            edge[0] = -FAR
            edge[1] = FAR
            for (q in 1 until count) {
                var s: Float
                while (true) {
                    val r = at[k]
                    s = ((line[q] - line[r]) + (q * q - r * r).toFloat()) / (2 * (q - r))
                    if (s > edge[k] || k == 0) break
                    k--
                }
                if (s <= edge[k]) { at[k] = q } else { k++; at[k] = q; edge[k] = s }
                edge[k + 1] = FAR
            }
            k = 0
            for (q in 0 until count) {
                while (edge[k + 1] < q) k++
                val r = at[k]
                grid[start + q * step] = (q - r) * (q - r) + line[r]
                near[start + q * step] = from[r]
            }
        }
        for (x in 0 until w) pass(x, w, h)
        for (y in 0 until h) pass(y * w, 1, w)
        return near
    }
}
