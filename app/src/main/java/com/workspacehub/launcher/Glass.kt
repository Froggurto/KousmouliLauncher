package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The background as it shows through colors that are see-through. [picture] is blurred and darkened once, so drawing it costs next to nothing.
 * Without one there is only [tone], its usual color. [bend] is how much glass bends what is behind it, from 0 to 1.
 */
@Immutable
class Glass(val picture: Bitmap? = null, val tone: Color = Color.Black, val bend: Float = .5f)

val LocalGlass = staticCompositionLocalOf { Glass() }

/** The glass for a look, made again when its background changes. */
@Composable
fun rememberGlass(look: Look, picture: Bitmap?): Glass {
    val plain = Glass(null, if (look.backdrop == Backdrop.Phone) Color.Black.copy(alpha = .6f) else Color.Black, look.glassBend)
    if (look.backdrop != Backdrop.Picture || picture == null) return plain
    // Never sharper than the background itself.
    val blur = maxOf(look.glassBlur, look.showBlur)
    val blurred by produceState<Bitmap?>(null, picture, blur, look.dim) { value = withContext(Dispatchers.Default) { runCatching { frosted(picture, blur, look.dim) }.getOrNull() } }
    return remember(blurred, look.glassBend) { blurred?.let { Glass(it, mainColor(it), look.glassBend) } ?: plain }
}

/** A small copy of [picture], [blur]red from 0 to 1 and darkened by [dim]. Being small is what makes strong blurs cheap. */
fun frosted(picture: Bitmap, blur: Float, dim: Float): Bitmap {
    val wide = (picture.width / (1 + 9 * blur)).roundToInt().coerceIn(1, 1080)
    val high = (picture.height * wide / picture.width.toFloat()).roundToInt().coerceAtLeast(1)
    val small = picture.scale(wide, high).copy(Bitmap.Config.ARGB_8888, true)
    val radius = (blur * .035f * minOf(wide, high)).roundToInt()
    val pixels = IntArray(wide * high).also { small.getPixels(it, 0, wide, 0, 0, wide, high) }
    // Averaging three times over comes very close to a real blur.
    if (radius > 0) repeat(3) { spread(pixels, high, wide, 1, wide, radius); spread(pixels, wide, high, wide, 1, radius) }
    val left = ((1 - dim) * 256).roundToInt()
    for (i in pixels.indices) pixels[i].let { pixels[i] = (255 shl 24) or ((it shr 16 and 255) * left shr 8 shl 16) or ((it shr 8 and 255) * left shr 8 shl 8) or ((it and 255) * left shr 8) }
    small.setPixels(pixels, 0, wide, 0, 0, wide, high)
    return small
}

/** Gives every pixel the average of its neighbors along [count] lines of [length] pixels, which are [step] apart. */
private fun spread(pixels: IntArray, count: Int, length: Int, step: Int, next: Int, radius: Int) {
    val line = IntArray(length)
    val span = 2 * radius + 1
    for (row in 0 until count) {
        for (i in 0 until length) line[i] = pixels[row * next + i * step]
        fun at(i: Int) = line[i.coerceIn(0, length - 1)]
        var r = 0; var g = 0; var b = 0
        for (i in -radius..radius) at(i).let { r += it shr 16 and 255; g += it shr 8 and 255; b += it and 255 }
        for (i in 0 until length) {
            pixels[row * next + i * step] = (255 shl 24) or (r / span shl 16) or (g / span shl 8) or (b / span)
            val (into, out) = at(i + radius + 1) to at(i - radius)
            r += (into shr 16 and 255) - (out shr 16 and 255); g += (into shr 8 and 255) - (out shr 8 and 255); b += (into and 255) - (out and 255)
        }
    }
}

/** Lays [picture] over a window of [size] the way the background is, and then draws it [zoom] times smaller around [center]. */
fun Matrix.cover(picture: Bitmap, size: Size, zoom: Float = 1f, center: Offset = Offset.Zero) {
    val fit = maxOf(size.width / picture.width, size.height / picture.height)
    setScale(fit, fit)
    postTranslate((size.width - picture.width * fit) / 2, (size.height - picture.height * fit) / 2)
    if (zoom != 1f) postScale(1 / zoom, 1 / zoom, center.x, center.y)
}

/** Fills something flat, such as a page or menu, with [blend]. If that is see-through, the blurred background shows. [at] says where it is in the window. */
@Composable
fun Modifier.pane(blend: Blend, at: (() -> Offset)? = null): Modifier {
    if (!blend.isClear) return background(blend.brush)
    val glass = LocalGlass.current
    val picture = glass.picture ?: return background(glass.tone).background(blend.brush)
    val window = LocalWindowInfo.current.containerSize
    var found by remember { mutableStateOf(Offset.Zero) }
    val shader = remember(picture) { BitmapShader(picture, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR) }
    val matrix = remember { Matrix() }
    return onGloballyPositioned { found = it.positionInRoot() }.drawBehind {
        val place = at?.invoke() ?: found
        matrix.cover(picture, if (window.width > 0) Size(window.width.toFloat(), window.height.toFloat()) else size)
        matrix.postTranslate(-place.x, -place.y)
        shader.setLocalMatrix(matrix)
        drawRect(ShaderBrush(shader))
        drawRect(blend.brush)
    }
}
