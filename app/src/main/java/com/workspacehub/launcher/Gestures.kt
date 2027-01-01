package com.workspacehub.launcher

import android.annotation.SuppressLint
import android.content.Context

/** What can be done on the home tab besides touching a hexagon. [usual] is the [Deed.id] it does until you choose another. */
enum class Gesture(val title: String, val glyph: String, val usual: String) {
    Up("Swipe up", "rocket", "apps"), Down("Swipe down", "ripple", "hide"), Left("Swipe left", "layout-grid", "apps"), Right("Swipe right", "layout-grid", "apps"), Twice("Tap an empty place twice", "target", "none"),
}

/** Something a gesture can do. [id] is what is saved: one of these, or "app:" and a key, or "grid/" and a workspace. */
data class Deed(val id: String, val title: String) {
    companion object {
        val all = listOf(
            Deed("none", "Nothing"), Deed("home", "Home"), Deed("hide", "Hide the hexagons"), Deed("apps", "All apps"), Deed("search", "Search apps"), Deed("notifications", "Notifications"), Deed("controls", "Quick settings"), Deed("menu", "Side menu"),
            Deed("projects", "Projects"), Deed("settings", "WorkspaceHub's settings"), Deed("torch", "Flashlight"),
        )
    }
}

fun Look.deed(gesture: Gesture) = gestures[gesture] ?: gesture.usual

/** Pulls down the notifications, or the quick settings. It needs the permission EXPAND_STATUS_BAR, and Android has no official way, so some phones may not allow it. */
@SuppressLint("WrongConstant")
fun pullDown(context: Context, controls: Boolean): Boolean = runCatching {
    Class.forName("android.app.StatusBarManager").getMethod(if (controls) "expandSettingsPanel" else "expandNotificationsPanel").invoke(context.getSystemService("statusbar"))
}.isSuccess
