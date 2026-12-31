package com.workspacehub.launcher

import android.app.Application
import android.content.Context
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
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    /** Naming a workspace: a new one if [id] is null. */
    data class NameWorkspace(val id: String?) : Panel
    data class Repository(val repo: Repo, val from: Panel = Projects) : Panel
    /** The full app list, for opening apps. */
    data object AllApps : Panel
    /** The app list, for filling one hexagon. */
    data class Add(val spot: Spot) : Panel
    /** Changing a website or artifact that is already placed. */
    data class EditLink(val spot: Spot, val link: Tile.Link) : Panel
    /** Setting up a new widget, or changing one that is placed. */
    data class EditWidget(val spot: Spot.Grid, val widget: FieldItem.Widget, val isNew: Boolean) : Panel
    /** Using a search bar or to-do list. */
    data class UseWidget(val spot: Spot.Grid) : Panel
}

/** What the Apps tab's grid was called before 0.5 turned it into an ordinary workspace. */
const val APPS_GRID = "apps"

/** A named grid of its own. One with a [tile] waits behind that app whenever it opens. */
data class Workspace(val name: String, val tile: Tile?, val id: String = tile!!.workspaceId)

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
    val tone get() = when (look.backdrop) {
        Backdrop.Black -> phoneTone.takeIf { look.tint }
        Backdrop.Phone -> phoneTone ?: Tone(0f, 0f, 0f)
        Backdrop.Picture -> pictureTone
    }
    /** Whether the background is bright enough for dark writing. */
    val light get() = look.backdrop != Backdrop.Black && tone?.isLight(look.dim) == true

    fun change(to: Look) {
        val same = to.backdrop == look.backdrop && to.picture == look.picture
        look = to
        to.save(prefs)
        if (!same) viewModelScope.launch { loadWallpaper() }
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

    var sort by mutableStateOf(AppSort.entries.find { it.name == prefs.getString("sort", null) } ?: AppSort.Name)
        private set
    /** Genres you chose yourself, by app key. */
    private val genres = mutableStateMapOf<String, Genre>().also { all ->
        for ((key, name) in prefs.all) if (key.startsWith("genre.")) Genre.entries.find { it.name == name }?.let { all[key.removePrefix("genre.")] = it }
    }
    var panel by mutableStateOf<Panel>(Panel.Home)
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
        for (project in projects.projects.values) project.logo?.let { add("file:$it") }
    }

    private fun dropUnusedPictures() {
        val used = iconKeys().map { it.removePrefix("file:") }.toSet() + setOfNotNull(look.picture)
        viewModelScope.launch(Dispatchers.IO) { pictures.listFiles()?.forEach { if (it.name !in used) it.delete() } }
    }

    private fun reload() {
        loading?.cancel()
        loading = viewModelScope.launch {
            loadIcons(refresh = true)
            withContext(Dispatchers.IO) {
                installed.load { list ->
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
        for (key in iconKeys()) {
            val file = if (key.startsWith("file:")) key.removePrefix("file:") else null
            if (key in icons && (!refresh || file != null)) continue
            val icon = withContext(Dispatchers.IO) {
                if (key.startsWith("chat:")) installed.iconOf(ChatApp.named(key.removePrefix("chat:"))?.packages.orEmpty().toList())
                else if (file == null) installed.largeIcon(key)
                else BitmapFactory.decodeFile(File(pictures, file).path)?.let { HexIcon(it, mainColor(it)) }
            }
            if (icon != null) icons[key] = icon else icons.remove(key)
        }
    }

    /** Saves a picture for good and returns its file name. */
    private suspend fun keep(icon: HexIcon): String {
        val name = "${UUID.randomUUID()}.png"
        withContext(Dispatchers.IO) { File(pictures, name).outputStream().use { icon.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        icons["file:$name"] = icon
        return name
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
        prefs.edit().putString("workspaces", JSONArray(to.map { (it.tile?.toJson() ?: JSONObject()).put("workspace", it.name).put("id", it.id) }).toString()).apply()
        viewModelScope.launch { loadIcons(refresh = false) }
    }

    /** The saved workspaces. The old Apps tab joins them once, if anything was on it. */
    private fun readWorkspaces(text: String?): List<Workspace> {
        val saved = runCatching {
            val list = JSONArray(text!!)
            List(list.length()) { i ->
                val json = list.getJSONObject(i)
                val tile = if (json.has("app") || json.has("url")) Tile.fromJson(json) else null
                Workspace(json.getString("workspace"), tile, json.optString("id").ifEmpty { tile!!.workspaceId })
            }
        }.getOrDefault(emptyList())
        if (saved.any { it.id == APPS_GRID } || prefs.getBoolean("appsMoved", false)) return saved
        prefs.edit().putBoolean("appsMoved", true).apply()
        if (Field.fromJson(prefs.getString("field.$APPS_GRID", null)).items.isEmpty()) return saved
        return (listOf(Workspace("Apps", null, APPS_GRID)) + saved).also { all ->
            prefs.edit().putString("workspaces", JSONArray(all.map { (it.tile?.toJson() ?: JSONObject()).put("workspace", it.name).put("id", it.id) }).toString()).apply()
        }
    }

    fun workspaceOf(tile: Tile) = workspaces.find { it.tile?.workspaceId == tile.workspaceId }

    /** Names a workspace, making it first if [id] is null, and goes there. */
    fun nameWorkspace(id: String?, name: String) {
        val to = id ?: "own:${UUID.randomUUID()}"
        saveWorkspaces(if (id == null) workspaces + Workspace(name, null, to) else workspaces.map { if (it.id == id) it.copy(name = name) else it })
        show(Panel.Grid(to))
    }

    /** Gives an app its own workspace and goes there. */
    fun addWorkspace(name: String, tile: Tile) {
        if (workspaceOf(tile) == null) saveWorkspaces(workspaces + Workspace(name, tile))
        show(Panel.Grid(tile.workspaceId))
    }

    fun deleteWorkspace(workspace: Workspace) {
        if (panel == Panel.Grid(workspace.id)) show(Panel.Home)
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
        panel = to
    }

    /** Leaves the app list or a form for the tab it was opened from. */
    fun leave() = when (val from = panel) {
        is Panel.Add -> show(tabOf(from.spot))
        is Panel.EditLink -> show(tabOf(from.spot))
        is Panel.EditWidget -> show(tabOf(from.spot))
        is Panel.UseWidget -> show(tabOf(from.spot))
        is Panel.Repository -> show(from.from)
        is Panel.NameWorkspace -> show(from.id?.let { Panel.Grid(it) } ?: Panel.Home)
        else -> show(Panel.Home)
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
    fun putLink(spot: Spot, link: Tile.Link, picture: Bitmap?) {
        if (picture == null) return put(spot, link)
        viewModelScope.launch {
            val icon = withContext(Dispatchers.Default) { linkIcon(picture, Color(link.color), iconSize) }
            put(spot, link.copy(icon = keep(icon)))
        }
    }

    /** Takes a widget's settings from its form. A new one goes on to choose its hexagons. */
    fun putWidget(spot: Spot.Grid, widget: FieldItem.Widget, isNew: Boolean, photo: Bitmap?) {
        viewModelScope.launch {
            val ready = if (photo == null) widget else {
                val soft = if (photo.config == Bitmap.Config.ARGB_8888) photo else photo.copy(Bitmap.Config.ARGB_8888, false)
                widget.copy(data = widget.data + ("picture" to keep(HexIcon(soft, mainColor(soft)))))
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

    fun setProject(repo: Repo, project: Project, picture: Bitmap?) {
        viewModelScope.launch {
            val logo = picture?.let { keep(withContext(Dispatchers.Default) { linkIcon(it, Color(project.color), iconSize) }) }
            val to = if (logo != null) project.copy(logo = logo) else project
            projects.set(repo.name, to)
            // Hexagons that already show this project change with it.
            val fresh = repo.tile(to)
            fun renew(tile: Tile?) = if (tile is Tile.Link && tile.url == fresh.url) fresh else tile
            if (tiles.slots.any { it != renew(it) }) saveHome(HomeTiles(tiles.slots.map(::renew)))
            for ((id, grid) in grids.toMap()) if (grid.tiles.any { it.second != renew(it.second) })
                saveGrid(id, grid.copy(items = grid.items.mapValues { (_, item) -> if (item is FieldItem.Holds) FieldItem.Holds(renew(item.tile)!!) else item }))
            if (workspaces.any { it.tile != renew(it.tile) }) saveWorkspaces(workspaces.map { it.copy(tile = renew(it.tile)) })
            loadIcons(refresh = false)
        }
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
        saveGrid(id, last)
    }

    /** Opens something with [start], first bringing its workspace up behind it if it has one. */
    fun open(tile: Tile, start: () -> Boolean): Boolean {
        val before = panel
        val workspace = workspaceOf(tile)
        if (workspace != null) show(Panel.Grid(workspace.id)) else if (before == Panel.AllApps) show(Panel.Home)
        return start().also { if (!it) panel = before }
    }

    fun openApp(key: String): Boolean = installed.open(key)
    fun openInfo(key: String): Boolean = installed.openInfo(key)

    override fun onCleared() = installed.unregisterCallback(changes)
}
