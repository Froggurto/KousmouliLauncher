package com.workspacehub.launcher

import android.content.SharedPreferences
import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Color as Rgb

/** How well one color shows on another, from 1 to 21. Words need 4.5, and signs and large things 3. */
fun contrast(a: Color, b: Color): Float {
    val (x, y) = a.luminance() to b.luminance()
    return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
}

/** [color], made lighter or darker until it shows on [ground]. */
fun readable(color: Color, ground: Color, least: Float = 4.5f): Color {
    val toward = if (contrast(Color.White, ground) >= contrast(Color.Black, ground)) Color.White else Color.Black
    var shown = color
    repeat(20) { if (contrast(shown, ground) < least) shown = lerp(shown, toward, .12f) else return shown }
    return toward
}

/** One color, or two that shift into each other toward [angle], in degrees clockwise from up. */
@Immutable
data class Blend(val first: Int, val second: Int? = null, val angle: Int = 135) {
    constructor(color: Color) : this(color.toArgb())

    override fun toString() = "$first ${second ?: "none"} $angle"

    /** How much of it is there, from 0 to 1. Less than 1 is glass. */
    val alpha get() = first.ushr(24) / 255f
    val isClear get() = alpha < .99f
    /** With [alpha] in place of its own. */
    fun clear(alpha: Float) = ((alpha * 255).roundToInt().coerceIn(0, 255) shl 24).let { top -> copy(first = first and 0xFFFFFF or top, second = second?.let { it and 0xFFFFFF or top }) }
    val solid get() = if (isClear) clear(1f) else this
    /** What it looks like on top of [ground]. */
    fun on(ground: Color) = if (isClear) Blend(Color(first).compositeOver(ground.copy(alpha = 1f)).toArgb(), second?.let { Color(it).compositeOver(ground.copy(alpha = 1f)).toArgb() }, angle) else this
    /** As it is saved: a plain number for one color, which older versions can read too. */
    fun toJson(): Any = if (second == null) first else toString()

    val middle: Color get() = if (second == null) Color(first) else lerp(Color(first), Color(second), .5f)

    /** Black or white, whichever can be read over all of it. */
    val ink: Color get() {
        // Behind glass there can be anything, so this goes by something in between.
        if (isClear) return on(Color(0xFF56595D)).ink
        fun worst(ink: Color) = minOf(contrast(ink, Color(first)), contrast(ink, Color(second ?: first)))
        // White looks calmer on strong colors, so it only gives way when it is clearly worse.
        return if (worst(Color.White) >= 3f || worst(Color.White) >= worst(Ink)) Color.White else Ink
    }

    /** Black or white, for small words that need the most contrast. */
    val words: Color get() = if (isClear) on(Color(0xFF56595D)).words else if (minOf(contrast(Color.White, Color(first)), contrast(Color.White, Color(second ?: first))) >= 4.5f) Color.White else
        listOf(Color.White, Ink).maxBy { minOf(contrast(it, Color(first)), contrast(it, middle), contrast(it, Color(second ?: first))) }

    /** The color at a point, where [x] and [y] run from 0 to 1 over a space of [size]. */
    fun at(x: Float, y: Float, size: Size): Color {
        if (second == null) return Color(first)
        val (dx, dy, reach) = way(size)
        return lerp(Color(first), Color(second), (((x - .5f) * size.width * dx + (y - .5f) * size.height * dy) / (2 * reach) + .5f).coerceIn(0f, 1f))
    }

    private fun way(size: Size): Triple<Float, Float, Float> {
        val turn = Math.toRadians(angle.toDouble())
        val dx = sin(turn).toFloat()
        val dy = -cos(turn).toFloat()
        return Triple(dx, dy, ((abs(dx) * size.width + abs(dy) * size.height) / 2).coerceAtLeast(1f))
    }

    /** Fills whatever it is drawn on from corner to corner. */
    val brush: Brush by lazy {
        if (second == null) androidx.compose.ui.graphics.SolidColor(Color(first)) else object : ShaderBrush() {
            override fun createShader(size: Size): Shader {
                val (dx, dy, reach) = way(size)
                val (x, y) = size.width / 2 to size.height / 2
                return LinearGradient(x - dx * reach, y - dy * reach, x + dx * reach, y + dy * reach, first, second, Shader.TileMode.CLAMP)
            }
        }
    }

    /** Fills only the space between these two corners. */
    fun brushIn(from: Offset, to: Offset): Brush {
        if (second == null) return androidx.compose.ui.graphics.SolidColor(Color(first))
        val (dx, dy, reach) = way(Size(to.x - from.x, to.y - from.y))
        val middle = (from + to) / 2f
        return Brush.linearGradient(listOf(Color(first), Color(second)), middle - Offset(dx, dy) * reach, middle + Offset(dx, dy) * reach)
    }

    /** With every color passed through [change], and as see-through as before. */
    fun map(change: (Color) -> Color) = solid.run { copy(first = change(Color(first)).toArgb(), second = second?.let { change(Color(it)).toArgb() }) }.clear(alpha)

    /** More colorful above 1, grayer below. Gray stays gray. */
    fun vivid(by: Float) = if (by == 1f) this else map { color ->
        val hsv = FloatArray(3).also { Rgb.colorToHSV(color.toArgb(), it) }
        Color(Rgb.HSVToColor(floatArrayOf(hsv[0], (hsv[1] * by).coerceAtMost(1f), if (by > 1 && hsv[1] > .08f) (hsv[2] * (1 + (by - 1) * .25f)).coerceAtMost(1f) else hsv[2])))
    }

    companion object {
        val Ink = Color(0xFF14171A)
        /** Also takes the plain numbers that versions before 0.12 saved. */
        fun of(saved: Any?): Blend? = if (saved is Number) Blend(saved.toInt()) else read(saved as? String)
        fun read(text: String?): Blend? = runCatching {
            val (first, second, angle) = text!!.split(' ')
            Blend(first.toInt(), second.toIntOrNull(), angle.toInt().mod(360))
        }.getOrNull()
    }
}

/** A color that makes a soft gradient with [color]: its neighbor on the color wheel, darker or lighter so that it shows. */
fun partner(color: Color): Color {
    val hsv = FloatArray(3).also { Rgb.colorToHSV(color.toArgb(), it) }
    return Color(Rgb.HSVToColor(floatArrayOf((hsv[0] + 28) % 360, hsv[1], if (hsv[2] > .55f) hsv[2] * .6f else hsv[2] + .35f))).copy(alpha = color.alpha)
}

/** Parts of the launcher that can have a color of their own. The [soft] ones are large, so they can be toned down. */
enum class Area(val title: String, val about: String, val soft: Boolean = false) {
    Menu("Side menu", "The panel that slides in from the left.", true),
    Pages("Pages", "Behind Settings, Projects and forms.", true),
    Cards("Settings tabs", "The large tabs that settings are on. Standard matches the page behind them.", true),
    Badges("Icons on settings tabs", "The small squares with a drawing."),
    Words("Text on pages", "Everything written in Settings, Projects and forms. Standard picks light or dark by itself, so that it can always be read."),
    MenuButton("Menu button", "The hexagon at the top left."),
    Buttons("Buttons", "Save, Add and the like, and the words that act as buttons."),
    Switches("Switches and sliders", "Also the small choices like these."),
    Outlines("Empty hexagons", "Their outlines, and the lines in workspaces."),
    Symbols("Kousmouli's own icons", "Basic apps and shortcut buttons."),
    Apps("App icons", "Behind every app's logo, or only the ones you choose."),
    Hub("Middle of All apps", "The hexagon that the others roll out of."),
    Widgets("Widgets", "Those without a color of their own."),
    PopUps("Pop-up menus", "What opens when you hold an app or widget.", true),
}

/** Where a part gets its color. */
enum class From { Standard, Theme, Own }

data class Fill(val from: From = From.Standard, val own: Blend? = null, val strength: Float = 1f) {
    override fun toString() = "$from $strength ${own ?: ""}".trim()

    companion object {
        fun read(text: String?): Fill = runCatching {
            val parts = text!!.split(' ', limit = 3)
            Fill(From.valueOf(parts[0]), Blend.read(parts.getOrNull(2)), parts[1].toFloat().coerceIn(.1f, 1f))
        }.getOrDefault(Fill())
    }
}

/** The color of one part, or null to leave it as it is without a theme. [theme] is the one for everything. */
fun Look.blendOf(area: Area, theme: Blend, light: Boolean = false): Blend? {
    val fill = fill(area)
    val blend = when (fill.from) {
        From.Own -> fill.own ?: theme
        From.Theme -> theme
        // A theme you chose yourself should show as it is where there is something to press.
        From.Standard -> if (this.theme != null && area in setOf(Area.MenuButton, Area.Buttons, Area.Switches)) theme else return null
    }
    return if (area.soft && fill.strength < 1f) blend.map { lerp(if (light) Color.White else Color.Black, it, fill.strength) } else blend
}

/** Ready-made ways to spread the theme over the launcher. */
enum class Mix(val title: String, val apply: (Look, auto: Blend) -> Look) {
    Standard("Standard", { look, _ -> look.copy(areas = emptyMap(), flow = false) }),
    Black("Black menu, colored buttons", { look, _ ->
        look.copy(areas = (listOf(Area.Menu, Area.Pages, Area.PopUps).associateWith { Fill(From.Own, Blend(Color.Black)) } + listOf(Area.MenuButton, Area.Buttons, Area.Switches, Area.Outlines, Area.Symbols).associateWith { Fill(From.Theme) }), flow = false)
    }),
    Tint("Soft tint", { look, _ ->
        look.copy(areas = (listOf(Area.Menu, Area.Pages, Area.PopUps).associateWith { Fill(From.Theme, strength = .4f) } + (Area.entries - Area.Menu - Area.Pages - Area.PopUps - Area.Apps - Area.Cards - Area.Badges - Area.Words).associateWith { Fill(From.Theme) }), flow = false)
    }),
    One("All one color", { look, auto -> look.copy(theme = (look.theme ?: auto).copy(second = null), areas = (Area.entries - Area.Cards - Area.Badges - Area.Words).associateWith { Fill(From.Theme, strength = if (it == Area.Pages) .6f else 1f) }, flow = false) }),
    Full("Full gradient", { look, auto ->
        val theme = look.theme ?: auto
        look.copy(theme = if (theme.second != null) theme else theme.copy(second = partner(Color(theme.first)).toArgb()), areas = (Area.entries - Area.Cards - Area.Badges - Area.Words).associateWith { Fill(From.Theme, strength = if (it == Area.Pages) .6f else 1f) }, flow = true)
    }),
    Glass("Glass", { look, auto ->
        val clear = Fill(From.Own, Blend(Color.White).clear(.14f))
        look.copy(
            theme = look.theme ?: auto, flow = false,
            areas = listOf(Area.Apps, Area.Symbols, Area.Widgets, Area.MenuButton, Area.Hub).associateWith { clear } + listOf(Area.Menu, Area.PopUps).associateWith { Fill(From.Own, Blend(Color(0xFF14171A)).clear(.4f)) },
        )
    }),
}

/** These colors for something that lies on [ground]. */
fun ColorScheme.over(ground: Blend, behind: Color = Color.Black): ColorScheme {
    if (ground.isClear) return over(ground.on(behind))
    val ink = ground.words
    val middle = ground.middle
    fun toward(by: Float) = lerp(middle, ink, by)
    val strong = readable(primary, middle)
    return copy(
        background = middle, surface = middle, onBackground = ink, onSurface = ink, onSurfaceVariant = toward(.84f), primary = strong, onPrimary = Blend(strong).ink, tertiary = readable(tertiary, middle),
        surfaceContainerLow = toward(.04f), surfaceContainer = toward(.07f), surfaceContainerHigh = toward(.1f), surfaceContainerHighest = toward(.14f),
        secondaryContainer = toward(.2f), onSecondaryContainer = ink, outline = toward(.5f), outlineVariant = toward(.24f), error = readable(error, middle),
    )
}

/** What is different about a palette from how it came. */
data class PaletteEdit(val added: List<Blend> = emptyList(), val removed: Set<Blend> = emptySet()) {
    fun on(palette: Palette) = palette.copy(colors = palette.colors.filter { it.second !in removed } + added.mapIndexed { i, blend -> "${shadeOf(blend.first).name}, added to ${palette.name} ${i + 1}" to blend })
    fun toJson(): JSONObject = JSONObject().put("added", JSONArray(added.map { it.toString() })).put("removed", JSONArray(removed.map { it.toString() }))

    companion object {
        fun fromJson(json: JSONObject): PaletteEdit {
            fun list(key: String) = json.optJSONArray(key)?.let { all -> (0 until all.length()).mapNotNull { Blend.read(all.optString(it)) } }.orEmpty()
            return PaletteEdit(list("added"), list("removed").toSet())
        }
    }
}

/** Colors and gradients you used lately, and the ones you saved under a name. */
class Swatches(private val prefs: SharedPreferences) {
    var recent by mutableStateOf(readRecent())
        private set
    var saved by mutableStateOf(readSaved())
        private set

    /** Palettes you made yourself. */
    var palettes by mutableStateOf(readPalettes())
        private set
    /** The name of the palette that was open last, so that it is at hand wherever you choose a color next. */
    var open by mutableStateOf(prefs.getString("swatches.open", null))
        private set

    /** Which palettes are on offer, by name. Your own always are. */
    var shown by mutableStateOf(readShown())
        private set

    fun offer(palette: String, on: Boolean) {
        shown = if (on) shown + palette else shown - palette
        prefs.edit().putStringSet("swatches.shown", shown).apply()
    }

    private fun readShown() = prefs.getStringSet("swatches.shown", null)?.toSet() ?: Palette.usual

    fun show(palette: String?) {
        open = palette
        prefs.edit().putString("swatches.open", palette).apply()
    }

    /** Saves a palette in the place of [old], or as a new one. */
    fun put(palette: Palette?, old: String? = null) {
        val at = palettes.indexOfFirst { it.name == old }
        palettes = if (palette == null) palettes.filter { it.name != old } else if (at >= 0) palettes.toMutableList().also { it[at] = palette } else palettes + palette
        prefs.edit().putString("swatches.palettes", JSONArray(palettes.map { it.toJson() }).toString()).apply()
        if (palette != null || open == old) show(palette?.name)
    }

    /** What you changed about the palettes that come with Kousmouli, by name. */
    var edits by mutableStateOf(readEdits())
        private set
    /** Those palettes the way you made them. */
    val built get() = Palette.all.map { palette -> edits[palette.name]?.on(palette) ?: palette }

    private fun keepEdits(to: Map<String, PaletteEdit>) {
        edits = to.filterValues { it != PaletteEdit() }
        prefs.edit().putString("swatches.edits", JSONObject().also { all -> for ((name, edit) in edits) all.put(name, edit.toJson()) }.toString()).apply()
    }

    /** Gives a palette that comes with Kousmouli exactly these colors. */
    fun rework(name: String, colors: List<Blend>) {
        val base = Palette.all.find { it.name == name }?.colors?.map { it.second } ?: return
        keepEdits(edits + (name to PaletteEdit(colors.distinct() - base.toSet(), base.toSet() - colors.toSet())))
    }

    /** Puts a color into any palette, or takes it out. */
    fun add(name: String, color: Blend) = recolor(name) { if (color in it) it else it + color }
    fun take(name: String, color: Blend) = recolor(name) { it - color }
    private fun recolor(name: String, change: (List<Blend>) -> List<Blend>) {
        val own = palettes.find { it.name == name }
        if (own != null) { val to = change(own.colors.map { it.second }); if (to.isNotEmpty()) put(Palette.of(name, to), name) }
        else built.find { it.name == name }?.let { rework(name, change(it.colors.map { one -> one.second })) }
    }

    /** Brings back the colors it came with, and leaves those you added. */
    fun restoreBase(name: String) = keepEdits(edits + (name to (edits[name] ?: PaletteEdit()).copy(removed = emptySet())))
    /** Takes out the colors you added, and leaves what it came with. */
    fun dropAdded(name: String) = keepEdits(edits + (name to (edits[name] ?: PaletteEdit()).copy(added = emptyList())))

    private fun readEdits(): Map<String, PaletteEdit> = runCatching { JSONObject(prefs.getString("swatches.edits", null)!!).let { json -> json.keys().asSequence().associateWith { PaletteEdit.fromJson(json.getJSONObject(it)) } } }.getOrDefault(emptyMap())

    /** Takes all of it from the saved settings again. */
    fun readAgain() {
        edits = readEdits()
        recent = readRecent()
        saved = readSaved()
        palettes = readPalettes()
        shown = readShown()
        open = prefs.getString("swatches.open", null)
    }

    private fun readRecent() = prefs.getString("swatches.recent", null).orEmpty().split(',').mapNotNull(Blend::read)
    private fun readPalettes() = runCatching { JSONArray(prefs.getString("swatches.palettes", null)!!).let { list -> List(list.length()) { Palette.fromJson(list.getJSONObject(it)) } } }.getOrDefault(emptyList())
    private fun readSaved(): List<Pair<String, Blend>> = runCatching {
        val list = JSONArray(prefs.getString("swatches.saved", null)!!)
        List(list.length()) { i -> list.getJSONObject(i).let { it.getString("name") to Blend.read(it.getString("blend"))!! } }
    }.getOrDefault(emptyList())

    fun use(blend: Blend) {
        recent = (listOf(blend) + recent.filter { it != blend }).take(12)
        prefs.edit().putString("swatches.recent", recent.joinToString(",")).apply()
    }

    fun save(name: String, blend: Blend) = keep(saved.filter { it.second != blend } + (name to blend))
    fun forget(blend: Blend) = keep(saved.filter { it.second != blend })

    private fun keep(to: List<Pair<String, Blend>>) {
        saved = to
        prefs.edit().putString("swatches.saved", JSONArray(to.map { (name, blend) -> JSONObject().put("name", name).put("blend", blend.toString()) }).toString()).apply()
    }
}
