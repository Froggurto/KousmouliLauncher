package com.workspacehub.launcher

import androidx.compose.ui.graphics.Color
import android.content.SharedPreferences

enum class Backdrop(val title: String) { Black("Black"), Phone("Phone's wallpaper"), Picture("Picture") }

/** What color the logos of apps get. */
enum class LogoPaint(val title: String) { Own("As they are"), Brand("Each app's own color"), Theme("Your theme"), Chosen("A color you pick") }

/** The choices in Settings about how the launcher looks. */
data class Look(
    val backdrop: Backdrop = Backdrop.Black,
    /** The file of the chosen background picture. */
    val picture: String? = null,
    /** How much the background is darkened, from 0 to 1. */
    val dim: Float = .35f,
    /** Which rings of the home tab show, where 0 is the hexagon in the middle, and how large and how far out each is for those that aren't as usual. */
    val rings: Set<Int> = setOf(0, 1), val ringSize: Map<Int, Float> = emptyMap(), val ringGap: Map<Int, Float> = emptyMap(),
    /** Whether the controls take the colors of the phone's wallpaper even over plain black. */
    val tint: Boolean = true,
    /** The color or gradient chosen for the whole launcher, or null to follow the background. */
    val theme: Blend? = null,
    /** Whether hexagons have light catching their edge. */
    val shine: Boolean = true,
    /** Whether basic apps get WorkspaceHub's own icons, and how those are colored. */
    val symbols: Boolean = false,
    val symbolLook: SymbolLook = SymbolLook.Wallpaper,
    /** Whether All apps and Projects are still there when you come back from an app. */
    val stay: Boolean = true,
    /** Whether an app's workspace waits behind it. */
    val behind: Boolean = true,
    /** Whether every app gets a workspace the first time it opens. */
    val autoWorkspace: Boolean = false,
    /** Whether to offer a way out when the launcher freezes. */
    val watch: Boolean = true,
    /** How colorful the theme is: 1 leaves it as it is. */
    val vibrancy: Float = 1f,
    /** Where each part gets its color, for parts that don't do the standard. */
    val areas: Map<Area, Fill> = emptyMap(),
    /** Whether gradients on hexagons go on from one to the next. */
    val flow: Boolean = false,
    /** The apps whose icons get the color for [Area.Apps], or null for all. */
    val appsOnly: Set<String>? = null,
    /** The font, as in [FontChoice.key]. */
    val font: String? = null,
    val textSize: Float = 1f,
    /** How WorkspaceHub's own icons are drawn, and how thick their lines are. */
    val draw: SymbolDraw = SymbolDraw.Line,
    val line: Float = 2f,
    /** How much thicker or thinner the strokes of app logos are, from -1 to 1. */
    val weight: Float = 0f,
    /** The color of app logos, the one you picked, whether they keep their shading, and for which apps, or null for all. */
    val logos: LogoPaint = LogoPaint.Own, val logoBlend: Blend? = null, val shaded: Boolean = true, val logosOnly: Set<String>? = null,
    /** Whether the side menu shows hexagons instead of a list, and which of its parts are folded. */
    val menuGrid: Boolean = false, val folded: Set<String> = emptySet(),
    val feel: Feel = Feel(),
    /** What each gesture on the home tab does, as in [Deed.id], for those that don't do the usual. */
    val gestures: Map<Gesture, String> = emptyMap(),
    /** How little it takes to swipe, where 1 is usual and more is easier. */
    val swipe: Float = 1f,
    /** Whether sliding over hexagons and letting go opens one, on the home tab and in All apps. Otherwise only a tap does. */
    val slideHome: Boolean = true, val slideApps: Boolean = true,
    /** How hexagons come in, and whether those of the home tab do so again when you come back from an app. */
    val showHome: Show = Show.home, val showApps: Show = Show.apps, val showFolder: Show = Show.folder, val showAgain: Boolean = true,
    val disk: DiskLook = DiskLook(),
    /** How solid pages and the tabs on them are, from 0 to 1, and how round those tabs are and how thick their edge is, in dp. */
    val pageSolid: Float = 1f, val cardSolid: Float = 1f, val cardRound: Float = 22f, val cardEdge: Float = 0f,
    /** Whether the tabs on the front page of Settings each have a hint of their own color. */
    val cardTint: Boolean = true,
) {
    fun fill(area: Area) = areas[area] ?: Fill()
    fun sizeOf(ring: Int) = ringSize[ring] ?: 1f
    fun gapOf(ring: Int) = ringGap[ring] ?: 1f
    /** The outermost ring that shows. */
    val outer get() = rings.maxOrNull() ?: 0
    /** The home hexagons that show. */
    val slots get() = slotsOf(rings)

    /** Everything in it, under the names it is saved as. */
    fun toMap(): Map<String, Any?> = mapOf(
        "backdrop" to backdrop.name, "picture" to picture, "dim" to dim, "rings" to rings.map { "$it" }.toSet(), "tint" to tint, "theme" to theme?.toString(), "shine" to shine, "symbols" to symbols, "symbolLook" to symbolLook.name,
        "stay" to stay, "behind" to behind, "autoWorkspace" to autoWorkspace, "watch" to watch, "vibrancy" to vibrancy, "flow" to flow, "appsOnly" to appsOnly, "font" to font, "textSize" to textSize, "draw" to draw.name, "line" to line,
        "weight" to weight, "logos" to logos.name, "logoBlend" to logoBlend?.toString(), "shaded" to shaded, "logosOnly" to logosOnly, "menuGrid" to menuGrid, "folded" to folded,
    ) + Area.entries.associate { "area.$it" to areas[it]?.toString() } + Gesture.entries.associate { "gesture.$it" to gestures[it] } + feel.toMap() +
        (0..HOME_RINGS).flatMap { listOf("ring.$it.size" to ringSize[it], "ring.$it.gap" to ringGap[it]) } + showHome.toMap("show.home") + showApps.toMap("show.apps") + showFolder.toMap("show.folder") + disk.toMap() +
        mapOf("swipe" to swipe, "slideHome" to slideHome, "slideApps" to slideApps, "showAgain" to showAgain, "pageSolid" to pageSolid, "cardSolid" to cardSolid, "cardRound" to cardRound, "cardEdge" to cardEdge, "cardTint" to cardTint)

    fun save(prefs: SharedPreferences) = prefs.edit().apply {
        for ((name, value) in toMap()) "look.$name".let { key ->
            when (value) {
                null -> remove(key)
                is Boolean -> putBoolean(key, value)
                is Float -> putFloat(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> putString(key, value.toString())
            }
        }
    }.apply()

    companion object {
        val RING_SIZE = .5f..1.15f
        val RING_GAP = .8f..1.8f
        val SWIPE = .4f..2.5f
        val CARD_ROUND = 0f..40f
        val CARD_EDGE = 0f..4f

        fun fromPrefs(prefs: SharedPreferences) = read(prefs.all.filterKeys { it.startsWith("look.") }.mapKeys { it.key.removePrefix("look.") })

        /** Takes what it understands from [map] and the usual for the rest, so that neither an old nor a broken one does harm. */
        fun read(map: Map<String, *>) = Look().let { base ->
            fun yes(key: String, usual: Boolean) = map[key] as? Boolean ?: usual
            fun number(key: String, usual: Float, range: ClosedFloatingPointRange<Float>) = (map[key] as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(range) ?: usual
            fun text(key: String) = map[key] as? String
            fun rings(key: String, range: ClosedFloatingPointRange<Float>) = (0..HOME_RINGS).filter { map["ring.$it.$key"] is Number }.associateWith { number("ring.$it.$key", 1f, range) }
            fun all(key: String) = (map[key] as? Set<*>)?.filterIsInstance<String>()?.toSet()
            Look(
                Backdrop.entries.find { it.name == text("backdrop") } ?: base.backdrop, text("picture"), number("dim", base.dim, 0f..1f), // Before 0.12 there was only a switch for the second ring.
                all("rings")?.mapNotNull { it.toIntOrNull()?.takeIf { ring -> ring in 0..HOME_RINGS } }?.toSet()?.ifEmpty { null } ?: if (yes("twoRings", false)) setOf(0, 1, 2) else base.rings,
                rings("size", RING_SIZE), rings("gap", RING_GAP), yes("tint", base.tint),
                // Before 0.9 the theme was a single color.
                map["theme"].let { if (it is Int) Blend(it) else Blend.read(it as? String) }, yes("shine", base.shine),
                yes("symbols", base.symbols), SymbolLook.entries.find { it.name == text("symbolLook") } ?: base.symbolLook,
                yes("stay", base.stay), yes("behind", base.behind), yes("autoWorkspace", base.autoWorkspace), yes("watch", base.watch),
                number("vibrancy", base.vibrancy, 0f..2f), Area.entries.mapNotNull { area -> text("area.$area")?.let { area to Fill.read(it) } }.toMap(),
                yes("flow", base.flow), all("appsOnly"), text("font"), number("textSize", base.textSize, .8f..1.4f),
                SymbolDraw.entries.find { it.name == text("draw") } ?: base.draw, number("line", base.line, 1f..3f), number("weight", base.weight, -1f..1f),
                LogoPaint.entries.find { it.name == text("logos") } ?: base.logos, Blend.read(text("logoBlend")), yes("shaded", base.shaded), all("logosOnly"),
                yes("menuGrid", base.menuGrid), all("folded").orEmpty(), Feel.read(map), Gesture.entries.mapNotNull { gesture -> text("gesture.$gesture")?.let { gesture to it } }.toMap(),
                number("swipe", base.swipe, SWIPE), yes("slideHome", base.slideHome), yes("slideApps", base.slideApps), Show.read(map, "show.home", base.showHome), Show.read(map, "show.apps", base.showApps), Show.read(map, "show.folder", base.showFolder),
                yes("showAgain", base.showAgain), DiskLook.read(map), number("pageSolid", base.pageSolid, 0f..1f), number("cardSolid", base.cardSolid, 0f..1f), number("cardRound", base.cardRound, CARD_ROUND), number("cardEdge", base.cardEdge, CARD_EDGE), yes("cardTint", base.cardTint),
            )
        }
    }
}

/** Ready-made looks for the icons of apps. */
enum class IconMix(val title: String, val apply: (Look) -> Look) {
    Original("Original", { it.copy(logos = LogoPaint.Own, shaded = true, areas = it.areas - Area.Apps) }),
    Brand("Own colors on black", { it.logosOn(LogoPaint.Brand, Fill(From.Own, Blend(Color.Black))) }),
    Mono("Your theme on black", { it.logosOn(LogoPaint.Theme, Fill(From.Own, Blend(Color.Black))) }),
    White("White on black", { it.logosOn(LogoPaint.Chosen, Fill(From.Own, Blend(Color.Black)), Blend(Color.White)) }),
    Ink("Black on white", { it.logosOn(LogoPaint.Chosen, Fill(From.Own, Blend(Color(0xFFF4F5F6))), Blend(Blend.Ink)) }),
    Paper("Own colors on white", { it.logosOn(LogoPaint.Brand, Fill(From.Own, Blend(Color(0xFFF4F5F6)))) }),
    OnTheme("White on your theme", { it.logosOn(LogoPaint.Chosen, Fill(From.Theme), Blend(Color.White)) }),
}

private fun Look.logosOn(logos: LogoPaint, ground: Fill, color: Blend? = logoBlend) = copy(logos = logos, logoBlend = color, logosOnly = null, shaded = true, appsOnly = null, areas = areas + (Area.Apps to ground))
