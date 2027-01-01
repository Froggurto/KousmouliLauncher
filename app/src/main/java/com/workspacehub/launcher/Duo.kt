package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Kousmouli style for icons: the logo alone, in two shades that run into each other, on a matte black plate.
 * Parts of a logo that differ in color still do afterwards.
 */
object Duo {
    val PLATE = Color(0xFF111317)
    /** What the sides of a plate are shaded from. */
    val SIDE = Color(0xFF1C1F25)
    /** The colors of the launcher's own logo, which the middle hexagon gets. */
    val OWN = Blend(0xFF0C96FF.toInt(), 0xFF9420FF.toInt())
    /** For icons without a color to go by. */
    val tones = listOf(
        0xFFFF4D5E to 0xFFFF8F3C, 0xFF1F8BFF to 0xFF18C7FF, 0xFFFF8A1F to 0xFFFFC933, 0xFF8A4DFF to 0xFF5A35F0, 0xFF25C98A to 0xFF3DEB7A, 0xFFFF5CA8 to 0xFFB14DFF,
        0xFF18C5C0 to 0xFF2E8BE6, 0xFFFFC21F to 0xFFFFE15C, 0xFF6F5BFF to 0xFFC04DF0, 0xFF8FDB3C to 0xFF25B98A,
    ).map { (a, b) -> Blend(a.toInt(), b.toInt()) }

    fun hue(color: Color) = FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }[0]
    /** How far two colors are apart on the color wheel, up to 180. */
    fun turn(a: Color, b: Color) = abs(hue(a) - hue(b)).let { minOf(it, 360 - it) }
    fun colorful(color: Color) = vivid(color) > .2f

    /** Two bright shades for [color]: itself and its neighbor on the wheel. */
    fun of(color: Color): Blend {
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }
        val (h, s, v) = hsv
        val strong = s.coerceIn(.68f, .95f)
        val light = v.coerceAtLeast(.86f)
        // Yellow goes back to orange, since the other way it turns green.
        val next = (h + if (h in 38f..75f) -18f else 24f).mod(360f)
        fun at(hue: Float, light: Float) = android.graphics.Color.HSVToColor(floatArrayOf(hue, strong, light))
        return Blend(at(h, light), at(next, light * .92f))
    }

    private fun Blend.toward(other: Color, by: Float) = map { lerp(it, other, by) }

    /** What a logo became: its pixels, its main shades, and whether those had to come from elsewhere. */
    class Painted(val blend: Blend, val bland: Boolean)

    /**
     * Gives each part of the logo in [picture] shades of its own, in place. [around] is the color it is known by when the logo itself has none, [tone] is for when
     * that has none either, and [chosen] is used whatever it looks like. What is as plain as the [ground] the logo lay on is cut out of it.
     */
    fun paint(picture: Bitmap, around: Color?, tone: Blend, chosen: Blend?, ground: Color? = null): Painted {
        val w = picture.width
        val h = picture.height
        val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
        val groups = colorGroups(picture).let { all -> all.filter { it.second > .035f }.ifEmpty { all }.take(7) }
        val own = groups.filter { colorful(it.first) }
        val strongest = own.maxByOrNull { (color, share) -> share * (.1f + vivid(color)) }?.first
        val source = strongest ?: around?.takeIf(::colorful)
        val main = chosen ?: source?.let(::of) ?: tone
        val largest = groups.maxByOrNull { it.second }?.first ?: Color.White
        val pale = main.toward(Color.White, .74f)
        val deep = main.toward(Color.Black, .66f)
        // A white logo with a dot of color is still a white logo, so it takes the color and the dot stands out from it instead.
        val turned = strongest != null && !colorful(largest) && groups.maxOf { it.second } > .62f
        val shades = groups.map { (color, _) ->
            val light = color.luminance()
            fun beside(other: Color) = (light - other.luminance()).let { if (abs(it) < .13f) main else if (it > 0) main.toward(Color.White, .5f) else main.toward(Color.Black, .46f) }
            when {
                turned -> if (colorful(color)) pale else if (abs(light - largest.luminance()) < .3f) main else deep
                colorful(color) -> if (chosen != null || turn(color, strongest!!) < 38f) (if (color == strongest) main else beside(strongest!!)) else of(color)
                strongest != null -> if (light > .4f) pale else deep
                color == largest -> main
                else -> beside(largest)
            }
        }
        val cut = groups.map { (color, _) -> ground != null && own.isEmpty() && color != largest && !colorful(ground) && abs(color.luminance() - ground.luminance()) < .2f }
        val dark = groups.any { maxOf(it.first.red, it.first.green, it.first.blue) < .3f }

        var left = w; var top = h; var right = 0; var bottom = 0
        for (y in 0 until h) for (x in 0 until w) if (pixels[y * w + x] ushr 24 > 60) { left = minOf(left, x); right = maxOf(right, x + 1); top = minOf(top, y); bottom = maxOf(bottom, y + 1) }
        val size = Size(maxOf(1, right - left).toFloat(), maxOf(1, bottom - top).toFloat())
        val turn = Math.toRadians(main.angle.toDouble())
        val (dx, dy) = sin(turn).toFloat() to -cos(turn).toFloat()
        val reach = (abs(dx) * size.width + abs(dy) * size.height).coerceAtLeast(1f)
        fun parts(argb: Int) = floatArrayOf((argb shr 16 and 255).toFloat(), (argb shr 8 and 255).toFloat(), (argb and 255).toFloat())
        val from = groups.map { parts(it.first.toArgb()) }
        val first = shades.map { parts(it.first) }
        val second = shades.map { parts(it.second ?: it.first) }
        for (y in top until bottom) for (x in left until right) {
            val at = y * w + x
            val p = pixels[at]
            val alpha = p ushr 24
            if (alpha == 0) continue
            val (r, g, b) = Triple((p shr 16 and 255).toFloat(), (p shr 8 and 255).toFloat(), (p and 255).toFloat())
            // A soft shadow under the logo would light up in its colors.
            if (!dark && alpha < 200 && maxOf(r, g, b) < 70) { pixels[at] = 0; continue }
            // The two nearest parts share a pixel between them, which keeps edges as soft as they were.
            var near = 0; var next = -1; var one = Float.MAX_VALUE; var two = Float.MAX_VALUE
            for (i in from.indices) {
                val c = from[i]
                val far = (r - c[0]) * (r - c[0]) + (g - c[1]) * (g - c[1]) + (b - c[2]) * (b - c[2]) + 4f
                if (far < one) { two = one; next = near.takeIf { one < Float.MAX_VALUE } ?: -1; one = far; near = i } else if (far < two) { two = far; next = i }
            }
            val share = if (next < 0) 0f else (one * one) / (one * one + two * two)
            val along = (((x - left - size.width / 2) * dx + (y - top - size.height / 2) * dy) / reach + .5f).coerceIn(0f, 1f)
            fun part(i: Int): Int {
                val a = first[near][i] + (second[near][i] - first[near][i]) * along
                if (share < .01f || next < 0 || cut[next]) return a.toInt()
                val b2 = first[next][i] + (second[next][i] - first[next][i]) * along
                return (a + (b2 - a) * share).toInt()
            }
            // At the edge of a hole the color is the one beside it, only thinner.
            val seen = (if (cut[near]) 0f else 1 - share) + (if (next < 0 || cut[next]) 0f else share)
            if (next >= 0 && cut[near]) { if (seen < .02f) { pixels[at] = 0; continue }; near = next.also { next = near } }
            if (seen < .02f) { pixels[at] = 0; continue }
            pixels[at] = ((alpha * seen).toInt() shl 24) or (part(0) shl 16) or (part(1) shl 8) or part(2)
        }
        picture.setPixels(pixels, 0, w, 0, 0, w, h)
        return Painted(main, chosen == null && source == null)
    }
}
