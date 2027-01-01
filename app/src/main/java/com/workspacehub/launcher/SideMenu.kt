package com.workspacehub.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

private val RowHeight = 56.dp

/** The pages and workspaces, on cards that fold, as a list or as hexagons. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SideMenu(panel: Panel, model: LauncherViewModel, go: (Panel) -> Unit, onDelete: (Workspace) -> Unit) {
    val ground = LocalSkin.current.menu
    val look = model.look
    val styler = LocalStyler.current
    CompositionLocalProvider(LocalWhere provides Where.Menu) { Over(ground) {
        ModalDrawerSheet(
            Modifier.width(304.dp).then(if (ground != null) Modifier.clip(DrawerDefaults.shape).pane(ground) else Modifier),
            drawerContainerColor = if (ground != null) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow, drawerContentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            @Composable fun Face(workspace: Workspace, tint: Color, size: Int) {
                val tile = workspace.tile
                val face = model.faceOf(workspace)
                if (face != null) HexBadge(model.icons[face], workspace.name, Blend(SLATE), size)
                else if (workspace.icon == null && tile != null) HexBadge(tile.iconKey?.let(model.icons::get), workspace.name, (tile as? Tile.Link)?.color ?: Blend(SLATE), size)
                else Glyphs.find(Place.of(workspace).glyph)?.let { GlyphIcon(it, (size * .86f).dp, tint) }
            }
            /** A card with a heading that folds it away. */
            @Composable fun Card(name: String, end: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
                val open = name !in model.own.folded
                val turn by animateFloatAsState(if (open) 90f else 0f, label = "fold")
                Column(Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .06f)).padding(6.dp)) {
                    Row(Modifier.fillMaxWidth().clip(PillShape).clickable(onClickLabel = if (open) "Fold" else "Unfold", role = Role.Button) { model.change(model.own.copy(folded = if (open) look.folded + name else look.folded - name)) }.padding(start = 12.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("›", Modifier.width(18.dp).rotate(turn), quiet, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                        Text(name, Modifier.weight(1f).padding(start = 8.dp), quiet, style = MaterialTheme.typography.labelLarge)
                        end()
                    }
                    AnimatedVisibility(open) { Column(content = content) }
                }
            }
            val pages = listOf(Triple("Home", Kind.PageHome, Panel.Home), Triple("All apps", Kind.PageApps, Panel.AllApps), Triple("Projects", Kind.PageProjects, Panel.Projects), Triple("Settings", Kind.PageSettings, Panel.Settings))
            fun here(to: Panel) = panel == to || to == Panel.Settings && panel is Panel.Part
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.padding(start = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_kousmouli), null, Modifier.size(52.dp))
                    Column { Text("Kousmouli", style = MaterialTheme.typography.titleLarge); Text("Launcher", color = quiet, style = MaterialTheme.typography.labelMedium) }
                }
                Card("Pages", end = {
                    HexIconButton({ model.change(look.copy(menuGrid = !look.menuGrid)) }) { Glyphs.find(if (look.menuGrid) "clipboard-list" else "hexagons")?.let { GlyphIcon(it, 20.dp, quiet, Modifier.semantics { contentDescription = if (look.menuGrid) "Show as a list" else "Show as hexagons" }) } }
                }) {
                    if (look.menuGrid) Honeycomb(pages) { (name, kind, to) -> Hexagon(name, here(to), { go(to) }, styler?.let { { it.edit(Where.Menu, kind) } }, hexStyle(kind).fill) { tint -> ChosenIcon(hexStyle(kind).icon ?: kind.icon!!, 30.dp, tint, 66.dp) } }
                    else for ((name, kind, to) in pages) PageRow(kind, name, here(to)) { go(to) }
                }
                Card("Workspaces", end = { Text("${model.workspaces.size}", Modifier.padding(end = 16.dp), quiet, style = MaterialTheme.typography.labelLarge) }) {
                    if (look.menuGrid) Honeycomb(model.workspaces + null) { workspace ->
                        if (workspace == null) Hexagon("New workspace", false, { go(Panel.NameWorkspace(null)) }) { tint -> Glyphs.find("plus")?.let { GlyphIcon(it, 30.dp, tint) } }
                        else Box {
                            var menu by remember { mutableStateOf(false) }
                            Hexagon(workspace.name, panel == Panel.Grid(workspace.id), { go(Panel.Grid(workspace.id)) }, { menu = true }, model.colorOf(workspace)) { Face(workspace, it, if (workspace.face != null || workspace.icon == null && workspace.tile != null) 66 else 36) }
                            val at = model.workspaces.indexOf(workspace)
                            HexMenu(menu, { menu = false }) {
                                HexMenuItem("Edit", { menu = false; go(Panel.NameWorkspace(workspace.id)) })
                                if (at > 0) HexMenuItem("Move earlier", { menu = false; model.moveWorkspace(at, at - 1) })
                                if (at < model.workspaces.lastIndex) HexMenuItem("Move later", { menu = false; model.moveWorkspace(at, at + 1) })
                                HexMenuItem("Delete", { menu = false; onDelete(workspace) })
                            }
                        }
                    } else {
                        Reorderable(model.workspaces, { it.id }, model::moveWorkspace) { workspace, handle ->
                            MenuRow(workspace.name, panel == Panel.Grid(workspace.id), { go(Panel.Grid(workspace.id)) }, { Face(workspace, it, 28) }, model.colorOf(workspace)) { tint ->
                                HexIconButton({ go(Panel.NameWorkspace(workspace.id)) }, size = 34.dp) { Icon(painterResource(R.drawable.ic_edit), "Edit ${workspace.name} workspace", Modifier.size(18.dp), tint ?: quiet) }
                                HexIconButton({ onDelete(workspace) }, size = 34.dp) { Icon(painterResource(R.drawable.ic_close), "Delete ${workspace.name} workspace", Modifier.size(18.dp), tint ?: quiet) }
                                Box(handle.size(32.dp, 44.dp).semantics(mergeDescendants = true) { contentDescription = "Drag to move ${workspace.name}" }, Alignment.Center) { Icon(painterResource(R.drawable.ic_menu), null, Modifier.size(16.dp), (tint ?: quiet).copy(alpha = .6f)) }
                            }
                        }
                        MenuRow("New workspace", false, { go(Panel.NameWorkspace(null)) }, { tint -> Glyphs.find("plus")?.let { GlyphIcon(it, 24.dp, tint) } })
                    }
                }
            }
        }
    } }
}

/** A page in the side menu, with the icon and color chosen for it. Holding it changes those. */
@Composable
internal fun PageRow(kind: Kind, name: String, selected: Boolean, onClick: () -> Unit) {
    val style = hexStyle(kind)
    val styler = LocalStyler.current
    MenuRow(name, selected, onClick, { tint -> ChosenIcon(style.icon ?: kind.icon ?: "@hexagon", 24.dp, style.ink?.middle ?: tint, 30.dp) }, style.fill, styler?.let { { it.edit(Where.Menu, kind) } })
}

/** Rows that can be dragged into another order by the handle each gets. */
@Composable
private fun <T> Reorderable(items: List<T>, id: (T) -> Any, onMove: (Int, Int) -> Unit, row: @Composable (T, handle: Modifier) -> Unit) {
    var dragged by remember { mutableStateOf<Any?>(null) }
    var by by remember { mutableFloatStateOf(0f) }
    val high = with(LocalDensity.current) { RowHeight.toPx() }
    val from = items.indexOfFirst { id(it) == dragged }
    val to = if (from < 0) -1 else (from + (by / high).roundToInt()).coerceIn(items.indices)
    val move by rememberUpdatedState(onMove)
    val order by rememberUpdatedState(items.map(id))
    // The handle moves along with its row, so how far it was dragged is measured on the column.
    var column by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Column(Modifier.onGloballyPositioned { column = it }) {
        items.forEachIndexed { i, item -> key(id(item)) {
            // The others make room where it would land.
            val shift = if (from < 0 || i == from) 0f else if (i in (from + 1)..to) -high else if (i in to until from) high else 0f
            val room by animateFloatAsState(shift, label = "room")
            val held = i == from
            Box(Modifier.zIndex(if (held) 1f else 0f).graphicsLayer { translationY = if (held) by else if (from < 0) 0f else room; if (held) { scaleX = 1.03f; scaleY = 1.03f } }) {
                val grip = remember { arrayOfNulls<LayoutCoordinates>(1) }
                var began by remember { mutableFloatStateOf(0f) }
                fun high(at: Offset) = grip[0]?.let { column?.localPositionOf(it, at)?.y } ?: at.y
                row(item, Modifier.onGloballyPositioned { grip[0] = it }.semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Move up") { onMove(i, i - 1); true }, CustomAccessibilityAction("Move down") { onMove(i, i + 1); true },
                    )
                }.pointerInput(id(item)) {
                    detectVerticalDragGestures(
                        onDragStart = { if (id(item) in order) { began = high(it); by = 0f; dragged = id(item) } },
                        onDragEnd = { order.indexOf(dragged).let { if (it >= 0) move(it, (it + (by / high).roundToInt()).coerceIn(order.indices)) }; dragged = null },
                        onDragCancel = { dragged = null },
                    ) { change, _ -> change.consume(); by = high(change.position) - began }
                })
            }
        } }
    }
}

/** Three to a row, with every second row between the ones above. */
@Composable
private fun <T> Honeycomb(items: List<T>, cell: @Composable (T) -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    for (row in items.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (item in row) cell(item) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Hexagon(name: String, selected: Boolean, onClick: () -> Unit, onHold: (() -> Unit)? = null, own: Blend? = null, icon: @Composable (Color) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val blend = own ?: (LocalSkin.current.buttons ?: Blend(colors.secondaryContainer)).takeIf { selected } ?: Blend(androidx.compose.ui.graphics.lerp(colors.surfaceContainerHigh, colors.onSurface, .06f))
    Column(Modifier.width(82.dp).combinedClickable(role = Role.Tab, onClick = onClick, onLongClick = onHold, onLongClickLabel = "Options"), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(66.dp).clipHex().background(blend.brush).then(if (own != null && selected) Modifier.border(3.dp, colors.onSurface, HexShape) else Modifier), Alignment.Center) { icon(if (selected || own != null) blend.ink else colors.onSurface) }
        FitText(name, Modifier.padding(top = 2.dp), colors.onSurface, style = MaterialTheme.typography.labelMedium)
    }
}

/** One line of the side menu. The page you are on has a pill in the color of the buttons. [end] gets a color to use when that pill is behind it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MenuRow(name: String, selected: Boolean, onClick: () -> Unit, icon: @Composable (Color) -> Unit, own: Blend? = null, onHold: (() -> Unit)? = null, end: @Composable (Color?) -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val ground = if (LocalSkin.current.menu != null) colors.surface else colors.surfaceContainerLow
    // In the same color as the menu it wouldn't show.
    val buttons = (own?.solid ?: LocalSkin.current.buttons)?.takeIf { contrast(it.middle, ground) > 1.5f }
    val pill = (buttons ?: Blend(colors.secondaryContainer)).takeIf { selected }
    val face = faceOf(Kind.Row, null, colors.onSurface)
    val ink = if (!selected) (if (own == null) face.ink else colors.onSurface) else buttons?.ink ?: colors.onSecondaryContainer
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(face.long()).then(if (face.fill != null && pill == null && own == null) Modifier.pane(face.fill) else Modifier).then(if (face.edge != null && face.edgeWidth > 0.dp) Modifier.border(face.edgeWidth, face.edge.brush, face.long()) else Modifier).then(if (pill != null) Modifier.background(pill.brush) else if (own != null) Modifier.background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(own.middle.copy(alpha = .38f), own.middle.copy(alpha = .08f)))) else Modifier).combinedClickable(role = Role.Tab, onClick = onClick, onLongClick = onHold, onLongClickLabel = "Change its look").semantics { this.selected = selected }.heightIn(min = RowHeight - 4.dp).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), Alignment.Center) { icon(if (selected || buttons == null || contrast(buttons.middle, ground) < 2.5f) ink else readable(buttons.middle, ground, 3f)) }
        FitText(name, Modifier.weight(1f).padding(horizontal = 12.dp), ink, style = MaterialTheme.typography.labelLarge)
        end(buttons?.ink.takeIf { selected })
    }
}
