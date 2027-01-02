package com.workspacehub.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.DisplayMetrics
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

@Immutable
data class AppEntry(val key: String, val label: String, val icon: HexIcon? = null, val genre: Genre = Genre.Other)

/**
 * An icon redrawn as a square that fills a hexagon edge to edge, its main color, and the color along its sides: on average,
 * and at each point of the outline. With [flow], a gradient goes on from hexagon to hexagon behind [loose], the same icon without its background.
 */
@Immutable
class HexIcon(val bitmap: Bitmap, val color: Color, val edge: Color = color, val rims: List<Color> = emptyList(), val flow: Blend? = null, val loose: Bitmap? = null,
    /** Whether it is in two shades as in the Kousmouli theme, and if so whether its colors were picked for it. */
    val duo: Boolean = false, val bland: Boolean = false) {
    /** The color group it is sorted under. */
    val shade by lazy { if (duo) shadeOf(color.toArgb()) else mainShade(bitmap) }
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

/** An app's own icon as a hexagon shows it. */
fun hexIcon(drawable: Drawable, size: Int, style: IconStyle = IconStyle()): HexIcon = Logo.of(drawable, size).at(style, size)

/** Reads and opens the apps installed on the phone. */
class InstalledApps(private val context: Context) {
    private val service = context.getSystemService(LauncherApps::class.java)
    private val user = Process.myUserHandle()
    private val density = context.resources.displayMetrics.density

    /** Calls [emit] with names first so the list appears at once, then again with icons, each [dress]ed in its own style. */
    fun load(dress: (key: String, original: () -> Logo?) -> Pair<Logo, IconStyle>?, flows: (key: String) -> Boolean, emit: (List<AppEntry>) -> Unit) {
        val collator = Collator.getInstance()
        val found = service.getActivityList(null, user)
            .filter { it.componentName.packageName != context.packageName }
            .map { it to AppEntry(it.componentName.flattenToString(), it.label.toString(), genre = genre(it.applicationInfo)) }
            .sortedWith { a, b -> collator.compare(a.second.label, b.second.label) }
        emit(found.map { it.second })
        val size = (LIST_ICON_DP * density).toInt()
        emit(found.parallelStream().map { (info, app) -> app.copy(icon = runCatching {
            dress(app.key) { Logo.of(info.getIcon(DisplayMetrics.DENSITY_XXHIGH), size) }?.let { (logo, style) -> logo.at(style, size, flows(app.key)).also { it.shade } }
        }.getOrNull()) }.collect(java.util.stream.Collectors.toList()))
    }

    @Suppress("DEPRECATION") // Older games only set this flag.
    private fun genre(info: ApplicationInfo) = genreOf(
        info.category, info.flags and ApplicationInfo.FLAG_IS_GAME != 0, info.flags and ApplicationInfo.FLAG_SYSTEM != 0, info.packageName,
    )

    /** A sharp icon for the home screen, or null if the app is gone. */
    fun logo(key: String): Logo? = runCatching {
        val component = ComponentName.unflattenFromString(key)!!
        val info = service.getActivityList(component.packageName, user).first { it.componentName == component }
        Logo.of(info.getIcon(DisplayMetrics.DENSITY_XXXHIGH), (HOME_ICON_DP * density).toInt())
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
