package com.workspacehub.launcher

import org.json.JSONArray
import org.json.JSONObject

/** The clay color that Claude artifacts start with. */
const val CLAY = 0xFFC96F4E.toInt()

/** How the launcher links to a project of its own. Followed by the repository's name. */
const val PROJECT_LINK = "workspacehub:project/"

/** What an icon is stored under, or null without one. Icons from the library, whose names start with @, are kept apart for each [url] so that each can have its own look. */
fun iconKeyOf(icon: String?, url: String) = when { icon == null -> null; icon.startsWith("@") -> "glyph:${icon.drop(1)}#$url"; else -> "file:$icon" }

/** Something a hexagon can hold. */
sealed interface Tile {
    /** What its picture is stored under, or null when it shows a letter instead. */
    val iconKey: String?

    /** The name of this tile's own workspace grid, if it is given one. */
    val workspaceId: String get() = "ws:" + when (this) { is App -> key; is Link -> url }

    /** An installed app; [key] is "package/activity". */
    data class App(val key: String) : Tile {
        override val iconKey get() = key
    }

    /**
     * A website, Claude artifact, contact or project, opened by its link as if it were an app. [icon] is a file name, or @ and a name in the icon library.
     * For a contact, [via] names the [ChatApp] and [to] is the number or username as it was typed.
     */
    data class Link(val name: String, val url: String, val color: Int = CLAY, val icon: String? = null, val via: String? = null, val to: String? = null) : Tile {
        override val iconKey get() = iconKeyOf(icon, url)
        val chat get() = ChatApp.named(via)
        /** What the small mark for a contact's app is stored under. */
        val badgeKey get() = chat?.let { "chat:${it.name}" }
        /** The repository this opens, if it is a project. */
        val project get() = url.takeIf { it.startsWith(PROJECT_LINK) }?.removePrefix(PROJECT_LINK)
        /** The page of the launcher this goes to, if it is a button for one. */
        val place get() = url.takeIf { it.startsWith(PLACE_LINK) }?.removePrefix(PLACE_LINK)
        val isArtifact get() = claudeLink(url) != null
    }

    fun toJson(): JSONObject = when (this) {
        is App -> JSONObject().put("app", key)
        is Link -> JSONObject().put("name", name).put("url", url).put("color", color).putOpt("icon", icon).putOpt("via", via).putOpt("to", to)
    }

    companion object {
        fun fromJson(json: JSONObject): Tile =
            if (json.has("app")) App(json.getString("app"))
            else Link(json.getString("name"), json.getString("url"), json.optInt("color", CLAY), json.optString("icon").ifEmpty { null }, json.optString("via").ifEmpty { null }, json.optString("to").ifEmpty { null })
    }
}

/** Hexagons in the first ring around the center, and in both rings together. */
const val HOME_SLOTS = 6
const val ALL_SLOTS = 18

/** The hexagons around the center: six clockwise from the upper right, then twelve outside them from the top. Null means empty. */
data class HomeTiles(val slots: List<Tile?> = List(ALL_SLOTS) { null }) {
    fun put(slot: Int, tile: Tile?) = HomeTiles(slots.mapIndexed { i, old -> if (i == slot) tile else old })
    fun swap(a: Int, b: Int) = put(a, slots[b]).put(b, slots[a])
    fun toJson(): String = JSONArray(slots.map { it?.toJson() ?: JSONObject.NULL }).toString()

    companion object {
        /** Unreadable or missing text gives an empty home, never a crash. */
        fun fromJson(text: String?): HomeTiles = runCatching {
            val saved = JSONArray(text!!)
            HomeTiles(List(ALL_SLOTS) { i -> saved.optJSONObject(i)?.let(Tile::fromJson) })
        }.getOrDefault(HomeTiles())
    }
}

/** Reads a web address, adding https:// if it was left out. Returns null if it isn't one. */
fun webLink(text: String): String? {
    val link = text.trim().let { if ("://" in it) it else "https://$it" }
    return link.takeIf { Regex("https?://[^\\s/?#@]+\\.[^\\s/?#@.]{2,}([/?#]\\S*)?", RegexOption.IGNORE_CASE).matches(it) }
}

/** Like [webLink], but only for claude.ai. */
fun claudeLink(text: String): String? =
    webLink(text)?.takeIf { Regex("https://(www\\.)?claude\\.ai/\\S+").matches(it) }
