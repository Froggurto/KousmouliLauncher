package com.workspacehub.launcher

import android.content.SharedPreferences
import android.util.Base64
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** How much of the launcher a preset holds. */
enum class PresetKind(val title: String, val about: String) {
    Look("Look only", "Colors, icons, font and the shape of hexagons. Fits any phone."),
    Layout("Layout only", "Which apps, buttons and widgets are where, and your workspaces."),
    All("Everything", "Look, layout and all other settings. Good as a backup."),
}

/** A saved look or layout, as the text of its file. */
data class Preset(val name: String, val kind: PresetKind, val text: String)

/** Other settings that are not part of the look, by the start of their name. */
private val settingKeys = listOf("genre.", "sort", "apps.", "swatches.")
/** Everything that a layout is made of. */
private val layoutKeys = listOf("tiles", "workspaces", "field.")
/** What of the look isn't about looks, and stays when only a look is taken over. */
private val habits = setOf("twoRings", "rings", "disk.hubTap", "disk.hubHold", "projectHub.tap", "projectHub.hold", "projectHub.label", "fitText", "slide", "slideHome", "slideApps", "swipe", "stay", "behind", "autoWorkspace", "watch", "menuGrid", "folded", "centered", "snap", "hiding", "hideZone", "lock", "lockAsk", "clock", "clockDate", "clockEvent", "logoMenu") +
    Gesture.entries.map { "gesture.$it" } + (0..HOME_RINGS).flatMap { listOf("ring.$it.size", "ring.$it.gap") }

private fun SharedPreferences.under(starts: List<String>) = all.filter { (key, value) -> value != null && starts.any { if (it.endsWith(".")) key.startsWith(it) else key == it } }

private fun Map<String, *>.toJson() = JSONObject().also { json ->
    for ((key, value) in this) when (value) {
        null -> Unit
        is Float -> json.put(key, JSONObject().put("float", value.toDouble()))
        is Set<*> -> json.put(key, JSONObject().put("set", JSONArray(value.toList())))
        else -> json.put(key, value)
    }
}

/** The other way around. Anything that can't be a setting is left out. */
private fun JSONObject.toSettings(): Map<String, Any> = keys().asSequence().mapNotNull { key ->
    val value: Any? = when (val one = get(key)) {
        is String, is Boolean, is Int -> one
        is JSONObject -> if (one.has("float")) one.optDouble("float").toFloat().takeIf { it.isFinite() } else one.optJSONArray("set")?.let { list -> List(list.length()) { list.optString(it) }.toSet() }
        else -> null
    }
    value?.let { key to it }
}.toMap()

private fun SharedPreferences.Editor.putAny(key: String, value: Any) {
    when (value) { is String -> putString(key, value); is Boolean -> putBoolean(key, value); is Int -> putInt(key, value); is Float -> putFloat(key, value); is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet()) }
}

object Presets {
    private const val VERSION = 1
    /** Larger files are never ours. */
    const val LARGEST = 24_000_000

    fun text(map: Map<String, *>) = map.toJson().toString()
    fun settings(text: String): Map<String, Any> = JSONObject(text).toSettings()

    /** A look as it goes into a preset: without your background picture, and without a font that only this phone has. */
    fun portable(look: Look): Map<String, Any?> = look.toMap().filterKeys { it != "picture" && it !in habits }.toMutableMap().also {
        if (look.backdrop == Backdrop.Picture) it.remove("backdrop")
        if (look.font?.startsWith("file:") == true) it.remove("font")
    }

    /** What of a look says which colors apps got, apart from the palettes those are from. */
    val DICE = setOf("dice.seed", "dice.picks")

    /** The same theme with these colors for apps. */
    fun withDice(preset: Preset, dice: Dice): Preset {
        val json = JSONObject(preset.text)
        val look = json.optJSONObject("look") ?: return preset
        for (key in DICE) look.remove(key)
        dice.toMap().filterKeys { it in DICE }.toJson().let { own -> for (key in own.keys()) look.put(key, own.get(key)) }
        return preset.copy(text = json.toString())
    }

    /** [old] with the looks of [map], and its own habits. */
    fun look(map: Map<String, *>, old: Look): Look = Look.read(map.filterKeys { it != "picture" && it !in habits } + old.toMap().filterKeys { it in habits || it == "picture" || it == "backdrop" && "backdrop" !in map || it == "font" && "font" !in map })

    /**
     * Writes a preset from the saved settings. Your background picture and photo widgets never go along. Contacts and what you wrote in notes
     * and lists only do if [personal]. [label] gives an app's name for phones that don't have it.
     */
    fun write(name: String, kind: PresetKind, prefs: SharedPreferences, look: Look, pictures: File, personal: Boolean, label: (String) -> String?): String {
        val json = JSONObject().put("workspacehub", VERSION).put("name", name).put("kind", kind.name)
        if (kind != PresetKind.Layout) json.put("look", portable(look).toJson())
        if (kind == PresetKind.Look) prefs.getString("icon.$EVERY_APP", null)?.let { json.put("icons", JSONObject().put(EVERY_APP, it)) }
        if (kind == PresetKind.Look) return json.toString()

        val needed = HashSet<String>()
        // A contact's workspace is kept under their number, so neither it nor buttons to it may go along.
        fun someones(one: JSONObject) = one.has("via") || one.optString("url").startsWith(PROJECT_LINK)
        val spaces = runCatching { JSONArray(prefs.getString("workspaces", null)!!).let { list -> List(list.length()) { list.getJSONObject(it) } } }.getOrDefault(emptyList()).filter { personal || !someones(it) }
        val open = spaces.map { one -> one.optString("id").ifEmpty { Tile.fromJson(one).workspaceId } }.toSet()
        /** A tile as it goes along, or null if it is someone's. */
        fun carried(tile: Tile): Tile? = tile.map { one -> when {
            one is Tile.App -> one.copy(label = label(one.key) ?: one.label)
            one !is Tile.Link -> one
            one.chat != null -> if (personal) one.copy(icon = null) else null
            one.place?.startsWith("grid/") == true -> one.takeIf { it.place!!.removePrefix("grid/") in open }
            one.project != null -> if (personal) one else null
            else -> one.also { link -> link.icon?.takeIf { !it.startsWith("@") }?.let(needed::add) }
        } }
        fun carried(widget: FieldItem.Widget): FieldItem.Widget? = when (widget.kind) {
            // Android ties another app's widget to this phone, and the rest are photos.
            WidgetKind.Phone, WidgetKind.Photo -> null
            WidgetKind.Contact -> if (personal) widget.copy(data = widget.data - "face") else null
            WidgetKind.Note, WidgetKind.Todo, WidgetKind.Countdown -> if (personal) widget else widget.copy(data = emptyMap())
            else -> widget
        }
        json.put("tiles", JSONArray(HomeTiles.fromJson(prefs.getString("tiles", null)).slots.map { it?.let(::carried)?.toJson() ?: JSONObject.NULL }))
        json.put("fields", JSONObject().also { all -> for ((key, text) in prefs.under(listOf("field."))) {
            if (key.removePrefix("field.").let { it != HOME_GRID && it !in open }) continue
            val field = Field.fromJson(text as? String)
            all.put(key.removePrefix("field."), JSONArray(field.copy(items = field.items.mapNotNull { (cell, item) -> when (item) {
                is FieldItem.Holds -> carried(item.tile)?.let { FieldItem.Holds(it) }
                is FieldItem.Widget -> carried(item)
                is FieldItem.Painted -> item
            }?.let { cell to it } }.toMap()).toJson()))
        } })
        json.put("workspaces", JSONArray(spaces.map { one -> if (one.has("url") && !one.optString("icon").startsWith("@")) JSONObject(one.toString()).apply { remove("icon") } else one }))
        val icons = prefs.under(listOf("icon.")).mapKeys { it.key.removePrefix("icon.") }.filterKeys { !it.startsWith("file:") || it.removePrefix("file:") in needed }
        for (style in icons.values) IconStyle.read(style as? String).symbol?.takeIf { it.startsWith("file:") }?.let { needed += it.removePrefix("file:") }
        json.put("icons", icons.toJson())
        json.put("pictures", JSONObject().also { all -> for (file in needed) runCatching { File(pictures, file).takeIf { it.length() in 1..2_000_000 }?.readBytes() }.getOrNull()?.let { all.put(file, Base64.encodeToString(it, Base64.NO_WRAP)) } })
        if (kind == PresetKind.All) json.put("settings", (prefs.under(settingKeys) + look.toMap().filterKeys { it in habits }.mapKeys { "look.${it.key}" }).toJson())
        return json.toString()
    }

    /** Reads a file, or null if it isn't a preset. */
    fun read(text: String): Preset? = runCatching {
        val json = JSONObject(text)
        check(json.getInt("workspacehub") in 1..VERSION)
        Preset(json.optString("name").take(40).ifBlank { "Preset" }, PresetKind.valueOf(json.getString("kind")), text)
    }.getOrNull()

    /** What a link from someone else's file may open. */
    private val safe = setOf("http", "https", "claude", "workspacehub", "mailto", "tel", "sms", "smsto", "tg", "viber", "sgnl", "whatsapp")
    private fun allowed(tile: Tile): Tile? = tile.map { if (it is Tile.Link && it.url.substringBefore(':').lowercase() !in safe) null else it }

    /** Puts a preset into the saved settings. They have to be read again afterwards. */
    fun apply(preset: Preset, prefs: SharedPreferences, old: Look, pictures: File) {
        val json = JSONObject(preset.text)
        val edit = prefs.edit()
        var look = json.optJSONObject("look")?.let { look(it.toSettings(), old) } ?: old
        json.optJSONArray("tiles")?.let { tiles ->
            for (key in prefs.under(layoutKeys).keys) edit.remove(key)
            edit.putString("tiles", HomeTiles(HomeTiles.fromJson(tiles.toString()).slots.map { it?.let(::allowed) }).toJson()).putBoolean("appsMoved", true)
            json.optJSONObject("fields")?.let { fields -> for (id in fields.keys()) fields.optJSONArray(id)?.let { list ->
                val field = Field.fromJson(list.toString())
                edit.putString("field.$id", field.copy(items = field.items.mapNotNull { (cell, item) -> (if (item is FieldItem.Holds) allowed(item.tile)?.let { FieldItem.Holds(it) } else if (item is FieldItem.Widget && item.kind == WidgetKind.Phone) null else item)?.let { cell to it } }.toMap()).toJson())
            } }
            json.optJSONArray("workspaces")?.let { list -> edit.putString("workspaces", JSONArray((0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { one -> !one.has("url") || runCatching { allowed(Tile.fromJson(one)) }.getOrNull() != null }).toString()) }
            json.optJSONObject("pictures")?.let { all -> for (name in all.keys()) if (Regex("[\\w-]+\\.(png|jpg)").matches(name)) runCatching { File(pictures, name).writeBytes(Base64.decode(all.getString(name), Base64.DEFAULT)) } }
        }
        json.optJSONObject("icons")?.let { icons -> for ((key, style) in icons.toSettings()) if (style is String) edit.putString("icon.$key", style) }
        json.optJSONObject("settings")?.toSettings()?.let { settings ->
            look = Look.read(look.toMap() + settings.filterKeys { it.removePrefix("look.") in habits && it.startsWith("look.") }.mapKeys { it.key.removePrefix("look.") })
            // A file can't unlock what is locked here.
            for ((key, value) in settings) if (settingKeys.any { if (it.endsWith(".")) key.startsWith(it) else key == it } && !(key == "apps.locked" && prefs.contains(key))) edit.putAny(key, value)
        }
        edit.commit()
        (if (preset.kind == PresetKind.Look) look.copy(themeName = preset.name) else look).save(prefs)
    }

    /** All that a preset could change, to go back to. It stays on this phone, so nothing is left out. */
    fun snapshot(prefs: SharedPreferences): String = prefs.under(layoutKeys + settingKeys + listOf("look.", "icon.")).toJson().toString()

    fun restore(text: String, prefs: SharedPreferences) {
        val edit = prefs.edit()
        for (key in prefs.under(layoutKeys + settingKeys + listOf("look.", "icon.")).keys) edit.remove(key)
        for ((key, value) in JSONObject(text).toSettings()) edit.putAny(key, value)
        edit.commit()
    }

    private fun made(name: String, look: Look) = Preset(name, PresetKind.Look, JSONObject().put("workspacehub", VERSION).put("name", name).put("kind", PresetKind.Look.name).put("look", (portable(look.copy(themeName = name)) - "backdrop" - "font" - "dim" - "textSize" - "vibrancy").toJson()).toString())

    private fun own(color: Long) = Fill(From.Own, Blend(color.toInt()))

    /** Looks that come with WorkspaceHub. */
    val builtIn: List<Preset> by lazy {
        val black = Fill(From.Own, Blend(Color.Black))
        listOf(
            made("Original", Look()),
            made("Kousmouli", Look(duo = true, theme = Duo.OWN, shine = false)),
            made("Midnight neon", Look(theme = Blend(0xFF00F0FF.toInt(), 0xFFF000FF.toInt()), logos = LogoPaint.Brand, symbols = true, areas = mapOf(Area.Apps to black, Area.Menu to black, Area.Buttons to Fill(From.Theme), Area.Outlines to Fill(From.Theme)), symbolLook = SymbolLook.Dark, feel = Feeling.Playful.feel)),
            made("Clean white", Look(theme = Blend(0xFF2F8FE0.toInt()), logos = LogoPaint.Brand, symbols = true, areas = mapOf(Area.Apps to own(0xFFF4F5F6)), symbolLook = SymbolLook.Light, feel = Feel(corner = .28f, height = .2f))),
            made("Rustic", Look(theme = Blend(0xFFB5651D.toInt(), 0xFF6F7247.toInt()), logos = LogoPaint.Chosen, logoBlend = Blend(0xFFF0DFC0.toInt()), symbols = true, areas = mapOf(Area.Apps to own(0xFF5B3A29), Area.Symbols to own(0xFF6F7247), Area.Outlines to Fill(From.Theme)), symbolLook = SymbolLook.Muted, draw = SymbolDraw.Filled, feel = Feeling.Chunky.feel)),
            made("Pastel", Look(theme = Blend(0xFFF1C0E8.toInt(), 0xFFB3E5FC.toInt()), logos = LogoPaint.Chosen, logoBlend = Blend(0xFF3B3557.toInt()), symbols = true, flow = true, areas = mapOf(Area.Apps to Fill(From.Theme), Area.Symbols to Fill(From.Theme), Area.Outlines to Fill(From.Theme)), draw = SymbolDraw.TwoTone, feel = Feel(corner = .34f, height = .24f))),
            made("Black and white", Look(theme = Blend(0xFFE2E5E9.toInt()), logos = LogoPaint.Chosen, logoBlend = Blend(Color.White), symbols = true, areas = mapOf(Area.Apps to black, Area.Symbols to black), symbolLook = SymbolLook.Dark, feel = Feeling.Calm.feel)),
            made("Ocean", Look(theme = Blend(0xFF0B4F8A.toInt(), 0xFF2A9D8F.toInt()), logos = LogoPaint.Chosen, logoBlend = Blend(Color.White), symbols = true, flow = true, areas = mapOf(Area.Apps to Fill(From.Theme), Area.Symbols to Fill(From.Theme), Area.Buttons to Fill(From.Theme), Area.Outlines to Fill(From.Theme)))),
            made("Colorful", Look(symbols = true, symbolLook = SymbolLook.Colorful, draw = SymbolDraw.Filled, feel = Feeling.Playful.feel)),
        )
    }
}
