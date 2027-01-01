package com.workspacehub.launcher

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The clay color that Claude artifacts start with. */
const val CLAY = 0xFFC96F4E.toInt()

/** How the launcher links to a project of its own. Followed by the repository's name. */
const val PROJECT_LINK = "workspacehub:project/"

/** What an icon is stored under, or null without one. Icons from the library, whose names start with @, are kept apart for each [url] so that each can have its own look. */
fun iconKeyOf(icon: String?, url: String) = when { icon == null -> null; icon.startsWith("app:") -> icon.drop(4); icon.startsWith("@") -> "glyph:${icon.drop(1)}#$url"; else -> "file:$icon" }

/** Something a hexagon can hold. */
sealed interface Tile {
    /** What its picture is stored under, or null when it shows a letter instead. */
    val iconKey: String?

    /** The name of this tile's own workspace grid, if it is given one. */
    val workspaceId: String get() = "ws:" + when (this) { is App -> key; is Link -> url; is Folder -> id }

    /** An installed app; [key] is "package/activity". [label] is its name if it came in a preset from a phone that has it. */
    data class App(val key: String, val label: String? = null) : Tile {
        override val iconKey get() = key
    }

    /**
     * A website, Claude artifact, contact or project, opened by its link as if it were an app. [icon] is a file name, or @ and a name in the icon library.
     * For a contact, [via] names the [ChatApp] and [to] is the number or username as it was typed.
     */
    data class Link(val name: String, val url: String, val color: Blend = Blend(CLAY), val icon: String? = null, val via: String? = null, val to: String? = null) : Tile {
        constructor(name: String, url: String, color: Int, icon: String? = null, via: String? = null, to: String? = null) : this(name, url, Blend(color), icon, via, to)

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

    /** Several of these behind one hexagon. */
    data class Folder(val name: String, val tiles: List<Tile>, val color: Blend = Blend(SLATE), val id: String = "folder:${UUID.randomUUID()}") : Tile {
        override val iconKey get() = null
    }

    /** Itself, or what is in it if it is a folder. */
    val each: List<Tile> get() = if (this is Folder) tiles else listOf(this)

    /** With [to] done to it, or to everything in it if it is a folder. What becomes null is left out. */
    fun map(to: (Tile) -> Tile?): Tile? = if (this is Folder) tiles.mapNotNull(to).let { kept -> if (kept.isEmpty() && tiles.isNotEmpty()) null else copy(tiles = kept) } else to(this)

    fun toJson(): JSONObject = when (this) {
        is App -> JSONObject().put("app", key).putOpt("label", label)
        is Folder -> JSONObject().put("folder", name).put("tiles", JSONArray(tiles.map { it.toJson() })).put("color", color.toJson()).put("id", id)
        is Link -> JSONObject().put("name", name).put("url", url).put("color", color.toJson()).putOpt("icon", icon).putOpt("via", via).putOpt("to", to)
    }

    companion object {
        fun fromJson(json: JSONObject): Tile =
            if (json.has("app")) App(json.getString("app"), json.optString("label").ifEmpty { null })
            else if (json.has("folder")) json.getJSONArray("tiles").let { list -> Folder(json.getString("folder"), List(list.length()) { fromJson(list.getJSONObject(it)) }.filter { it !is Folder }, Blend.of(json.opt("color")) ?: Blend(SLATE), json.getString("id")) }
            else Link(json.getString("name"), json.getString("url"), Blend.of(json.opt("color")) ?: Blend(CLAY), json.optString("icon").ifEmpty { null }, json.optString("via").ifEmpty { null }, json.optString("to").ifEmpty { null })
    }
}

/** Hexagons in the first ring around the center, and in all rings together with the one in the middle, which is the last. */
const val HOME_SLOTS = 6
const val HOME_RINGS = 5
const val CENTER_SLOT = 90
const val ALL_SLOTS = 91

/** The home hexagons: six clockwise from the upper right, then each further ring from the top, and last the one in the middle. Null means empty. */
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
