package com.workspacehub.launcher

import org.json.JSONArray
import org.json.JSONObject

/** How you get around with Kousmouli's own controls in place of Android's. */
enum class NavMode(val title: String, val about: String) {
    Off("Android's own", "Kousmouli adds nothing over other apps."),
    Buttons("Three hexagons", "A bar at the bottom, like Android's buttons."),
    Floating("One floating hexagon", "Tap, hold and swipe each do something. Drag it while holding to put it elsewhere."),
    Gestures("Gestures", "A thin strip at the bottom to swipe on."),
}

/** Something that gets you around the phone. Android does these for an accessibility service. [since] is the Android version that first could. */
enum class NavDeed(val title: String, val glyph: String, val since: Int = 26) {
    None("Nothing", "hexagon"), Back("Back", "arrow-left"), Home("Home", "home"), Recents("Recent apps", "stack-2"), Notices("Notifications", "bell"), Controls("Quick settings", "adjustments"),
    Lock("Lock the phone", "lock", 28), Shot("Screenshot", "camera", 28),
}

data class NavButton(val deed: NavDeed, val hold: NavDeed = NavDeed.None, /** The key of a [Glyph], or null for that of what it does. */ val icon: String? = null) {
    val glyph get() = icon ?: deed.glyph
}

/** The choices about [NavMode]. [size] is how high a hexagon is and [raise] how far up it all is, in dp, and [x] and [y] are where the floating one is, from 0 to 1. */
data class NavLook(
    val mode: NavMode = NavMode.Off,
    val buttons: List<NavButton> = listOf(NavButton(NavDeed.Back), NavButton(NavDeed.Home), NavButton(NavDeed.Recents)),
    val size: Float = 44f, val raise: Float = 0f, val solid: Float = .9f,
    val fill: Blend? = null, val ink: Blend? = null, val x: Float = .96f, val y: Float = .6f,
    /** What each way of using the floating hexagon or the strip does. */
    val tap: NavDeed = NavDeed.Back, val hold: NavDeed = NavDeed.Recents, val up: NavDeed = NavDeed.Home, val down: NavDeed = NavDeed.Notices, val left: NavDeed = NavDeed.Back, val right: NavDeed = NavDeed.Recents, val icon: String = "hexagon",
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "nav.mode" to mode.name, "nav.size" to size, "nav.raise" to raise, "nav.solid" to solid, "nav.fill" to fill?.toString(), "nav.ink" to ink?.toString(), "nav.x" to x, "nav.y" to y, "nav.icon" to icon,
        "nav.tap" to tap.name, "nav.hold" to hold.name, "nav.up" to up.name, "nav.down" to down.name, "nav.left" to left.name, "nav.right" to right.name,
        "nav.buttons" to JSONArray(buttons.map { JSONObject().put("deed", it.deed.name).put("hold", it.hold.name).putOpt("icon", it.icon) }).toString(),
    )

    companion object {
        /** Under this name the look is in the saved settings. */
        const val MODE = "look.nav.mode"
        const val MOST = 5
        val SIZE = 32f..72f
        val RAISE = 0f..80f
        val SOLID = .15f..1f

        fun read(map: Map<String, *>) = NavLook().let { base ->
            fun number(key: String, usual: Float, range: ClosedFloatingPointRange<Float>) = (map["nav.$key"] as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(range) ?: usual
            fun deed(name: Any?, usual: NavDeed) = NavDeed.entries.find { it.name == name } ?: usual
            val buttons = runCatching { JSONArray(map["nav.buttons"] as String).let { list -> List(list.length()) { list.getJSONObject(it).run { NavButton(deed(getString("deed"), NavDeed.None), deed(optString("hold"), NavDeed.None), optString("icon").ifEmpty { null }) } } } }.getOrNull()
            NavLook(
                NavMode.entries.find { it.name == map["nav.mode"] } ?: base.mode, buttons?.take(MOST)?.ifEmpty { null } ?: base.buttons, number("size", base.size, SIZE), number("raise", base.raise, RAISE), number("solid", base.solid, SOLID),
                Blend.read(map["nav.fill"] as? String), Blend.read(map["nav.ink"] as? String), number("x", base.x, 0f..1f), number("y", base.y, 0f..1f),
                deed(map["nav.tap"], base.tap), deed(map["nav.hold"], base.hold), deed(map["nav.up"], base.up), deed(map["nav.down"], base.down), deed(map["nav.left"], base.left), deed(map["nav.right"], base.right), map["nav.icon"] as? String ?: base.icon,
            )
        }
    }
}
