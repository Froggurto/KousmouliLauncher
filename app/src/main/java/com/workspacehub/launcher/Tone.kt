package com.workspacehub.launcher

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import kotlin.math.pow

/**
 * What a background looks like: its main [hue], how colorful it is from 0 to 1, its [brightness] from 0 to 1, and a
 * [second] hue to shift toward. [colors] are the ones that stand out in it, and [chosen] is a color you picked instead.
 */
data class Tone(
    val hue: Float, val vivid: Float, val brightness: Float, val second: Float = (hue + 40) % 360, val colors: List<Color> = emptyList(), val chosen: Color? = null,
) {
    /** The same background with the controls in [color]. */
    fun with(color: Color, other: Color? = null): Tone {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) }
        return copy(hue = hsl[0], vivid = hsl[1], second = other?.let { FloatArray(3).also { to -> ColorUtils.colorToHSL(it.toArgb(), to) }[0] } ?: ((hsl[0] + 18) % 360), chosen = color)
    }

    /** Its two colors at full strength, for a theme that follows the background. Gray backgrounds give light gray. */
    val blend: Blend get() {
        if (vivid < .04f) return Blend(BlackScheme.primary)
        // Colors far apart on the color wheel turn gray where they meet.
        val apart = (second - hue).mod(360f).let { if (it > 180) it - 360 else it }
        return Blend(Color.hsv(hue, .76f, .88f).toArgb(), Color.hsv((hue + apart.coerceIn(-60f, 60f)).mod(360f), .74f, .84f).toArgb())
    }

    /** Whether dark writing suits the background once it is darkened by [dim]. */
    fun isLight(dim: Float) = brightness * (1 - dim).pow(2.2f) > .34f

    companion object {
        fun of(picture: Bitmap): Tone {
            val small = picture.copy(Bitmap.Config.ARGB_8888, false).scale(32, 32)
            val pixels = IntArray(32 * 32).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
            // Colorful pixels vote for their hue. The strongest twelfth of the color circle wins.
            val votes = FloatArray(12)
            val sums = FloatArray(12)
            val hsl = FloatArray(3)
            var bright = 0f
            for (pixel in pixels) {
                bright += Color(pixel).luminance()
                ColorUtils.colorToHSL(pixel, hsl)
                val weight = chroma(hsl)
                val slot = (hsl[0] / 30).toInt().coerceIn(0, 11)
                votes[slot] += weight
                sums[slot] += weight * hsl[0]
            }
            val best = votes.indices.maxBy { votes[it] }
            val main = if (votes[best] > 0) sums[best] / votes[best] else 0f
            // The strongest color that is clearly a different one, if the picture has enough of it.
            val next = votes.indices.filter { minOf((it - best).mod(12), (best - it).mod(12)) > 1 }.maxBy { votes[it] }
            val second = if (votes[next] > votes.sum() * .12f) sums[next] / votes[next] else (main + 40) % 360
            return Tone(main, (votes.sum() / pixels.size * 2.5f).coerceAtMost(1f), bright / pixels.size, second, standouts(picture))
        }

        @RequiresApi(27)
        fun of(colors: WallpaperColors): Tone {
            val main = colors.primaryColor.toArgb()
            // The main color may be gray while the others are not.
            val all = listOfNotNull(main, colors.secondaryColor?.toArgb(), colors.tertiaryColor?.toArgb()).map { FloatArray(3).also { to -> ColorUtils.colorToHSL(it, to) } }
            val hsl = all.maxBy(::chroma)
            val other = all.filter { chroma(it) > .08f && kotlin.math.abs(it[0] - hsl[0]).let { gap -> minOf(gap, 360 - gap) } > 30 }.maxByOrNull(::chroma)
            val bright = Color(main).luminance()
            val saysLight = Build.VERSION.SDK_INT >= 31 && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            return Tone(hsl[0], (chroma(hsl) * 2.5f).coerceAtMost(1f), if (saysLight) maxOf(bright, .75f) else bright, other?.get(0) ?: ((hsl[0] + 40) % 360),
                listOfNotNull(colors.primaryColor, colors.secondaryColor, colors.tertiaryColor).map { Color(it.toArgb()) }.distinct())
        }

        /** The colors you would name when describing a picture: common ones, but bright ones sooner than gray. */
        private fun standouts(picture: Bitmap) = colorGroups(picture.copy(Bitmap.Config.ARGB_8888, false)).sortedByDescending { (color, share) -> share * (.1f + vivid(color)) }.take(6).map { it.first }

        private fun chroma(hsl: FloatArray) = hsl[1] * (1 - kotlin.math.abs(2 * hsl[2] - 1))
    }
}

/** The colors with a plain black background. */
val BlackScheme = darkColorScheme(
    primary = Color(0xFFE9ECEF), onPrimary = Color.Black, tertiary = Color(0xFFE9ECEF), onTertiary = Color.Black,
    secondaryContainer = Color(0xFF22262B), onSecondaryContainer = Color(0xFFF2F4F6),
    background = Color.Black, onBackground = Color(0xFFE9ECEF),
    surface = Color.Black, onSurface = Color(0xFFE9ECEF),
    surfaceContainerLow = Color(0xFF0E1012), surfaceContainer = Color(0xFF121417),
    surfaceContainerHigh = Color(0xFF181B1F), surfaceContainerHighest = Color(0xFF22262B),
    onSurfaceVariant = Color(0xFF98A1AB), outline = Color(0xFF454C54), outlineVariant = Color(0xFF24282D),
)

/** The color of [hue] that is exactly as bright as asked. Yellow and blue differ hugely at the same HSL lightness, so this searches. */
private fun shade(hue: Float, color: Float, luminance: Float): Color {
    var low = 0f
    var high = 1f
    repeat(14) {
        val middle = (low + high) / 2
        if (Color(ColorUtils.HSLToColor(floatArrayOf(hue, color, middle))).luminance() < luminance) low = middle else high = middle
    }
    return Color(ColorUtils.HSLToColor(floatArrayOf(hue, color, (low + high) / 2)))
}

/** Every color of the launcher, tinted like the background and light or dark to match it. [black] keeps the pages pure black. */
fun Tone.scheme(light: Boolean, black: Boolean = false): ColorScheme {
    // Even a slightly colorful background should show clearly in the controls.
    val strength = if (vivid < .04f) 0f else .35f + .65f * vivid
    fun c(luminance: Float, color: Float, of: Float = hue) = shade(of, color * strength, luminance)
    if (chosen != null) {
        // Your own color, as it is unless words in it or on it would be hard to read. The menus take more of it too.
        fun own(of: Float) = shade(of, vivid, if (light) chosen.luminance().coerceAtMost(.075f) else chosen.luminance().coerceIn(.48f, .88f))
        fun menu(luminance: Float) = shade(hue, vivid * .8f, luminance)
        val base = copy(chosen = null).scheme(light, black)
        return base.copy(
            primary = own(hue), onPrimary = if (light) Color.White else shade(hue, vivid * .7f, .012f), tertiary = own(second), onTertiary = if (light) Color.White else shade(second, vivid * .7f, .012f),
            surfaceContainerLow = if (light) menu(.78f) else menu(.022f), surfaceContainer = if (light) menu(.74f) else menu(.027f),
            surfaceContainerHigh = if (light) menu(.7f) else menu(.033f), surfaceContainerHighest = if (light) menu(.66f) else menu(.045f),
            secondaryContainer = if (light) menu(.56f) else menu(.085f), onSurfaceVariant = if (light) base.onSurfaceVariant else shade(hue, vivid * .35f, .56f),
        )
    }
    return if (light) lightColorScheme(
        primary = c(.075f, .9f), onPrimary = c(.93f, .6f), primaryContainer = c(.6f, .8f), onPrimaryContainer = c(.02f, .7f),
        tertiary = c(.075f, .9f, second), onTertiary = c(.93f, .6f, second),
        secondaryContainer = c(.6f, .75f), onSecondaryContainer = c(.015f, .6f),
        background = c(.86f, .7f), onBackground = c(.01f, .4f), surface = c(.86f, .7f), onSurface = c(.01f, .4f),
        surfaceContainerLow = c(.8f, .75f), surfaceContainer = c(.76f, .7f), surfaceContainerHigh = c(.72f, .7f), surfaceContainerHighest = c(.66f, .65f),
        onSurfaceVariant = c(.06f, .35f), outline = c(.16f, .4f), outlineVariant = c(.52f, .5f),
    ) else darkColorScheme(
        primary = c(.46f, .95f), onPrimary = c(.012f, .7f), primaryContainer = c(.06f, .7f), onPrimaryContainer = c(.84f, .6f),
        tertiary = c(.46f, .95f, second), onTertiary = c(.012f, .7f, second),
        secondaryContainer = c(.06f, .65f), onSecondaryContainer = c(.86f, .5f),
        background = if (black) Color.Black else c(.007f, .6f), onBackground = c(.84f, .35f), surface = if (black) Color.Black else c(.007f, .6f), onSurface = c(.84f, .35f),
        surfaceContainerLow = c(.013f, .65f), surfaceContainer = c(.017f, .6f), surfaceContainerHigh = c(.024f, .55f), surfaceContainerHighest = c(.036f, .55f),
        onSurfaceVariant = c(.5f, .35f), outline = c(.2f, .4f), outlineVariant = c(.06f, .5f),
    )
}

/** Slides from the old colors to the new ones when the background changes. */
@Composable
fun shifting(to: ColorScheme): ColorScheme {
    val progress = remember { Animatable(1f) }
    var from by remember { mutableStateOf(to) }
    var target by remember { mutableStateOf(to) }
    fun now() = if (progress.value >= 1f) target else mix(from, target, progress.value)
    LaunchedEffect(to) {
        if (to == target) return@LaunchedEffect
        from = now()
        progress.snapTo(0f)
        target = to
        progress.animateTo(1f, tween(700))
    }
    return now()
}

private fun mix(a: ColorScheme, b: ColorScheme, by: Float): ColorScheme {
    fun m(part: (ColorScheme) -> Color) = lerp(part(a), part(b), by)
    return b.copy(
        primary = m { it.primary }, onPrimary = m { it.onPrimary }, primaryContainer = m { it.primaryContainer }, onPrimaryContainer = m { it.onPrimaryContainer },
        tertiary = m { it.tertiary }, onTertiary = m { it.onTertiary }, secondaryContainer = m { it.secondaryContainer }, onSecondaryContainer = m { it.onSecondaryContainer },
        background = m { it.background }, onBackground = m { it.onBackground }, surface = m { it.surface }, onSurface = m { it.onSurface },
        surfaceContainerLow = m { it.surfaceContainerLow }, surfaceContainer = m { it.surfaceContainer }, surfaceContainerHigh = m { it.surfaceContainerHigh },
        surfaceContainerHighest = m { it.surfaceContainerHighest }, onSurfaceVariant = m { it.onSurfaceVariant }, outline = m { it.outline }, outlineVariant = m { it.outlineVariant },
    )
}

/** The slightly see-through color behind floating controls. Solid enough that what is on it can be read over any picture. */
fun ColorScheme.bar(backdrop: Boolean) = surfaceContainerLow.copy(alpha = if (backdrop) .86f else 1f)

/** Follows the colors of the phone's own wallpaper. Android shares these without a permission; it never shares the picture. */
@Composable
fun WatchPhoneWallpaper(onTone: (Tone?) -> Unit) {
    if (Build.VERSION.SDK_INT < 27) return
    val context = LocalContext.current
    DisposableEffect(context) {
        val manager = WallpaperManager.getInstance(context)
        val listener = WallpaperManager.OnColorsChangedListener { colors, which -> if (which and WallpaperManager.FLAG_SYSTEM != 0) onTone(colors?.let(Tone::of)) }
        manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
        onTone(runCatching { manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()?.let(Tone::of))
        onDispose { manager.removeOnColorsChangedListener(listener) }
    }
}
