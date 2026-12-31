package com.workspacehub.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import java.net.URL

/** Addresses where a page says its icons are, best first, then the two places sites usually keep one. */
fun iconAddresses(html: String, page: String): List<String> {
    fun attribute(tag: String, name: String) =
        Regex("""\b$name\s*=\s*("([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE).find(tag)
            ?.let { m -> m.groupValues.drop(2).firstOrNull { it.isNotEmpty() } }
    val base = URL(page)
    val declared = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { match ->
        val tag = match.value
        val rel = attribute(tag, "rel")?.lowercase().orEmpty().split(Regex("\\s+"))
        val href = attribute(tag, "href")?.replace("&amp;", "&") ?: return@mapNotNull null
        val touch = rel.any { it.startsWith("apple-touch-icon") }
        if ("icon" !in rel && !touch) return@mapNotNull null
        // Android can't read SVG pictures without extra code.
        if (href.startsWith("data:") || ".svg" in href.lowercase() || attribute(tag, "type")?.contains("svg") == true) return@mapNotNull null
        val size = attribute(tag, "sizes")?.substringBefore('x')?.toIntOrNull() ?: if (touch) 180 else 16
        runCatching { URL(base, href).toString() }.getOrNull()?.let { it to size }
    }.sortedByDescending { it.second }.map { it.first }.toList()
    return (declared + listOf("/apple-touch-icon.png", "/favicon.ico").map { URL(base, it).toString() }).distinct()
}

/** Looks for a website's own icon. Returns null when it has none that can be read. Runs slowly; not for the main thread. */
fun fetchSiteIcon(page: String): Bitmap? {
    val site = runCatching { httpGet(page, 600_000) }.getOrElse { Downloaded(ByteArray(0), page.replaceFirst(Regex("^http:"), "https:")) }
    return iconAddresses(site.text, site.address).take(6).firstNotNullOfOrNull { address ->
        runCatching { readBitmap(httpGet(address).bytes) }.getOrNull()?.takeIf { it.width >= 16 }
    }
}

private fun readBitmap(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 900) }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** Reads a picture chosen from the phone, shrunk to a sensible size. */
fun readPicture(context: Context, uri: Uri): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(maxOf(1, minOf(info.size.width, info.size.height) / 900))
        }
    } else context.contentResolver.openInputStream(uri)!!.use { readBitmap(it.readBytes()) }
}.getOrNull()

/**
 * Fits a picture to a hexagon. One that fills its square is cropped to cover the hexagon. One with
 * see-through corners, like most logos, sits on [color] with room around it.
 */
fun linkIcon(picture: Bitmap, color: Color, size: Int): HexIcon {
    val source = if (picture.config == Bitmap.Config.ARGB_8888) picture else picture.copy(Bitmap.Config.ARGB_8888, false)
    val side = minOf(source.width, source.height)
    val left = (source.width - side) / 2
    val top = (source.height - side) / 2
    val edge = side / 12
    val solid = listOf(edge to edge, side - 1 - edge to edge, edge to side - 1 - edge, side - 1 - edge to side - 1 - edge)
        .all { (x, y) -> source.getPixel(left + x, top + y) ushr 24 > 200 }
    val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    canvas.drawColor(lerp(color, Color.Black, .45f).toArgb())
    val inset = if (solid) 0 else (size * .23f).toInt()
    canvas.drawBitmap(
        source, Rect(left, top, left + side, top + side), Rect(inset, inset, size - inset, size - inset),
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
    )
    return HexIcon(result, mainColor(result))
}
