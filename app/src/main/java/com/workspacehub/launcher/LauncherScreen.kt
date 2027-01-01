package com.workspacehub.launcher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A call waiting for your yes. [run] makes it. */
private class Calling(val name: String, val address: String, val run: () -> Unit)

@Composable
fun LauncherScreen(
    model: LauncherViewModel,
    isDefaultHome: Boolean,
    onOpen: (Tile) -> Unit,
    onInfo: (String) -> Unit,
    onSetHome: (Boolean) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var menuFor by remember { mutableStateOf<Spot?>(null) }
    var appMenu by remember { mutableStateOf<AppEntry?>(null) }
    var genreFor by remember { mutableStateOf<AppEntry?>(null) }
    var projectMenu by remember { mutableStateOf<Repo?>(null) }
    var deleting by remember { mutableStateOf<Workspace?>(null) }
    val panel = model.panel
    fun go(to: Panel) {
        model.visit(to)
        scope.launch { drawer.glide(DrawerValue.Closed) }
    }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun start(intent: Intent, failed: String) {
        runCatching { context.startActivity(intent) }.onSuccess { model.left() }.onFailure { say(failed) }
    }
    fun openLink(link: String) = start(
        Intent(Intent.ACTION_VIEW, Uri.parse(link)),
        if (link.startsWith("claude:")) "The Claude app didn't open. Is it installed?" else "Nothing on this phone can open that link.",
    )
    val askCalendar = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        CalendarAccess.version++
        if (!allowed) say("To show events, allow Calendar for WorkspaceHub in the phone's settings.")
    }
    var calling by remember { mutableStateOf<Calling?>(null) }
    var allowed by remember { mutableStateOf<Calling?>(null) }
    val askCall = rememberLauncherForActivityResult(RequestPermission()) { yes ->
        if (!yes) say("Allow phone calls for WorkspaceHub to skip the dialer.")
        // Without permission this opens the dialer.
        allowed?.run?.invoke()
        allowed = null
    }
    /** Opens what a hexagon holds. A call is confirmed first. */
    fun open(tile: Tile) {
        if (tile is Tile.Link && tile.chat == ChatApp.Call) calling = Calling(tile.name, tile.url) { onOpen(tile) } else onOpen(tile)
    }
    LaunchedEffect(model.message) {
        model.message?.let { say(it) }
        model.message = null
    }

    fun use(spot: Spot.Grid, across: Float) {
        val widget = model.widgetAt(spot) ?: return
        when (widget.kind) {
            WidgetKind.Search, WidgetKind.Todo -> model.panel = Panel.UseWidget(spot)
            WidgetKind.Clock, WidgetKind.Analog -> start(Intent(AlarmClock.ACTION_SHOW_ALARMS), "No clock app was found.")
            WidgetKind.Date, WidgetKind.Month -> start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR), "No calendar app was found.")
            WidgetKind.Events ->
                if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) askCalendar.launch(Manifest.permission.READ_CALENDAR)
                else start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR), "No calendar app was found.")
            WidgetKind.Battery -> start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY), "Battery settings couldn't be opened.")
            WidgetKind.Storage -> start(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), "Storage settings couldn't be opened.")
            WidgetKind.Contact -> {
                // Before 0.6 this widget only knew a number to call.
                val app = ChatApp.named(widget.data["via"]) ?: ChatApp.Call
                val address = app.address(widget.data["to"] ?: widget.data["number"].orEmpty(), context::withCountryCode)
                fun reach() { if (address == null || !openChat(context, app, address)) say("${app.title} couldn't be opened.") }
                if (app == ChatApp.Call && address != null) calling = Calling(widget.data["name"].orEmpty(), address, ::reach) else reach()
            }
            WidgetKind.Torch -> if (!Torch.toggle(context)) say("The flashlight isn't available right now.")
            WidgetKind.Music -> pressMediaKey(
                context, if (across < 1 / 3f) KeyEvent.KEYCODE_MEDIA_PREVIOUS else if (across > 2 / 3f) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            )
            WidgetKind.Note, WidgetKind.Countdown, WidgetKind.Weather, WidgetKind.Photo -> model.panel = Panel.EditWidget(spot, widget, false)
        }
    }

    // As the home screen there is nowhere to go back to, so Back only closes what is open.
    BackHandler(panel != Panel.Home || model.choosing != null || isDefaultHome) {
        if (model.choosing != null || model.painting || model.placing != null) model.show(panel) else model.leave()
    }
    val look = model.look
    val pages = LocalSkin.current.pages
    val backdrop = look.backdrop != Backdrop.Black

    ModalNavigationDrawer(
        drawerState = drawer,
        // Only the menu button opens it, so it never steals a drag meant for the hexagons.
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            BackHandler(drawer.isOpen) { scope.launch { drawer.glide(DrawerValue.Closed) } }
            SideMenu(panel, model, ::go) { deleting = it }
        },
    ) {
        Surface(
            Modifier.fillMaxSize(), color = if (look.backdrop == Backdrop.Phone) Color.Transparent else MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Box {
            Crossfade(model.wallpaper.takeIf { look.backdrop == Backdrop.Picture }, animationSpec = tween(700), label = "wallpaper") { picture ->
                if (picture != null) Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (backdrop) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = look.dim)))
            AnimatedContent(panel, Modifier.fillMaxSize(), { turning(initialState, targetState, model.turn, model.instant) }, label = "page") { panel ->
            // Pages of text keep a plain background, so only the hexagon screens show the picture.
            val open = panel.isOpen
            Over(pages.takeIf { !open }) { Box(if (open) Modifier.fillMaxSize() else Modifier.fillMaxSize().background((pages ?: Blend(MaterialTheme.colorScheme.background)).brush)) { when (panel) {
                Panel.Home, is Panel.Grid, Panel.Projects, Panel.Settings -> {
                    val grid = panel as? Panel.Grid
                    // The hexagons fill the whole screen. Pages of text start below the menu button.
                    val rest = Modifier.fillMaxSize().then(if (open) Modifier else Modifier.statusBarsPadding().padding(top = TOP_CONTROLS).navigationBarsPadding())
                    if (grid != null) {
                        HexField(
                            field = model.grid(grid.id), view = model.view(grid.id), apps = model.apps, icons = model.icons, choosing = model.choosing,
                            placing = model.placing?.takeIf { it.grid == grid.id }, painting = model.painting, backdrop = backdrop, canUndo = model.canUndo(grid.id),
                            onOpen = ::open, onChoose = { model.choose(Spot.Grid(grid.id, it)) }, onCancel = { model.choosing = null; model.placing = null },
                            onMenu = { menuFor = Spot.Grid(grid.id, it) }, onAdd = { model.panel = Panel.Add(Spot.Grid(grid.id, it)) },
                            onSelect = model::select, onPlace = model::place, onWidget = { cell, across -> use(Spot.Grid(grid.id, cell), across) },
                            onStroke = { model.stroke(grid.id, it) }, onStrokeEnd = { model.endStroke(grid.id, it) },
                            onUndo = { model.undo(grid.id) }, onDonePainting = { model.painting = false }, modifier = rest,
                        )
                    } else if (panel == Panel.Home) HexHome(
                        tiles = model.tiles, apps = model.apps, icons = model.icons, choosing = model.choosing,
                        slots = if (look.twoRings) ALL_SLOTS else HOME_SLOTS, backdrop = backdrop,
                        onOpen = ::open, onAdd = { model.panel = Panel.Add(Spot.Home(it)) }, onChoose = { model.choose(Spot.Home(it)) },
                        onCancel = { model.choosing = null }, onMenu = { menuFor = Spot.Home(it) }, onSwipe = { model.swipe(Panel.AllApps, it) }, modifier = rest,
                    ) else if (panel == Panel.Settings) Box(rest) { SettingsPanel(isDefaultHome, look, onSetHome, model::change, model::useWallpaper, { model.show(Panel.EditIcon(EVERY_APP, "every app", Panel.Settings)) }, { model.show(Panel.Theme) }, { model.show(Panel.Font) }, { model.show(Panel.Troubles) }) }
                    else Box(rest.imePadding()) { ProjectsPanel(model.projects, model.icons, { model.panel = Panel.Repository(it) }, { projectMenu = it }, ::openLink) }
                }
                is Panel.NameWorkspace -> WorkspacePage(model.workspaces.find { it.id == panel.id }, model.grid(panel.id.orEmpty()), { name, side, icon -> model.nameWorkspace(panel.id, name, side, icon) }, model::leave)
                is Panel.EditIcon -> IconPage(
                    panel.name, { model.logo(panel.key, it) }, model.styleOf(panel.key), model.baseOf(panel.key), hasSymbols = panel.key != EVERY_APP && !panel.key.startsWith("file:") && !panel.key.startsWith("glyph:"),
                    others = if (panel.key == EVERY_APP) emptyList() else model.apps.orEmpty().filter { it.key != panel.key }, onCopy = model::copyStyle,
                    onSave = { model.setStyle(panel.key, it); model.leave() }, onBack = model::leave,
                )
                Panel.Theme -> ThemePage(look, model.autoTheme, model.themeColors, model.apps.orEmpty(), model::change, model::leave)
                Panel.Font -> FontPage(look, model::change, model::leave)
                Panel.Troubles -> CrashLogPage(model.log, model::leave)
                Panel.AllApps -> AllApps(
                    model.apps, model.sort, backdrop, model::genreOf, model::sortBy, { onOpen(Tile.App(it.key)) }, { appMenu = it }, { model.swipe(Panel.Home, it) }, model::leave,
                )
                is Panel.Repository -> ProjectPage(
                    panel.repo, model.projects, model.icons, ::openLink, { to, logo -> model.setProject(panel.repo, to, logo) }, model::leave,
                )
                is Panel.Add -> AppList(
                    "Add to hexagon", model.apps, onPick = { model.put(panel.spot, Tile.App(it.key)) },
                    onLink = { link, picture -> model.putLink(panel.spot, link, picture) },
                    onWidget = (panel.spot as? Spot.Grid)?.let { spot -> { kind -> model.panel = Panel.EditWidget(spot, FieldItem.Widget(kind), true) } },
                    installed = model.installedPackages, projects = model.projects.repos.map { it.tile(model.projects.projects[it.name]) }, icons = model.icons, workspaces = model.workspaces,
                    onClose = model::leave,
                )
                is Panel.EditLink -> if (panel.link.place != null) PlaceForm(panel.link, isNew = false, { model.putLink(panel.spot, it, null) }, model::leave)
                else if (panel.link.chat != null) ContactForm(
                    panel.link, panel.link.iconKey?.let(model.icons::get), model.installedPackages, { link, picture -> model.putLink(panel.spot, link, picture) }, model::leave,
                ) else LinkForm(
                    artifact = panel.link.isArtifact, old = panel.link, oldIcon = panel.link.iconKey?.let(model.icons::get),
                    onSave = { link, picture -> model.putLink(panel.spot, link, picture) }, onBack = model::leave,
                )
                is Panel.EditWidget -> WidgetForm(panel.widget, panel.isNew, model.installedPackages, { to, photo -> model.putWidget(panel.spot, to, panel.isNew, photo) }, model::leave)
                is Panel.UseWidget -> model.widgetAt(panel.spot)?.let { widget ->
                    if (widget.kind == WidgetKind.Search) SearchPage(widget.data["engine"], { model.leave(); openLink(it) }, model::leave)
                    else TaskPage(widget, { model.updateWidget(panel.spot, it) }, model::leave)
                }
            } } } }
            // These stay put while the pages change under them.
            val grid = panel as? Panel.Grid
            val workspace = grid?.let { model.workspaces.find { w -> w.id == it.id } }
            AnimatedVisibility(grid != null || panel == Panel.Home || panel == Panel.Projects || panel == Panel.Settings, enter = fadeIn(tween(350)), exit = fadeOut(tween(200))) {
                TopControls(
                    backdrop = backdrop, menuOpen = drawer.targetValue == DrawerValue.Open, onMenu = { scope.launch { drawer.glide(DrawerValue.Open) } },
                    title = workspace?.name, onTitle = { workspace?.let { model.show(Panel.NameWorkspace(it.id)) } },
                    onOpen = workspace?.tile?.let { tile -> { open(tile) } },
                    painting = model.painting,
                    onPaint = if (grid != null) ({ model.choosing = null; model.placing = null; model.painting = !model.painting }) else null,
                )
            }
            }
        }
    }

    val spot = menuFor
    val tile = spot?.let(model::tileAt)
    val widget = spot?.let(model::widgetAt)
    if (spot != null && (tile != null || widget != null)) TileMenu(widget?.kind?.title ?: tileName(tile!!, model.apps), { menuFor = null }) {
        @Composable fun Action(text: String, run: () -> Unit) = MenuAction(text) { menuFor = null; run() }
        if (tile is Tile.Link && tile.project == null) Action(if (tile.place != null) "Edit name or icon" else if (tile.chat != null) "Edit contact" else "Edit name, link or icon") { model.panel = Panel.EditLink(spot, tile) }
        if (widget != null) Action("Edit widget") { model.panel = Panel.EditWidget(spot as Spot.Grid, widget, false) }
        if (widget != null) Action("Change its area") { model.reshape(spot as Spot.Grid) }
        if (tile != null && (tile as? Tile.Link)?.place == null) model.workspaceOf(tile).let {
            if (it != null) Action("Go to its workspace") { model.show(Panel.Grid(it.id)) }
            else Action("Give it a workspace") { model.addWorkspace(tileName(tile, model.apps).ifEmpty { "Workspace" }, tile) }
        }
        tile?.iconKey?.let { key -> Action("Icon and background") { model.show(Panel.EditIcon(key, tileName(tile, model.apps), panel)) } }
        Action("Move") { model.choosing = Choosing(spot) }
        if (tile != null) Action("Replace") { model.panel = Panel.Add(spot) }
        Action("Remove") { model.remove(spot) }
        if (tile is Tile.App) Action("App info and uninstall") { onInfo(tile.key) }
    }

    appMenu?.let { app ->
        TileMenu(app.label, { appMenu = null }) {
            MenuAction("Icon and background") { appMenu = null; model.show(Panel.EditIcon(app.key, app.label, Panel.AllApps)) }
            MenuAction("Change genre (${model.genreOf(app).title})") { appMenu = null; genreFor = app }
            MenuAction("App info and uninstall") { appMenu = null; onInfo(app.key) }
        }
    }
    projectMenu?.let { repo ->
        val project = model.projects.projects[repo.name] ?: Project()
        TileMenu(repo.short, { projectMenu = null }) {
            MenuAction(if (project.favorite) "Remove from favorites" else "Add to favorites") { projectMenu = null; model.projects.set(repo.name, project.copy(favorite = !project.favorite)) }
            MenuAction("Open on GitHub") { projectMenu = null; openLink(repo.page) }
        }
    }
    genreFor?.let { app ->
        TileMenu("Genre for ${app.label}", { genreFor = null }) {
            for (genre in Genre.entries) MenuAction(genre.title) { genreFor = null; model.setGenre(app, genre) }
        }
    }

    calling?.let { call ->
        AlertDialog(
            { calling = null }, modifier = Modifier.growIn(),
            icon = { Icon(painterResource(R.drawable.ic_call), null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Call ${call.name}?") },
            text = { Text(Uri.decode(call.address.removePrefix("tel:")), Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            confirmButton = {
                MainButton({
                    calling = null
                    if (context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) call.run()
                    else { allowed = call; askCall.launch(Manifest.permission.CALL_PHONE) }
                }) { Text("Call") }
            },
            dismissButton = { TextButton({ calling = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { workspace ->
        AlertDialog(
            { deleting = null }, modifier = Modifier.growIn(),
            title = { Text("Delete the ${workspace.name} workspace?") },
            text = { Text("Everything arranged and painted in it is lost." + (if (workspace.tile != null) " The app itself stays." else "") + when (val buttons = model.buttonsTo(workspace)) { 0 -> ""; 1 -> " The button that leads to it goes too."; else -> " The $buttons buttons that lead to it go too." }) },
            confirmButton = { TextButton({ model.deleteWorkspace(workspace); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Keep") } },
        )
    }
}

fun tileName(tile: Tile, apps: List<AppEntry>?): String = when (tile) {
    is Tile.Link -> when (val chat = tile.chat) {
        null, ChatApp.Other -> tile.name
        ChatApp.Call, ChatApp.Text, ChatApp.Mail -> "${chat.title} ${tile.name}"
        else -> "${tile.name} on ${chat.title}"
    }
    is Tile.App -> if (apps == null) "" else apps.find { it.key == tile.key }?.label ?: "Uninstalled app"
}

/** Names a workspace and sets how many hexagons it has. */
@Composable
private fun WorkspacePage(old: Workspace?, field: Field, onSave: (String, Int, String?) -> Unit, onBack: () -> Unit) {
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var icon by remember { mutableStateOf(old?.icon) }
    var picking by remember { mutableStateOf(false) }
    var side by remember { mutableIntStateOf(field.side) }
    val least = field.smallest
    FormPage(if (old == null) "New workspace" else "Edit workspace", onBack) {
        OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clipHex()) { GlyphBadge(icon ?: "hexagons") }
            TextButton({ picking = true }, Modifier.padding(start = 12.dp)) { Text("Choose an icon") }
        }
        if (picking) GlyphPicker(icon, { picking = false }) { icon = it.key; picking = false }
        Text("Size: $side hexagons along each side, ${Cell.all(side).size} in all")
        val most = FIELD_SIDES.last
        if (least < most) Slide(side.toFloat(), { side = it.roundToInt() }, "Size", least.toFloat()..most.toFloat())
        if (least > FIELD_SIDES.first) Text("It can't get smaller than $least without losing what you placed near the edge.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        val (line, full) = MaterialTheme.colorScheme.run { outline to primary }
        val shown by animateFloatAsState(side.toFloat(), spring(1f, 260f), label = "size")
        Canvas(Modifier.fillMaxWidth().height(220.dp)) {
            val unit = size.height / (3 * shown - 1)
            val used = field.items.flatMap { (cell, item) -> if (item is FieldItem.Widget) item.cells(cell) else listOf(cell) }.toSet()
            for (cell in Cell.all(side)) {
                val at = center + cell.center * unit
                val shape = Path().apply { corners.forEachIndexed { i, p -> (at + p * unit * .86f).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
                if (cell in used) drawPath(shape, full) else drawPath(shape, line, style = Stroke(1.dp.toPx()))
            }
        }
        MainButton({ onSave(name.trim(), side, icon) }, enabled = name.isNotBlank()) { Text(if (old == null) "Create" else "Save") }
    }
}

/** The room the floating controls take below the status bar. */
val TOP_CONTROLS = 60.dp

/** The menu button and a workspace's controls, floating over the hexagons with nothing behind them but the background. */
@Composable
private fun TopControls(
    backdrop: Boolean, menuOpen: Boolean, onMenu: () -> Unit, title: String?, onTitle: () -> Unit, onOpen: (() -> Unit)?, painting: Boolean, onPaint: (() -> Unit)?,
) = Row(Modifier.statusBarsPadding().fillMaxWidth().height(TOP_CONTROLS).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    // Each has its own small backing, so it can be read over any picture.
    val plate = MaterialTheme.colorScheme.bar(backdrop)
    MenuButton(menuOpen, onMenu)
    Box(Modifier.weight(1f)) {
        if (title != null) Surface(shape = CircleShape, color = plate) {
            TextButton(onTitle, Modifier.semantics { onClick("Change name or size", null) }) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    Hint(onOpen != null) { if (onOpen != null) Surface(shape = CircleShape, color = plate) { TextButton(onOpen) { Text("Open") } } }
    Hint(onPaint != null) { FilledIconToggleButton(
        painting, { onPaint?.invoke() }, colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = plate, contentColor = MaterialTheme.colorScheme.onSurface,
            checkedContainerColor = MaterialTheme.colorScheme.primary, checkedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) { Icon(painterResource(R.drawable.ic_brush), "Paint hexagons") } }
}

/** A raised hexagon in the strongest colors, so it stands out over any background. */
@Composable
private fun MenuButton(open: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val own = LocalSkin.current.menuButton
    val blend = own ?: Blend(colors.primary.toArgb(), colors.tertiary.toArgb())
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val down by animateFloatAsState(if (pressed) 1f else 0f, spring(.5f, 420f), label = "press")
    val turn by animateFloatAsState(if (open) 90f else 0f, spring(.7f, 160f), label = "turn")
    Box(Modifier.size(48.dp).clickable(touch, null, role = Role.Button, onClick = onClick), Alignment.Center) {
        Box(Modifier.padding(top = 5.dp).size(44.dp).clip(HexShape).background(lerp(blend.second?.let(::Color) ?: Color(blend.first), Color.Black, .5f)))
        Box(Modifier.padding(bottom = 2.dp).size(44.dp).offset(y = 3.dp * down).clip(HexShape).background(blend.brush), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_menu), "Menu", Modifier.size(22.dp).rotate(turn), if (own == null) colors.onPrimary else own.ink)
        }
    }
}

@Composable
private fun SideMenu(panel: Panel, model: LauncherViewModel, go: (Panel) -> Unit, onDelete: (Workspace) -> Unit) {
    val ground = LocalSkin.current.menu
    Over(ground) {
        ModalDrawerSheet(
            Modifier.width(288.dp).then(if (ground != null) Modifier.clip(DrawerDefaults.shape).background(ground.brush) else Modifier),
            drawerContainerColor = if (ground != null) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow, drawerContentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            @Composable fun Item(name: String, glyph: String, to: Panel) = MenuRow(name, panel == to, { go(to) }, { Drawing(glyph, it) })
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 20.dp)) {
                Item("Home", "home", Panel.Home)
                Item("All apps", "layout-grid", Panel.AllApps)
                Text("Workspaces", Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp), quiet, style = MaterialTheme.typography.labelLarge)
                for (workspace in model.workspaces) MenuRow(
                    workspace.name, panel == Panel.Grid(workspace.id), { go(Panel.Grid(workspace.id)) },
                    icon = { tint ->
                        val tile = workspace.tile
                        if (workspace.icon == null && tile != null) HexBadge(tile.iconKey?.let(model.icons::get), workspace.name, Color(if (tile is Tile.Link) tile.color else SLATE), 28)
                        else Drawing(Place.of(workspace).glyph, tint)
                    },
                ) { tint ->
                    IconButton({ go(Panel.NameWorkspace(workspace.id)) }, Modifier.size(40.dp)) { Icon(painterResource(R.drawable.ic_edit), "Edit ${workspace.name} workspace", Modifier.size(18.dp), tint ?: quiet) }
                    IconButton({ onDelete(workspace) }, Modifier.size(40.dp)) { Icon(painterResource(R.drawable.ic_close), "Delete ${workspace.name} workspace", Modifier.size(18.dp), tint ?: quiet) }
                }
                MenuRow("New workspace", false, { go(Panel.NameWorkspace(null)) }, { Drawing("plus", it) })
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                Item("Projects", "stack-2", Panel.Projects)
                Item("Settings", "settings", Panel.Settings)
            }
        }
    }
}

@Composable
private fun Drawing(name: String, tint: Color) { Glyphs.find(name)?.let { GlyphIcon(it, 24.dp, tint) } }

/** One line of the side menu. The page you are on has a pill in the color of the buttons. [end] gets a color to use when that pill is behind it. */
@Composable
private fun MenuRow(name: String, selected: Boolean, onClick: () -> Unit, icon: @Composable (Color) -> Unit, end: @Composable (Color?) -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val ground = if (LocalSkin.current.menu != null) colors.surface else colors.surfaceContainerLow
    // In the same color as the menu it wouldn't show.
    val buttons = LocalSkin.current.buttons?.takeIf { contrast(it.middle, ground) > 1.5f }
    val pill = (buttons ?: Blend(colors.secondaryContainer)).takeIf { selected }
    val ink = if (!selected) colors.onSurface else buttons?.ink ?: colors.onSecondaryContainer
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).then(if (pill != null) Modifier.background(pill.brush) else Modifier).selectable(selected, role = Role.Tab, onClick = onClick).heightIn(min = 54.dp).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), Alignment.Center) { icon(if (selected || buttons == null || contrast(buttons.middle, ground) < 2.5f) ink else readable(buttons.middle, ground, 3f)) }
        Text(name, Modifier.weight(1f).padding(horizontal = 14.dp), ink, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        end(buttons?.ink.takeIf { selected })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TileMenu(title: String, onDismiss: () -> Unit, actions: @Composable () -> Unit) = ModalBottomSheet(onDismiss) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(
            title, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge,
        )
        actions()
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MenuAction(text: String, run: () -> Unit) = Surface(run, Modifier.fillMaxWidth(), color = Color.Transparent) {
    Text(text, Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = MaterialTheme.typography.bodyLarge)
}
