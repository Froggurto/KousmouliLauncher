package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A hexagon with the corners chosen in Settings. It is another object whenever those change, so that what is cut out with it changes too. */
val HexShape: Shape get() = Feel.now.corner.let { corner -> lastShape.takeIf { it.first == corner } ?: (corner to hexShape()).also { lastShape = it } }.second

private var lastShape: Pair<Float, Shape> = -1f to hexShape()

private fun hexShape() = GenericShape { size, _ ->
    HexPlate.outline.forEachIndexed { i, p ->
        val x = size.width / 2 * (1 + p.x)
        val y = size.height / 2 * (1 + p.y)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Cut out as a hexagon. */
fun Modifier.clipHex() = clip(HexShape)

/** Every installed app with a search box. [onLink] adds rows for a website or a Claude artifact, and [onWidget] one for widgets. */
@Composable
fun AppList(title: String, apps: List<AppEntry>?, onPick: (AppEntry) -> Unit, onLink: ((Tile.Link, Picked?) -> Unit)?, onWidget: ((WidgetKind) -> Unit)? = null, onPhoneWidget: (PhoneWidget) -> Unit = {},
    installed: Set<String> = emptySet(), projects: List<Tile.Link> = emptyList(), icons: Map<String, HexIcon> = emptyMap(), workspaces: List<Workspace> = emptyList(), onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var linking by remember { mutableStateOf<Boolean?>(null) } // True for an artifact, false for a website.
    val results = remember(apps, query) { searchApps(apps.orEmpty(), query) }
    val list = rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }

    var widgets by remember { mutableStateOf(false) }
    if (widgets && onWidget != null) return WidgetList(onWidget, onPhoneWidget) { widgets = false }
    var person by remember { mutableStateOf(false) }
    if (person && onLink != null) return ContactForm(null, null, installed, onLink) { person = false }
    var project by remember { mutableStateOf(false) }
    if (project && onLink != null) return ProjectList(projects, icons, { onLink(it, null) }) { project = false }
    var place by remember { mutableStateOf(false) }
    if (place && onLink != null) return PlaceList(workspaces, { onLink(it, null) }) { place = false }
    val artifact = linking
    if (artifact != null && onLink != null) {
        LinkForm(artifact, old = null, oldIcon = null, onSave = onLink, onBack = { linking = null })
        return
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow(title, "Back to home", onClose)
        TextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("Search apps") },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            trailingIcon = {
                if (query.isNotEmpty()) SignButton({ query = "" }) { Icon(painterResource(R.drawable.ic_close), "Clear search") }
            },
            singleLine = true, shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (query.isNotBlank()) results.firstOrNull()?.let(onPick) }),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        )
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (onWidget != null && query.isBlank()) item(key = "widget") {
                AddRow("Widget", SLATE) { widgets = true }
            }
            if (onLink != null && query.isBlank()) {
                item(key = "place") { ListRow("Workspace or page", { place = true }) { GlyphBadge("hexagons") } }
                item(key = "contact") { AddRow("Contact", ChatApp.WhatsApp.color) { person = true } }
                if (projects.isNotEmpty()) item(key = "project") { AddRow("Project", 0xFF8B5CF0.toInt()) { project = true } }
            }
            if (onLink != null && query.isBlank()) items(listOf("Website" to false, "Claude artifact" to true)) { (label, artifact) ->
                AddRow(label, if (artifact) CLAY else WebsiteBlue) { linking = artifact }
            }
            items(results, key = { it.key }) { app ->
                ListRow(app.label, { onPick(app) }, Modifier.animateItem()) {
                    val icon = app.icon
                    if (icon != null) Image(remember(icon) { icon.bitmap.asImageBitmap() }, null, Modifier.fillMaxSize())
                    else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest))
                }
            }
            if (results.isEmpty()) item(key = "none") {
                Text(
                    when {
                        apps == null -> "Reading your apps…"
                        query.isBlank() -> "No apps found on this phone."
                        else -> "No app matches “${query.trim()}”."
                    },
                    Modifier.padding(24.dp), MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AddRow(label: String, color: Int, onClick: () -> Unit) = ListRow(label, onClick) {
    Box(Modifier.fillMaxSize().background(Color(color)), Alignment.Center) { Icon(painterResource(R.drawable.ic_add), null, tint = Color.White) }
}

/** Your GitHub projects, to put one on a hexagon. */
@Composable
private fun ProjectList(projects: List<Tile.Link>, icons: Map<String, HexIcon>, onPick: (Tile.Link) -> Unit, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TitleRow("Add a project", "Back", onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(projects, key = { it.url }) { tile -> ListRow(tile.name, { onPick(tile) }) { HexBadge(tile.iconKey?.let(icons::get), tile.name, tile.color, 44) } }
        }
    }
}

@Composable
fun TitleRow(title: String, backLabel: String, onBack: () -> Unit) =
    Row(Modifier.height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SignButton(onBack) { Icon(painterResource(R.drawable.ic_back), backLabel) }
        Text(title, Modifier.weight(1f).padding(start = 6.dp, end = 12.dp).shrinkToFit(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
    }

@Composable
fun ListRow(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: @Composable () -> Unit) = Row(
    modifier.clickable(role = Role.Button, onClick = onClick).fillMaxWidth().padding(horizontal = 24.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(44.dp).clip(HexShape)) { icon() }
    Text(label, Modifier.padding(start = 18.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
}
