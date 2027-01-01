package com.workspacehub.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import org.json.JSONObject

/** Where a control is. A look chosen for one of these counts for everything in it. */
enum class Where(val title: String) {
    Home("Home tab"), Spaces("Workspaces"), Apps("All apps"), Projects("Projects"), Menu("Side menu"), Settings("Settings and forms"), PopUps("Pop-ups and lists"),
}

/** The kinds of controls that can each have a look. [icon] is what it shows until you choose something else, for those with an icon of their own, and [solid] says whether it stands up like a block. */
enum class Kind(val title: String, val icon: String? = null, val solid: Boolean = false, val drawn: Boolean = false) {
    Main("Main buttons", solid = true), Side("Quieter buttons", solid = true), Word("Small word buttons"), Icon("Icon buttons"), Chip("Choices"), Field("Text fields"), Drop("Lists that open"), Row("Rows of the side menu"),
    Notice("Messages and hints"), Card("Windows and menus"), Flip("Switches"), Slide("Sliders"),
    Menu("Menu button", "@menu-2", solid = true), Title("Workspace name"), Open("Open button"), Paint("Paint button", "@brush", solid = true),
    PageHome("Home in the side menu", "@home"), PageApps("All apps in the side menu", "@layout-grid"), PageProjects("Projects in the side menu", "@stack-2"), PageSettings("Settings in the side menu", "@settings"),
    Hub("Middle hexagon", "@home", drawn = true),
}

/** How a control looks. Whatever is null comes from the level above: a kind on one screen, that screen, that kind everywhere, and last everything. */
data class HexStyle(
    val fill: Blend? = null, val ink: Blend? = null, val edge: Blend? = null,
    /** In dp. */
    val edgeWidth: Float? = null,
    /** How round corners are, as in [Feel.corner], and how far the ends of long hexagons reach out, where 1 is a true hexagon and 0 a plain box. */
    val corner: Float? = null, val tip: Float? = null,
    /** How tall it stands, where 1 is usual. */
    val depth: Float? = null,
    val size: Float? = null, val text: Float? = null,
    /** The key of a [Glyph], or "app:" or "file:" and a [Tile.iconKey] or file name. See [ChosenIcon]. */
    val icon: String? = null,
) {
    /** This, with what it leaves open filled in from [under]. */
    fun over(under: HexStyle) = HexStyle(fill ?: under.fill, ink ?: under.ink, edge ?: under.edge, edgeWidth ?: under.edgeWidth, corner ?: under.corner, tip ?: under.tip, depth ?: under.depth, size ?: under.size, text ?: under.text, icon ?: under.icon)

    fun toJson(): JSONObject = JSONObject().putOpt("fill", fill?.toString()).putOpt("ink", ink?.toString()).putOpt("edge", edge?.toString()).putOpt("edgeWidth", edgeWidth?.toDouble()).putOpt("corner", corner?.toDouble()).putOpt("tip", tip?.toDouble())
        .putOpt("depth", depth?.toDouble()).putOpt("size", size?.toDouble()).putOpt("text", text?.toDouble()).putOpt("icon", icon)

    companion object {
        val EDGE = 0f..5f
        val TIP = 0f..1.6f
        val DEPTH = 0f..2.5f
        val SIZE = .7f..1.5f
        val TEXT = .7f..1.5f

        fun fromJson(json: JSONObject): HexStyle {
            fun blend(key: String) = Blend.read(json.optString(key))
            fun number(key: String, range: ClosedFloatingPointRange<Float>) = json.optDouble(key).toFloat().takeIf { it.isFinite() }?.coerceIn(range)
            return HexStyle(blend("fill"), blend("ink"), blend("edge"), number("edgeWidth", EDGE), number("corner", Feel.CORNER), number("tip", TIP), number("depth", DEPTH), number("size", SIZE), number("text", TEXT), json.optString("icon").ifEmpty { null })
        }
    }
}

/** The looks of controls you changed, by [key]. */
object HexStyles {
    fun key(where: Where?, kind: Kind?) = "${where?.name ?: "*"}/${kind?.name ?: "*"}"

    /** The keys that count for a control, the nearest first. */
    fun chain(where: Where?, kind: Kind?) = listOf(key(where, kind), key(where, null), key(null, kind), key(null, null)).distinct()

    fun of(styles: Map<String, HexStyle>, where: Where?, kind: Kind?): HexStyle = chain(where, kind).mapNotNull(styles::get).fold(HexStyle(), HexStyle::over)

    /** What it would look like without its own choices. */
    fun above(styles: Map<String, HexStyle>, where: Where?, kind: Kind?) = of(styles - key(where, kind), where, kind)

    fun toText(styles: Map<String, HexStyle>): String? = styles.filterValues { it != HexStyle() }.ifEmpty { null }?.let { all -> JSONObject().also { for ((key, style) in all) it.put(key, style.toJson()) }.toString() }
    fun read(text: String?): Map<String, HexStyle> = runCatching { JSONObject(text!!).let { json -> json.keys().asSequence().associateWith { HexStyle.fromJson(json.getJSONObject(it)) } } }.getOrDefault(emptyMap())
}

/** The screen that controls are on right now. */
val LocalWhere = staticCompositionLocalOf<Where?> { null }

/** What holding a control offers. Null where nothing can be changed, such as in a test. */
class Styler(val edit: (Where?, Kind) -> Unit, val look: () -> Look, val change: (Look) -> Unit)
val LocalStyler = staticCompositionLocalOf<Styler?> { null }

/** The look that was copied last. One taken from an app's icon also has what only icons know. */
object Copied {
    var hex by mutableStateOf<HexStyle?>(null)
        private set
    var icon by mutableStateOf<IconStyle?>(null)
        private set

    fun take(from: HexStyle) { hex = from.copy(icon = null); icon = IconStyle().with(from.fill).let { if (from.ink == null) it else it.painted(from.ink).copy(shaded = true) } }
    fun take(from: IconStyle) { icon = from.copy(symbol = null); hex = HexStyle(fill = if (from.duo) Blend(Duo.PLATE) else from.blend, ink = from.paint) }
}

@Composable
fun hexStyle(kind: Kind, where: Where? = LocalWhere.current): HexStyle = HexStyles.of(LocalSkin.current.styles, where, kind)

/** Which screen a page belongs to. */
val Panel.where: Where get() = when (this) {
    Panel.Home -> Where.Home
    is Panel.Grid -> Where.Spaces
    Panel.AllApps -> Where.Apps
    Panel.Projects, is Panel.Repository -> Where.Projects
    else -> Where.Settings
}
