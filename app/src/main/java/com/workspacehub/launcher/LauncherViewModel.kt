package com.workspacehub.launcher

import android.app.Application
import android.content.Context
import android.provider.Settings
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.UserHandle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A hexagon somewhere in the launcher. */
sealed interface Spot {
    data class Home(val slot: Int) : Spot
    /** A place on a workspace's grid. */
    data class Grid(val id: String, val cell: Cell) : Spot
}

/** What is on screen. */
sealed interface Panel {
    data object Home : Panel
    /** A workspace's big hexagon grid. */
    data class Grid(val id: String) : Panel
    data object Projects : Panel
    data object Settings : Panel
    /** One part of it. */
    data class Part(val part: SettingsPart) : Panel
    /** Deciding what a picture shared from another app is for. */
    data object Shared : Panel
    /** Saved looks and layouts, and files of them. */
    data object Saved : Panel
    /** The first steps, when WorkspaceHub is new on this phone. */
    data object Welcome : Panel
    /** What went wrong lately, from Settings. */
    data object Troubles : Panel
    /** The theme and what follows it, and the font, both from Settings. */
    data object Theme : Panel
    data object Font : Panel
    /** Which palettes are on offer. */
    data object Palettes : Panel
    /** All themes, making one or changing the one of yours called [name], and the colors a theme gives one app. */
    data object Themes : Panel
    data class MakeTheme(val name: String?) : Panel
    data class AppColors(val key: String, val label: String, val from: Panel) : Panel
    /** Naming and sizing a workspace: a new one if [id] is null. */
    data class NameWorkspace(val id: String?) : Panel
    data class Repository(val repo: Repo, val from: Panel = Projects, /** Whether it starts with changing its icon and chats. */ val editing: Boolean = false) : Panel
    /** The full app list, for opening apps. */
    data object AllApps : Panel
    /** The app list, for filling one hexagon. */
    data class Add(val spot: Spot, /** Whether it joins what is in the folder there. */ val inFolder: Boolean = false) : Panel
    /** Changing the color around an icon and its zoom. [key] is a [Tile.iconKey]. */
    data class EditIcon(val key: String, val name: String, val from: Panel, val person: Person? = null) : Panel
    /** Changing a website or artifact that is already placed. */
    data class EditLink(val spot: Spot, val link: Tile.Link) : Panel
    /** Setting up a new widget, or changing one that is placed. */
    data class EditWidget(val spot: Spot.Grid, val widget: FieldItem.Widget, val isNew: Boolean) : Panel
    /** Using a search bar or to-do list. */
    data class UseWidget(val spot: Spot.Grid) : Panel
}

/** Whether the hexagons and the background behind them fill it. The others are pages of text. */
val Panel.isOpen get() = this == Panel.Home || this is Panel.Grid || this == Panel.AllApps

/** What the Apps tab's grid was called before 0.5 turned it into an ordinary workspace. */
const val APPS_GRID = "apps"

/** The grid that holds the widgets of the home tab. */
const val HOME_GRID = "home"

/** What the look of every app without one of its own is kept under, in place of a [Tile.iconKey]. */
const val EVERY_APP = "*"

/** A named grid of its own. One with a [tile] waits behind that app whenever it opens. [icon] is the key of a [Glyph]. */
data class Workspace(val name: String, val tile: Tile?, val id: String = tile!!.workspaceId, val icon: String? = null, /** Null for the color of its app. */ val color: Blend? = null,
    /** Whether tapping its app goes here first, and whether it stays in the middle, or null for what Settings says. */
    val first: Boolean = false, val centered: Boolean? = null,
    /** How round its hexagons are, if not as everywhere. */
    val corner: Float? = null) {
    /** The key of the app whose icon it has. */
    val face get() = icon?.takeIf { it.startsWith("app:") }?.drop(4)

    fun toJson(): JSONObject = (tile?.toJson() ?: JSONObject()).put("workspace", name).put("id", id).putOpt("glyph", icon).putOpt("shade", color?.toString()).putOpt("first", true.takeIf { first }).putOpt("centered", centered).putOpt("corner", corner?.toDouble())
}

/** What is added to the file name of a picture for the whole one it was cut from. */
private const val WHOLE = ".whole"

/** The look of safe mode: as plain as it gets. */
private val SAFE = Look(shine = false, feel = Feeling.Flat.feel)

/** When the night look is on. */
enum class Dusk(val title: String) { Never("Same look all day"), Phone("With the phone's dark mode"), Hours("Between two hours") }

/** Someone with a hexagon or widget. [to] is their number or the like. */
data class Person(val name: String, val to: String)

/** Choosing the hexagons for a widget: a new one, or the one now kept at [from]. */
data class Placing(val grid: String, val widget: FieldItem.Widget, val cells: Set<Cell>, val from: Cell?)

/** Waiting for you to tap a hexagon as the new home for [moving]. */
data class Choosing(val moving: Spot)

/** Where the big grid is scrolled and zoomed to. Kept here so switching tabs doesn't lose your place. */
class FieldView {
    var pan by mutableStateOf(Offset.Zero)
    var zoom by mutableFloatStateOf(1f)
}

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    init { Glyphs.open(application.assets) }
    private val prefs = application.getSharedPreferences("home", Context.MODE_PRIVATE)
    private val installed = InstalledApps(application)
    private val pictures = File(application.filesDir, "icons").apply { mkdirs() }
    private val iconSize = (120 * application.resources.displayMetrics.density).toInt()
    private var loading: Job? = null

    var tiles by mutableStateOf(HomeTiles.fromJson(prefs.getString("tiles", null)))
        private set
    var workspaces by mutableStateOf(readWorkspaces(prefs.getString("workspaces", null)))
        private set
    private val grids = mutableStateMapOf<String, Field>().also { all ->
        for (id in workspaces.map { it.id } + HOME_GRID) {
            val saved = prefs.getString("field.$id", null)
            // Kept as it was, since turning triangles into whole hexagons can't be undone.
            if (Field.hasTriangles(saved) && !prefs.contains("triangles.$id")) prefs.edit().putString("triangles.$id", saved).apply()
            all[id] = Field.fromJson(saved)
        }
    }
    private val views = HashMap<String, FieldView>()
    val projects = Projects(application, viewModelScope)
    /** Null until the first read finishes. */
    var apps by mutableStateOf<List<AppEntry>?>(null)
        private set
    /** How the launcher looks, from Settings. */
    var own by mutableStateOf(Look.fromPrefs(prefs))
        private set
    /** Whether your own look is put aside because something in it may be what goes wrong. */
    var safe by mutableStateOf(false)
        private set
    /** The look in use. Settings show and change [own]. */
    val look get() = if (safe) SAFE else own
    init { Feel.now = own.feel }
    var wallpaper by mutableStateOf<Bitmap?>(null)
        private set
    private var pictureTone by mutableStateOf<Tone?>(null)
    /** The colors of the phone's own wallpaper. */
    var phoneTone by mutableStateOf<Tone?>(null)
    /** What the launcher's colors should match, or null for plain gray on black. A background of unknown color counts as dark gray. */
    val tone get() = if (look.theme != null) (backTone ?: Tone(0f, 0f, 0f)).with(Color(theme.first), theme.second?.let(::Color)) else backTone?.run { copy(vivid = (vivid * look.vibrancy).coerceAtMost(1f)) }
    /** The color or gradient for the whole launcher while none is chosen. */
    val autoTheme get() = backTone?.blend ?: Blend(BlackScheme.primary)
    val theme get() = (look.theme ?: autoTheme).vivid(look.vibrancy)
    val swatches = Swatches(prefs)
    /** The background's own colors. */
    val backTone get() = when (look.backdrop) {
        Backdrop.Black -> phoneTone.takeIf { look.tint }
        Backdrop.Phone -> phoneTone ?: Tone(0f, 0f, 0f)
        Backdrop.Picture -> pictureTone
    }
    /** Colors to choose the theme from: the background's own, or failing that a plain set. */
    val themeColors: List<Pair<String, Int>> get() =
        (if (look.backdrop == Backdrop.Picture) pictureTone else phoneTone)?.colors?.ifEmpty { null }?.let(::named) ?: Paints
    /** Whether the background is bright enough for dark writing. */
    val light get() = look.backdrop != Backdrop.Black && backTone?.isLight(look.dim) == true

    /** The colors of the buttons and menus. */
    val scheme get() = plainScheme.let { plain ->
        // Words that act as buttons go along with a color chosen for buttons.
        blendOf(Area.Buttons)?.takeIf { look.fill(Area.Buttons).from != From.Standard }?.let { plain.copy(primary = readable(it.middle, plain.surface), onPrimary = Blend(readable(it.middle, plain.surface)).ink) } ?: plain
    }
    private val plainScheme get() = tone?.scheme(light, look.backdrop == Backdrop.Black) ?: BlackScheme

    private fun blendOf(area: Area) = look.blendOf(area, theme, light)

    /** The colors of every part of the launcher, with [font] for its words. */
    fun skin(font: FontFamily?): Skin {
        // Parts that would borrow the color of buttons keep their own.
        val usual = if (look.fill(Area.Buttons).from == From.Standard) null else plainScheme.run { Blend(primary.toArgb(), tertiary.toArgb()) }
        return Skin(
            theme, blendOf(Area.Menu), blendOf(Area.Pages), blendOf(Area.MenuButton) ?: usual, blendOf(Area.Buttons), blendOf(Area.Switches), blendOf(Area.Outlines) ?: usual,
            blendOf(Area.Widgets), blendOf(Area.Symbols), blendOf(Area.PopUps), look.symbolLook, font, look.textSize, look.draw, look.line, wallpaper.takeIf { look.backdrop == Backdrop.Picture },
            cards = blendOf(Area.Cards), badges = blendOf(Area.Badges), words = blendOf(Area.Words), hub = blendOf(Area.Hub), pageSolid = look.pageSolid, cardSolid = look.cardSolid, cardRound = look.cardRound, cardEdge = look.cardEdge, cardTint = look.cardTint,
            idle = blendOf(Area.Idle), buttonHeight = look.buttonHeight, buttonCorner = look.buttonCorner, sides = look.sides, fitText = look.fitText,
        )
    }
    val log = CrashLog(application)

    val widgets = PhoneWidgets(application)

    fun change(to: Look) {
        val redraw = to.symbols != own.symbols
        Watchdog.asks = to.watch
        val same = to.backdrop == own.backdrop && to.picture == own.picture
        own = to
        if (!safe) Feel.now = to.feel
        to.save(prefs)
        if (!same) viewModelScope.launch { loadWallpaper() }
        if (redraw) reload()
    }

    /** Shows the plainest look until you leave it, without changing yours. */
    fun beSafe(on: Boolean) {
        if (safe == on) return
        safe = on
        Feel.now = look.feel
        viewModelScope.launch { loadWallpaper() }
        reload()
    }

    /** Shows [picture] behind the hexagons. If it was [cut] from the [whole] of a larger one, that is kept too. */
    fun useWallpaper(picture: Bitmap, whole: Bitmap? = null, cut: Cut? = null) {
        viewModelScope.launch {
            val name = "${UUID.randomUUID()}.jpg"
            keepWhole(name, whole, cut)
            val saved = withContext(Dispatchers.IO) { runCatching { File(pictures, name).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) } }.isSuccess }
            if (!saved) message = "That picture couldn't be saved."
            else {
                val old = own.picture.takeIf { it != spare?.picture }
                change(own.copy(backdrop = Backdrop.Picture, picture = name))
                if (old != null) withContext(Dispatchers.IO) { File(pictures, old).delete(); File(pictures, old + WHOLE).delete() }
            }
        }
    }

    private suspend fun loadWallpaper() {
        val name = look.picture.takeIf { look.backdrop == Backdrop.Picture }
        val (picture, tone) = withContext(Dispatchers.IO) { name?.let { BitmapFactory.decodeFile(File(pictures, it).path) }.let { it to it?.let(Tone::of) } }
        wallpaper = picture
        pictureTone = tone
    }

    /** Icons whose color or zoom you changed, by [Tile.iconKey]. */
    private val styles = mutableStateMapOf<String, IconStyle>().also { all ->
        for ((key, text) in prefs.all) if (key.startsWith("icon.")) all[key.removePrefix("icon.")] = IconStyle.read(text as? String)
    }

    private fun isApp(key: String) = '/' in key && !key.startsWith("file:") && !key.startsWith("glyph:")

    /** The color for an app's icon from the theme page, if it is one of those that get it. WorkspaceHub's own icons have a color apart. */
    private fun paintOf(key: String) = if (isApp(key) && look.appsOnly?.contains(key) != false && (!look.symbols || Symbol.of(key) == null)) blendOf(Area.Apps) else null

    /** How an icon looks until you change it. */
    fun baseOf(key: String): IconStyle = plainOf(key).let { if (isApp(key) && it.weight == 0f) it.copy(weight = look.weight) else it }

    private fun plainOf(key: String): IconStyle = ((if (isApp(key)) styles[EVERY_APP] else null) ?: IconStyle()).let { every -> paintOf(key)?.let(every::with) ?: every }.let { base ->
        if (look.logos == LogoPaint.Own || !isApp(key) || look.logosOnly?.contains(key) == false || look.symbols && Symbol.of(key) != null) base
        else base.painted(when (look.logos) { LogoPaint.Theme -> theme; LogoPaint.Chosen -> look.logoBlend ?: theme; else -> null }).copy(brand = look.logos == LogoPaint.Brand, shaded = look.shaded)
    }

    /** Whether its gradient goes on from one hexagon to the next. */
    private fun flows(key: String) = look.flow && !styleOf(key).duo && key !in styles && !(look.dice.ground != null && isThemed(key)) && (paintOf(key) != null || glyphOf(key, styleOf(key)) != null && styleOf(key).fill == null)

    /** Everything that the icons of apps, and those of WorkspaceHub itself, depend on. */
    val appPaint: Any get() = listOf(
        blendOf(Area.Apps), look.appsOnly, look.flow, look.weight, look.logos, look.logoBlend, look.shaded, look.logosOnly, theme.takeIf { look.logos == LogoPaint.Theme || look.logos == LogoPaint.Chosen && look.logoBlend == null }, duoPaint,
    )
    private val duoPaint get() = listOf(look.duo, look.duoProjects, iconLocks, seed, look.dice)
    val symbolPaint get() = listOf(blendOf(Area.Symbols), look.symbolLook, theme, scheme.secondaryContainer, look.draw, look.line, look.flow, duoPaint)
    private var painted: Any? = null

    /** Draws app icons again once their color has settled. */
    suspend fun repaintApps() {
        if (painted == appPaint) return
        delay(350)
        reload()
    }

    fun styleOf(key: String): IconStyle = if (!isThemed(key)) ownStyle(key) else if (look.duo) rollOf(key).let { roll -> IconStyle(duo = true).with(roll.ground).painted(roll.logo ?: Duo.OWN.takeIf { key == tiles.slots[CENTER_SLOT]?.iconKey }) }
        // Only what the theme chooses changes. The zoom, picture and the rest stay yours.
        else rollOf(key).let { roll -> ownStyle(key).run { if (roll.ground == null) this else with(roll.ground) }.run { if (roll.logo == null) this else painted(roll.logo).copy(brand = false, shaded = look.shaded) } }

    /** The colors that the theme gives an icon. */
    fun rollOf(key: String): Roll = look.dice.of(key, if (look.duo) Blend(Duo.PLATE) else ownStyle(key).blend, look.duo)
    private fun ownStyle(key: String) = styles[key] ?: baseOf(key)

    // Icons that the theme decides on

    /** Icons that the theme leaves alone, by [Tile.iconKey]. */
    var iconLocks by mutableStateOf(prefs.getStringSet("apps.icons", null).orEmpty().toSet())
        private set
    /** What the colors of icons without one of their own are drawn from, and those that were settled so that neighbors differ. */
    private var seed by mutableIntStateOf(prefs.getInt("tones.seed", 0))
    private var tones = readTones()
    private fun readTones() = runCatching { JSONObject(prefs.getString("tones", null)!!).let { all -> all.keys().asSequence().associateWith { all.getInt(it) } } }.getOrDefault(emptyMap())
    private fun toneOf(key: String) = (tones[key] ?: (key.hashCode() * 31 + seed * 7).mod(Duo.tones.size)).mod(Duo.tones.size)

    /** Whether the theme decides how this icon looks. People's pictures and logos of projects stay as they are. */
    fun isThemed(key: String): Boolean = look.themed && key !in iconLocks && when {
        isApp(key) -> true
        !look.duo -> false
        key.startsWith("glyph:") -> look.duoProjects || PROJECT_LINK !in key
        key.startsWith("file:") -> links.filter { it.iconKey == key }.let { all -> all.isNotEmpty() && all.all { it.chat == null && (it.project == null || look.duoProjects) } } || look.duoProjects && projects.projects.values.any { "file:${it.logo}" == key }
        else -> false
    }
    private val links get() = (tiles.slots.filterNotNull() + grids.values.flatMap { grid -> grid.tiles.map { it.second } }).flatMap { it.each }.filterIsInstance<Tile.Link>()

    /** Locks icons as they look now. */
    fun lockIcons(keys: Set<String>) {
        for (key in keys - iconLocks) if (isThemed(key)) keepStyle(key, styleOf(key))
        iconLocks = keys
        prefs.edit().putStringSet("apps.icons", keys).apply()
    }

    /** Other colors for every icon that has none of its own. Those you chose for an app stay. */
    fun shuffle() {
        if (look.dice.on) { change(own.copy(dice = own.dice.copy(seed = own.dice.seed + 1))); keepDice() }
        tones = emptyMap()
        seed++
        prefs.edit().remove("tones").putInt("tones.seed", seed).apply()
    }

    /** Gives an app colors within the theme, which it keeps whenever that theme is on, or with null those the theme picks. */
    fun setRoll(key: String, roll: Roll?) {
        change(own.copy(dice = own.dice.copy(picks = if (roll == null || roll == Roll()) own.dice.picks - key else own.dice.picks + (key to roll))))
        keepDice()
        painted = appPaint
        viewModelScope.launch { redraw(setOf(key)) }
    }

    /** Other random colors for just this app. */
    fun reroll(key: String) {
        val dice = own.dice
        val now = rollOf(key)
        val ground = dice.ground?.colors?.let { all -> (all - setOfNotNull(now.ground)).ifEmpty { all }.random() }
        val logos = dice.logo ?: Pool("", Duo.tones).takeIf { own.duo }
        val rest = logos?.let { all -> Pool(all.name, (all.colors - setOfNotNull(now.logo)).ifEmpty { all.colors }) }
        val under = ground ?: if (own.duo) Blend(Duo.PLATE) else ownStyle(key).blend
        setRoll(key, Roll(ground, rest?.let { Dice.seen(it, it.colors.indices.random(), under) }))
    }

    /** Writes the colors of apps into the theme in use, so that they are the same the next time it is chosen. */
    private fun keepDice() {
        val name = own.themeName ?: return
        val theme = presets.find { it.name == name && it.kind == PresetKind.Look }
        if (theme != null) keepPresets(presets.map { if (it === theme) Presets.withDice(it, own.dice) else it })
        // Those that come with the launcher can't be written to, so theirs are kept beside them.
        else if (Presets.builtIn.any { it.name == name }) prefs.edit().putString("theme.$name", Presets.text(own.dice.toMap().filterKeys { it in Presets.DICE })).apply()
    }

    /** Settles the colors on the home tab, so that hexagons next to each other differ. Each keeps what it got. */
    private suspend fun spreadTones() {
        if (!look.duo) return
        val before = tones
        val fresh = LinkedHashSet<String>()
        for (slot in look.slots) {
            val key = tiles.slots[slot]?.iconKey ?: continue
            if (slot == CENTER_SLOT || key in tones || !isThemed(key) || icons[key]?.bland != true) continue
            val cells = (0 until 6).map { homeCell(slot).neighbor(it) }
            val near = look.slots.filter { homeCell(it) in cells }.mapNotNull { tiles.slots[it]?.iconKey }.filter { it != key }.mapNotNull { other -> if (other in fresh) Duo.tones[toneOf(other)].middle else icons[other]?.color }
            val first = toneOf(key)
            fun gap(tone: Int) = near.minOfOrNull { Duo.turn(it, Duo.tones[tone].middle) } ?: 180f
            val order = Duo.tones.indices.map { (first + it) % Duo.tones.size }
            val tone = order.firstOrNull { gap(it) >= 40f } ?: order.maxBy(::gap)
            tones = tones + (key to tone)
            if (tone != first) fresh += key
        }
        if (tones != before) prefs.edit().putString("tones", JSONObject(tones).toString()).apply()
        redraw(fresh)
    }

    /** Draws some icons again wherever they show. */
    private suspend fun redraw(keys: Set<String>) {
        for (key in keys) {
            var icon: HexIcon?
            // Again if it was changed meanwhile, or a slow old drawing would replace a newer one.
            do {
                val style = styleOf(key)
                icon = logo(key, style)?.let { withContext(Dispatchers.Default) { it.at(style, iconSize, flows(key)).also { icon -> icon.shade } } }
            } while (style != styleOf(key))
            if (icon == null) continue
            if (key in icons) icons[key] = icon
            apps = apps?.map { if (it.key == key) it.copy(icon = icon) else it }
        }
    }

    private fun keepStyle(key: String, style: IconStyle) {
        if (style == baseOf(key)) styles.remove(key) else styles[key] = style
        prefs.edit().run { if (style == baseOf(key)) remove("icon.$key") else putString("icon.$key", style.toString()) }.apply()
    }

    /** The drawing of WorkspaceHub's own that stands for this icon, if any. */
    private fun glyphOf(key: String, style: IconStyle): Glyph? = when {
        key.startsWith("glyph:") -> Glyphs.find(key.removePrefix("glyph:").substringBefore('#'))
        style.symbol == null -> if (look.symbols || style.duo) Symbol.of(key)?.let { Glyphs.find(it.glyph) } else null
        style.symbol == IconStyle.ORIGINAL || style.symbol.startsWith("file:") -> null
        else -> Symbol.glyph(style.symbol)
    }

    private fun dress(key: String, style: IconStyle, original: () -> Logo?): Logo? = (glyphOf(key, style)?.let { glyph ->
        val (ground, ink) = symbolColors(glyph, look.symbolLook, scheme, theme, blendOf(Area.Symbols))
        Logo.ofSymbol(drawGlyph(glyph, iconSize, look.draw, look.line), ground, ink)
    } ?: (style.symbol?.takeIf { it.startsWith("file:") }?.let(::pictureOf) ?: original()))?.also { it.tone = Duo.tones[toneOf(key)] }

    /** A picture saved as [key], after "file:". */
    private fun pictureOf(key: String): Logo? = key.removePrefix("file:").let { name -> BitmapFactory.decodeFile(File(pictures, name).path)?.let { Logo.ofPicture(it, prefs.contains("cut.$name")) } }

    private var drawing: Job? = null

    /** Draws WorkspaceHub's own icons again after their colors or the time changed: all of them, or [only] one drawing. */
    fun redrawSymbols(only: String? = null) {
        // A full redraw that is still going covers the clock too.
        if (only != null && drawing?.isActive == true) return
        drawing?.cancel()
        drawing = viewModelScope.launch {
            loading?.join()
            val keys = (icons.keys + apps.orEmpty().map { it.key }).filter { key -> glyphOf(key, styleOf(key)).let { it != null && (only == null || it.name == only) } }.toSet()
            if (keys.isEmpty()) return@launch
            val fresh = withContext(Dispatchers.Default) { keys.associateWith { key -> styleOf(key).let { style -> dress(key, style) { null }?.at(style, iconSize, flows(key))?.also { it.shade } } } }
            for ((key, icon) in fresh) if (icon != null && key in icons) icons[key] = icon
            apps = apps?.map { app -> fresh[app.key]?.let { app.copy(icon = it) } ?: app }
        }
    }

    /** An icon as it was before any color or zoom. Null if it is gone. For [EVERY_APP] it is that of an app to show as an example. */
    suspend fun logo(key: String, style: IconStyle = styleOf(key)): Logo? = withContext(Dispatchers.IO) {
        if (key == EVERY_APP) ((tiles.slots.firstNotNullOfOrNull { (it as? Tile.App)?.key }) ?: apps?.firstOrNull()?.key)?.let(installed::logo)
        else dress(key, style) { if (key.startsWith("file:")) pictureOf(key) else installed.logo(key) }
    }

    /** Changes an icon everywhere it is shown. */
    fun setStyle(key: String, style: IconStyle) {
        if (isThemed(key)) {
            // An icon you change yourself is yours from then on.
            if (style == styleOf(key)) return
            keepStyle(key, style)
            lockIcons(iconLocks + key)
        }
        keepStyle(key, style)
        if (key == EVERY_APP) return reload()
        viewModelScope.launch { redraw(setOf(key)) }
    }

    /** Gives other apps the same background and zoom. Which drawing each shows stays its own. */
    fun copyStyle(style: IconStyle, to: Set<String>) = to.forEach { setStyle(it, style.copy(symbol = styleOf(it).symbol)) }

    /** What pages remember while you are on another one. See [LocalKept]. */
    val kept = HashMap<String, Any>()

    /** The way All apps came in, for going back the same way. */
    private var came: Int? = null

    /** The way a swipe just turned the page: 1 when the next one comes from the right, -1 from the left, 2 from below and -2 from above. */
    var turn by mutableStateOf<Int?>(null)
        private set

    /** Turns from the home tab to all apps, or back. */
    fun swipe(to: Panel, way: Int) {
        visit(to)
        turn = way
        if (to == Panel.AllApps) came = way
    }

    var sort by mutableStateOf(AppSort.entries.find { it.name == prefs.getString("sort", null) } ?: AppSort.Name)
        private set
    /** Genres you chose yourself, by app key. */
    private val genres = mutableStateMapOf<String, Genre>().also { all ->
        for ((key, name) in prefs.all) if (key.startsWith("genre.")) Genre.entries.find { it.name == name }?.let { all[key.removePrefix("genre.")] = it }
    }
    var panel by mutableStateOf(readPlace())
    /** Whether the page just changed behind an app that is opening, so nobody should see it move. */
    var instant by mutableStateOf(false)
        private set
    /** Whether something was opened from here and you haven't come back from it yet. */
    private var away = panel != Panel.Home
    var choosing by mutableStateOf<Choosing?>(null)
    var placing by mutableStateOf<Placing?>(null)
    var painting by mutableStateOf(false)
    /** The hexagon or widget whose options are open. */
    var menuFor by mutableStateOf<Spot?>(null)
    /** Earlier versions of each grid, newest last. */
    private val undoable = mutableStateMapOf<String, List<Field>>()
    /** Something to tell the user once. */
    var message by mutableStateOf<String?>(null)
    /** Pictures for tiles, by [Tile.iconKey]. */
    val icons = mutableStateMapOf<String, HexIcon>()

    private val changes = object : LauncherApps.Callback() {
        override fun onPackageAdded(name: String, user: UserHandle) = reload()
        override fun onPackageRemoved(name: String, user: UserHandle) = reload()
        override fun onPackageChanged(name: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(names: Array<String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(names: Array<String>, user: UserHandle, replacing: Boolean) = reload()
    }

    fun sortBy(to: AppSort) {
        sort = to
        prefs.edit().putString("sort", to.name).apply()
    }

    fun genreOf(app: AppEntry) = genres[app.key] ?: app.genre

    fun setGenre(app: AppEntry, to: Genre) {
        genres[app.key] = to
        prefs.edit().putString("genre.${app.key}", to.name).apply()
    }

    fun grid(id: String): Field = grids[id] ?: Field()
    fun view(id: String): FieldView = views.getOrPut(id) { FieldView() }
    fun canUndo(id: String) = !undoable[id].isNullOrEmpty()

    /** Every icon that is on show somewhere, by its key. */
    private fun iconKeys(): Set<String> = buildSet {
        for (tile in (tiles.slots.filterNotNull() + workspaces.mapNotNull { it.tile } + grids.values.flatMap { grid -> grid.tiles.map { it.second } }).flatMap { it.each }) {
            tile.iconKey?.let(::add)
            (tile as? Tile.Link)?.badgeKey?.let(::add)
        }
        workspaces.forEach { it.face?.let(::add) }
        for (grid in grids.values) for ((_, widget) in grid.widgets) for (part in listOf("picture", "face")) widget.data[part]?.let { add("file:$it") }
        for ((name, project) in projects.projects) iconKeyOf(project.logo, PROJECT_LINK + name)?.let(::add)
    }

    private fun dropUnusedPictures() {
        val used = (iconKeys() + styles.values.mapNotNull { style -> style.symbol?.takeIf { it.startsWith("file:") } }).map { it.removePrefix("file:") }.toSet() + setOfNotNull(own.picture, spare?.picture)
        // What a preset replaced can still come back.
        val before = prefs.getString("before", null).orEmpty()
        prefs.edit().run { for (key in prefs.all.keys) if (key.startsWith("cut.") && key.removePrefix("cut.") !in used) remove(key); apply() }
        for (key in styles.keys.toList()) if (key.startsWith("file:") && key.removePrefix("file:") !in used) keepStyle(key, IconStyle())
        for (key in styles.keys.toList()) if (key.startsWith("glyph:") && key !in used) keepStyle(key, IconStyle())
        viewModelScope.launch(Dispatchers.IO) { pictures.listFiles()?.forEach { if (it.name.removeSuffix(WHOLE).let { name -> name !in used && name !in before }) it.delete() } }
    }

    private fun reload() {
        painted = appPaint
        loading?.cancel()
        loading = viewModelScope.launch {
            loadIcons(refresh = true)
            withContext(Dispatchers.IO) {
                installed.load({ key, original -> styleOf(key).let { style -> dress(key, style, original)?.let { it to style } } }, ::flows) { list ->
                    ensureActive()
                    launch(Dispatchers.Main) {
                        // Keep icons already on screen while the new ones load.
                        val old = apps.orEmpty().associateBy { it.key }
                        apps = list.map { if (it.icon == null) it.copy(icon = old[it.key]?.icon) else it }
                    }
                }
            }
        }
    }

    private suspend fun loadIcons(refresh: Boolean) {
        // A widget's photo covers several hexagons, so it stays as it is.
        val photos = grids.values.flatMap { grid -> grid.widgets.mapNotNull { it.second.data["picture"] } }.toSet()
        suspend fun read(key: String): HexIcon? {
            val file = if (key.startsWith("file:")) key.removePrefix("file:") else null
            return if (key.startsWith("chat:")) installed.iconOf(ChatApp.named(key.removePrefix("chat:"))?.packages.orEmpty().toList())
            else if (file in photos) BitmapFactory.decodeFile(File(pictures, file!!).path)?.let { HexIcon(it, mainColor(it)) }
            else logo(key)?.at(styleOf(key), iconSize, flows(key))
        }
        // A few at a time, so that the first ones show soon.
        // Pictures only change when the style comes, goes or leaves one out.
        val restyled = drawnFor != duoPaint
        drawnFor = duoPaint
        for (some in iconKeys().filter { it !in icons || refresh && (restyled || !it.startsWith("file:")) }.chunked(6)) coroutineScope {
            for ((key, style, drawn) in some.map { Triple(it, styleOf(it), async(Dispatchers.IO) { read(it) }) }) {
                // The same goes for one that was changed while all of them load.
                val icon = drawn.await().let { if (style == styleOf(key)) it else withContext(Dispatchers.IO) { read(key) } }
                if (icon != null) icons[key] = icon else icons.remove(key)
            }
        }
        spreadTones()
    }
    private var drawnFor: Any? = null

    /** Saves a picture for good and returns its file name. [icon] is what it looks like on a hexagon. */
    private suspend fun keep(picture: Bitmap, icon: HexIcon): String {
        val name = "${UUID.randomUUID()}.png"
        withContext(Dispatchers.IO) { File(pictures, name).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        icons["file:$name"] = icon
        return name
    }

    private suspend fun keep(picked: Picked): String {
        val (picture, icon) = withContext(Dispatchers.Default) { Logo.tidy(picked.bitmap).let { it to Logo.ofPicture(it, picked.cut != null).at(picked.style, iconSize) } }
        return keep(picture, icon).also { keepStyle("file:$it", picked.style); keepWhole(it, picked.whole, picked.cut) }
    }

    /** Keeps the picture that another was cut from, so that it can be cut again. */
    private suspend fun keepWhole(name: String, whole: Bitmap?, cut: Cut?) {
        if (cut == null) return
        prefs.edit().putString("cut.$name", cut.toString()).apply()
        if (whole != null) withContext(Dispatchers.IO) { runCatching { File(pictures, name + WHOLE).outputStream().use { whole.compress(if (whole.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 94, it) } } }
    }

    /** What a saved picture was cut from, and how. One from before that was possible is its own whole. */
    fun wholeOf(name: String): Pair<Bitmap, Cut>? =
        (BitmapFactory.decodeFile(File(pictures, name + WHOLE).path)?.let { it to (Cut.read(prefs.getString("cut.$name", null)) ?: Cut()) }) ?: BitmapFactory.decodeFile(File(pictures, name).path)?.let { it to Cut() }

    /** Saves a picture for an icon that shows something else until now. Returns the name for [IconStyle.symbol]. */
    suspend fun savePicture(picked: Picked) = "file:${keep(picked)}"

    // Presets

    /** Looks and layouts you saved. */
    var presets by mutableStateOf(runCatching { JSONArray(prefs.getString("presets", null)!!).let { list -> List(list.length()) { Presets.read(list.getString(it))!! } } }.getOrDefault(emptyList()))
        private set
    /** The name of a preset you are trying out. */
    var trying by mutableStateOf<String?>(null)
        private set
    /** Whether there is something from before the last preset to go back to. */
    var canGoBack by mutableStateOf(prefs.contains("before"))
        private set

    /** What a preset of how it all is now would say. */
    fun describe(name: String, kind: PresetKind, personal: Boolean) = Presets.write(name, kind, prefs, own, pictures, personal) { key -> apps?.find { it.key == key }?.label }

    private fun keepPresets(to: List<Preset>) {
        presets = to
        prefs.edit().putString("presets", JSONArray(to.map { it.text }).toString()).apply()
    }

    /** Saves how it is now. One with the same name is replaced. */
    fun savePreset(name: String, kind: PresetKind) = if (kind == PresetKind.Look) saveTheme(name, name) else Preset(name, kind, describe(name, kind, true)).let { new -> keepPresets(presets.filter { it.name != name } + new) }
    fun addPreset(preset: Preset) = keepPresets(presets.filter { it.name != preset.name } + preset)
    fun dropPreset(preset: Preset) = keepPresets(presets - preset)

    /** Your own themes. */
    val themes get() = presets.filter { it.kind == PresetKind.Look }

    /** Saves how it looks now as a theme, in the place of the one called [old]. */
    fun saveTheme(name: String, old: String?) {
        change(own.copy(themeName = name))
        val new = Preset(name, PresetKind.Look, describe(name, PresetKind.Look, false))
        val at = presets.indexOfFirst { it.kind == PresetKind.Look && it.name == old }
        keepPresets(if (at >= 0) presets.toMutableList().also { it[at] = new } else presets.filter { it.name != name } + new)
        trying = null
    }

    /** A theme with the colors you gave apps in it. */
    private fun withPicks(preset: Preset) = prefs.getString("theme.${preset.name}", null)?.takeIf { Presets.builtIn.any { it === preset } }?.let { text ->
        runCatching { Presets.withDice(preset, Dice.read(Presets.settings(text))) }.getOrNull()
    } ?: preset

    /** Takes over a preset and goes to [then]. Until you keep it, one tap brings back what was there. */
    fun tryPreset(preset: Preset, then: Panel = Panel.Home) {
        viewModelScope.launch {
            // Trying several in a row still goes back to where you began.
            if (trying == null) prefs.edit().putString("before", Presets.snapshot(prefs)).apply()
            canGoBack = true
            val done = withContext(Dispatchers.IO) { runCatching { Presets.apply(withPicks(preset), prefs, own, pictures) }.isSuccess }
            readAgain()
            if (!done) { undoPreset(); message = "That preset couldn't be read."; return@launch }
            trying = preset.name.takeIf { then == Panel.Home }
            visit(then)
        }
    }

    fun keepPreset() { trying = null }

    fun undoPreset() {
        val before = prefs.getString("before", null) ?: return
        trying = null
        canGoBack = false
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { Presets.restore(before, prefs) } }
            prefs.edit().remove("before").apply()
            readAgain()
        }
    }

    /** Takes everything from the saved settings again, after a preset changed those. */
    private fun readAgain() {
        tiles = HomeTiles.fromJson(prefs.getString("tiles", null))
        workspaces = readWorkspaces(prefs.getString("workspaces", null))
        grids.clear()
        for (id in workspaces.map { it.id } + HOME_GRID) grids[id] = Field.fromJson(prefs.getString("field.$id", null))
        undoable.clear()
        views.clear()
        styles.clear()
        for ((key, text) in prefs.all) if (key.startsWith("icon.")) styles[key.removePrefix("icon.")] = IconStyle.read(text as? String)
        genres.clear()
        for ((key, name) in prefs.all) if (key.startsWith("genre.")) Genre.entries.find { it.name == name }?.let { genres[key.removePrefix("genre.")] = it }
        sort = AppSort.entries.find { it.name == prefs.getString("sort", null) } ?: AppSort.Name
        hidden = prefs.getStringSet("apps.hidden", null).orEmpty().toSet()
        locked = prefs.getStringSet("apps.locked", null).orEmpty().toSet()
        iconLocks = prefs.getStringSet("apps.icons", null).orEmpty().toSet()
        swatches.readAgain()
        own = Look.fromPrefs(prefs)
        Feel.now = look.feel
        icons.clear()
        viewModelScope.launch { loadWallpaper() }
        reload()
    }

    // Day and night

    /** When the other look is on. */
    var dusk by mutableStateOf(Dusk.entries.find { it.name == prefs.getString("dusk", null) } ?: Dusk.Never)
        private set
    /** The hours that the night look is on for [Dusk.Hours]. */
    var nightFrom by mutableStateOf(prefs.getInt("dusk.from", 21))
        private set
    var nightTo by mutableStateOf(prefs.getInt("dusk.to", 7))
        private set
    /** The look for the other half of the day. */
    private var spare: Look? = prefs.getString("dusk.spare", null)?.let { text -> runCatching { Presets.settings(text) }.getOrNull()?.let(Look::read) }
        get() = field.takeIf { dusk != Dusk.Never }
    /** Whether the night look is the one in use. */
    var night by mutableStateOf(prefs.getBoolean("dusk.night", false))
        private set

    fun setDusk(to: Dusk, from: Int = nightFrom, until: Int = nightTo) {
        if (to != Dusk.Never && dusk == Dusk.Never) {
            // The night starts out like the day, only darker.
            night = false
            dusk = to
            saveSpare(own.copy(dim = maxOf(own.dim, .6f), vibrancy = own.vibrancy * .75f, areas = own.areas + (Area.Menu to Fill(From.Own, Blend(Color.Black))) + (Area.Pages to Fill(From.Own, Blend(Color.Black)))))
        }
        // Turning it off leaves the look for the day.
        if (to == Dusk.Never && night) turnNight(false)
        dusk = to
        nightFrom = from
        nightTo = until
        prefs.edit().putString("dusk", to.name).putInt("dusk.from", from).putInt("dusk.to", until).apply()
    }

    private fun saveSpare(look: Look) {
        spare = look
        prefs.edit().putString("dusk.spare", Presets.text(look.toMap())).apply()
    }

    /** Changes to the look for the night or the day. Habits such as gestures are the same for both. */
    fun turnNight(on: Boolean) {
        val to = spare ?: return
        if (on == night) return
        night = on
        prefs.edit().putBoolean("dusk.night", on).apply()
        val now = own
        saveSpare(now)
        change(Presets.look(to.toMap(), now).copy(picture = to.picture, backdrop = to.backdrop, font = to.font))
    }

    /** Whether it should be night, where [dark] is the phone's own dark mode. */
    fun isNight(hour: Int, dark: Boolean) = when (dusk) {
        Dusk.Never -> false
        Dusk.Phone -> dark
        Dusk.Hours -> if (nightFrom <= nightTo) hour in nightFrom until nightTo else hour >= nightFrom || hour < nightTo
    }

    // Hidden and locked apps

    /** Apps left out of All apps, and those that ask for the phone's lock first. */
    var hidden by mutableStateOf(prefs.getStringSet("apps.hidden", null).orEmpty().toSet())
        private set
    var locked by mutableStateOf(prefs.getStringSet("apps.locked", null).orEmpty().toSet())
        private set

    fun hide(apps: Set<String>) { hidden = apps; prefs.edit().putStringSet("apps.hidden", apps).apply() }
    fun lock(apps: Set<String>) { locked = apps; prefs.edit().putStringSet("apps.locked", apps).apply() }

    /** Whether All apps opens with the keyboard. */
    var searching = false

    // Folders

    /** Something was dragged from one hexagon to another. [into] puts it in a folder with what is there instead of trading places. */
    fun move(from: Spot, to: Spot, into: Boolean) {
        val (moving, there) = tileAt(from) to tileAt(to)
        if (moving == null || there == null || moving is Tile.Folder || !(into || there is Tile.Folder)) {
            choosing = Choosing(from)
            val before = tiles to grids.toMap()
            choose(to)
            if (before == tiles to grids.toMap()) message = "There's no room for it there."
            return
        }
        val folder = if (there is Tile.Folder) there.copy(tiles = there.tiles + moving) else Tile.Folder("Folder", listOf(there, moving), theme)
        when {
            from is Spot.Home && to is Spot.Home -> saveHome(tiles.put(from.slot, null).put(to.slot, folder))
            from is Spot.Grid && to is Spot.Grid && from.id == to.id -> change(to.id, grid(to.id).remove(from.cell).put(to.cell, folder))
        }
    }

    /** Changes what is at a place without leaving the page. */
    fun set(spot: Spot, tile: Tile) = when (spot) {
        is Spot.Home -> saveHome(tiles.put(spot.slot, tile))
        is Spot.Grid -> change(spot.id, grid(spot.id).put(spot.cell, tile))
    }

    /** Takes one thing out of a folder and puts it on the nearest free hexagon. A folder with nothing left goes. */
    fun takeOut(spot: Spot, tile: Tile) {
        val folder = tileAt(spot) as? Tile.Folder ?: return
        val rest = folder.copy(tiles = folder.tiles - tile).takeIf { it.tiles.isNotEmpty() }
        when (spot) {
            is Spot.Home -> {
                val base = tiles.put(spot.slot, rest)
                val covered = grid(HOME_GRID).widgets.flatMap { (at, widget) -> widget.cells(at) }.toSet()
                val free = look.slots.firstOrNull { base.slots[it] == null && homeCell(it) !in covered }
                if (free == null) { message = "There's no empty hexagon for it."; return }
                saveHome(base.put(free, tile))
            }
            is Spot.Grid -> {
                val base = grid(spot.id).let { if (rest == null) it.remove(spot.cell) else it.put(spot.cell, rest) }
                val free = base.gapFor(listOf(Cell(0, 0)), spot.cell)?.first()
                if (free == null) { message = "There's no empty hexagon for it."; return }
                change(spot.id, base.put(free, tile))
            }
        }
    }

    // First steps

    /** Leaves the first steps for good. */
    fun welcomed() {
        prefs.edit().putBoolean("welcomed", true).apply()
        visit(Panel.Home)
    }

    /** Puts these apps on the empty hexagons of the home tab. */
    fun fillHome(keys: List<String>) {
        var home = tiles
        for (key in keys.filter { key -> tiles.slots.none { it == Tile.App(key) } }) look.slots.firstOrNull { home.slots[it] == null }?.let { home = home.put(it, Tile.App(key)) }
        saveHome(home)
    }

    private fun saveHome(home: HomeTiles) {
        // The middle one has colors of its own in the Kousmouli theme.
        val turned = if (look.duo) setOfNotNull(tiles.slots[CENTER_SLOT]?.iconKey, home.slots[CENTER_SLOT]?.iconKey).takeIf { it.size > 1 || tiles.slots[CENTER_SLOT] != home.slots[CENTER_SLOT] }.orEmpty() else emptySet()
        tiles = home
        prefs.edit().putString("tiles", home.toJson()).apply()
        viewModelScope.launch { loadIcons(refresh = false); redraw(turned) }
    }

    private fun saveGrid(id: String, to: Field) {
        grids[id] = to
        prefs.edit().putString("field.$id", to.toJson()).apply()
        viewModelScope.launch { loadIcons(refresh = false) }
    }

    private fun saveWorkspaces(to: List<Workspace>) {
        workspaces = to
        prefs.edit().putString("workspaces", JSONArray(to.map { it.toJson() }).toString()).apply()
        viewModelScope.launch { loadIcons(refresh = false) }
    }

    /** The saved workspaces. The old Apps tab joins them once, if anything was on it. */
    private fun readWorkspaces(text: String?): List<Workspace> {
        val saved = runCatching {
            val list = JSONArray(text!!)
            List(list.length()) { i ->
                val json = list.getJSONObject(i)
                val tile = if (json.has("app") || json.has("url")) Tile.fromJson(json) else null
                Workspace(json.getString("workspace"), tile, json.optString("id").ifEmpty { tile!!.workspaceId }, json.optString("glyph").ifEmpty { null }, Blend.read(json.optString("shade")), json.optBoolean("first"), if (json.has("centered")) json.optBoolean("centered") else null,
                    json.optDouble("corner").toFloat().takeIf { it.isFinite() }?.coerceIn(Feel.CORNER))
            }
        }.getOrDefault(emptyList())
        if (saved.any { it.id == APPS_GRID } || prefs.getBoolean("appsMoved", false)) return saved
        prefs.edit().putBoolean("appsMoved", true).apply()
        if (Field.fromJson(prefs.getString("field.$APPS_GRID", null)).items.isEmpty()) return saved
        return (listOf(Workspace("Apps", null, APPS_GRID)) + saved).also { all ->
            prefs.edit().putString("workspaces", JSONArray(all.map { it.toJson() }).toString()).apply()
        }
    }

    /** The color a workspace has in the menu: the one you chose, or its app's. */
    fun colorOf(workspace: Workspace): Blend? = workspace.color ?: workspace.face?.let { icons[it] }?.let { Blend(it.color) } ?: workspace.tile?.let { tile -> tile.iconKey?.let { icons[it] }?.let { Blend(it.color) } ?: (tile as? Tile.Link)?.color }

    fun workspaceOf(tile: Tile) = workspaces.find { it.tile?.workspaceId == tile.workspaceId }

    /** Names and sizes a workspace, making it first if [id] is null, and goes there. */
    fun nameWorkspace(id: String?, name: String, side: Int = grid(id.orEmpty()).side, icon: String? = workspaces.find { it.id == id }?.icon, color: Blend? = workspaces.find { it.id == id }?.color, corner: Float? = workspaces.find { it.id == id }?.corner, more: (Workspace) -> Workspace = { it }) {
        val to = id ?: "own:${UUID.randomUUID()}"
        val old = workspaces.find { it.id == id }
        saveWorkspaces(if (id == null) workspaces + more(Workspace(name, null, to, icon, color, corner = corner)) else workspaces.map { if (it.id == id) more(it.copy(name = name, icon = icon, color = color, corner = corner)) else it })
        // Buttons for it follow, as far as they weren't given a name or icon of their own.
        if (old != null) {
            val (before, after) = Place.of(old).tile to Place.of(old.copy(name = name, icon = icon)).tile
            renew { if (it is Tile.Link && it.url == before.url) it.copy(name = if (it.name == before.name) after.name else it.name, icon = if (it.icon == before.icon) after.icon else it.icon) else it }
        }
        if (grid(to).side != side) saveGrid(to, grid(to).resized(side))
        show(Panel.Grid(to))
    }

    /** Gives an app its own workspace and goes there. */
    fun addWorkspace(name: String, tile: Tile) {
        if (workspaceOf(tile) == null) newWorkspace(name, tile)
        show(Panel.Grid(tile.workspaceId))
        offering = tile.workspaceId
    }

    /** An app's workspace starts with the app itself in the middle. */
    private fun newWorkspace(name: String, tile: Tile) {
        saveWorkspaces(workspaces + Workspace(name, tile))
        tile.workspaceId.let { if (grid(it).items.isEmpty()) saveGrid(it, grid(it).put(Cell(0, 0), tile)) }
    }

    /** The workspace that is offering its app's widgets. */
    var offering by mutableStateOf<String?>(null)

    /** Chooses whether tapping an app starts it or goes to its workspace first. */
    fun openFirst(workspace: Workspace, on: Boolean) = saveWorkspaces(workspaces.map { if (it.id == workspace.id) it.copy(first = on) else it })

    /** Whether everything but the background is hidden, and whether it is locked that way. Kept, so that it is the same after the screen was off. */
    var resting by mutableStateOf(prefs.getBoolean("rest", false))
        private set
    var restLocked by mutableStateOf(prefs.getBoolean("rest", false) && prefs.getBoolean("rest.locked", false))
        private set
    /** How often hiding was explained. */
    var restTold by mutableIntStateOf(prefs.getInt("rest.told", 0))
        private set
    fun rest(on: Boolean) {
        if (on == resting || restLocked) return
        if (!on) restTold++
        resting = on
        prefs.edit().putBoolean("rest", on).putInt("rest.told", restTold).apply()
    }
    fun lockRest(on: Boolean) { restLocked = on && resting; prefs.edit().putBoolean("rest.locked", restLocked).apply() }

    /** How many hexagons lead to a workspace. */
    fun buttonsTo(workspace: Workspace) = Place.linkTo(workspace.id).let { link -> (tiles.slots.filterNotNull() + grids.values.flatMap { grid -> grid.tiles.map { it.second } }).flatMap { it.each }.count { (it as? Tile.Link)?.url == link } }

    fun deleteWorkspace(workspace: Workspace) {
        trail = trail - Panel.Grid(workspace.id)
        if (panel == Panel.Grid(workspace.id)) show(Panel.Home)
        val link = Place.linkTo(workspace.id)
        if (buttonsTo(workspace) > 0) {
            fun rest(tile: Tile) = tile.map { one -> one.takeIf { (it as? Tile.Link)?.url != link } }
            saveHome(HomeTiles(tiles.slots.map { it?.let(::rest) }))
            for ((id, grid) in grids.toMap()) if (grid.tiles.any { rest(it.second) != it.second }) saveGrid(id, grid.copy(items = grid.items.mapNotNull { (cell, item) -> if (item is FieldItem.Holds) rest(item.tile)?.let { cell to FieldItem.Holds(it) } else cell to item }.toMap()))
        }
        grids.remove(workspace.id)
        undoable.remove(workspace.id)
        views.remove(workspace.id)
        prefs.edit().remove("field.${workspace.id}").apply()
        saveWorkspaces(workspaces - workspace)
    }

    fun tileAt(spot: Spot): Tile? = when (spot) {
        is Spot.Home -> tiles.slots[spot.slot]
        is Spot.Grid -> grid(spot.id).tile(spot.cell)
    }

    fun widgetAt(spot: Spot): FieldItem.Widget? = (spot as? Spot.Grid)?.let { grid(it.id).items[it.cell] as? FieldItem.Widget }

    private fun tabOf(spot: Spot) = if (spot is Spot.Grid && spot.id != HOME_GRID) Panel.Grid(spot.id) else Panel.Home

    /** Shows a tab with nothing in progress. */
    fun show(to: Panel) {
        choosing = null
        placing = null
        painting = false
        // Going back from All apps undoes the way there.
        turn = if (panel == Panel.AllApps && to == Panel.Home) came?.let { -it } else null
        came = null
        instant = false
        panel = to
    }

    /** The pages that buttons led away from, for going back. */
    private var trail = emptyList<Panel>()

    /** Goes to a page from the side menu, which starts a new trail. */
    fun visit(to: Panel) {
        trail = emptyList()
        show(to)
    }

    /** A button for the page [place] was pressed. */
    fun goTo(place: String) {
        val to = panelOf(place)
        if (to == null || to is Panel.Grid && workspaces.none { it.id == to.id }) { message = "That page is gone. You can remove this button."; return }
        if (to == panel) return
        trail = if (to == Panel.Home) emptyList() else trail + panel
        show(to)
    }

    /** Leaves the app list or a form for the tab it was opened from. */
    fun leave() = when (val from = panel) {
        is Panel.Add -> show(tabOf(from.spot))
        is Panel.EditLink -> show(tabOf(from.spot))
        is Panel.EditWidget -> show(tabOf(from.spot))
        is Panel.UseWidget -> show(tabOf(from.spot))
        is Panel.Repository -> show(from.from)
        is Panel.EditIcon -> show(from.from)
        Panel.Troubles -> show(Panel.Part(SettingsPart.Help))
        Panel.Saved -> show(Panel.Settings)
        Panel.Welcome -> welcomed()
        Panel.Theme, Panel.Font, Panel.Palettes, Panel.Themes -> show(Panel.Part(SettingsPart.Look))
        is Panel.MakeTheme -> show(Panel.Themes)
        is Panel.AppColors -> show(from.from)
        is Panel.Part -> show(Panel.Settings)
        Panel.Shared -> { shared = null; show(Panel.Home) }
        is Panel.NameWorkspace -> show(from.id?.let { Panel.Grid(it) } ?: Panel.Home)
        else -> { val before = trail.lastOrNull() ?: Panel.Home; trail = trail.dropLast(1); show(before) }
    }

    /** A hexagon was tapped while [choosing]. */
    fun choose(spot: Spot) {
        val from = choosing?.moving
        choosing = null
        when {
            from is Spot.Home && spot is Spot.Home -> saveHome(tiles.swap(from.slot, spot.slot))
            from is Spot.Grid && from.id == HOME_GRID && spot is Spot.Home -> saveHomeWidgets(homeField().swap(from.cell, homeCell(spot.slot)))
            from is Spot.Grid && spot is Spot.Grid && from.id == spot.id -> change(spot.id, grid(spot.id).swap(from.cell, spot.cell))
        }
    }

    /** The home tab as a grid, with its apps and links in the way of widgets. */
    private fun homeField(): Field {
        val side = look.outer + 1
        // Rings that don't show are in the way too, or a widget could end up where nobody sees it.
        val closed = Cell.all(side).filter { it.ring !in look.rings }.associateWith { FieldItem.Holds(Tile.Link("", "")) }
        return Field(closed + grid(HOME_GRID).items + look.slots.mapNotNull { slot -> tiles.slots[slot]?.let { homeCell(slot) to FieldItem.Holds(it) } }, maxOf(side, FIELD_SIDES.first))
    }
    private fun saveHomeWidgets(from: Field) = saveGrid(HOME_GRID, Field(from.items.filterValues { it is FieldItem.Widget }, HOME_RINGS + 1))

    private fun fieldOf(id: String) = if (id == HOME_GRID) homeField() else grid(id)

    fun put(spot: Spot, new: Tile) {
        val folder = (panel as? Panel.Add)?.takeIf { it.inFolder }?.let { tileAt(spot) as? Tile.Folder }
        val tile = folder?.copy(tiles = folder.tiles + new) ?: new
        when (spot) {
            is Spot.Home -> saveHome(tiles.put(spot.slot, tile))
            is Spot.Grid -> change(spot.id, grid(spot.id).put(spot.cell, tile))
        }
        show(tabOf(spot))
    }

    /** Places a website or artifact. [picture] replaces its icon; without one, [Tile.Link.icon] is kept. */
    fun putLink(spot: Spot, link: Tile.Link, picture: Picked?) {
        // Another icon from the library keeps the colors of the one before.
        val before = (tileAt(spot) as? Tile.Link)?.takeIf { it.icon != link.icon && it.url == link.url }?.iconKey?.takeIf { it.startsWith("glyph:") }
        if (before != null && link.iconKey?.startsWith("glyph:") == true) styles[before]?.let { keepStyle(link.iconKey!!, it) }
        if (picture == null) return put(spot, link)
        viewModelScope.launch { put(spot, link.copy(icon = keep(picture))) }
    }

    /** Takes a widget's settings from its form. A new one goes on to choose its hexagons. */
    fun putWidget(spot: Spot.Grid, widget: FieldItem.Widget, isNew: Boolean, photo: Picked?) {
        viewModelScope.launch {
            val ready = if (photo == null) widget else if (widget.kind == WidgetKind.Contact) widget.copy(data = widget.data + ("face" to keep(photo))) else {
                val soft = if (photo.bitmap.config == Bitmap.Config.ARGB_8888) photo.bitmap else photo.bitmap.copy(Bitmap.Config.ARGB_8888, false)
                val name = keep(soft, HexIcon(soft, mainColor(soft)))
                keepWhole(name, photo.whole, photo.cut)
                widget.copy(data = widget.data + ("picture" to name))
            }
            show(tabOf(spot))
            if (isNew) placing = Placing(spot.id, ready, fieldOf(spot.id).run { gapFor(ready.shape, spot.cell) ?: roomAt(spot.cell, ready.shape.size) }, null)
            else if (spot.id == HOME_GRID) saveHomeWidgets(grid(HOME_GRID).updateWidget(spot.cell, ready))
            else change(spot.id, grid(spot.id).updateWidget(spot.cell, ready))
        }
    }

    /** Lets you choose different hexagons for a widget. */
    fun reshape(spot: Spot.Grid) {
        val widget = widgetAt(spot) ?: return
        show(tabOf(spot))
        placing = Placing(spot.id, widget, widget.cells(spot.cell).toSet(), spot.cell)
    }

    fun select(cells: Set<Cell>) {
        placing = placing?.copy(cells = cells)
    }

    /** Puts the widget over the chosen hexagons, if they make one solid shape. */
    fun place() {
        val from = placing ?: return
        val before = fieldOf(from.grid)
        val to = (if (from.from != null) before.remove(from.from) else before).placeWidget(from.cells, from.widget)
        if (to == null) message = if (joined(from.cells)) "There's an app inside that shape." else "The hexagons need to touch each other."
        else {
            placing = null
            if (from.grid == HOME_GRID) saveHomeWidgets(to) else change(from.grid, to)
        }
    }

    /** Saves what a widget holds, without leaving it. */
    fun updateWidget(spot: Spot.Grid, widget: FieldItem.Widget) = saveGrid(spot.id, grid(spot.id).updateWidget(spot.cell, widget))

    /** A picture that another app shared with this one. */
    var shared by mutableStateOf<Bitmap?>(null)

    fun receive(picture: Bitmap) { rest(false); shared = picture; visit(Panel.Shared) }

    /** Contacts anywhere in the launcher, each with its name and the places that show it. */
    val people: List<Person> get() {
        val links = (tiles.slots.filterNotNull() + grids.values.flatMap { grid -> grid.tiles.map { it.second } }).flatMap { it.each }.filterIsInstance<Tile.Link>().filter { it.chat != null }
        val cards = grids.values.flatMap { grid -> grid.widgets.map { it.second } }.filter { it.kind == WidgetKind.Contact && !it.data["name"].isNullOrBlank() }
        return (links.map { it.name to it.to.orEmpty() } + cards.map { it.data["name"]!! to (it.data["to"] ?: it.data["number"].orEmpty()) }).groupBy { it.first.trim().lowercase() }
            .map { (_, same) -> Person(same[0].first, same.firstOrNull { it.second.isNotBlank() }?.second.orEmpty()) }.sortedBy { it.name.lowercase() }
    }

    /** Gives someone this picture on all of their hexagons and widgets. */
    suspend fun setFace(person: Person, picked: Picked) {
        val name = keep(picked)
        fun same(other: String?) = other?.trim().equals(person.name.trim(), true)
        renew { if (it is Tile.Link && it.chat != null && same(it.name)) it.copy(icon = name) else it }
        for ((id, grid) in grids.toMap()) if (grid.widgets.any { it.second.kind == WidgetKind.Contact && same(it.second.data["name"]) }) saveGrid(id, grid.copy(items = grid.items.mapValues { (_, item) ->
            if (item is FieldItem.Widget && item.kind == WidgetKind.Contact && same(item.data["name"])) item.copy(data = item.data + ("face" to name)) else item
        }))
        loadIcons(refresh = false)
    }

    /** The same from a page, which closes. */
    fun giveFace(person: Person, picked: Picked) {
        viewModelScope.launch { setFace(person, picked); message = "${person.name} has a new picture."; leave() }
    }

    /** Looks up everyone's picture in the phone's contacts and says how many were found. */
    fun findFaces() {
        viewModelScope.launch {
            val all = people
            val found = all.count { person -> withContext(Dispatchers.IO) { contactPhoto(getApplication(), person.name, person.to) }?.let { setFace(person, Picked(it)); true } == true }
            message = if (all.isEmpty()) "Add a contact to a hexagon first." else "Found pictures for $found of ${all.size} contacts."
        }
    }

    /** Puts a workspace at another place in the side menu. */
    fun moveWorkspace(from: Int, to: Int) { if (from != to && from in workspaces.indices && to in workspaces.indices) saveWorkspaces(workspaces.toMutableList().apply { add(to, removeAt(from)) }) }

    fun setProject(repo: Repo, project: Project, picture: Picked?) {
        viewModelScope.launch {
            val logo = picture?.let { keep(it) }
            val to = if (logo != null) project.copy(logo = logo) else project
            // An icon you chose, or a letter in place of one, is never replaced by one that is found.
            projects.set(repo.name, if (to.logo != project.logo || project.logo != projects.of(repo.name).logo) to.copy(own = true, found = null) else to)
            show(repo)
        }
    }

    /** Looks on GitHub for the icons of projects that don't have one from you, and again for those that changed since. */
    fun findLogos() {
        if (projects.finding) return
        projects.finding = true
        viewModelScope.launch {
            try {
                var refused = 0
                // Asked for anew each time, since the list may be refreshed in the meantime. Each is tried once.
                val tried = HashSet<Repo>()
                while (true) {
                    val some = projects.unseen().filter { it !in tried }.take(3).ifEmpty { return@launch }
                    tried += some
                    val found = coroutineScope { some.map { repo -> async(Dispatchers.IO) { repo to runCatching { projects.iconsOf(repo.name, 1).firstOrNull() } } }.awaitAll() }
                    for ((repo, result) in found) {
                        // Without a connection, or when GitHub has had enough, the rest waits for the next time.
                        val problem = result.exceptionOrNull()
                        if (problem is java.io.IOException && (problem !is HttpError || ++refused > 3)) return@launch
                        if (problem == null) takeLogo(repo, result.getOrNull())
                    }
                }
            } finally { projects.finding = false }
        }
    }

    /** Goes back to the icon that is found by itself. */
    fun refind(repo: Repo) {
        viewModelScope.launch {
            val icon = runCatching { withContext(Dispatchers.IO) { projects.iconsOf(repo.name, 1).firstOrNull() } }.getOrElse { message = "GitHub couldn't be reached. Check the connection and try again."; return@launch }
            projects.set(repo.name, projects.of(repo.name).copy(own = false))
            takeLogo(repo, icon)
            if (icon == null) message = "No icon found in ${repo.short}."
        }
    }

    private suspend fun takeLogo(repo: Repo, icon: FoundIcon?) {
        val old = projects.of(repo.name)
        // You may have chosen one in the meantime.
        if (old.own) return
        val logo = if (icon == null) null else if (icon.id == old.found && old.logo != null) old.logo else keep(Picked(icon.bitmap))
        if (projects.of(repo.name).own) return
        projects.set(repo.name, projects.of(repo.name).copy(logo = logo, found = icon?.id, seen = repo.pushed))
        show(repo)
    }

    /** Hexagons that already show this project change with it. */
    private suspend fun show(repo: Repo) {
        val fresh = repo.tile(projects.of(repo.name))
        renew { if (it is Tile.Link && it.url == fresh.url) fresh else it }
        loadIcons(refresh = false)
    }

    /** Changes tiles wherever they are. */
    private fun renew(change: (Tile) -> Tile) {
        fun all(tile: Tile) = tile.map(change)!!
        if (tiles.slots.any { it != null && it != all(it) }) saveHome(HomeTiles(tiles.slots.map { it?.let(::all) }))
        for ((id, grid) in grids.toMap()) if (grid.tiles.any { it.second != all(it.second) })
            saveGrid(id, grid.copy(items = grid.items.mapValues { (_, item) -> if (item is FieldItem.Holds) FieldItem.Holds(all(item.tile)) else item }))
        if (workspaces.any { it.tile != null && it.tile != all(it.tile) }) saveWorkspaces(workspaces.map { it.copy(tile = it.tile?.let(::all)) })
    }

    /** The apps on this phone, by package. */
    val installedPackages get() = apps.orEmpty().map { it.key.substringBefore('/') }.toSet()

    fun remove(spot: Spot) = when (spot) {
        is Spot.Home -> saveHome(tiles.put(spot.slot, null))
        is Spot.Grid -> if (spot.id == HOME_GRID) saveHomeWidgets(grid(HOME_GRID).remove(spot.cell)) else change(spot.id, grid(spot.id).remove(spot.cell))
    }

    /** Changes a grid as one step that can be undone. */
    private fun change(id: String, to: Field) {
        val before = grid(id)
        if (before == to) return
        remember(id, before)
        saveGrid(id, to)
    }

    private fun remember(id: String, before: Field) {
        undoable[id] = (undoable[id].orEmpty() + before).takeLast(50)
    }

    /** Shows a stroke as it is drawn. Nothing is saved until [endStroke]. */
    fun stroke(id: String, to: Field) {
        grids[id] = to
    }

    fun endStroke(id: String, before: Field) {
        if (before == grid(id)) return
        remember(id, before)
        saveGrid(id, grid(id))
    }

    fun undo(id: String) {
        val steps = undoable[id].orEmpty()
        val last = steps.lastOrNull() ?: return
        undoable[id] = steps.dropLast(1)
        // The size isn't part of what is undone, unless the old drawing needs more room.
        saveGrid(id, last.resized(grid(id).side))
    }

    /**
     * Opens something with [start], first bringing its workspace up behind it if it has one. All apps stays where it is,
     * unless Settings says otherwise.
     */
    fun open(tile: Tile, start: () -> Boolean): Boolean {
        val before = panel
        val stays = before == Panel.AllApps && look.stay
        if (look.autoWorkspace && tile is Tile.App && workspaceOf(tile) == null) newWorkspace(tileName(tile, apps).ifEmpty { "Workspace" }, tile)
        val workspace = workspaceOf(tile).takeIf { look.behind }
        val to = if (stays) before else if (workspace != null) Panel.Grid(workspace.id) else if (before == Panel.AllApps) Panel.Home else before
        if (to != before) { show(to); instant = true }
        val started = start()
        if (!started) panel = before else if ((tile as? Tile.Link)?.project == null) left()
        return started
    }

    /** Whether the page on show should still be there after an app is closed. */
    private val staying get() = panel is Panel.Grid || look.stay && (panel == Panel.AllApps || panel == Panel.Projects || panel is Panel.Repository)

    /**
     * Something else is covering the launcher. This is also saved, since some phones end the launcher while another app is
     * open, and it would forget where you were.
     */
    fun left() {
        away = true
        val place = when (val at = panel) { is Panel.Grid -> "grid ${at.id}"; Panel.AllApps -> "apps"; Panel.Projects, is Panel.Repository -> "projects"; else -> null }
        prefs.edit().putString("place", place?.takeIf { staying }?.let { "${boots()} $it" }).apply()
    }

    /** You are back, so from now on the Home button means the home tab. */
    fun back() {
        if (!away && !prefs.contains("place")) return
        away = false
        prefs.edit().remove("place").apply()
    }

    /** The Home button was pressed. The first press after an app only closes that app; [hidden] is whether the launcher was out of sight. */
    fun home(hidden: Boolean) {
        if (resting) { if (!away && !hidden) rest(false); return back() }
        val stays = (away || hidden) && staying
        back()
        if (!stays) visit(Panel.Home)
    }

    private fun boots() = Settings.Global.getInt(getApplication<Application>().contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Where you were when the launcher was ended behind an app. After the phone restarts it starts at home. */
    private fun readPlace(): Panel {
        val (boot, place) = prefs.getString("place", null)?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return Panel.Home
        return when {
            boot != boots().toString() -> Panel.Home
            place == "apps" -> Panel.AllApps
            place == "projects" -> Panel.Projects
            else -> place.removePrefix("grid ").let { id -> if (workspaces.any { it.id == id }) Panel.Grid(id) else Panel.Home }
        }
    }

    fun openApp(key: String): Boolean = installed.open(key)
    fun openInfo(key: String): Boolean = installed.openInfo(key)

    // Last, since it needs everything above.
    init {
        installed.registerCallback(changes)
        dropUnusedPictures()
        widgets.keepOnly(grids.values.flatMap { grid -> grid.widgets.mapNotNull { it.second.phoneId } }.toSet())
        viewModelScope.launch { loadWallpaper() }
        reload()
        if (panel == Panel.Home && !prefs.contains("tiles") && !prefs.contains("welcomed")) panel = Panel.Welcome
    }

    override fun onCleared() = installed.unregisterCallback(changes)
}
