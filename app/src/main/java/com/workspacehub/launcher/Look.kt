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
    /** How much see-through colors blur and bend the background picture, from 0 to 1. */
    val glassBlur: Float = .5f, val glassBend: Float = .5f,
    /** What each gesture on the home tab does, as in [Deed.id], for those that don't do the usual. */
    val gestures: Map<Gesture, String> = emptyMap(),
    /** How little it takes to swipe, where 1 is usual and more is easier. */
    val swipe: Float = 1f,
    /** Whether sliding over hexagons and letting go opens one, on the home tab and in All apps. Otherwise only a tap does. */
    val slideHome: Boolean = true, val slideApps: Boolean = true,
    /** How hexagons come in, and whether those of the home tab move a little when you come back from an app. */
    val showHome: Show = Show.home, val showApps: Show = Show.apps, val showFolder: Show = Show.folder, val showAgain: Boolean = false,
    val disk: DiskLook = DiskLook(),
    /** How solid pages and the tabs on them are, from 0 to 1, and how round those tabs are and how thick their edge is, in dp. */
    val pageSolid: Float = 1f, val cardSolid: Float = 1f, val cardRound: Float = 22f, val cardEdge: Float = 0f,
    /** Whether the tabs on the front page of Settings each have a hint of their own color. */
    val cardTint: Boolean = true,
    /** Whether workspaces stay in the middle like the home tab, unless one says otherwise. */
    val centered: Boolean = false,
    /** Whether the app under a resting finger comes to the middle. */
    val snap: Boolean = false,
    /** Whether pulling down hides everything, and how far down the screen that can start, in dp below the status bar. */
    val hiding: Boolean = true, val hideZone: Float = 130f,
    /** How blurred the background picture is with the icons there and with them gone, and how dark it is then. */
    val showBlur: Float = 0f, val hideBlur: Float = 0f, val hideDim: Float = 0f,
    /** Whether there is a lock to pull down while everything is hidden, and whether it asks for the phone's fingerprint or PIN. */
    val lock: Boolean = true, val lockAsk: Boolean = false,
    /** The clock while everything is hidden: its size, place from 0 at the top to 1, color (null for white), font (null for the usual) and what else it says. */
    val clock: Boolean = false, val clockSize: Float = 1f, val clockAt: Float = .12f, val clockSide: ClockSide = ClockSide.Middle, val clockColor: Blend? = null, val clockFont: String? = null,
    val clockDate: Boolean = true, val clockEvent: Boolean = false,
    /** Whether the theme draws all logos in two shades on matte black, see [Duo], those of projects too. */
    val duo: Boolean = false, val duoProjects: Boolean = false,
    /** Whether the menu button is the launcher's logo. */
    val logoMenu: Boolean = true,
    /** The size of hexagons on the Projects tab, and how round they are if not as everywhere. */
    val projectSize: Float = 1f, val projectCorner: Float? = null,
    /** The hexagon in the middle of it. */
    val projectHub: HubLook = HubLook(),
    /** What color the sides of hexagons and buttons get. */
    val sides: Sides = Sides.Top,
    /** How tall buttons are, in dp, and how round their corners if not like the hexagons'. */
    val buttonHeight: Float = 5f, val buttonCorner: Float? = null,
    /** Whether words that are too wide get smaller instead of being cut off. */
    val fitText: Boolean = true,
    /** The name of the theme that this look began as, and the colors it gives each app. */
    val themeName: String? = null, val dice: Dice = Dice(),
) {
    /** Whether the theme decides on colors for each app. */
    val themed get() = duo || dice.on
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
        "weight" to weight, "logos" to logos.name, "logoBlend" to logoBlend?.toString(), "shaded" to shaded, "logosOnly" to logosOnly, "menuGrid" to menuGrid, "folded" to folded, "glassBlur" to glassBlur, "glassBend" to glassBend,
        "centered" to centered, "snap" to snap, "hiding" to hiding, "hideZone" to hideZone, "showBlur" to showBlur, "hideBlur" to hideBlur, "hideDim" to hideDim, "lock" to lock, "lockAsk" to lockAsk,
        "clock" to clock, "clockSize" to clockSize, "clockAt" to clockAt, "clockSide" to clockSide.name, "clockColor" to clockColor?.toString(), "clockFont" to clockFont, "clockDate" to clockDate, "clockEvent" to clockEvent,
    ) + Area.entries.associate { "area.$it" to areas[it]?.toString() } + Gesture.entries.associate { "gesture.$it" to gestures[it] } + feel.toMap() +
        (0..HOME_RINGS).flatMap { listOf("ring.$it.size" to ringSize[it], "ring.$it.gap" to ringGap[it]) } + showHome.toMap("show.home") + showApps.toMap("show.apps") + showFolder.toMap("show.folder") + disk.toMap() +
        mapOf("swipe" to swipe, "slideHome" to slideHome, "slideApps" to slideApps, "again" to showAgain, "pageSolid" to pageSolid, "cardSolid" to cardSolid, "cardRound" to cardRound, "cardEdge" to cardEdge, "cardTint" to cardTint,
            "duo" to duo, "duoProjects" to duoProjects, /* Before 1.1 the style had a light rim of its own. */ "duoRim" to null, "logoMenu" to logoMenu, "projectSize" to projectSize, "projectCorner" to projectCorner,
            "sides" to sides.name, "buttonHeight" to buttonHeight, "buttonCorner" to buttonCorner, "fitText" to fitText, "themeName" to themeName) + projectHub.toMap() + dice.toMap()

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
        val BUTTON_HEIGHT = 0f..10f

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
                map["theme"].let { if (it is Int) Blend(it) else Blend.read(it as? String) }, yes("shine", base.shine).let { if (yes("duo", false)) yes("duoRim", it) else it },
                yes("symbols", base.symbols), SymbolLook.entries.find { it.name == text("symbolLook") } ?: base.symbolLook,
                yes("stay", base.stay), yes("behind", base.behind), yes("autoWorkspace", base.autoWorkspace), yes("watch", base.watch),
                number("vibrancy", base.vibrancy, 0f..2f), Area.entries.mapNotNull { area -> text("area.$area")?.let { area to Fill.read(it) } }.toMap(),
                yes("flow", base.flow), all("appsOnly"), text("font"), number("textSize", base.textSize, .8f..1.4f),
                SymbolDraw.entries.find { it.name == text("draw") } ?: base.draw, number("line", base.line, 1f..3f), number("weight", base.weight, -1f..1f),
                LogoPaint.entries.find { it.name == text("logos") } ?: base.logos, Blend.read(text("logoBlend")), yes("shaded", base.shaded), all("logosOnly"),
                yes("menuGrid", base.menuGrid), all("folded").orEmpty(), Feel.read(map), number("glassBlur", base.glassBlur, 0f..1f), number("glassBend", base.glassBend, 0f..1f), Gesture.entries.mapNotNull { gesture -> text("gesture.$gesture")?.let { gesture to it } }.toMap(),
                // In 0.13 one switch was for everywhere, and turning it off brought apps to the middle instead.
                number("swipe", base.swipe, SWIPE), yes("slideHome", yes("slide", base.slideHome)), yes("slideApps", yes("slide", base.slideApps)), Show.read(map, "show.home", base.showHome).let { if (it == Show.slowHome) base.showHome else it }, Show.read(map, "show.apps", base.showApps), Show.read(map, "show.folder", base.showFolder),
                /* "showAgain" in 0.14.0 was on without anyone choosing it. */ yes("again", base.showAgain), DiskLook.read(map), number("pageSolid", base.pageSolid, 0f..1f), number("cardSolid", base.cardSolid, 0f..1f), number("cardRound", base.cardRound, CARD_ROUND), number("cardEdge", base.cardEdge, CARD_EDGE), yes("cardTint", base.cardTint),
                yes("centered", base.centered), yes("snap", base.snap) || "slideHome" !in map && !yes("slide", true), yes("hiding", base.hiding), number("hideZone", base.hideZone, 60f..500f),
                number("showBlur", base.showBlur, 0f..1f), number("hideBlur", base.hideBlur, 0f..1f), number("hideDim", base.hideDim, 0f..1f), yes("lock", base.lock), yes("lockAsk", base.lockAsk),
                yes("clock", base.clock), number("clockSize", base.clockSize, .5f..1.8f), number("clockAt", base.clockAt, 0f..1f), ClockSide.entries.find { it.name == text("clockSide") } ?: base.clockSide,
                Blend.read(text("clockColor")), text("clockFont"), yes("clockDate", base.clockDate), yes("clockEvent", base.clockEvent),
                yes("duo", base.duo), yes("duoProjects", base.duoProjects), yes("logoMenu", base.logoMenu), number("projectSize", base.projectSize, DiskLook.SIZE), (map["projectCorner"] as? Number)?.let { number("projectCorner", base.feel.corner, Feel.CORNER) },
                HubLook.read(map, DiskLook.read(map)), Sides.entries.find { it.name == text("sides") } ?: base.sides, number("buttonHeight", base.buttonHeight, BUTTON_HEIGHT), (map["buttonCorner"] as? Number)?.let { number("buttonCorner", base.feel.corner, Feel.CORNER) },
                // What was a style of its own before 1.1 is a theme now.
                yes("fitText", base.fitText), text("themeName") ?: "Kousmouli".takeIf { yes("duo", false) }, Dice.read(map),
            )
        }
    }
}

/** Ready-made looks for the icons of apps. */
enum class IconMix(val title: String, val apply: (Look) -> Look) {
    Original("Original", { it.plainLogos().copy(logos = LogoPaint.Own, shaded = true, areas = it.areas - Area.Apps) }),
    Brand("Own colors on black", { it.logosOn(LogoPaint.Brand, Fill(From.Own, Blend(Color.Black))) }),
    Mono("Your theme on black", { it.logosOn(LogoPaint.Theme, Fill(From.Own, Blend(Color.Black))) }),
    White("White on black", { it.logosOn(LogoPaint.Chosen, Fill(From.Own, Blend(Color.Black)), Blend(Color.White)) }),
    Ink("Black on white", { it.logosOn(LogoPaint.Chosen, Fill(From.Own, Blend(Color(0xFFF4F5F6))), Blend(Blend.Ink)) }),
    Paper("Own colors on white", { it.logosOn(LogoPaint.Brand, Fill(From.Own, Blend(Color(0xFFF4F5F6)))) }),
    OnTheme("White on your theme", { it.logosOn(LogoPaint.Chosen, Fill(From.Theme), Blend(Color.White)) }),
}

/** Without the theme's own way with app icons, for when you choose another. */
fun Look.plainLogos() = copy(duo = false, dice = dice.copy(ground = null, logo = null))

private fun Look.logosOn(logos: LogoPaint, ground: Fill, color: Blend? = logoBlend) = plainLogos().copy(logos = logos, logoBlend = color, logosOnly = null, shaded = true, appsOnly = null, areas = areas + (Area.Apps to ground))
