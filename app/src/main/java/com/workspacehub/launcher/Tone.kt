package com.workspacehub.launcher

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import kotlin.math.pow

/** What a background looks like: its main [hue], how colorful it is from 0 to 1, and its [brightness] from 0 to 1. */
data class Tone(val hue: Float, val vivid: Float, val brightness: Float) {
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
            return Tone(if (votes[best] > 0) sums[best] / votes[best] else 0f, (votes.sum() / pixels.size * 2.5f).coerceAtMost(1f), bright / pixels.size)
        }

        @RequiresApi(27)
        fun of(colors: WallpaperColors): Tone {
            val main = colors.primaryColor.toArgb()
            // The main color may be gray while the others are not.
            val hsl = listOfNotNull(main, colors.secondaryColor?.toArgb(), colors.tertiaryColor?.toArgb())
                .map { FloatArray(3).also { to -> ColorUtils.colorToHSL(it, to) } }.maxBy(::chroma)
            val bright = Color(main).luminance()
            val saysLight = Build.VERSION.SDK_INT >= 31 && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            return Tone(hsl[0], (chroma(hsl) * 2.5f).coerceAtMost(1f), if (saysLight) maxOf(bright, .75f) else bright)
        }

        private fun chroma(hsl: FloatArray) = hsl[1] * (1 - kotlin.math.abs(2 * hsl[2] - 1))
    }
}

/** The colors with a plain black background. */
val BlackScheme = darkColorScheme(
    primary = Color(0xFFE9ECEF), onPrimary = Color.Black,
    secondaryContainer = Color(0xFF22262B), onSecondaryContainer = Color(0xFFF2F4F6),
    background = Color.Black, onBackground = Color(0xFFE9ECEF),
    surface = Color.Black, onSurface = Color(0xFFE9ECEF),
    surfaceContainerLow = Color(0xFF0E1012), surfaceContainer = Color(0xFF121417),
    surfaceContainerHigh = Color(0xFF181B1F), surfaceContainerHighest = Color(0xFF22262B),
    onSurfaceVariant = Color(0xFF98A1AB), outline = Color(0xFF454C54), outlineVariant = Color(0xFF24282D),
)

/** Every color of the launcher, tinted like the background and light or dark to match it. */
fun Tone.scheme(light: Boolean): ColorScheme {
    fun c(lightness: Float, color: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(hue, color * vivid, lightness)))
    return if (light) lightColorScheme(
        primary = c(.2f, .6f), onPrimary = c(.98f, .5f), primaryContainer = c(.84f, .6f), onPrimaryContainer = c(.12f, .6f),
        secondaryContainer = c(.84f, .45f), onSecondaryContainer = c(.12f, .5f),
        background = c(.96f, .5f), onBackground = c(.1f, .3f), surface = c(.96f, .5f), onSurface = c(.1f, .3f),
        surfaceContainerLow = c(.94f, .5f), surfaceContainer = c(.92f, .45f), surfaceContainerHigh = c(.9f, .45f), surfaceContainerHighest = c(.87f, .4f),
        onSurfaceVariant = c(.28f, .25f), outline = c(.45f, .2f), outlineVariant = c(.77f, .3f),
    ) else darkColorScheme(
        primary = c(.84f, .75f), onPrimary = c(.1f, .6f), primaryContainer = c(.26f, .5f), onPrimaryContainer = c(.94f, .6f),
        secondaryContainer = c(.22f, .4f), onSecondaryContainer = c(.95f, .4f),
        background = c(.05f, .35f), onBackground = c(.94f, .3f), surface = c(.05f, .35f), onSurface = c(.94f, .3f),
        surfaceContainerLow = c(.08f, .35f), surfaceContainer = c(.1f, .35f), surfaceContainerHigh = c(.13f, .32f), surfaceContainerHighest = c(.17f, .3f),
        onSurfaceVariant = c(.76f, .2f), outline = c(.5f, .2f), outlineVariant = c(.24f, .25f),
    )
}

/** The see-through color behind the bars. Solid enough that what is on it can be read over any picture. */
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
