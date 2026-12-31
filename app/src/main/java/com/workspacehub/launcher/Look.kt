package com.workspacehub.launcher

import android.content.SharedPreferences

enum class Backdrop(val title: String) { Black("Black"), Phone("Phone's wallpaper"), Picture("Picture") }

/** The choices in Settings about how the launcher looks and is steered. */
data class Look(
    val backdrop: Backdrop = Backdrop.Black,
    /** The file of the chosen background picture. */
    val picture: String? = null,
    /** How much the background is darkened, from 0 to 1. */
    val dim: Float = .35f,
    val twoRings: Boolean = false,
    /** Hexagon back, home and apps buttons in place of Android's bar, while the launcher is on screen. */
    val hexButtons: Boolean = true,
) {
    fun save(prefs: SharedPreferences) = prefs.edit().putString("look.backdrop", backdrop.name).putString("look.picture", picture)
        .putFloat("look.dim", dim).putBoolean("look.twoRings", twoRings).putBoolean("look.hexButtons", hexButtons).apply()

    companion object {
        fun fromPrefs(prefs: SharedPreferences) = Look().let { base ->
            Look(
                Backdrop.entries.find { it.name == prefs.getString("look.backdrop", null) } ?: base.backdrop, prefs.getString("look.picture", null),
                prefs.getFloat("look.dim", base.dim), prefs.getBoolean("look.twoRings", base.twoRings), prefs.getBoolean("look.hexButtons", base.hexButtons),
            )
        }
    }
}
