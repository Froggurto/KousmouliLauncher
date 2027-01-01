package com.workspacehub.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * What is in a folder, rolled out around it over the whole screen. Holding something offers to take it out, or does [onHold] if that is given.
 * The middle hexagon closes it, and so does a touch beside them all.
 */
@Composable
fun FolderView(
    folder: Tile.Folder, apps: List<AppEntry>?, icons: Map<String, HexIcon>, look: Look, onClose: () -> Unit, onOpen: (Tile) -> Unit, onHold: ((Tile, Rect) -> Unit)? = null,
    onTakeOut: (Tile) -> Unit = {}, onRename: (() -> Unit)? = null, onAdd: (() -> Unit)? = null,
) {
    var held by remember { mutableStateOf<Pair<Tile, Rect>?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val veil by animateFloatAsState(if (leaving) 0f else 1f, tween(Feel.ms(260)), label = "veil")
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    BackHandler { leaving = true }
    val tiles = remember(folder.tiles) {
        // The same thing twice still needs two names.
        val times = HashMap<Any, Int>()
        folder.tiles.associateBy { tile -> (tile.iconKey ?: "$tile").let { name -> "$name ${times.merge(name, 1, Int::plus)}" } }
    }
    val colors = MaterialTheme.colorScheme
    AnimatedVisibility(shown, enter = fadeIn(tween(Feel.ms(220))), exit = ExitTransition.None) {
        Column(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = .84f * veil)).pointerInput(Unit) { detectTapGestures { leaving = true } }.semantics { paneTitle = folder.name }.safeDrawingPadding().padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(folder.name, Modifier.alpha(veil).padding(horizontal = 24.dp, vertical = 8.dp), Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
            if (tiles.isEmpty()) Text("Nothing in it yet.", Modifier.alpha(veil), Color.White.copy(alpha = .8f))
            DiskView(
                listOf(spiral("", tiles.keys.toList())), tiles::get, { key -> tiles[key]?.let { tileName(it, apps) }.orEmpty() }, icons, null, "Close ${folder.name}",
                look.showFolder, look.disk.copy(names = true, labels = false, zoom = false, view = AppsView.Disks), look.slideHome, look.swipe, true,
                { key -> tiles[key]?.let(onOpen) }, { key, at -> tiles[key]?.let { if (onHold != null) onHold(it, at) else held = it to at } }, { leaving = true }, { onRename?.invoke() },
                Modifier.weight(1f).fillMaxWidth(), size = look.disk.folderSize, morph = true, onOutside = { leaving = true }, hubTile = folder, leaving = leaving, onGone = onClose, snap = look.snap,
            )
            if (onRename != null || onAdd != null) Row(Modifier.alpha(veil).background(colors.surfaceContainerHigh, CircleShape).padding(horizontal = 8.dp)) {
                if (onRename != null) TextButton(onRename) { Text("Name and color") }
                if (onAdd != null) TextButton(onAdd) { Text("Add") }
            }
        }
    }
    held?.let { (tile, at) -> if (tile in folder.tiles) PopMenu(tileName(tile, apps), at, { held = null }) { MenuAction("Take it out", "archive") { held = null; onTakeOut(tile) } } }
}

/** Names a folder and chooses its color. */
@Composable
fun FolderForm(old: Tile.Folder, onClose: () -> Unit, onSave: (Tile.Folder) -> Unit) = PopMenu("Folder", null, onClose, wide = true) {
    var name by remember { mutableStateOf(old.name) }
    var color by remember { mutableStateOf(old.color) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        BlendChoice(color, null, null, title = "Fill color") { to -> to?.let { color = it } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClose) { Text("Cancel") }
            MainButton({ onSave(old.copy(name = name.trim(), color = color)) }, enabled = name.isNotBlank()) { Text("Save") }
        }
    }
}
