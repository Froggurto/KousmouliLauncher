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
    /** The color chosen for the buttons and menus, or null to follow the background. */
    val theme: Int? = null,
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
) {
    fun save(prefs: SharedPreferences) = prefs.edit().putString("look.backdrop", backdrop.name).putString("look.picture", picture)
        .putFloat("look.dim", dim).putBoolean("look.twoRings", twoRings).putBoolean("look.tint", tint)
        .putBoolean("look.shine", shine)
        .putBoolean("look.symbols", symbols).putString("look.symbolLook", symbolLook.name).putBoolean("look.stay", stay).putBoolean("look.behind", behind)
        .putBoolean("look.autoWorkspace", autoWorkspace).putBoolean("look.watch", watch).apply { if (theme != null) putInt("look.theme", theme) else remove("look.theme") }.apply()

    companion object {
        fun fromPrefs(prefs: SharedPreferences) = Look().let { base ->
            Look(
                Backdrop.entries.find { it.name == prefs.getString("look.backdrop", null) } ?: base.backdrop, prefs.getString("look.picture", null),
                prefs.getFloat("look.dim", base.dim), prefs.getBoolean("look.twoRings", base.twoRings), prefs.getBoolean("look.tint", base.tint),
                if (prefs.contains("look.theme")) prefs.getInt("look.theme", 0) else null, prefs.getBoolean("look.shine", base.shine),
                prefs.getBoolean("look.symbols", base.symbols), SymbolLook.entries.find { it.name == prefs.getString("look.symbolLook", null) } ?: base.symbolLook,
                prefs.getBoolean("look.stay", base.stay), prefs.getBoolean("look.behind", base.behind), prefs.getBoolean("look.autoWorkspace", base.autoWorkspace), prefs.getBoolean("look.watch", base.watch),
            )
        }
    }
}
