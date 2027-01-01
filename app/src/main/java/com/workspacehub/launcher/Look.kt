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
    val twoRings: Boolean = false,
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
) {
    fun fill(area: Area) = areas[area] ?: Fill()

    /** Everything in it, under the names it is saved as. */
    fun toMap(): Map<String, Any?> = mapOf(
        "backdrop" to backdrop.name, "picture" to picture, "dim" to dim, "twoRings" to twoRings, "tint" to tint, "theme" to theme?.toString(), "shine" to shine, "symbols" to symbols, "symbolLook" to symbolLook.name,
        "stay" to stay, "behind" to behind, "autoWorkspace" to autoWorkspace, "watch" to watch, "vibrancy" to vibrancy, "flow" to flow, "appsOnly" to appsOnly, "font" to font, "textSize" to textSize, "draw" to draw.name, "line" to line,
        "weight" to weight, "logos" to logos.name, "logoBlend" to logoBlend?.toString(), "shaded" to shaded, "logosOnly" to logosOnly, "menuGrid" to menuGrid, "folded" to folded, "glassBlur" to glassBlur, "glassBend" to glassBend,
    ) + Area.entries.associate { "area.$it" to areas[it]?.toString() } + Gesture.entries.associate { "gesture.$it" to gestures[it] } + feel.toMap()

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
        fun fromPrefs(prefs: SharedPreferences) = read(prefs.all.filterKeys { it.startsWith("look.") }.mapKeys { it.key.removePrefix("look.") })

        /** Takes what it understands from [map] and the usual for the rest, so that neither an old nor a broken one does harm. */
        fun read(map: Map<String, *>) = Look().let { base ->
            fun yes(key: String, usual: Boolean) = map[key] as? Boolean ?: usual
            fun number(key: String, usual: Float, range: ClosedFloatingPointRange<Float>) = (map[key] as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(range) ?: usual
            fun text(key: String) = map[key] as? String
            fun all(key: String) = (map[key] as? Set<*>)?.filterIsInstance<String>()?.toSet()
            Look(
                Backdrop.entries.find { it.name == text("backdrop") } ?: base.backdrop, text("picture"), number("dim", base.dim, 0f..1f), yes("twoRings", base.twoRings), yes("tint", base.tint),
                // Before 0.9 the theme was a single color.
                map["theme"].let { if (it is Int) Blend(it) else Blend.read(it as? String) }, yes("shine", base.shine),
                yes("symbols", base.symbols), SymbolLook.entries.find { it.name == text("symbolLook") } ?: base.symbolLook,
                yes("stay", base.stay), yes("behind", base.behind), yes("autoWorkspace", base.autoWorkspace), yes("watch", base.watch),
                number("vibrancy", base.vibrancy, 0f..2f), Area.entries.mapNotNull { area -> text("area.$area")?.let { area to Fill.read(it) } }.toMap(),
                yes("flow", base.flow), all("appsOnly"), text("font"), number("textSize", base.textSize, .8f..1.4f),
                SymbolDraw.entries.find { it.name == text("draw") } ?: base.draw, number("line", base.line, 1f..3f), number("weight", base.weight, -1f..1f),
                LogoPaint.entries.find { it.name == text("logos") } ?: base.logos, Blend.read(text("logoBlend")), yes("shaded", base.shaded), all("logosOnly"),
                yes("menuGrid", base.menuGrid), all("folded").orEmpty(), Feel.read(map), number("glassBlur", base.glassBlur, 0f..1f), number("glassBend", base.glassBend, 0f..1f), Gesture.entries.mapNotNull { gesture -> text("gesture.$gesture")?.let { gesture to it } }.toMap(),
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
