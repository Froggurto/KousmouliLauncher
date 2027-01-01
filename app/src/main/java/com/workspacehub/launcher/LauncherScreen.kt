package com.workspacehub.launcher

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import android.app.KeyguardManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image as Picture
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A call waiting for your yes. [run] makes it. */
private class Calling(val name: String, val address: String, val run: () -> Unit)

/** The same place on a grid, as widgets need. */
private val Spot.gridded get() = when (this) { is Spot.Grid -> this; is Spot.Home -> Spot.Grid(HOME_GRID, homeCell(slot)) }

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
    /** What was held, and where it is in the window. */
    var appMenu by remember { mutableStateOf<Pair<AppEntry, Rect>?>(null) }
    var genreFor by remember { mutableStateOf<Pair<AppEntry, Rect>?>(null) }
    var projectMenu by remember { mutableStateOf<Pair<Repo, Rect>?>(null) }
    var menuAt by remember { mutableStateOf<Rect?>(null) }
    /** An open folder, and one being named. */
    var folder by remember { mutableStateOf<Spot?>(null) }
    var naming by remember { mutableStateOf<Spot?>(null) }
    fun menu(spot: Spot, at: Rect) { menuAt = at; model.menuFor = spot }
    var deleting by remember { mutableStateOf<Workspace?>(null) }
    val panel = model.panel
    fun go(to: Panel) {
        model.visit(to)
        scope.launch { drawer.glide(DrawerValue.Closed) }
    }
    fun say(text: String) = Say.show(text)
    fun start(intent: Intent, failed: String) {
        runCatching { context.startActivity(intent) }.onSuccess { model.left() }.onFailure { say(failed) }
    }
    fun openLink(link: String) = start(
        Intent(Intent.ACTION_VIEW, Uri.parse(link)),
        if (link.startsWith("claude:")) "The Claude app didn't open. Is it installed?" else "Nothing on this phone can open that link.",
    )
    val askCalendar = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        CalendarAccess.version++
        if (!allowed) say("To show events, allow Calendar for Kousmouli in the phone's settings.")
    }
    var calling by remember { mutableStateOf<Calling?>(null) }
    var allowed by remember { mutableStateOf<Calling?>(null) }
    val askCall = rememberLauncherForActivityResult(RequestPermission()) { yes ->
        if (!yes) say("Allow phone calls for Kousmouli to skip the dialer.")
        // Without permission this opens the dialer.
        allowed?.run?.invoke()
        allowed = null
    }
    /** What waits for the phone's own lock. */
    var behindLock by remember { mutableStateOf<(() -> Unit)?>(null) }
    val askLock = rememberLauncherForActivityResult(StartActivityForResult()) { answer ->
        if (answer.resultCode == android.app.Activity.RESULT_OK) behindLock?.invoke()
        behindLock = null
    }
    /** Runs something after the phone's fingerprint, face or PIN. Without a screen lock there is nothing to ask. */
    fun unlocked(why: String, run: () -> Unit) {
        @Suppress("DEPRECATION") // Its replacement needs another permission.
        val question = context.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent("Kousmouli", why)
        if (question == null) { say("Set a screen lock on this phone first. Until then, locked apps open without asking."); return run() }
        behindLock = run
        runCatching { askLock.launch(question) }.onFailure { behindLock = null; say("The phone's lock didn't open.") }
    }
    fun store(app: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$app")), "No app store was found.")
    /** Opens what a hexagon holds. A call is confirmed first. */
    fun open(tile: Tile, straight: Boolean = false) {
        if (tile is Tile.Folder) { folder = ((0 until ALL_SLOTS).map { Spot.Home(it) } + listOfNotNull((panel as? Panel.Grid)?.id).flatMap { id -> model.grid(id).tiles.map { Spot.Grid(id, it.first) } }).find { model.tileAt(it) == tile }; return }
        // Some apps lead to their workspace first. From there, and from All apps, they open.
        if (!straight) model.workspaceOf(tile)?.takeIf { it.first && model.panel != Panel.Grid(it.id) }?.let { folder = null; return model.goTo("grid/${it.id}") }
        if (tile is Tile.App && tile.key in model.locked) return unlocked("Open ${tileName(tile, model.apps)}") { onOpen(tile) }
        if (tile is Tile.App && model.apps.let { apps -> apps != null && apps.none { it.key == tile.key } }) return store(tile.key.substringBefore('/'))
        if (tile is Tile.Link && tile.chat == ChatApp.Call) calling = Calling(tile.name, tile.url) { onOpen(tile) } else onOpen(tile)
    }
    LaunchedEffect(model.message) {
        model.message?.let { say(it) }
        model.message = null
    }

    val hosted = LocalPhoneWidgets.current
    var adding by remember { mutableStateOf<Pair<Spot.Grid, PhoneWidget>?>(null) }
    var reserved by remember { mutableIntStateOf(0) }
    /** Goes on to choosing the hexagons for another app's widget, after that app's own questions if it has any. */
    fun settle(spot: Spot.Grid, widget: PhoneWidget, id: Int) {
        val data = mapOf("id" to "$id", "name" to widget.title, "app" to widget.app, "wide" to "${widget.wide}", "high" to "${widget.high}")
        fun place() = model.putWidget(spot, FieldItem.Widget(WidgetKind.Phone, shapeFor(widget.wide, widget.high), data = data), true, null)
        val activity = context as? MainActivity
        if (activity != null && hosted?.configure(activity, id) == true) activity.onSetUp = { done -> if (done) place() else hosted.release(id) } else place()
    }
    val askWidget = rememberLauncherForActivityResult(StartActivityForResult()) { answer ->
        adding?.let { (spot, widget) -> if (answer.resultCode == android.app.Activity.RESULT_OK) settle(spot, widget, reserved) else { hosted?.release(reserved); say("Android needs your yes before it lets Kousmouli show widgets.") } }
        adding = null
    }
    fun addPhoneWidget(spot: Spot.Grid, widget: PhoneWidget) {
        if (hosted == null) return
        val id = runCatching { hosted.reserve() }.getOrElse { return say("This phone doesn't let home screens show widgets.") }
        if (hosted.bind(id, widget.info)) return settle(spot, widget, id)
        adding = spot to widget
        reserved = id
        runCatching { askWidget.launch(hosted.question(id, widget.info)) }.onFailure { hosted.release(id); say("This phone doesn't let home screens show widgets.") }
    }
    val askContacts = rememberLauncherForActivityResult(RequestPermission()) { yes -> if (yes) model.findFaces() else say("Without access to contacts, choose pictures yourself.") }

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
            // Touches go straight to the app that draws it. This is for screen readers.
            WidgetKind.Phone -> menu(spot, menuAt ?: Rect.Zero)
            WidgetKind.Note, WidgetKind.Countdown, WidgetKind.Weather, WidgetKind.Photo -> model.panel = Panel.EditWidget(spot, widget, false)
        }
    }

    // As the home screen there is nowhere to go back to, so Back only closes what is open.
    BackHandler(panel != Panel.Home || model.choosing != null || isDefaultHome) {
        if (model.choosing != null || model.painting || model.placing != null) model.show(panel) else model.leave()
    }
    // Going back from a try is the same as not wanting it.
    BackHandler(model.trying != null && panel.isTab) { model.undoPreset() }
    /** Does what a gesture or a hexagon is set to. [way] is the way a swipe went, for what comes in with it. */
    fun perform(deed: String, way: Int? = null) {
        when {
            deed == "apps" || deed == "search" -> { model.searching = deed == "search"; if (model.panel == Panel.AllApps) Unit else if (way != null) model.swipe(Panel.AllApps, way) else model.visit(Panel.AllApps) }
            deed == "home" -> if (model.panel != Panel.Home) model.visit(Panel.Home)
            deed == "notifications" || deed == "controls" -> if (!pullDown(context, deed == "controls")) say("This phone doesn't let home screens open that.")
            deed == "menu" -> scope.launch { drawer.glide(DrawerValue.Open) }
            deed == "projects" -> model.goTo("projects")
            deed == "settings" -> model.goTo("settings")
            deed == "torch" -> if (!Torch.toggle(context)) say("The flashlight isn't available right now.")
            deed == "hide" -> model.rest(true)
            deed.startsWith("grid/") -> model.goTo(deed)
            deed.startsWith("app:") -> open(Tile.App(deed.removePrefix("app:")))
        }
    }
    fun perform(gesture: Gesture) = perform(model.look.deed(gesture), when (gesture) { Gesture.Up -> 2; Gesture.Down -> -2; Gesture.Left -> 1; Gesture.Right -> -1; Gesture.Twice -> null })
    fun nameOf(deed: String) = Deed.all.find { it.id == deed }?.title ?: model.workspaces.find { deed == "grid/${it.id}" }?.name ?: model.apps?.find { deed == "app:${it.key}" }?.label ?: "Middle hexagon"
    val look = model.look
    val skin = LocalSkin.current
    /** Where you last touched the screen, for what grows out of there. */
    val touched = remember { arrayOf(TransformOrigin.Center) }
    val veil = remember { Veil(scope, model.resting) }
    val focus = LocalFocusManager.current
    LaunchedEffect(model.resting) { if (model.resting) focus.clearFocus(); if (veil.away.targetValue != if (model.resting) 1f else 0f) veil.settle(model.resting) }
    val backdrop = look.backdrop != Backdrop.Black

    @Composable fun SettingsPart(part: SettingsPart?) = SettingsPanel(
        part, isDefaultHome, model.own, model.apps.orEmpty(), (model.tiles.slots.filterNotNull().mapNotNull { it.iconKey?.let(model.icons::get) } + model.apps.orEmpty().mapNotNull { it.icon }).distinct().take(8),
        SettingsActions(
            onSetHome, { model.useWallpaper(it.bitmap, it.whole, it.cut) }, { model.show(Panel.Theme) }, { model.show(Panel.Font) }, { model.show(Panel.EditIcon(EVERY_APP, "every app", Panel.Part(SettingsPart.Icons))) }, { model.show(Panel.Troubles) },
            { if (context.canReadContacts()) model.findFaces() else askContacts.launch(Manifest.permission.READ_CONTACTS) },
            { model.show(Panel.Saved) }, { model.beSafe(!model.safe) }, model, ::unlocked, { model.show(Panel.Palettes) }, { if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) askCalendar.launch(Manifest.permission.READ_CALENDAR) },
        ), model::change, { model.show(Panel.Part(it)) }, model::leave,
    )

    val styler = remember(model) { Styler({ where, kind -> model.show(Panel.Style(where, kind, model.panel.let { (it as? Panel.Style)?.from ?: it })); scope.launch { drawer.glide(DrawerValue.Closed) } }, { model.own }, model::change) }
    CompositionLocalProvider(LocalKept provides model.kept, LocalStyler provides styler, LocalKeep provides model::savePicture, LocalApps provides model.apps.orEmpty(), LocalWhere provides panel.where) {
    ModalNavigationDrawer(
        modifier = Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(false, PointerEventPass.Initial).position.let { touched[0] = TransformOrigin(it.x / size.width, it.y / size.height) } } },
        drawerState = drawer,
        // Only the menu button opens it, so it never steals a drag meant for the hexagons.
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            SideMenu(panel, model, ::go) { deleting = it }
        },
    ) {
        Surface(
            Modifier.fillMaxSize(), color = if (look.backdrop == Backdrop.Phone) Color.Transparent else MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Box {
            Crossfade(model.wallpaper.takeIf { look.backdrop == Backdrop.Picture }, animationSpec = tween(700), label = "wallpaper") { picture ->
                if (picture != null) BackPicture(picture, look, veil)
            }
            if (backdrop) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = look.dim + (look.hideDim - look.dim) * veil.away.value) })
            val edge = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
            // Pages with a list only give up the strip with the menu button, so that the list can still be pulled.
            val zone = with(LocalDensity.current) { (if (panel.isOpen) look.hideZone.dp else TOP_CONTROLS).toPx() }
            Box(
                Modifier.fillMaxSize().then(if (model.resting) Modifier.clearAndSetSemantics {} else Modifier)
                    .pullAway(veil, edge, edge + zone, { look.hiding && panel.isTab && !drawer.isOpen && model.choosing == null && model.placing == null && !model.painting && model.menuFor == null && folder == null && !veil.on }) { model.rest(true) }
                    .then(with(veil) { Modifier.leaving(look.dragDown || panel != Panel.Home) }),
            ) {
            AnimatedContent(panel, Modifier.fillMaxSize(), { turning(initialState, targetState, model.turn, model.instant, touched[0]) }, label = "page") { panel ->
            // Pages of text keep a plain background, so only the hexagon screens show the picture.
            val open = panel.isOpen
            // Less solid makes a page glass, the same as a see-through color does.
            val own = skin.pages ?: Blend(MaterialTheme.colorScheme.background)
            val page = if (skin.pageSolid < 1f) own.clear(own.alpha * skin.pageSolid) else own
            CompositionLocalProvider(LocalWhere provides panel.where) { Over(page.takeIf { !open && (skin.pages != null || it.isClear) }, skin.words.takeIf { !open }) { Box(if (open) Modifier.fillMaxSize() else Modifier.fillMaxSize().pane(page)) { when (panel) {
                is Panel.Part -> SettingsPart(panel.part)
                Panel.Shared -> model.shared?.let { picture ->
                    val window = LocalWindowInfo.current.containerSize
                    SharedPage(
                        picture, model.people, Frame(window.width / window.height.coerceAtLeast(1).toFloat()),
                        model::giveFace, { model.useWallpaper(it.bitmap, it.whole, it.cut); model.leave() }, model::leave,
                    )
                }
                Panel.Home, is Panel.Grid, Panel.Projects, Panel.Settings -> {
                    val grid = panel as? Panel.Grid
                    // The hexagons fill the whole screen. Pages of text start below the menu button.
                    val rest = Modifier.fillMaxSize().then(if (open) Modifier else Modifier.statusBarsPadding().padding(top = TOP_CONTROLS).navigationBarsPadding())
                    if (grid != null) {
                        HexField(
                            field = model.grid(grid.id), own = model.view(grid.id), apps = model.apps, icons = model.icons, choosing = model.choosing,
                            placing = model.placing?.takeIf { it.grid == grid.id }, painting = model.painting, backdrop = backdrop, canUndo = model.canUndo(grid.id),
                            onOpen = ::open, onChoose = { model.choose(Spot.Grid(grid.id, it)) }, onCancel = { model.choosing = null; model.placing = null },
                            onMenu = { cell, at -> menu(Spot.Grid(grid.id, cell), at) }, onDrag = { model.menuFor = null }, onMove = { from, to, into -> model.move(Spot.Grid(grid.id, from), Spot.Grid(grid.id, to), into) }, onAdd = { model.panel = Panel.Add(Spot.Grid(grid.id, it)) },
                            onSelect = model::select, onPlace = model::place, onWidget = { cell, across -> use(Spot.Grid(grid.id, cell), across) },
                            onStroke = { model.stroke(grid.id, it) }, onStrokeEnd = { model.endStroke(grid.id, it) },
                            onUndo = { model.undo(grid.id) }, onDonePainting = { model.painting = false }, modifier = rest, corner = model.workspaces.find { it.id == grid.id }?.corner,
                            centered = model.workspaces.find { it.id == grid.id }?.centered ?: look.centered, onGesture = ::perform, slides = look.slideHome, snaps = look.snap, ease = look.swipe,
                        )
                    } else if (panel == Panel.Home) HexHome(
                        tiles = model.tiles, apps = model.apps, icons = model.icons, choosing = model.choosing,
                        look = look, backdrop = backdrop,
                        onOpen = ::open, onAdd = { model.panel = Panel.Add(Spot.Home(it)) }, onChoose = { model.choose(Spot.Home(it)) },
                        onCancel = { model.choosing = null; model.placing = null }, onMenu = { slot, at -> menu(Spot.Home(slot), at) }, onGesture = ::perform, onDrag = { model.menuFor = null },
                        onMove = { from, to, into -> slotOf(to)?.let { slot -> model.move(slotOf(from)?.takeIf { model.tiles.slots[it] != null }?.let { Spot.Home(it) } ?: Spot.Grid(HOME_GRID, from), Spot.Home(slot), into) } }, modifier = rest,
                        widgets = model.grid(HOME_GRID), placing = model.placing?.takeIf { it.grid == HOME_GRID }, onSelect = model::select, onPlace = model::place,
                        onWidget = { cell, across -> use(Spot.Grid(HOME_GRID, cell), across) }, onWidgetMenu = { cell, at -> menu(Spot.Grid(HOME_GRID, cell), at) },
                        here = model.panel == Panel.Home, onPull = veil::drag,
                    ) else if (panel == Panel.Settings) Box(rest) { SettingsPart(null) }
                    else Box(rest.imePadding()) { ProjectsPanel(model.projects, model.icons, look, model::findLogos, { model.panel = Panel.Repository(it) }, { repo, at -> projectMenu = repo to at }, ::openLink, if (look.projectHub) nameOf(look.projectTaps.first) else "", { perform(look.projectTaps.first) }, { perform(look.projectTaps.second) }) }
                }
                is Panel.NameWorkspace -> WorkspacePage(model.workspaces.find { it.id == panel.id }, model.grid(panel.id.orEmpty()), look.feel.corner, { id, name, side, icon, color, more -> model.nameWorkspace(id, name, side, icon, color, more = more) }, model::leave, model.workspaces.find { it.id == panel.id }?.let { model.colorOf(it.copy(color = null)) }, model.apps.orEmpty(), look.centered, model.workspaces.find { it.id == panel.id }?.let(model::openerOf))
                is Panel.EditIcon -> IconPage(
                    panel.name, { model.logo(panel.key, it) }, model.styleOf(panel.key), model.baseOf(panel.key), hasSymbols = panel.key != EVERY_APP && !panel.key.startsWith("file:") && !panel.key.startsWith("glyph:"),
                    savePicture = if (panel.key == EVERY_APP || panel.key.startsWith("glyph:")) null else model::savePicture, person = panel.person,
                    others = if (panel.key == EVERY_APP) emptyList() else model.apps.orEmpty().filter { it.key != panel.key }, onCopy = model::copyStyle,
                    onSave = { model.setStyle(panel.key, it); model.leave() }, onBack = model::leave,
                )
                Panel.Theme -> ThemePage(model.own, model.autoTheme, model.themeColors, model.apps.orEmpty(), model::change, model::leave)
                Panel.Font -> FontPage(model.own, model::change, model::leave)
                Panel.Palettes -> PalettePage(model.swatches, ::say, model::leave)
                Panel.Saved -> PresetPage(model, model::leave)
                is Panel.Style -> StylePage(model.own, model.apps.orEmpty(), panel.where to panel.kind, { where, kind -> model.show(Panel.Style(where, kind, panel.from)) }, model::change, model::leave)
                Panel.Nav -> NavPage(model.own, model::change, model::leave)
                Panel.Welcome -> WelcomePage(model, isDefaultHome, onSetHome)
                Panel.Troubles -> CrashLogPage(model.log, model::leave)
                Panel.AllApps -> AllApps(
                    model.apps?.filter { it.key !in model.hidden }, model.sort, backdrop, model::genreOf, model::sortBy, { open(Tile.App(it.key), straight = true) }, { app, at -> appMenu = app to at }, { model.swipe(Panel.Home, it) }, model::leave, model.searching,
                    look, model.icons, nameOf(look.disk.hubTap), { perform(look.disk.hubTap) }, { perform(look.disk.hubHold) },
                )
                is Panel.Repository -> ProjectPage(
                    panel.repo, model.projects, model.icons, ::openLink, { to, logo -> model.setProject(panel.repo, to, logo) }, model::leave, panel.editing, { model.refind(panel.repo) },
                )
                is Panel.Add -> AppList(
                    "Add to hexagon", model.apps, onPick = { model.put(panel.spot, Tile.App(it.key)) },
                    onLink = { link, picture -> model.putLink(panel.spot, link, picture) },
                    onWidget = { kind -> model.panel = Panel.EditWidget(panel.spot.gridded, FieldItem.Widget(kind), true) }, onPhoneWidget = { addPhoneWidget(panel.spot.gridded, it) },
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
            } } } } }
            // These stay put while the pages change under them.
            val grid = panel as? Panel.Grid
            val workspace = grid?.let { model.workspaces.find { w -> w.id == it.id } }
            AnimatedVisibility(grid != null || panel == Panel.Home || panel == Panel.Projects || panel == Panel.Settings, enter = fadeIn(tween(350)), exit = fadeOut(tween(200))) {
                TopControls(
                    backdrop = backdrop, logo = look.logoMenu, menuOpen = drawer.targetValue == DrawerValue.Open, onMenu = { scope.launch { drawer.glide(DrawerValue.Open) } },
                    title = workspace?.name, onTitle = { workspace?.let { model.show(Panel.NameWorkspace(it.id)) } },
                    onOpen = workspace?.tile?.let { tile -> { open(tile) } },
                    painting = model.painting,
                    onPaint = if (grid != null) ({ model.choosing = null; model.placing = null; model.painting = !model.painting }) else null,
                )
            }
            Column(Modifier.align(Alignment.BottomCenter)) {
                val app = (workspace?.tile as? Tile.App)?.takeIf { workspace.id == model.offering && model.placing == null && model.choosing == null && !model.painting }
                if (app != null && hosted != null) WidgetOffer(app.key.substringBefore('/'), tileName(app, model.apps), hosted, { addPhoneWidget(Spot.Grid(workspace.id, Cell(0, 0)), it) }) { model.offering = null }
                if (model.safe) Notice("Safe mode. Your own look is waiting.") { WordButton({ model.beSafe(false) }) { Text("Leave") } }
                model.trying?.let { name -> if (panel.isTab) Notice("Trying “$name”") { Together { SideButton(model::undoPreset) { Text("Undo") }; MainButton(model::keepPreset) { Text("Keep") } } } }
            }
            }
            SayHost(Modifier.align(Alignment.BottomCenter))
            if (model.resting) RestLayer(look, veil, model.restLocked, (model.restTold < 3), backdrop, { model.rest(false) }) { on ->
                if (!on && look.lockAsk) unlocked("Bring your icons back") { model.lockRest(false) } else model.lockRest(on)
            }
            }
        }
    }
    }

    val spot = model.menuFor
    val tile = spot?.let(model::tileAt)
    val widget = spot?.let(model::widgetAt)
    if (spot != null && (tile != null || widget != null)) PopMenu(widget?.name ?: tileName(tile!!, model.apps), menuAt, { model.menuFor = null }) {
        @Composable fun Action(text: String, glyph: String, danger: Boolean = false, run: () -> Unit) = MenuAction(text, glyph, danger) { model.menuFor = null; run() }
        if (tile is Tile.Folder) {
            Action("Name and color", "palette") { naming = spot }
            Action("Add to it", "plus") { model.panel = Panel.Add(spot, inFolder = true) }
        }
        if (tile is Tile.Link && tile.project == null) Action(if (tile.place != null) "Edit name or icon" else if (tile.chat != null) "Edit contact" else "Edit name, link or icon", "pencil") { model.panel = Panel.EditLink(spot, tile) }
        if (widget != null) Action("Edit widget", "pencil") { model.panel = Panel.EditWidget(spot as Spot.Grid, widget, false) }
        if (widget != null) Action("Change its area", "hexagons") { model.reshape(spot as Spot.Grid) }
        if (tile is Tile.App && model.apps.let { apps -> apps != null && apps.none { it.key == tile.key } }) Action("Install it", "download") { store(tile.key.substringBefore('/')) }
        if (tile != null && tile !is Tile.Folder && (tile as? Tile.Link)?.place == null) model.workspaceOf(tile).let {
            if (it != null) {
                if (panel != Panel.Grid(it.id)) Action("Go to its workspace", "layout-grid") { model.show(Panel.Grid(it.id)) }
                Action(if (it.first) "Tapping opens the app" else "Tapping opens its workspace", "rocket") { model.openFirst(it, !it.first) }
            }
            else Action("Give it a workspace", "layout-grid") { model.addWorkspace(tileName(tile, model.apps).ifEmpty { "Workspace" }, tile) }
        }
        if (tile is Tile.App && remember(tile) { hosted?.any(tile.key.substringBefore('/')) } == true) Action("Add its widgets", "hexagons") { model.addWorkspace(tileName(tile, model.apps).ifEmpty { "Workspace" }, tile) }
        tile?.iconKey?.let { key -> Action("Icon and background", "palette") { model.show(Panel.EditIcon(key, tileName(tile, model.apps), panel, (tile as? Tile.Link)?.takeIf { it.chat != null }?.let { Person(it.name, it.to.orEmpty()) })) } }
        tile?.iconKey?.takeIf { key -> model.look.duo && (key in model.iconLocks || model.isDuo(key)) || tile is Tile.App }?.let { key ->
            val locked = key in model.iconLocks
            Action(if (locked) "Unlock its icon" else "Lock its icon", "shield") { model.lockIcons(if (locked) model.iconLocks - key else model.iconLocks + key); say(if (locked) "Its icon follows the Kousmouli style again." else "Its icon stays as it is now.") }
        }
        if (tile != null && tile !is Tile.Folder) Action("Make a folder", "folder") { model.set(spot, Tile.Folder("Folder", listOf(tile), model.theme)); folder = spot }
        if (tile != null && tile !is Tile.Folder) tile.iconKey?.let { key ->
            Action("Copy its look", "brush") { Copied.take(model.styleOf(key)) }
            Copied.icon?.let { look -> Action("Paste a look", "sparkles") { model.setStyle(key, look.copy(symbol = model.styleOf(key).symbol)) } }
        }
        Action("Move", "target") { model.choosing = Choosing(spot) }
        if (tile != null) Action("Replace", "refresh") { model.panel = Panel.Add(spot) }
        if (tile is Tile.App) Action("App info and uninstall", "info-circle") { onInfo(tile.key) }
        Action("Remove", "trash", danger = true) { model.remove(spot) }
    }

    appMenu?.let { (app, at) ->
        PopMenu(app.label, at, { appMenu = null }) {
            MenuAction("Icon and background", "palette") { appMenu = null; model.show(Panel.EditIcon(app.key, app.label, Panel.AllApps)) }
            (app.key in model.iconLocks).let { locked -> MenuAction(if (locked) "Unlock its icon" else "Lock its icon", "shield") { appMenu = null; model.lockIcons(if (locked) model.iconLocks - app.key else model.iconLocks + app.key); say(if (locked) "Its icon follows the Kousmouli style again." else "Its icon stays as it is now.") } }
            MenuAction("Change genre (${model.genreOf(app).title})", "tag") { appMenu = null; genreFor = app to at }
            MenuAction("Hide it here", "eye-off") { appMenu = null; model.hide(model.hidden + app.key); say("Hidden. Show it again in Settings, Opening apps.") }
            if (app.key in model.locked) MenuAction("Unlock it", "lock-open") { appMenu = null; unlocked("Stop locking ${app.label}") { model.lock(model.locked - app.key) } }
            else MenuAction("Lock it", "lock") { appMenu = null; model.lock(model.locked + app.key); say("From here it now opens with the phone's lock.") }
            MenuAction("App info and uninstall", "info-circle") { appMenu = null; onInfo(app.key) }
        }
    }
    projectMenu?.let { (repo, at) ->
        val project = model.projects.projects[repo.name] ?: Project()
        PopMenu(repo.short, at, { projectMenu = null }) {
            MenuAction(if (project.favorite) "Remove from favorites" else "Add to favorites", "star") { projectMenu = null; model.projects.set(repo.name, project.copy(favorite = !project.favorite)) }
            MenuAction("Change its icon", "palette") { projectMenu = null; model.panel = Panel.Repository(repo, editing = true) }
            MenuAction("Open on GitHub", "world") { projectMenu = null; openLink(repo.page) }
        }
    }
    genreFor?.let { (app, at) ->
        PopMenu("Genre for ${app.label}", at, { genreFor = null }) {
            for (genre in Genre.entries) MenuAction(genre.title) { genreFor = null; model.setGenre(app, genre) }
        }
    }
    folder?.let { at ->
        val opened = model.tileAt(at) as? Tile.Folder ?: return@let
        FolderView(opened, model.apps, model.icons, look, { folder = null }, { folder = null; open(it) }, null, { model.takeOut(at, it) }, { folder = null; naming = at }, { folder = null; model.panel = Panel.Add(at, inFolder = true) })
    }
    naming?.let { at -> (model.tileAt(at) as? Tile.Folder)?.let { old -> FolderForm(old, { naming = null }) { model.set(at, it); naming = null } } }

    // Last, so that Back closes the side menu before anything under it, even one that is still gliding in.
    if (drawer.targetValue == DrawerValue.Open || drawer.isOpen) BackHandler { scope.launch { drawer.glide(DrawerValue.Closed) } }

    calling?.let { call ->
        HexDialog(
            { calling = null }, 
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
            dismissButton = { WordButton({ calling = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { workspace ->
        HexDialog(
            { deleting = null }, 
            title = { Text("Delete the ${workspace.name} workspace?") },
            text = { Text("Everything arranged and painted in it is lost." + (if (workspace.tile != null) " The app itself stays." else "") + when (val buttons = model.buttonsTo(workspace)) { 0 -> ""; 1 -> " The button that leads to it goes too."; else -> " The $buttons buttons that lead to it go too." }) },
            confirmButton = { WordButton({ model.deleteWorkspace(workspace); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { WordButton({ deleting = null }) { Text("Keep") } },
        )
    }
}

fun tileName(tile: Tile, apps: List<AppEntry>?): String = when (tile) {
    is Tile.Link -> when (val chat = tile.chat) {
        null, ChatApp.Other -> tile.name
        ChatApp.Call, ChatApp.Text, ChatApp.Mail -> "${chat.title} ${tile.name}"
        else -> "${tile.name} on ${chat.title}"
    }
    is Tile.Folder -> tile.name
    is Tile.App -> if (apps == null) "" else apps.find { it.key == tile.key }?.label ?: tile.label?.let { "$it, not installed" } ?: "Uninstalled app"
}

/** Names a workspace and sets how many hexagons it has. */
@Composable
private fun WorkspacePage(old: Workspace?, field: Field, round: Float, onSave: (String?, String, Int, String?, Blend?, (Workspace) -> Workspace) -> Unit, onBack: () -> Unit, appColor: Blend?, apps: List<AppEntry>, usual: Boolean, opener: Tile.Link?) {
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var icon by remember { mutableStateOf(old?.icon) }
    var color by remember { mutableStateOf(old?.color) }
    var first by remember { mutableStateOf(old?.first == true) }
    var centered by remember { mutableStateOf(old?.centered) }
    var side by remember { mutableIntStateOf(field.side) }
    var corner by remember { mutableStateOf(old?.corner) }
    val least = field.smallest
    FormPage(if (old == null) "New workspace" else "Edit workspace", onBack) {
        HexTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        IconSource(icon, (old?.tile as? Tile.App)?.let { "app:${it.key}" } ?: "@hexagons", apps, if (old?.tile != null) "Its app's" else "The usual one", opener?.iconKey?.let { key -> if (key.startsWith("glyph:")) opener.icon else key } ?: "@hexagons".takeIf { old != null }) { icon = it }
        if (icon == OPENER) Quiet(if (opener == null) "No hexagon leads here yet. As soon as you put a button for this workspace somewhere, its icon shows here too." else "It changes along with the button. Choose another icon to part them.")
        BlendChoice(color, appColor ?: Blend(MaterialTheme.colorScheme.secondaryContainer), null, title = "Color in the menu", autoName = if (appColor != null) "Its app's" else "None") { color = it }
        Pick("How it moves", listOf(null, false, true), centered, { when (it) { null -> "As in Settings: ${if (usual) "centered" else "drag around"}"; true -> "Centered, like the home tab"; else -> "Drag around and zoom" } }, none = "As in Settings: ${if (usual) "centered" else "drag around"}") { centered = it }
        if (old?.tile != null) Pick("Tapping its app on a hexagon opens", listOf(false, true), first, { if (it) "This workspace first" else "The app" }) { first = it }
        Text("Size: $side hexagons along each side, ${Cell.all(side).size} in all")
        val most = FIELD_SIDES.last
        if (least < most) Slide(side.toFloat(), { side = it.roundToInt() }, "Size", least.toFloat()..most.toFloat())
        if (least > FIELD_SIDES.first) Text("It can't get smaller than $least without losing what you placed near the edge.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Toggle("Its own shape", "Otherwise its hexagons are as round as Settings says.", corner != null, 0.dp) { corner = if (it) round else null }
        corner?.let { now -> Measure("Roundness", now, Feel.CORNER, Steps.corner, "Roundness in this workspace") { corner = it } }
        val (line, full) = MaterialTheme.colorScheme.run { outline to primary }
        val shown by animateFloatAsState(side.toFloat(), spring(1f, 260f), label = "size")
        Canvas(Modifier.fillMaxWidth().height(220.dp)) {
            val unit = size.height / (3 * shown - 1)
            val around = HexPlate.simpleOutline(corner ?: round)
            val used = field.items.flatMap { (cell, item) -> if (item is FieldItem.Widget) item.cells(cell) else listOf(cell) }.toSet()
            for (cell in Cell.all(side)) {
                val at = center + cell.center * unit
                val shape = Path().apply { around.forEachIndexed { i, p -> (at + p * unit * .92f).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
                if (cell in used) drawPath(shape, full) else drawPath(shape, line, style = Stroke(1.dp.toPx()))
            }
        }
        MainButton({ onSave(old?.id, name.trim(), side, icon, color) { it.copy(first = first, centered = centered, corner = corner) } }, enabled = name.isNotBlank()) { Text(if (old == null) "Create" else "Save") }
    }
}

/** The room the floating controls take below the status bar. */
val TOP_CONTROLS = 60.dp

/** The menu button and a workspace's controls, floating over the hexagons with nothing behind them but the background. */
@Composable
private fun TopControls(
    backdrop: Boolean, logo: Boolean, menuOpen: Boolean, onMenu: () -> Unit, title: String?, onTitle: () -> Unit, onOpen: (() -> Unit)?, painting: Boolean, onPaint: (() -> Unit)?,
) = Row(Modifier.statusBarsPadding().fillMaxWidth().height(TOP_CONTROLS).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    // Each has its own small backing, so it can be read over any picture.
    val plate = MaterialTheme.colorScheme.bar(backdrop)
    if (logo && hexStyle(Kind.Menu).icon == null) LogoButton(menuOpen, onMenu) else MenuButton(menuOpen, onMenu)
    Box(Modifier.weight(1f)) {
        if (title != null) HexButton(Kind.Title, faceOf(Kind.Title, Blend(plate), MaterialTheme.colorScheme.primary), onTitle, Modifier.semantics { onClick("Change name or size", null) }) { Text(title) }
    }
    Hint(onOpen != null) { if (onOpen != null) HexButton(Kind.Open, faceOf(Kind.Open, Blend(plate), MaterialTheme.colorScheme.primary), onOpen) { Text("Open") } }
    val colors = MaterialTheme.colorScheme
    val brush = faceOf(Kind.Paint, Blend(if (painting) colors.primary else plate), if (painting) colors.onPrimary else colors.onSurface, depth = 3.dp)
    Hint(onPaint != null) { HexIconButton({ onPaint?.invoke() }, kind = Kind.Paint, face = brush, size = 42.dp, role = Role.Checkbox, on = painting) { Icon(painterResource(R.drawable.ic_brush), "Paint hexagons") } }
}

/** The launcher's own logo, which opens the side menu. It sinks under a finger. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LogoButton(open: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) .86f else if (open) .94f else 1f, spring(.5f, 420f), label = "press")
    val styler = LocalStyler.current
    val where = LocalWhere.current
    Box(Modifier.size(52.dp).combinedClickable(touch, null, role = Role.Button, onLongClickLabel = "Change its look", onLongClick = styler?.let { { it.edit(where, Kind.Menu) } }, onClick = onClick), Alignment.Center) {
        Picture(painterResource(R.drawable.ic_kousmouli), "Menu", Modifier.size(52.dp).graphicsLayer { scaleX = size; scaleY = size })
    }
}

/** A raised hexagon in the strongest colors, so it stands out over any background. */
@Composable
internal fun MenuButton(open: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val own = LocalSkin.current.menuButton
    val turn by animateFloatAsState(if (open) 90f else 0f, spring(.7f, 160f), label = "turn")
    HexIconButton(onClick, kind = Kind.Menu, face = faceOf(Kind.Menu, own ?: Blend(colors.primary.toArgb(), colors.tertiary.toArgb()), if (own == null) colors.onPrimary else own.ink, depth = 5.dp), size = 46.dp) {
        Icon(painterResource(R.drawable.ic_menu), "Menu", Modifier.size(22.dp).rotate(turn))
    }
}

/** A line at the bottom with something to do about it. */
@Composable
private fun Notice(text: String, actions: @Composable RowScope.() -> Unit) = Bubble(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth()) {
    FitText(text, Modifier.weight(1f))
    actions()
}
