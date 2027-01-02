package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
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
    /** How much thicker the strokes of the logo are, from -1 to 1. */
    val weight: Float = 0f,
    /** Whether it is drawn in two shades as in the Kousmouli theme, see [Duo]. Then only [fill], [zoom] and [shape] with their second colors count. */
    val duo: Boolean = false,
) {
    override fun toString() = listOf(
        fill ?: "auto", zoom, second ?: "none", angle, keep, carry ?: "auto", symbol ?: "auto", shape ?: "auto", inner ?: "auto", joined, shapeSecond ?: "none", shapeAngle, shaded, brand, "w$weight", if (duo) "duo" else "plain",
    ).joinToString(" ")

    /** The color or gradient for the logo itself. */
    val paint get() = shape?.let { Blend(it, shapeSecond, shapeAngle) }
    fun painted(blend: Blend?) = copy(shape = blend?.first, shapeSecond = blend?.second, shapeAngle = blend?.angle ?: shapeAngle)

    val blend get() = fill?.let { Blend(it, second, angle) }
    fun with(blend: Blend?) = copy(fill = blend?.first, second = blend?.second, angle = blend?.angle ?: angle)

    companion object {
        const val ORIGINAL = "original"
        val ZOOM = .5f..2.5f
        /** Also reads what versions before 0.8 saved, which had only the first two parts. */
        fun read(text: String?): IconStyle = runCatching {
            val parts = text!!.split(' ')
            IconStyle(
                parts[0].toIntOrNull(), parts[1].toFloat().coerceIn(ZOOM), parts.getOrNull(2)?.toIntOrNull(), (parts.getOrNull(3)?.toIntOrNull() ?: 180).mod(360),
                parts.getOrNull(4) == "true", parts.getOrNull(5)?.toBooleanStrictOrNull(), parts.getOrNull(6)?.takeIf { it != "auto" && it != "lines" },
                parts.getOrNull(7)?.toIntOrNull(), parts.getOrNull(8)?.toIntOrNull(), parts.getOrNull(9) == "true",
                parts.getOrNull(10)?.toIntOrNull(), (parts.getOrNull(11)?.toIntOrNull() ?: 135).mod(360), parts.getOrNull(12) == "true", parts.getOrNull(13) == "true", 
                // 0.10 could turn logos into lines and kept how detailed those were here.
                parts.getOrNull(14)?.takeIf { it.startsWith("w") }?.drop(1)?.toFloatOrNull()?.coerceIn(-1f, 1f) ?: 0f, parts.getOrNull(15) == "duo",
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
) {
    /** The colors for its two shades if it has none to go by. */
    var tone: Blend = Duo.tones[0]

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
    val brand: Color by lazy { colorGroups(at(IconStyle(), 144).bitmap).filter { it.second > .012f }.maxByOrNull { (color, share) -> sqrt(share) * (.06f + vivid(color)) }?.first ?: ground.middle }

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

    /** Whether it has strokes that can be made thicker or thinner: a loose logo, or one that can be told apart from its plate. */
    val canWeigh by lazy { ink == null && !pieced && (if (round == null) !full else round.cover != null || round.strokes != null) }

    private var weighed: Pair<Float, Logo>? = null

    /** The same logo with strokes [by] thicker, or thinner below zero. */
    private fun weighing(by: Float): Logo = if (by == 0f || !canWeigh) this else weighed?.takeIf { it.first == by }?.second ?: run {
        if (round == null) {
            // Room around it, or a thicker one would be cut off.
            val room = (reach * .12f).toInt()
            val wide = Bitmap.createBitmap(front.width + 2 * room, front.height + 2 * room, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(front, room.toFloat(), room.toFloat(), null) }
            Logo(Stroke.change(wide, by), middle + Offset(room.toFloat(), room.toFloat()), reach, ground, back, null, false)
        } else {
            val holes = round.cover != null
            // Lines so thick that hardly any plate is left would no longer be read as lines on a plate, so they stop before that.
            fun made(by: Float): Pair<Bitmap, IconPlate>? {
                val logo = Stroke.change(if (holes) round.gaps!! else round.strokes!!, by)
                if (by > 0 && !round.holds(logo)) return null
                val fresh = if (holes) round.pierced(logo) else round.blank().also { Canvas(it).drawBitmap(logo, 0f, 0f, null) }
                return IconPlate.find(fresh)?.takeIf { (it.cover != null) == holes && (holes || it.bare != null) }?.let { fresh to it } }
            val (fresh, plate) = listOf(1f, .7f, .45f, .2f).firstNotNullOfOrNull { made(by * it) } ?: return@run this
            Logo(fresh, middle, reach, ground, back, plate, carries)
        }
    }.also { weighed = by to it }

    /** The round shape with the logo cut out of it. */
    private val stencil: Bitmap by lazy {
        front.copy(Bitmap.Config.ARGB_8888, true).also { to -> round?.bare?.let { Canvas(to).drawBitmap(it, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }) } }
    }

    /** Draws it as a square around the hexagon. With [flow] there is also a version without its background, for one that goes on across hexagons. */
    fun at(style: IconStyle, size: Int, flow: Boolean = false): HexIcon {
        if (style.duo) return duo(style, size)
        if (style.weight != 0f && canWeigh) weighing(style.weight).let { if (it !== this) return it.at(style.copy(weight = 0f), size, flow) }
        val result = draw(style, size, true)
        val rims = rimColors(result)
        val spread = (style.blend ?: ground).takeIf { flow && (style.fill != null || ink != null) }
        return HexIcon(result, mainColor(result), averageOf(rims), rims, spread, if (spread != null) draw(style, size, false) else null)
    }

    /** The logo and nothing behind it, or null if it is a picture that has no logo to take out. */
    private val essence: Bitmap? by lazy {
        if (ink != null) front
        // A plate that is the icon's whole background goes, but a smaller disc belongs to the logo.
        else if (round != null && !pieced && round.cover == null && (full || back != null && round.width > front.width * .58f)) (round.strokes ?: round.bare)?.takeIf { logo ->
            // Out of a photo that takes only scraps.
            round.varied < .3f || colorGroups(logo).let { all -> all.isNotEmpty() && all.maxOf { it.second } > .55f }
        }
        else front.takeIf { !full && it.pixels().let { all -> all.count { p -> p ushr 24 > 127 } > all.size / 150 } }
    }

    /** As in the Kousmouli theme: the logo in two shades on a black plate, or on one in the color chosen for it. A picture without a logo lies on it as a smaller hexagon. */
    private fun duo(style: IconStyle, size: Int): HexIcon {
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val plate = style.blend ?: Blend(Duo.PLATE)
        if (plate.second == null) canvas.drawColor(plate.first) else canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint(Paint.DITHER_FLAG).apply { shader = slope(size, plate.angle, plate.first, plate.second) })
        val rims = if (plate.second == null) emptyList() else rimColors(result)
        val soft = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val half = size / 2f
        val logo = essence
        val painted = if (logo == null) {
            val picture = draw(IconStyle(), size, true)
            val r = half * .66f * style.zoom.coerceAtMost(1.4f)
            val hole = android.graphics.Path().apply { HexPlate.outline.forEachIndexed { i, p -> if (i == 0) moveTo(half + p.x * r, half + p.y * r) else lineTo(half + p.x * r, half + p.y * r) }; close() }
            canvas.drawPath(hole, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                shader = android.graphics.BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(r / half, r / half, half, half) }) }
            })
            Duo.Painted(Blend(brand), false)
        } else {
            val drawn = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            // Drawings already have the right size. Logos are made to match each other, whatever room they came with.
            val (at, far) = if (ink != null) middle to reach else boxOf(logo)
            val scale = half * (if (ink != null) 1f else .74f) * style.zoom / far
            Canvas(drawn).drawBitmap(logo, null, RectF(half - at.x * scale, half - at.y * scale, half + (logo.width - at.x) * scale, half + (logo.height - at.y) * scale), soft)
            Duo.paint(drawn, if (ink != null) null else brand, tone, style.paint, ground.middle.takeIf { back != null && ink == null }).also { canvas.drawBitmap(drawn, 0f, 0f, null) }
        }
        return HexIcon(result, painted.blend.middle, plate.middle, rims, duo = true, bland = painted.bland)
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
        val hue = if (style.brand) Blend(readable(brand, around.middle, 2.4f)) else style.paint
        val shaded = style.shaded && ink == null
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
            if (!own || hue != null) draw(if (hue != null) round.strokes!! else round.bare!!, tint = hue, shaded = shaded)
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
            return Logo(front, Offset(side / 2f, side / 2f), size / 2f, Blend(ground), back, round, carries, full = front.pixels().let { all -> all.count { it ushr 24 > 200 } > all.size * .8f })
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

/** The middle of what is drawn in [picture], and the radius of the smallest hexagon around it. */
private fun boxOf(picture: Bitmap): Pair<Offset, Float> {
    val pixels = picture.pixels()
    val w = picture.width
    var left = w; var top = picture.height; var right = 0; var bottom = 0
    fun each(run: (x: Int, y: Int) -> Unit) { for (y in 0 until picture.height) for (x in 0 until w) if (pixels[y * w + x] ushr 24 > 90) run(x, y) }
    each { x, y -> left = minOf(left, x); top = minOf(top, y); right = maxOf(right, x + 1); bottom = maxOf(bottom, y + 1) }
    if (right == 0) return Offset(w / 2f, picture.height / 2f) to w / 2f
    val middle = Offset((left + right) / 2f, (top + bottom) / 2f)
    var reach = 1f
    each { x, y -> val dx = abs(x + .5f - middle.x); val dy = abs(y + .5f - middle.y); reach = maxOf(reach, dx * 2 / sqrt(3f), dy + dx / sqrt(3f)) }
    return middle to reach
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

private fun averageOf(colors: List<Color>) = Color(colors.map { it.red }.average().toFloat(), colors.map { it.green }.average().toFloat(), colors.map { it.blue }.average().toFloat(), colors.map { it.alpha }.average().toFloat())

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
