package com.workspacehub.launcher

import android.content.SharedPreferences

enum class Backdrop(val title: String) { Black("Black"), Phone("Phone's wallpaper"), Picture("Picture") }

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
) {
    fun fill(area: Area) = areas[area] ?: Fill()

    fun save(prefs: SharedPreferences) = prefs.edit().putString("look.backdrop", backdrop.name).putString("look.picture", picture)
        .putFloat("look.dim", dim).putBoolean("look.twoRings", twoRings).putBoolean("look.tint", tint)
        .putBoolean("look.shine", shine)
        .putBoolean("look.symbols", symbols).putString("look.symbolLook", symbolLook.name).putBoolean("look.stay", stay).putBoolean("look.behind", behind)
        .putBoolean("look.autoWorkspace", autoWorkspace).putBoolean("look.watch", watch)
        .putString("look.theme", theme?.toString()).putFloat("look.vibrancy", vibrancy).putBoolean("look.flow", flow).putStringSet("look.appsOnly", appsOnly)
        .putString("look.font", font).putFloat("look.textSize", textSize).putString("look.draw", draw.name).putFloat("look.line", line)
        .apply { for (area in Area.entries) putString("look.area.$area", areas[area]?.toString()) }.apply()

    companion object {
        fun fromPrefs(prefs: SharedPreferences) = Look().let { base ->
            Look(
                Backdrop.entries.find { it.name == prefs.getString("look.backdrop", null) } ?: base.backdrop, prefs.getString("look.picture", null),
                prefs.getFloat("look.dim", base.dim), prefs.getBoolean("look.twoRings", base.twoRings), prefs.getBoolean("look.tint", base.tint),
                // Before 0.9 the theme was a single color.
                prefs.all["look.theme"].let { if (it is Int) Blend(it) else Blend.read(it as? String) }, prefs.getBoolean("look.shine", base.shine),
                prefs.getBoolean("look.symbols", base.symbols), SymbolLook.entries.find { it.name == prefs.getString("look.symbolLook", null) } ?: base.symbolLook,
                prefs.getBoolean("look.stay", base.stay), prefs.getBoolean("look.behind", base.behind), prefs.getBoolean("look.autoWorkspace", base.autoWorkspace), prefs.getBoolean("look.watch", base.watch),
                prefs.getFloat("look.vibrancy", base.vibrancy), Area.entries.mapNotNull { area -> prefs.getString("look.area.$area", null)?.let { area to Fill.read(it) } }.toMap(),
                prefs.getBoolean("look.flow", base.flow), prefs.getStringSet("look.appsOnly", null)?.toSet(), prefs.getString("look.font", null), prefs.getFloat("look.textSize", base.textSize),
                SymbolDraw.entries.find { it.name == prefs.getString("look.draw", null) } ?: base.draw, prefs.getFloat("look.line", base.line),
            )
        }
    }
}
