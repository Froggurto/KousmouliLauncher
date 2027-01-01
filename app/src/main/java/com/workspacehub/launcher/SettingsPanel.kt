package com.workspacehub.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** The parts of Settings, each with a page of its own. */
enum class SettingsPart(val title: String, val about: String, val glyph: String, val color: Long) {
    Look("Look", "Theme, background and font", "palette", 0xFF7A63E8),
    Icons("Icons", "Line icons, logo colors and backgrounds", "hexagons", 0xFFE5774B),
    Home("Home screen and menu", "Second ring, shine and the side menu", "home", 0xFF2F8FE0),
    Apps("Opening apps", "Workspaces behind apps, and what stays open", "rocket", 0xFF2FA866),
    People("Contacts", "Their pictures", "users", 0xFFC94F8D),
    Help("Help", "Freezes, the crash log and version", "tools", 0xFF35A9C9),
}

val CardShape = RoundedCornerShape(22.dp)

/** One thing that can be set. [words] are other words to find it by. */
private class Setting(val part: SettingsPart, val group: String, val title: String, val words: String, val content: @Composable () -> Unit) {
    fun matches(query: String) = query.trim().lowercase().split(' ').all { it in "$title $words $group ${part.title}".lowercase() }
}

/** What Settings can do besides changing the [Look]. */
class SettingsActions(
    val home: (Boolean) -> Unit = {}, val background: (Picked) -> Unit = {}, val theme: () -> Unit = {}, val font: () -> Unit = {}, val icons: () -> Unit = {}, val troubles: () -> Unit = {}, val faces: () -> Unit = {},
)

/** The front page of Settings, or one [part] of it. [samples] are icons now in use, to show what a change does. */
@Composable
fun SettingsPanel(
    part: SettingsPart?, isDefaultHome: Boolean, look: Look, apps: List<AppEntry>, samples: List<HexIcon>, actions: SettingsActions, onLook: (Look) -> Unit, onPart: (SettingsPart) -> Unit, onBack: () -> Unit,
) {
    val all = settings(isDefaultHome, look, apps, samples, actions, onLook)
    val colors = MaterialTheme.colorScheme
    if (part != null) {
        BackHandler(onBack = onBack)
        return Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TitleRow(part.title, "Back", onBack)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) { Groups(all.filter { it.part == part }) }
        }
    }
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
        Text("Settings", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMedium)
        TextField(
            query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search settings") }, singleLine = true, shape = CircleShape,
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(painterResource(R.drawable.ic_close), "Clear search") } },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        )
        if (query.isNotBlank()) {
            val found = all.filter { it.matches(query) }
            if (found.isEmpty()) Text("No setting matches “${query.trim()}”.", Modifier.padding(8.dp), colors.onSurfaceVariant)
            for ((where, list) in found.groupBy { it.part }) Group(where.title) { list.forEach { it.content() } }
            return@Column
        }
        Card { Toggle(
            "Use as my home screen", if (isDefaultHome) "To turn this off, pick another home app on the page Android shows." else "The Home button opens your other home app. Android asks you to confirm the change.",
            isDefaultHome, glyph = "hexagon", color = 0xFF2F9E9A, onChange = actions.home,
        ) }
        // What it all looks like now.
        if (samples.isNotEmpty()) Card { Samples(samples, Modifier.padding(vertical = 14.dp)) }
        for (one in SettingsPart.entries) Link(one.title, one.about, one.glyph, one.color, Modifier.clip(CardShape).background(Brush.horizontalGradient(listOf(lerp(colors.surfaceContainer, Color(one.color), .26f), colors.surfaceContainer)))) { onPart(one) }
    }
}

@Composable
private fun Groups(settings: List<Setting>) { for ((name, list) in settings.groupBy { it.group }) Group(name) { list.forEachIndexed { i, one -> if (i > 0) HorizontalDivider(Modifier.padding(start = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f)); one.content() } } }

@Composable
private fun Group(name: String, content: @Composable ColumnScope.() -> Unit) {
    if (name.isNotEmpty()) Text(name, Modifier.padding(start = 12.dp, top = 18.dp, bottom = 8.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    Card(content)
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainer), content = content)

@Composable
private fun Samples(icons: List<HexIcon>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { for (icon in icons.take(8)) HexBadge(icon, "", icon.color, 56) }

/** Settings that are a few lines of their own, rather than one switch. */
@Composable
private fun Block(title: String, about: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    if (about != null) Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    content()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun settings(isDefaultHome: Boolean, look: Look, apps: List<AppEntry>, samples: List<HexIcon>, actions: SettingsActions, onLook: (Look) -> Unit): List<Setting> {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    var unreadable by remember { mutableStateOf<String?>(null) }
    val cropper = rememberCropper(Frame(window.width / window.height.coerceAtLeast(1).toFloat()), 1920, 2400, { unreadable = it }, actions.background)
    val whole = LocalWhole.current
    /** Which apps are being chosen: what they are now and what to do with the answer. */
    var choosing by remember { mutableStateOf<Pair<Set<String>?, (Set<String>?) -> Unit>?>(null) }
    choosing?.let { (now, then) -> AppsDialog(apps, now ?: apps.map { it.key }.toSet(), "Save", { choosing = null }) { chosen -> choosing = null; then(chosen.takeIf { it.size < apps.size }) } }
    @Composable fun Only(only: Set<String>?, then: (Set<String>?) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (only == null) "All apps" else "${only.size} of ${apps.size} apps", Modifier.weight(1f), quiet, style = MaterialTheme.typography.bodyMedium)
        TextButton({ choosing = only to then }) { Text("Choose which") }
    }
    val parts = SettingsPart.entries.associateWith { part -> ArrayList<Setting>() }
    fun add(part: SettingsPart, group: String, title: String, words: String = "", content: @Composable () -> Unit) { parts[part]!! += Setting(part, group, title, words, content) }

    add(SettingsPart.Look, "Colors and font", "Theme and colors", "gradient vibrancy menu buttons pages dark black saved mix") { Link("Theme and colors", "One color or gradient for everything, or a different one for each part.", "palette", 0xFF7A63E8, onClick = actions.theme) }
    add(SettingsPart.Look, "Colors and font", "Font", "text size letters writing") { Link("Font", "The font and size of everything WorkspaceHub writes.", "writing", 0xFFD99A26, onClick = actions.font) }
    add(SettingsPart.Look, "Background", "Background", "wallpaper picture black crop darken dim photo") {
        Block("Background") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in Backdrop.entries) Chip(look.backdrop == option, { if (option == Backdrop.Picture && look.picture == null) cropper.pick() else onLook(look.copy(backdrop = option)) }, { Text(option.title) })
            }
            unreadable?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (look.backdrop == Backdrop.Picture) Row {
                TextButton(cropper.pick, contentPadding = PaddingValues(0.dp)) { Text("Choose another picture") }
                TextButton({ look.picture?.let(whole)?.let { cropper.again(it.first, it.second) } }, Modifier.padding(start = 16.dp)) { Text("Crop it") }
            }
            if (look.backdrop == Backdrop.Black && look.theme == null) Chip(look.tint, { onLook(look.copy(tint = !look.tint)) }, { Text("Color the menus like the phone's wallpaper") })
            if (look.backdrop != Backdrop.Black) {
                Text("Darken it, ${(look.dim * 100).roundToInt()}%", color = quiet, style = MaterialTheme.typography.labelLarge)
                Slide(look.dim, { onLook(look.copy(dim = it)) }, "Darken the background", 0f..(.85f))
            }
        }
    }

    add(SettingsPart.Icons, "App icons", "Ready-made looks", "line icons brand neon mono original style") {
        Block("Ready-made looks") {
            if (samples.isNotEmpty()) Samples(samples, Modifier.padding(vertical = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (mix in IconMix.entries) mix.apply(look).let { to -> Chip(to == look, { onLook(to) }, { Text(mix.title) }) } }
        }
    }
    add(SettingsPart.Icons, "App icons", "Turn app logos into line icons", "outline art trace detail drawing") {
        Column {
            Toggle("Turn app logos into line icons", "Each logo is broken down into lines in its own colors. Hold an app to change or undo it for that one.", look.lines, 20.dp) { onLook(look.copy(lines = it)) }
            if (look.lines) Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) {
                Only(look.linesOnly) { onLook(look.copy(linesOnly = it)) }
                Text("Detail, ${(look.detail * 100).roundToInt()}%", color = quiet, style = MaterialTheme.typography.labelLarge)
                Slide(look.detail, { onLook(look.copy(detail = (it * 20).roundToInt() / 20f)) }, "Detail", 0f..1f)
            }
        }
    }
    add(SettingsPart.Icons, "App icons", "Color of app logos", "brand theme tint shading mono gradient") {
        Block("Color of app logos", "Only the logo, not what is behind it.") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (option in LogoPaint.entries) Chip(look.logos == option, { onLook(look.copy(logos = option)) }, { Text(option.title) }) }
            if (look.logos == LogoPaint.Chosen) BlendChoice(look.logoBlend, LocalSkin.current.theme, Paints, "Logos: ") { onLook(look.copy(logoBlend = it)) }
            if (look.logos != LogoPaint.Own) {
                Toggle("Keep light and dark places", "For logos with details, which would turn into one flat shape.", look.shaded, 0.dp) { onLook(look.copy(shaded = it)) }
                Only(look.logosOnly) { onLook(look.copy(logosOnly = it)) }
            }
        }
    }
    add(SettingsPart.Icons, "App icons", "Background of every app icon", "zoom gradient color") { Link("Background of every app icon", "A color, gradient and zoom for all apps you haven't changed yourself.", "palette", 0xFFE5774B, onClick = actions.icons) }
    add(SettingsPart.Icons, "Drawn by WorkspaceHub", "WorkspaceHub's own icons", "camera clock files calculator symbols") { Toggle("WorkspaceHub's own icons", "For basic apps such as the camera, clock and files. The clock shows the real time.", look.symbols, 20.dp) { onLook(look.copy(symbols = it)) } }
    add(SettingsPart.Icons, "Drawn by WorkspaceHub", "How icons are drawn", "lines two-tone filled thickness color") {
        Block("How icons are drawn", "Also for logos turned into lines, buttons and the menu.") {
            Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { for (name in listOf("calculator", "files", "camera", "message-dots", "calendar")) Box(Modifier.size(48.dp).clipHex()) { GlyphBadge(name) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (option in SymbolDraw.entries) Chip(look.draw == option, { onLook(look.copy(draw = option)) }, { Text(option.title) }) }
            // Choosing one of these takes back a color set for them on the theme page.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in SymbolLook.entries) Chip(Area.Symbols !in look.areas && look.symbolLook == option, { onLook(look.copy(symbolLook = option, areas = look.areas - Area.Symbols)) }, { Text(option.title) })
            }
            Text("Line thickness", color = quiet, style = MaterialTheme.typography.labelLarge)
            Slide(look.line, { onLook(look.copy(line = (it * 10).roundToInt() / 10f)) }, "Line thickness", 1f..3f)
        }
    }

    add(SettingsPart.Home, "Hexagons", "Use as my home screen", "default launcher") { Toggle("Use as my home screen", "What the Home button opens.", isDefaultHome, 20.dp, onChange = actions.home) }
    add(SettingsPart.Home, "Hexagons", "Second ring on the home tab", "more hexagons bigger") { Toggle("Second ring on the home tab", "Twelve more hexagons around the first six. What you put there is kept if you turn this off.", look.twoRings, 20.dp) { onLook(look.copy(twoRings = it)) } }
    add(SettingsPart.Home, "Hexagons", "Shine on hexagons", "light edge 3d") { Toggle("Shine on hexagons", "A line of light along the edge of each hexagon.", look.shine, 20.dp) { onLook(look.copy(shine = it)) } }
    add(SettingsPart.Home, "Side menu", "Side menu as hexagons", "grid list drawer") { Toggle("Side menu as hexagons", "Instead of a list.", look.menuGrid, 20.dp) { onLook(look.copy(menuGrid = it)) } }

    add(SettingsPart.Apps, "When you close an app", "Stay on All apps and Projects", "back home") { Toggle("Stay on All apps and Projects", "They are still there when you close an app. Pressing Home again goes to the home tab.", look.stay, 20.dp) { onLook(look.copy(stay = it)) } }
    add(SettingsPart.Apps, "When you close an app", "Show an app's workspace when you close it", "behind") { Toggle("Show an app's workspace when you close it", "For apps that have one, when you open them from the home tab or a workspace.", look.behind, 20.dp) { onLook(look.copy(behind = it)) } }
    add(SettingsPart.Apps, "Workspaces", "Give every app a workspace", "automatic") { Toggle("Give every app a workspace", "One is made the first time you open an app.", look.autoWorkspace, 20.dp) { onLook(look.copy(autoWorkspace = it)) } }

    add(SettingsPart.People, "Pictures", "Find pictures for all contacts", "photo face profile whatsapp viber") { Link("Find pictures for all contacts", "Takes them from your phone's contacts for everyone on your hexagons.", "user", 0xFFC94F8D, onClick = actions.faces) }
    add(SettingsPart.People, "Pictures", "A picture from a chat app", "whatsapp viber telegram profile share photo") {
        Block("A picture from a chat app", "Open the picture in that app, press Share and choose “Use in WorkspaceHub”. If the app has no Share button, take a screenshot and share that, then crop it.") {}
    }

    add(SettingsPart.Help, "If something goes wrong", "Offer help when it freezes", "stuck restart") { Toggle("Offer help when it freezes", "A window lets you restart WorkspaceHub or go back to your normal home screen.", look.watch, 20.dp) { onLook(look.copy(watch = it)) } }
    add(SettingsPart.Help, "If something goes wrong", "Crash log", "report error share") { Link("Crash log", "What went wrong and when, to read or share.", "bug", 0xFF35A9C9, onClick = actions.troubles) }
    add(SettingsPart.Help, "About", "Version", "about license tabler") {
        Block("Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}", "Icon library by Tabler (MIT License). Built-in fonts under the SIL Open Font License.") {}
    }
    return parts.values.flatten()
}

/** A drawing on a rounded square in a color of its own. */
@Composable
private fun Badge(glyph: String, color: Long) = Box(
    Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(lerp(Color(color), Color.White, .14f), lerp(Color(color), Color.Black, .2f)))), Alignment.Center,
) { Glyphs.find(glyph)?.let { GlyphIcon(it, 25.dp, Color.White) } }

/** A row that leads somewhere. */
@Composable
fun Link(title: String, about: String, glyph: String, color: Long, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.clickable(role = Role.Button, onClick = onClick).fillMaxWidth().heightIn(min = 74.dp).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Badge(glyph, color)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.headlineSmall)
}

/** A switch with a few words about it, [side] away from the sides. */
@Composable
fun Toggle(title: String, about: String, on: Boolean, side: Dp = 16.dp, glyph: String? = null, color: Long = 0, onChange: (Boolean) -> Unit) = Row(
    Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange).fillMaxWidth().padding(horizontal = side, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (glyph != null) Box(Modifier.padding(end = 16.dp)) { Badge(glyph, color) }
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(about, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    Flip(on)
}
