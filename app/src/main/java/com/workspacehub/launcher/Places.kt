package com.workspacehub.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** How a button names the page of the launcher it goes to. Followed by [Place.id]. */
const val PLACE_LINK = "workspacehub:go/"

/** A page of the launcher that a hexagon can lead to. */
data class Place(val id: String, val title: String, val glyph: String) {
    /** The button for it, as it starts out. */
    val tile get() = Tile.Link(title, PLACE_LINK + id, SLATE, if (glyph.startsWith("app:")) glyph else "@$glyph")

    companion object {
        val pages = listOf(Place("home", "Home", "home"), Place("apps", "All apps", "layout-grid"), Place("projects", "Projects", "stack-2"), Place("settings", "Settings", "settings"))
        fun of(workspace: Workspace) = Place("grid/${workspace.id}", workspace.name, workspace.icon?.removePrefix("@") ?: "hexagons")
        fun linkTo(workspace: String) = PLACE_LINK + "grid/" + workspace
    }
}

/** The page a [Tile.Link.place] stands for. */
fun panelOf(place: String): Panel? = when (place) {
    "home" -> Panel.Home
    "apps" -> Panel.AllApps
    "projects" -> Panel.Projects
    "settings" -> Panel.Settings
    else -> if (place.startsWith("grid/")) Panel.Grid(place.removePrefix("grid/")) else null
}

/** Chooses which page a new button goes to. */
@Composable
fun PlaceList(workspaces: List<Workspace>, onPick: (Tile.Link) -> Unit, onBack: () -> Unit) {
    var chosen by remember { mutableStateOf<Tile.Link?>(null) }
    chosen?.let { return PlaceForm(it, isNew = true, onPick) { chosen = null } }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow("Where should it go?", "Back", onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            if (workspaces.isEmpty()) item { Text("Workspaces you make show up here too.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
            items(workspaces.map(Place::of) + Place.pages, key = { it.id }) { place ->
                ListRow(place.title, { chosen = place.tile }) { GlyphBadge(place.glyph.takeIf { Glyphs.find(it) != null } ?: "hexagons") }
            }
        }
    }
}

/** Fills its space with the theme and a drawing on it. */
@Composable
fun GlyphBadge(name: String) {
    val glyph = Glyphs.find(name) ?: return
    val (ground, ink) = LocalSkin.current.run { symbolColors(glyph, symbolLook, MaterialTheme.colorScheme, theme, symbols) }
    BoxWithConstraints(Modifier.fillMaxSize().background(ground.brush), Alignment.Center) { GlyphIcon(glyph, maxWidth * .56f, ink) }
}

/** Names a button that goes to a page, and chooses its icon. */
@Composable
fun PlaceForm(old: Tile.Link, isNew: Boolean, onSave: (Tile.Link) -> Unit, onBack: () -> Unit) {
    var name by remember { mutableStateOf(old.name) }
    var icon by remember { mutableStateOf(old.icon) }
    var picking by remember { mutableStateOf(false) }
    FormPage(if (isNew) "Add a button" else "Edit button", onBack) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp).clipHex()) { GlyphBadge(icon.orEmpty().takeIf { Glyphs.find(it) != null } ?: "hexagons") }
            WordButton({ picking = true }, Modifier.padding(start = 12.dp)) { Text("Choose an icon") }
        }
        OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        Text("Hold the button afterwards for its color, gradient and zoom.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        MainButton({ onSave(old.copy(name = name.trim(), icon = icon)) }, enabled = name.isNotBlank()) { Text(if (isNew) "Add" else "Save") }
    }
    if (picking) GlyphPicker(icon, { picking = false }) { icon = it.key; picking = false }
}
