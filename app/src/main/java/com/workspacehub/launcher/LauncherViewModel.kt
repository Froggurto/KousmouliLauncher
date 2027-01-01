package com.workspacehub.launcher

import android.app.Application
import android.content.Context
import android.provider.Settings
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    /** What went wrong lately, from Settings. */
    data object Troubles : Panel
    /** The theme and what follows it, and the font, both from Settings. */
    data object Theme : Panel
    data object Font : Panel
    /** Naming and sizing a workspace: a new one if [id] is null. */
    data class NameWorkspace(val id: String?) : Panel
    data class Repository(val repo: Repo, val from: Panel = Projects) : Panel
    /** The full app list, for opening apps. */
    data object AllApps : Panel
    /** The app list, for filling one hexagon. */
    data class Add(val spot: Spot) : Panel
    /** Changing the color around an icon and its zoom. [key] is a [Tile.iconKey]. */
    data class EditIcon(val key: String, val name: String, val from: Panel) : Panel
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

/** What the look of every app without one of its own is kept under, in place of a [Tile.iconKey]. */
const val EVERY_APP = "*"

/** A named grid of its own. One with a [tile] waits behind that app whenever it opens. [icon] is the key of a [Glyph]. */
data class Workspace(val name: String, val tile: Tile?, val id: String = tile!!.workspaceId, val icon: String? = null) {
    fun toJson(): JSONObject = (tile?.toJson() ?: JSONObject()).put("workspace", name).put("id", id).putOpt("glyph", icon)
}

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
        for (id in workspaces.map { it.id }) {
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
    var look by mutableStateOf(Look.fromPrefs(prefs))
        private set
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
            blendOf(Area.Widgets), blendOf(Area.Symbols), look.symbolLook, font, look.textSize, look.draw, look.line, wallpaper.takeIf { look.backdrop == Backdrop.Picture },
        )
    }
    val log = CrashLog(application)

    fun change(to: Look) {
        val redraw = to.symbols != look.symbols
        Watchdog.asks = to.watch
        val same = to.backdrop == look.backdrop && to.picture == look.picture
        look = to
        to.save(prefs)
        if (!same) viewModelScope.launch { loadWallpaper() }
        if (redraw) reload()
    }

    fun useWallpaper(picture: Bitmap) {
        viewModelScope.launch {
            val name = "${UUID.randomUUID()}.jpg"
            val saved = withContext(Dispatchers.IO) { runCatching { File(pictures, name).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) } }.isSuccess }
            if (!saved) message = "That picture couldn't be saved."
            else {
                val old = look.picture
                change(look.copy(backdrop = Backdrop.Picture, picture = name))
                if (old != null) withContext(Dispatchers.IO) { File(pictures, old).delete() }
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
    fun baseOf(key: String): IconStyle = ((if (isApp(key)) styles[EVERY_APP] else null) ?: IconStyle()).let { every -> paintOf(key)?.let(every::with) ?: every }

    /** Whether its gradient goes on from one hexagon to the next. */
    private fun flows(key: String) = look.flow && key !in styles && (paintOf(key) != null || glyphOf(key, styleOf(key)) != null && styleOf(key).fill == null)

    /** Everything that the icons of apps, and those of WorkspaceHub itself, depend on. */
    val appPaint get() = Triple(blendOf(Area.Apps), look.appsOnly, look.flow)
    val symbolPaint get() = listOf(blendOf(Area.Symbols), look.symbolLook, theme, scheme.secondaryContainer, look.draw, look.line, look.flow)
    private var painted: Any? = null

    /** Draws app icons again once their color has settled. */
    suspend fun repaintApps() {
        if (painted == appPaint) return
        delay(350)
        reload()
    }

    fun styleOf(key: String) = styles[key] ?: baseOf(key)

    private fun keepStyle(key: String, style: IconStyle) {
        if (style == baseOf(key)) styles.remove(key) else styles[key] = style
        prefs.edit().run { if (style == baseOf(key)) remove("icon.$key") else putString("icon.$key", style.toString()) }.apply()
    }

    /** The drawing of WorkspaceHub's own that stands for this icon, if any. */
    private fun glyphOf(key: String, style: IconStyle): Glyph? = when {
        key.startsWith("glyph:") -> Glyphs.find(key.removePrefix("glyph:").substringBefore('#'))
        style.symbol == null -> if (look.symbols) Symbol.of(key)?.let { Glyphs.find(it.glyph) } else null
        style.symbol == IconStyle.ORIGINAL -> null
        else -> Symbol.glyph(style.symbol)
    }

    private fun dress(key: String, style: IconStyle, original: () -> Logo?): Logo? = glyphOf(key, style)?.let { glyph ->
        val (ground, ink) = symbolColors(glyph, look.symbolLook, scheme, theme, blendOf(Area.Symbols))
        Logo.ofSymbol(drawGlyph(glyph, iconSize, look.draw, look.line), ground, ink)
    } ?: original()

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
        else if (!key.startsWith("file:")) dress(key, style) { installed.logo(key) } else BitmapFactory.decodeFile(File(pictures, key.removePrefix("file:")).path)?.let(Logo::ofPicture)
    }

    /** Changes an icon everywhere it is shown. */
    fun setStyle(key: String, style: IconStyle) {
        keepStyle(key, style)
        if (key == EVERY_APP) return reload()
        viewModelScope.launch {
            val icon = logo(key, style)?.let { withContext(Dispatchers.Default) { it.at(style, iconSize, flows(key)).also { icon -> icon.shade } } } ?: return@launch
            if (key in icons) icons[key] = icon
            apps = apps?.map { if (it.key == key) it.copy(icon = icon) else it }
        }
    }

    /** Gives other apps the same background and zoom. Which drawing each shows stays its own. */
    fun copyStyle(style: IconStyle, to: Set<String>) = to.forEach { setStyle(it, style.copy(symbol = styleOf(it).symbol)) }

    /** The way a swipe just turned the page: 1 when the next one comes from the right, -1 from the left. */
    var turn by mutableStateOf<Int?>(null)
        private set

    /** Turns from the home tab to all apps, or back. */
    fun swipe(to: Panel, way: Int) {
        visit(to)
        turn = way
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

    init {
        installed.registerCallback(changes)
        dropUnusedPictures()
        viewModelScope.launch { loadWallpaper() }
        reload()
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
        for (tile in tiles.slots + workspaces.mapNotNull { it.tile } + grids.values.flatMap { grid -> grid.tiles.map { it.second } }) {
            tile?.iconKey?.let(::add)
            (tile as? Tile.Link)?.badgeKey?.let(::add)
        }
        for (grid in grids.values) for ((_, widget) in grid.widgets) widget.data["picture"]?.let { add("file:$it") }
        for ((name, project) in projects.projects) iconKeyOf(project.logo, PROJECT_LINK + name)?.let(::add)
    }

    private fun dropUnusedPictures() {
        val used = iconKeys().map { it.removePrefix("file:") }.toSet() + setOfNotNull(look.picture)
        for (key in styles.keys.toList()) if (key.startsWith("file:") && key.removePrefix("file:") !in used) keepStyle(key, IconStyle())
        for (key in styles.keys.toList()) if (key.startsWith("glyph:") && key !in used) keepStyle(key, IconStyle())
        viewModelScope.launch(Dispatchers.IO) { pictures.listFiles()?.forEach { if (it.name !in used) it.delete() } }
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
        for (key in iconKeys()) {
            val file = if (key.startsWith("file:")) key.removePrefix("file:") else null
            if (key in icons && (!refresh || file != null)) continue
            val icon = withContext(Dispatchers.IO) {
                if (key.startsWith("chat:")) installed.iconOf(ChatApp.named(key.removePrefix("chat:"))?.packages.orEmpty().toList())
                else if (file in photos) BitmapFactory.decodeFile(File(pictures, file!!).path)?.let { HexIcon(it, mainColor(it)) }
                else logo(key)?.at(styleOf(key), iconSize, flows(key))
            }
            if (icon != null) icons[key] = icon else icons.remove(key)
        }
    }

    /** Saves a picture for good and returns its file name. [icon] is what it looks like on a hexagon. */
    private suspend fun keep(picture: Bitmap, icon: HexIcon): String {
        val name = "${UUID.randomUUID()}.png"
        withContext(Dispatchers.IO) { File(pictures, name).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        icons["file:$name"] = icon
        return name
    }

    private suspend fun keep(picked: Picked): String {
        val (picture, icon) = withContext(Dispatchers.Default) { Logo.tidy(picked.bitmap).let { it to Logo.ofPicture(it).at(picked.style, iconSize) } }
        return keep(picture, icon).also { keepStyle("file:$it", picked.style) }
    }

    private fun saveHome(home: HomeTiles) {
        tiles = home
        prefs.edit().putString("tiles", home.toJson()).apply()
        viewModelScope.launch { loadIcons(refresh = false) }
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
                Workspace(json.getString("workspace"), tile, json.optString("id").ifEmpty { tile!!.workspaceId }, json.optString("glyph").ifEmpty { null })
            }
        }.getOrDefault(emptyList())
        if (saved.any { it.id == APPS_GRID } || prefs.getBoolean("appsMoved", false)) return saved
        prefs.edit().putBoolean("appsMoved", true).apply()
        if (Field.fromJson(prefs.getString("field.$APPS_GRID", null)).items.isEmpty()) return saved
        return (listOf(Workspace("Apps", null, APPS_GRID)) + saved).also { all ->
            prefs.edit().putString("workspaces", JSONArray(all.map { it.toJson() }).toString()).apply()
        }
    }

    fun workspaceOf(tile: Tile) = workspaces.find { it.tile?.workspaceId == tile.workspaceId }

    /** Names and sizes a workspace, making it first if [id] is null, and goes there. */
    fun nameWorkspace(id: String?, name: String, side: Int = grid(id.orEmpty()).side, icon: String? = workspaces.find { it.id == id }?.icon) {
        val to = id ?: "own:${UUID.randomUUID()}"
        val old = workspaces.find { it.id == id }
        saveWorkspaces(if (id == null) workspaces + Workspace(name, null, to, icon) else workspaces.map { if (it.id == id) it.copy(name = name, icon = icon) else it })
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
        if (workspaceOf(tile) == null) saveWorkspaces(workspaces + Workspace(name, tile))
        show(Panel.Grid(tile.workspaceId))
    }

    /** How many hexagons lead to a workspace. */
    fun buttonsTo(workspace: Workspace) = Place.linkTo(workspace.id).let { link -> tiles.slots.count { (it as? Tile.Link)?.url == link } + grids.values.sumOf { grid -> grid.tiles.count { (it.second as? Tile.Link)?.url == link } } }

    fun deleteWorkspace(workspace: Workspace) {
        trail = trail - Panel.Grid(workspace.id)
        if (panel == Panel.Grid(workspace.id)) show(Panel.Home)
        val link = Place.linkTo(workspace.id)
        if (buttonsTo(workspace) > 0) {
            saveHome(HomeTiles(tiles.slots.map { tile -> tile.takeIf { (it as? Tile.Link)?.url != link } }))
            for ((id, grid) in grids.toMap()) grid.tiles.filter { (it.second as? Tile.Link)?.url == link }.let { gone -> if (gone.isNotEmpty()) saveGrid(id, gone.fold(grid) { all, (cell, _) -> all.remove(cell) }) }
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

    private fun tabOf(spot: Spot) = if (spot is Spot.Grid) Panel.Grid(spot.id) else Panel.Home

    /** Shows a tab with nothing in progress. */
    fun show(to: Panel) {
        choosing = null
        placing = null
        painting = false
        turn = null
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
        Panel.Troubles, Panel.Theme, Panel.Font -> show(Panel.Settings)
        is Panel.NameWorkspace -> show(from.id?.let { Panel.Grid(it) } ?: Panel.Home)
        else -> { val before = trail.lastOrNull() ?: Panel.Home; trail = trail.dropLast(1); show(before) }
    }

    /** A hexagon was tapped while [choosing]. */
    fun choose(spot: Spot) {
        val from = choosing?.moving
        choosing = null
        when {
            from is Spot.Home && spot is Spot.Home -> saveHome(tiles.swap(from.slot, spot.slot))
            from is Spot.Grid && spot is Spot.Grid && from.id == spot.id -> change(spot.id, grid(spot.id).swap(from.cell, spot.cell))
        }
    }

    fun put(spot: Spot, tile: Tile) {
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
    fun putWidget(spot: Spot.Grid, widget: FieldItem.Widget, isNew: Boolean, photo: Bitmap?) {
        viewModelScope.launch {
            val ready = if (photo == null) widget else {
                val soft = if (photo.config == Bitmap.Config.ARGB_8888) photo else photo.copy(Bitmap.Config.ARGB_8888, false)
                widget.copy(data = widget.data + ("picture" to keep(soft, HexIcon(soft, mainColor(soft)))))
            }
            show(tabOf(spot))
            if (isNew) placing = Placing(spot.id, ready, grid(spot.id).gapFor(ready.shape, spot.cell) ?: setOf(spot.cell), null)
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
        val before = grid(from.grid)
        val to = (if (from.from != null) before.remove(from.from) else before).placeWidget(from.cells, from.widget)
        if (to == null) message = if (joined(from.cells)) "There's an app inside that shape." else "The hexagons need to touch each other."
        else {
            placing = null
            change(from.grid, to)
        }
    }

    /** Saves what a widget holds, without leaving it. */
    fun updateWidget(spot: Spot.Grid, widget: FieldItem.Widget) = saveGrid(spot.id, grid(spot.id).updateWidget(spot.cell, widget))

    fun setProject(repo: Repo, project: Project, picture: Picked?) {
        viewModelScope.launch {
            val logo = picture?.let { keep(it) }
            val to = if (logo != null) project.copy(logo = logo) else project
            projects.set(repo.name, to)
            // Hexagons that already show this project change with it.
            val fresh = repo.tile(to)
            renew { if (it is Tile.Link && it.url == fresh.url) fresh else it }
            loadIcons(refresh = false)
        }
    }

    /** Changes tiles wherever they are. */
    private fun renew(change: (Tile) -> Tile) {
        if (tiles.slots.any { it != null && it != change(it) }) saveHome(HomeTiles(tiles.slots.map { it?.let(change) }))
        for ((id, grid) in grids.toMap()) if (grid.tiles.any { it.second != change(it.second) })
            saveGrid(id, grid.copy(items = grid.items.mapValues { (_, item) -> if (item is FieldItem.Holds) FieldItem.Holds(change(item.tile)) else item }))
        if (workspaces.any { it.tile != null && it.tile != change(it.tile) }) saveWorkspaces(workspaces.map { it.copy(tile = it.tile?.let(change)) })
    }

    /** The apps on this phone, by package. */
    val installedPackages get() = apps.orEmpty().map { it.key.substringBefore('/') }.toSet()

    fun remove(spot: Spot) = when (spot) {
        is Spot.Home -> saveHome(tiles.put(spot.slot, null))
        is Spot.Grid -> change(spot.id, grid(spot.id).remove(spot.cell))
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
        if (look.autoWorkspace && tile is Tile.App && workspaceOf(tile) == null) saveWorkspaces(workspaces + Workspace(tileName(tile, apps).ifEmpty { "Workspace" }, tile))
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

    override fun onCleared() = installed.unregisterCallback(changes)
}
