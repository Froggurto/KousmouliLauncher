package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** [onHome] asks Android for the change; the switch follows what the phone is really set to. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPanel(isDefaultHome: Boolean, look: Look, onHome: (Boolean) -> Unit, onLook: (Look) -> Unit, onPicture: (Bitmap) -> Unit, onIcons: () -> Unit = {}, onTheme: () -> Unit = {}, onFont: () -> Unit = {}, onTroubles: () -> Unit = {}) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var unreadable by remember { mutableStateOf(false) }
        val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            if (uri != null) scope.launch { withContext(Dispatchers.IO) { readPicture(context, uri, 1440) }.let { unreadable = it == null; if (it != null) onPicture(it) } }
        }
        fun pick() = picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))

        Text("Settings", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
        Toggle(
            "Use as my home screen", if (isDefaultHome) "The Home button opens WorkspaceHub. To turn this off, pick another home app on the page Android shows."
            else "The Home button opens your other home app. Android asks you to confirm the change.",
            isDefaultHome, onChange = onHome,
        )
        Toggle("Second ring on the home tab", "Twelve more hexagons around the first six. What you put there is kept if you turn this off.", look.twoRings) { onLook(look.copy(twoRings = it)) }

        Toggle("Shine on hexagons", "A line of light along the edge of each hexagon.", look.shine) { onLook(look.copy(shine = it)) }

        Link("Theme and colors", "One color or gradient for everything, or a different one for the menu, buttons, hexagons and more.", onTheme)
        Link("Font", "The font and size of everything WorkspaceHub writes.", onFont)
        Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
            Text("Background", style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in Backdrop.entries) Chip(
                    look.backdrop == option, { if (option == Backdrop.Picture && look.picture == null) pick() else onLook(look.copy(backdrop = option)) }, { Text(option.title) },
                )
            }
            if (unreadable) Text("That picture couldn't be read.", color = MaterialTheme.colorScheme.error)
            if (look.backdrop == Backdrop.Picture) TextButton(::pick, contentPadding = PaddingValues(0.dp)) { Text("Choose another picture") }
            if (look.backdrop == Backdrop.Black && look.theme == null) Chip(look.tint, { onLook(look.copy(tint = !look.tint)) }, { Text("Color the menus like the phone's wallpaper") })
            if (look.backdrop != Backdrop.Black) {
                Text("Darken it", Modifier.padding(top = 8.dp), quiet)
                Slide(look.dim, { onLook(look.copy(dim = it)) }, "Darken the background", 0f..(.85f))
            }
        }
        Heading("Icons")
        Toggle("WorkspaceHub's own icons", "Drawings for basic apps such as the camera, clock and files. The clock shows the real time. Hold any app to choose for it alone.", look.symbols) { onLook(look.copy(symbols = it)) }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("How WorkspaceHub's icons look, also on buttons and in the menu", color = quiet, style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in SymbolDraw.entries) Chip(look.draw == option, { onLook(look.copy(draw = option)) }, { Text(option.title) })
            }
            // Choosing one of these takes back a color set for them on the theme page.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in SymbolLook.entries) Chip(Area.Symbols !in look.areas && look.symbolLook == option, { onLook(look.copy(symbolLook = option, areas = look.areas - Area.Symbols)) }, { Text(option.title) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                for (name in listOf("calculator", "files", "camera", "message-dots", "calendar", "device-gamepad-2")) Box(Modifier.size(44.dp).clipHex()) { GlyphBadge(name) }
            }
            Text("Line thickness", color = quiet, style = MaterialTheme.typography.bodyMedium)
            Slide(look.line, { onLook(look.copy(line = (it * 10).roundToInt() / 10f)) }, "Line thickness", 1f..3f)
        }
        Link("Background of every app icon", "A color, gradient and zoom for all apps you haven't changed yourself.", onIcons)

        Heading("Opening and closing apps")
        Toggle("Stay on All apps and Projects", "They are still there when you close an app. Pressing Home again goes to the home tab.", look.stay) { onLook(look.copy(stay = it)) }
        Toggle("Show an app's workspace when you close it", "For apps that have one, when you open them from the home tab or a workspace.", look.behind) { onLook(look.copy(behind = it)) }
        Toggle("Give every app a workspace", "One is made the first time you open an app.", look.autoWorkspace) { onLook(look.copy(autoWorkspace = it)) }

        Heading("Help")
        Toggle("Offer help when it freezes", "A window lets you restart WorkspaceHub or go back to your normal home screen.", look.watch) { onLook(look.copy(watch = it)) }
        Link("Crash log", "What went wrong and when, to read or share.", onTroubles)
        Text("Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}", Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp), quiet, style = MaterialTheme.typography.bodyMedium)
        Text("Icon library by Tabler (MIT License). Built-in fonts under the SIL Open Font License.", Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 24.dp), quiet, style = MaterialTheme.typography.bodySmall)
    }

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Link(title: String, about: String, onClick: () -> Unit) = Column(Modifier.clickable(role = Role.Button, onClick = onClick).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** A switch with a few words about it, [side] away from the sides. */
@Composable
fun Toggle(title: String, about: String, on: Boolean, side: Dp = 24.dp, onChange: (Boolean) -> Unit) = Row(
    Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange).fillMaxWidth().padding(horizontal = side, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    Flip(on)
}
