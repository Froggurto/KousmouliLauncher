package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs

/** A logo broken down into lines, on a square of [SIDE], and the color it stands on. A [messy] one has more parts than read well. */
class LineArt private constructor(val bitmap: Bitmap, val ground: Color, val messy: Boolean) {
    companion object {
        const val SIDE = 256
        /** How much of the square the logo takes up. */
        const val FIT = 224
        private const val ALL = SIDE * SIDE
        /** A line in the icon library, one unit thick, in pixels here. Logos are shown a little smaller than the library's square of 24. */
        private const val UNIT = 10.4f
        private const val MOST = 30

        private fun apart(a: Int, b: Int) = abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))

        /** One area of nearly the same color. A [thin] one is drawn solid, since it is a line already. */
        private class Part(val id: Int, var color: Int, var size: Int) { var thin = false; /** Cut out of the color around it. */ var cut = false; var line = 0f; var rank = 0f }

        /**
         * Finds the areas of color in [picture] and draws their outlines in those colors. [ground] is what the logo stands on, or null if the
         * picture brings its own background. The colors are made to show on [on]. [detail] runs from 0, only the largest areas, to 1.
         * With [all], nothing in the picture counts as what it stands on. Null when there is nothing to draw.
         */
        fun trace(picture: Bitmap, ground: Color?, draw: SymbolDraw, line: Float, detail: Float, on: Color? = null, all: Boolean = false): LineArt? {
            val pixels = fitted(picture) ?: return null
            val label = IntArray(ALL)
            val parts = regions(pixels, label, detail)
            if (parts.isEmpty()) return null

            // What the picture itself stands on: the area that covers most of its border.
            var back = ground
            if (back == null) {
                val rim = HashMap<Int, Int>()
                for (i in 0 until ALL) if (label[i] != 0 && (i % SIDE == 0 || label[i - 1] == 0 || i % SIDE == SIDE - 1 || label[i + 1] == 0 || i < SIDE || label[i - SIDE] == 0 || i >= ALL - SIDE || label[i + SIDE] == 0)) rim.merge(label[i], 1, Int::plus)
                back = Color(parts[rim.maxByOrNull { it.value }?.key ?: return null]?.color ?: return null)
            }
            val floor = back.toArgb()
            if (!all) for (part in parts.values.toList()) if (apart(part.color, floor) < 60) { for (i in 0 until ALL) if (label[i] == part.id) label[i] = 0; parts.remove(part.id) }
            smooth(label, parts)
            addHoles(label, parts)
            val found = parts.values.filter { it.size > 0 }
            if (found.isEmpty()) return null

            val width = line * UNIT
            val shown = on ?: back
            for (part in found) {
                val thick = depth { label[it] == part.id }.let { far -> (0 until ALL).maxOf { if (label[it] == part.id) far[it] else 0f } }
                part.thin = thick <= width * .8f
                part.line = (thick * .6f).coerceIn(width * .5f, width)
            }
            // A hole that is wide shows the ground, so it isn't a part. A narrow one, such as a line in Spotify's circle, is a line in the color around it.
            for (part in found) if (part.color == HOLE) {
                if (!part.thin) { for (i in 0 until ALL) if (label[i] == part.id) label[i] = 0; parts.remove(part.id) }
                else { part.color = around(label, part.id, parts) ?: floor; part.cut = true }
            }
            val drawn = parts.values.filter { it.size > 0 }
            for (part in drawn) if (part.thin && !part.cut && contrast(Color(part.color), back) < 1.5f) around(label, part.id, parts)?.let { part.color = it; part.cut = true }
            for (part in drawn) part.rank = (if (part.thin) 100f else 0f) + contrast(Color(part.color), back) + part.id * .0001f
            if (drawn.isEmpty()) return null

            val out = IntArray(ALL)
            for (part in drawn) {
                // When filled in, such a line is a gap, as it was.
                if (part.cut && draw == SymbolDraw.Filled && drawn.any { !it.cut }) continue
                val ink = readable(Color(part.color), shown, 2.9f).toArgb() and 0xFFFFFF
                val cover = blurred(1) { if (label[it] == part.id) 1f else 0f }
                // A side shared with a stronger neighbor is drawn by that one.
                val far = depth { i -> label[i] == part.id || label[i] != 0 && (parts[label[i]]?.rank ?: 0f) > part.rank }
                for (i in 0 until ALL) {
                    val edge = ((cover[i] - .5f) * 2.4f + .5f).coerceIn(0f, 1f)
                    if (edge == 0f) continue
                    val stroke = if (part.thin) 1f else (part.line - far[i] + .5f).coerceIn(0f, 1f)
                    val alpha = edge * when {
                        part.thin || draw == SymbolDraw.Line -> stroke
                        draw == SymbolDraw.TwoTone -> maxOf(stroke, .34f)
                        else -> 1f
                    }
                    val old = out[i] ushr 24
                    val now = (alpha * 255).toInt()
                    if (now > old) out[i] = (now shl 24) or ink
                }
            }
            return LineArt(Bitmap.createBitmap(out, SIDE, SIDE, Bitmap.Config.ARGB_8888), back, drawn.size > 9)
        }

        private const val HOLE = 1 // No part has this color, since theirs are solid.

        /** The picture without its clear borders, in the middle of the square. */
        private fun fitted(picture: Bitmap): IntArray? {
            val w = picture.width
            val h = picture.height
            val all = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
            var left = w; var top = h; var right = 0; var bottom = 0
            for (y in 0 until h) for (x in 0 until w) if (all[y * w + x] ushr 24 > 100) { left = minOf(left, x); right = maxOf(right, x + 1); top = minOf(top, y); bottom = maxOf(bottom, y + 1) }
            if (right - left < 4 || bottom - top < 4) return null
            val scale = FIT / maxOf(right - left, bottom - top).toFloat()
            val result = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
            val x = SIDE / 2f - (left + right) / 2f * scale
            val y = SIDE / 2f - (top + bottom) / 2f * scale
            Canvas(result).drawBitmap(picture, null, RectF(x, y, x + w * scale, y + h * scale), Paint(Paint.FILTER_BITMAP_FLAG))
            return IntArray(ALL).also { result.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
        }

        /** Spreads out from pixel to pixel over slow changes, so that a gradient stays one area. Areas too small to matter join their neighbors. */
        private fun regions(pixels: IntArray, label: IntArray, detail: Float): MutableMap<Int, Part> {
            val step = (54 - 34 * detail).toInt()
            val drift = (190 - 110 * detail).toInt()
            val queue = IntArray(ALL)
            var next = 0
            val parts = ArrayList<Part>()
            var solid = 0
            for (start in 0 until ALL) {
                if (label[start] != 0 || pixels[start] ushr 24 < 128) continue
                next++
                var end = 0
                var head = 0
                label[start] = next
                queue[end++] = start
                var r = 0L; var g = 0L; var b = 0L
                while (head < end) {
                    val at = queue[head++]
                    val color = pixels[at]
                    r += color shr 16 and 255; g += color shr 8 and 255; b += color and 255
                    for (way in 0 until 4) {
                        val to = near(at, way)
                        if (to < 0 || label[to] != 0 || pixels[to] ushr 24 < 128 || apart(color, pixels[to]) > step || apart(pixels[start], pixels[to]) > drift * 2) continue
                        label[to] = next
                        queue[end++] = to
                    }
                }
                solid += end
                parts += Part(next, (255 shl 24) or ((r / end).toInt() shl 16) or ((g / end).toInt() shl 8) or (b / end).toInt(), end)
            }
            // The blurred rim between two colors is long but has no inside.
            val core = IntArray(next + 1)
            for (i in 0 until ALL) if (label[i] != 0 && (0 until 4).all { way -> near(i, way).let { it >= 0 && label[it] == label[i] } }) core[label[i]]++
            val least = solid * (.011f - .0095f * detail)
            val kept = parts.filter { core[it.id] > least }.sortedByDescending { it.size }.take(MOST).associateBy { it.id }.toMutableMap()
            if (kept.isEmpty()) return kept
            var end = 0
            for (i in 0 until ALL) if (label[i] in kept) queue[end++] = i else if (label[i] != 0) label[i] = -1
            var head = 0
            while (head < end) {
                val at = queue[head++]
                for (way in 0 until 4) near(at, way).let { if (it >= 0 && label[it] == -1) { label[it] = label[at]; queue[end++] = it } }
            }
            for (i in 0 until ALL) if (label[i] == -1) label[i] = 0
            return kept
        }

        private fun near(at: Int, way: Int): Int = when (way) {
            0 -> if (at % SIDE > 0) at - 1 else -1
            1 -> if (at % SIDE < SIDE - 1) at + 1 else -1
            2 -> if (at >= SIDE) at - SIDE else -1
            else -> if (at < ALL - SIDE) at + SIDE else -1
        }

        /** Rounds off the steps and specks along the areas' sides, as the library's icons have round corners. */
        private fun smooth(label: IntArray, parts: Map<Int, Part>) {
            val best = FloatArray(ALL)
            val to = IntArray(ALL)
            for (id in parts.keys + 0) {
                val mask = blurred(2) { if (label[it] == id) 1f else 0f }
                for (i in 0 until ALL) if (mask[i] > best[i]) { best[i] = mask[i]; to[i] = id }
            }
            to.copyInto(label)
            for (part in parts.values) part.size = label.count { it == part.id }
        }

        /** Makes a part of every clear place that is closed in. */
        private fun addHoles(label: IntArray, parts: MutableMap<Int, Part>) {
            val seen = BooleanArray(ALL)
            val queue = IntArray(ALL)
            var next = (parts.keys.maxOrNull() ?: 0) + 1
            for (start in 0 until ALL) {
                if (seen[start] || label[start] != 0) continue
                var end = 0
                var head = 0
                seen[start] = true
                queue[end++] = start
                while (head < end) { val at = queue[head++]; for (way in 0 until 4) near(at, way).let { if (it >= 0 && !seen[it] && label[it] == 0) { seen[it] = true; queue[end++] = it } } }
                // The first one found is the space outside.
                if (start == 0 || end < 60) continue
                for (i in 0 until end) label[queue[i]] = next
                parts[next] = Part(next++, HOLE, end)
            }
        }

        /** The color of the area that a part touches most. */
        private fun around(label: IntArray, id: Int, parts: Map<Int, Part>): Int? {
            val touching = HashMap<Int, Int>()
            for (i in 0 until ALL) if (label[i] == id) for (way in 0 until 4) near(i, way).let { if (it >= 0 && label[it] != id && label[it] != 0 && parts[label[it]]?.color != HOLE) touching.merge(label[it], 1, Int::plus) }
            return touching.maxByOrNull { it.value }?.let { parts[it.key]?.color }
        }

        private fun blurred(reach: Int, of: (Int) -> Float): FloatArray {
            var from = FloatArray(ALL, of)
            var to = FloatArray(ALL)
            val wide = 2 * reach + 1
            for (way in intArrayOf(1, SIDE, 1, SIDE)) {
                val across = ALL / SIDE
                for (row in 0 until across) {
                    val start = if (way == 1) row * SIDE else row
                    var sum = 0f
                    for (i in -reach..reach) sum += from[start + i.coerceIn(0, SIDE - 1) * way]
                    for (i in 0 until SIDE) {
                        to[start + i * way] = sum / wide
                        sum += from[start + minOf(i + reach + 1, SIDE - 1) * way] - from[start + maxOf(i - reach, 0) * way]
                    }
                }
                from = to.also { to = from }
            }
            return from
        }

        /** How far each place is from the nearest one outside. */
        private fun depth(inside: (Int) -> Boolean): FloatArray {
            val far = FloatArray(ALL) { if (inside(it)) 9999f else 0f }
            fun pass(order: IntProgression, way: Int) {
                for (y in order) for (x in if (way < 0) 0 until SIDE else SIDE - 1 downTo 0) {
                    val at = y * SIDE + x
                    if (far[at] == 0f) continue
                    var best = far[at]
                    fun from(dx: Int, dy: Int, cost: Float) { val (i, j) = x + dx * way to y + dy * way; best = minOf(best, if (i in 0 until SIDE && j in 0 until SIDE) far[j * SIDE + i] + cost else cost) }
                    from(1, 0, 1f); from(0, 1, 1f); from(1, 1, 1.4f); from(-1, 1, 1.4f); from(1, 2, 2.2f); from(-1, 2, 2.2f); from(2, 1, 2.2f); from(-2, 1, 2.2f)
                    far[at] = best
                }
            }
            pass(0 until SIDE, -1)
            pass(SIDE - 1 downTo 0, 1)
            return far
        }
    }
}
