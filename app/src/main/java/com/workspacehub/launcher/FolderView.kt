package com.workspacehub.launcher

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What is in a folder, in the middle of the screen. Holding something offers to take it out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderView(folder: Tile.Folder, apps: List<AppEntry>?, icons: Map<String, HexIcon>, onClose: () -> Unit, onOpen: (Tile) -> Unit, onTakeOut: (Tile) -> Unit, onRename: () -> Unit, onAdd: () -> Unit) =
    PopMenu(folder.name, null, onClose, wide = true) {
        var held by remember { mutableStateOf<Tile?>(null) }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.Center) {
            for (tile in folder.tiles) {
                val name = tileName(tile, apps)
                Column(
                    Modifier.width(78.dp).combinedClickable(role = Role.Button, onLongClickLabel = "Options", onLongClick = { held = if (held == tile) null else tile }) { onOpen(tile) }.padding(vertical = 8.dp).semantics(mergeDescendants = true) { contentDescription = name },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HexBadge(tile.iconKey?.let(icons::get), name, if (tile is Tile.Link) Color(tile.color) else Color(0xFF30353B), 58)
                    Text(name, Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (folder.tiles.isEmpty()) Text("Nothing in it yet.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        held?.takeIf { it in folder.tiles }?.let { tile -> MenuAction("Take out ${tileName(tile, apps)}", "archive") { held = null; onTakeOut(tile) } }
            ?: Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.End) { TextButton(onRename) { Text("Rename") }; TextButton(onAdd) { Text("Add") } }
    }

/** Names a folder and chooses its color. */
@Composable
fun FolderForm(old: Tile.Folder, onClose: () -> Unit, onSave: (Tile.Folder) -> Unit) = PopMenu("Folder", null, onClose, wide = true) {
    var name by remember { mutableStateOf(old.name) }
    var color by remember { mutableIntStateOf(old.color) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        ColorRow(color) { color = it }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClose) { Text("Cancel") }
            MainButton({ onSave(old.copy(name = name.trim(), color = color)) }, enabled = name.isNotBlank()) { Text("Save") }
        }
    }
}
