package com.workspacehub.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.DisplayMetrics
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

@Immutable
data class AppEntry(val key: String, val label: String, val icon: HexIcon? = null, val genre: Genre = Genre.Other)

/** An icon redrawn as a square that fills a hexagon edge to edge, and its main color. */
@Immutable
class HexIcon(val bitmap: Bitmap, val color: Color) {
    /** The color group it is sorted under. */
    val shade by lazy { mainShade(bitmap) }
}

/** Lower-cases and drops accents, so "cafe" finds "Café" and "αθηνα" finds "Αθήνα". */
private fun fold(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "")
    .lowercase(Locale.ROOT)
    .replace('ς', 'σ')

/** Best matches first: name starts with the query, then a word in it does, then it appears anywhere. */
fun searchApps(apps: List<AppEntry>, query: String): List<AppEntry> {
    val wanted = fold(query.trim())
    if (wanted.isEmpty()) return apps
    fun rank(app: AppEntry): Int {
        val label = fold(app.label)
        return when {
            label.startsWith(wanted) -> 0
            label.split(Regex("[^\\p{L}\\p{N}]+")).any { it.startsWith(wanted) } -> 1
            wanted in label -> 2
            else -> 3
        }
    }
    return apps.map { it to rank(it) }.filter { it.second < 3 }.sortedBy { it.second }.map { it.first }
}

/** The average color of what is painted, ignoring see-through parts. */
fun mainColor(bitmap: Bitmap): Color {
    val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
    var r = 0f
    var g = 0f
    var b = 0f
    var total = 0f
    for (x in 0 until 24) for (y in 0 until 24) {
        val c = Color(small.getPixel(x, y))
        r += c.red * c.alpha
        g += c.green * c.alpha
        b += c.blue * c.alpha
        total += c.alpha
    }
    return if (total == 0f) Color.Gray else Color(r / total, g / total, b / total)
}

/** The part of a picture that isn't see-through, and what share of that part is solid. */
private fun solidPart(picture: Bitmap): Pair<Rect, Float> {
    val w = picture.width
    val h = picture.height
    val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
    val box = Rect(w, h, 0, 0)
    var solid = 0
    for (y in 0 until h) for (x in 0 until w) if (pixels[y * w + x] ushr 24 > 100) {
        solid++
        box.union(x, y, x + 1, y + 1)
    }
    return if (solid == 0) Rect(0, 0, w, h) to 0f else box to solid / (box.width().toFloat() * box.height())
}

/**
 * Enlarges a picture until it covers a hexagon, trimming see-through edges first. A plate of any
 * usual shape, round or square, fills it completely. A loose logo is enlarged as far as it goes,
 * on [behind] or else a pale or deep shade that sets it off.
 */
fun fillHexagon(picture: Bitmap, size: Int, behind: Color? = null): Bitmap {
    val (box, share) = solidPart(picture)
    val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    val plate = share > .7f
    val main = mainColor(picture)
    // Behind a plate this only shows through soft edges, so it matches.
    canvas.drawColor((if (plate) main else behind ?: if (main.luminance() < .5f) lerp(main, Color.White, .86f) else lerp(main, Color.Black, .82f)).toArgb())
    // A circle as wide as the picture just touches all six corners. The rest hides its soft edge.
    val wanted = size * if (plate) 1.06f else .74f
    val scale = if (plate) wanted / minOf(box.width(), box.height()) else wanted / maxOf(box.width(), box.height())
    val w = box.width() * scale / 2
    val h = box.height() * scale / 2
    canvas.drawBitmap(picture, box, RectF(size / 2f - w, size / 2f - h, size / 2f + w, size / 2f + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return result
}

/**
 * Modern icons come as two oversized layers, so they can fill a hexagon with no gaps. Older icons,
 * and modern ones with a missing layer, are finished pictures that get enlarged to fill it.
 */
fun hexIcon(drawable: Drawable, size: Int): HexIcon {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (drawable is AdaptiveIconDrawable) {
        val bleed = size / 8
        for (layer in listOf(drawable.background, drawable.foreground)) {
            layer?.setBounds(-bleed, -bleed, size + bleed, size + bleed)
            layer?.draw(canvas)
        }
    } else {
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
    }
    val full = if (drawable is AdaptiveIconDrawable && solidPart(bitmap).let { (box, share) -> share > .97f && box.width() > size * .97f && box.height() > size * .97f }) bitmap else fillHexagon(bitmap, size)
    return HexIcon(full, mainColor(full))
}

/** Reads and opens the apps installed on the phone. */
class InstalledApps(private val context: Context) {
    private val service = context.getSystemService(LauncherApps::class.java)
    private val user = Process.myUserHandle()
    private val density = context.resources.displayMetrics.density

    /** Calls [emit] with names first so the list appears at once, then again with icons. */
    fun load(emit: (List<AppEntry>) -> Unit) {
        val collator = Collator.getInstance()
        val found = service.getActivityList(null, user)
            .filter { it.componentName.packageName != context.packageName }
            .map { it to AppEntry(it.componentName.flattenToString(), it.label.toString(), genre = genre(it.applicationInfo)) }
            .sortedWith { a, b -> collator.compare(a.second.label, b.second.label) }
        emit(found.map { it.second })
        val size = (LIST_ICON_DP * density).toInt()
        emit(found.map { (info, app) -> app.copy(icon = runCatching { hexIcon(info.getIcon(DisplayMetrics.DENSITY_XXHIGH), size).also { it.shade } }.getOrNull()) })
    }

    @Suppress("DEPRECATION") // Older games only set this flag.
    private fun genre(info: ApplicationInfo) = genreOf(
        info.category, info.flags and ApplicationInfo.FLAG_IS_GAME != 0, info.flags and ApplicationInfo.FLAG_SYSTEM != 0, info.packageName,
    )

    /** A sharp icon for the home screen, or null if the app is gone. */
    fun largeIcon(key: String): HexIcon? = runCatching {
        val component = ComponentName.unflattenFromString(key)!!
        val info = service.getActivityList(component.packageName, user).first { it.componentName == component }
        hexIcon(info.getIcon(DisplayMetrics.DENSITY_XXXHIGH), (HOME_ICON_DP * density).toInt())
    }.getOrNull()

    /** The icon of the first of [packages] that is installed. */
    fun iconOf(packages: List<String>): HexIcon? = packages.firstNotNullOfOrNull { name ->
        runCatching { hexIcon(service.getActivityList(name, user).first().getIcon(DisplayMetrics.DENSITY_XXHIGH), (LIST_ICON_DP * density).toInt()) }.getOrNull()
    }

    /** Returns false if the app is gone or refuses to start. */
    fun open(key: String) = attempt(key) { service.startMainActivity(it, user, null, null) }

    fun openInfo(key: String) = attempt(key) { service.startAppDetailsActivity(it, user, null, null) }

    private fun attempt(key: String, action: (ComponentName) -> Unit): Boolean =
        runCatching { action(ComponentName.unflattenFromString(key)!!) }.isSuccess

    fun registerCallback(callback: LauncherApps.Callback) = service.registerCallback(callback)
    fun unregisterCallback(callback: LauncherApps.Callback) = service.unregisterCallback(callback)

    private companion object {
        const val LIST_ICON_DP = 80
        const val HOME_ICON_DP = 120
    }
}
