package com.workspacehub.launcher

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity

/** What can be done on the home tab besides touching a hexagon. [usual] is the [Deed.id] it does until you choose another. */
enum class Gesture(val title: String, val glyph: String, val usual: String) {
    Up("Swipe up", "rocket", "apps"), Down("Swipe down", "ripple", "notifications"), Left("Swipe left", "layout-grid", "apps"), Right("Swipe right", "layout-grid", "apps"), Twice("Tap an empty place twice", "target", "none"),
}

/** Something a gesture can do. [id] is what is saved: one of these, or "app:" and a key, or "grid/" and a workspace. */
data class Deed(val id: String, val title: String) {
    companion object {
        val all = listOf(
            Deed("none", "Nothing"), Deed("apps", "All apps"), Deed("search", "Search apps"), Deed("notifications", "Notifications"), Deed("controls", "Quick settings"), Deed("menu", "Side menu"),
            Deed("projects", "Projects"), Deed("settings", "WorkspaceHub's settings"), Deed("torch", "Flashlight"), Deed("hide", "Hide everything"),
        )
    }
}

fun Look.deed(gesture: Gesture) = gestures[gesture] ?: gesture.usual

/** Pulls down the notifications, or the quick settings. Android has no official way for home screens, so some phones may not allow it. */
@SuppressLint("WrongConstant")
fun pullDown(context: Context, controls: Boolean): Boolean = runCatching {
    Class.forName("android.app.StatusBarManager").getMethod(if (controls) "expandSettingsPanel" else "expandNotificationsPanel").invoke(context.getSystemService("statusbar"))
}.isSuccess

/**
 * The swipe a finger made by going [moved] and letting go at [speed], or null. Ending [onApp] usually means that app instead, and so does starting
 * [fromApp] going up or down, unless it was a flick. [fromMiddle] every quick move onto an app means that app.
 */
fun Density.swipeOf(moved: Offset, speed: Velocity, onApp: Boolean, fromApp: Boolean, fromMiddle: Boolean): Gesture? = when {
    sideways(moved) && (!onApp || !fromMiddle && flicked(moved, speed.x)) -> if (moved.x < 0) Gesture.Left else Gesture.Right
    upright(moved) && (!onApp && !fromApp || !fromMiddle && flicked(Offset(moved.y, 0f), speed.y)) -> if (moved.y < 0) Gesture.Up else Gesture.Down
    else -> null
}
