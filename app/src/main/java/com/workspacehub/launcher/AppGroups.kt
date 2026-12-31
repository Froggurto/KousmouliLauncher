package com.workspacehub.launcher

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color.RGBToHSV
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import kotlin.math.sqrt

enum class AppSort(val title: String) { Name("A to Z"), Genre("Genre"), Color("Color") }

/** Names are saved with your own choices, so renaming one here loses them. */
enum class Genre(val title: String) {
    Games("Games"), Social("Social"), Music("Music"), Video("Video"), Photos("Photos"), News("News and books"), Travel("Maps and travel"),
    Work("Work"), Shopping("Shopping"), Money("Money"), Health("Health"), Tools("Tools"), Other("Other"),
}

private val genreHints = listOf(
    Genre.Photos to "photo|camera|gallery|snapseed|lightroom",
    Genre.Music to "music|spotify|soundcloud|podcast|radio|shazam|audio",
    Genre.Video to "youtube|netflix|video|disneyplus|twitch|primevideo|vlc|movie",
    Genre.Social to "whatsapp|telegram|messag|messenger|facebook|instagram|discord|snapchat|tiktok|musically|twitter|reddit|viber|signal|dialer|contacts|linkedin|threads",
    Genre.Money to "bank|wallet|paypal|revolut|finance|crypto|money|budget|monzo",
    Genre.Travel to "maps|waze|uber|booking|airbnb|airline|flight|travel|transit|navigation",
    Genre.Shopping to "shop|amazon|ebay|aliexpress|temu|vinted|ikea|foodpanda|wolt|store|vending",
    Genre.Health to "health|fitness|workout|strava|medical|sleep",
    Genre.News to "news|kindle|books|wikipedia|magazine",
    Genre.Work to "mail|gm|outlook|office|docs|sheets|slides|drive|calendar|notes?|keep|slack|teams|notion|anthropic|chatgpt|github|zoom",
    Genre.Tools to "chrome|browser|firefox|calculator|clock|settings|files?|weather|recorder|translate|authenticator|vpn|cleaner",
).map { (genre, words) -> genre to Regex("(^|[._])($words)|($words)([._]|$)") }

/** What an app says it is, or failing that a guess from its package name. Many apps don't say. */
fun genreOf(category: Int, isGame: Boolean, isSystem: Boolean, packageName: String): Genre = when {
    isGame || category == ApplicationInfo.CATEGORY_GAME -> Genre.Games
    category == ApplicationInfo.CATEGORY_AUDIO -> Genre.Music
    category == ApplicationInfo.CATEGORY_VIDEO -> Genre.Video
    category == ApplicationInfo.CATEGORY_IMAGE -> Genre.Photos
    category == ApplicationInfo.CATEGORY_SOCIAL -> Genre.Social
    category == ApplicationInfo.CATEGORY_NEWS -> Genre.News
    category == ApplicationInfo.CATEGORY_MAPS -> Genre.Travel
    category == ApplicationInfo.CATEGORY_PRODUCTIVITY -> Genre.Work
    category == ApplicationInfo.CATEGORY_ACCESSIBILITY -> Genre.Tools
    else -> genreHints.firstOrNull { it.second.containsMatchIn(packageName.lowercase()) }?.first ?: if (isSystem) Genre.Tools else Genre.Other
}

/** Color groups in the order they are shown. White takes in light gray. */
enum class Shade { White, Gray, Black, Red, Orange, Yellow, Green, Teal, Blue, Purple, Pink }

fun shadeOf(rgb: Int): Shade {
    val hsv = FloatArray(3)
    RGBToHSV((rgb shr 16) and 255, (rgb shr 8) and 255, rgb and 255, hsv)
    val (hue, strength, light) = hsv
    return when {
        light < .2f -> Shade.Black
        strength < .16f || light < .3f && strength < .4f -> if (light > .76f) Shade.White else if (light > .3f) Shade.Gray else Shade.Black
        hue < 14 || hue >= 345 -> Shade.Red
        hue < 42 -> Shade.Orange
        hue < 68 -> Shade.Yellow
        hue < 160 -> Shade.Green
        hue < 192 -> Shade.Teal
        hue < 252 -> Shade.Blue
        hue < 290 -> Shade.Purple
        else -> Shade.Pink
    }
}

/** The group most of a picture falls in. An average would call a red and white icon pink. */
fun mainShade(bitmap: Bitmap): Shade {
    val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
    val votes = IntArray(Shade.entries.size)
    // The outer ring is mostly cut off by the hexagon.
    for (x in 3 until 21) for (y in 3 until 21) small.getPixel(x, y).let { if (it ushr 24 > 127) votes[shadeOf(it).ordinal]++ }
    return Shade.entries[votes.indices.maxBy { votes[it] }]
}

/** Apps in the order to show them, in titled groups for genres. [apps] come in alphabetical order. */
fun arrange(apps: List<AppEntry>, sort: AppSort, genre: (AppEntry) -> Genre): List<Pair<String?, List<AppEntry>>> = when (sort) {
    AppSort.Name -> listOf(null to apps)
    AppSort.Genre -> apps.groupBy(genre).toSortedMap().map { (genre, members) -> genre.title to members }
    AppSort.Color -> listOf(null to apps.sortedWith(compareBy({ it.icon?.shade ?: Shade.Gray }, { shadeOrder(it.icon) })))
}

/** Lightest first among whites, grays and blacks; around the color wheel for the rest. */
private fun shadeOrder(icon: HexIcon?): Float {
    val color = icon?.color ?: return 0f
    if (icon.shade <= Shade.Black) return -(color.red + color.green + color.blue)
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    return (hsv[0] + 15) % 360 // Red straddles the end of the wheel, so start just before it.
}

/** Where each app goes, in pixels from the middle of the space. [radius] is a hexagon's, with its share of the gap. */
class AppLayout(val radius: Float, val places: Map<String, Offset>, val titles: List<Title>) {
    class Title(val text: String, val at: Offset, val width: Float)
}

/**
 * Fits every group in the space with hexagons as large as possible, up to [largest]. Rows are
 * staggered like a honeycomb. Titled groups are stacked in as many side-by-side lanes as suits them.
 */
fun layoutApps(groups: List<Pair<String?, List<String>>>, width: Float, height: Float, largest: Float, titleHeight: Float): AppLayout {
    val root = sqrt(3f)
    val titled = groups.any { it.first != null }

    /** One group's place. [x] counts hexagon widths, [y] counts radii, and [above] the titles over it, its own included. */
    class Slot(val title: String?, val keys: List<String>, val columns: Int, val x: Float, val y: Float, val above: Int)
    class Plan(val radius: Float, val slots: List<Slot>)

    fun plan(lanes: Int, columns: Int): Plan {
        val filled = FloatArray(lanes)
        val titles = IntArray(lanes)
        val slots = groups.map { (title, keys) ->
            val lane = (0 until lanes).minBy { filled[it] + titles[it] * 1.5f }
            if (titled) titles[lane]++
            Slot(title, keys, columns, lane * (columns + .8f), filled[lane], titles[lane])
                .also { filled[lane] += (keys.size + columns - 1) / columns * 1.5f + .5f }
        }
        val across = lanes * (columns + .5f) + (lanes - 1) * .3f
        val down = (0 until lanes).minOf { (height - titles[it] * titleHeight) / (filled[it] + .4f) }
        return Plan(minOf(largest, width / (across * root), down), slots)
    }
    val most = groups.maxOfOrNull { it.second.size } ?: 0
    if (most == 0) return AppLayout(largest, emptyMap(), emptyList())
    // Of equally large plans the widest wins, so a few apps make a cluster and not a column.
    val best = (1..minOf(4, groups.size)).flatMap { lanes -> (1..maxOf(2, most)).map { plan(lanes, it) } }
        .reduce { a, b -> if (b.radius >= a.radius) b else a }
    val r = best.radius.coerceAtLeast(1f)

    val places = LinkedHashMap<String, Offset>()
    for (slot in best.slots) slot.keys.forEachIndexed { i, key ->
        val row = i / slot.columns
        places[key] = Offset((slot.x + i % slot.columns + .5f + (row % 2) * .5f) * root * r, (slot.y + 1 + row * 1.5f) * r + slot.above * titleHeight)
    }
    val shift = Offset((places.values.maxOf { it.x } + root / 2 * r) / 2, (places.values.maxOf { it.y } + r * 1.4f) / 2)
    val titles = best.slots.filter { it.title != null }.map {
        AppLayout.Title(it.title!!, Offset((it.x + .1f) * root * r, it.y * r + (it.above - .5f) * titleHeight) - shift, it.columns * root * r)
    }
    return AppLayout(r, places.mapValues { it.value - shift }, titles)
}
