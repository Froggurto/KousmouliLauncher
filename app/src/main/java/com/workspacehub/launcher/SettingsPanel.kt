package com.workspacehub.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
    Look("Look", "Themes, colors, buttons, background and font", "palette", 0xFF7A63E8),
    Icons("Icons", "Logo colors, thickness and backgrounds", "hexagons", 0xFFE5774B),
    Feel("Shape and movement", "Size, spacing, height, tilt and speed", "adjustments", 0xFFE0A83A),
    Home("Home screen and menu", "Rings, opening animation, gestures and the side menu", "home", 0xFF2F8FE0),
    Disks("All apps and folders", "Layout, animation, middle button and spacing", "chart-pie", 0xFF8F5BD6),
    Rest("Hide everything", "Pull down for only the background, with a clock and a lock", "eye-off", 0xFF5C6FD6),
    Apps("Opening apps", "Workspaces behind apps, hidden and locked apps", "rocket", 0xFF2FA866),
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
    val presets: () -> Unit = {}, val safe: () -> Unit = {}, val model: LauncherViewModel? = null, val unlocked: (String, () -> Unit) -> Unit = { _, run -> run() }, val palettes: () -> Unit = {}, val calendar: () -> Unit = {}, val themes: () -> Unit = {},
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
            Column(Modifier.verticalScroll(keptScroll("part $part")).padding(horizontal = 16.dp).padding(bottom = 24.dp)) { Groups(all.filter { it.part == part }) }
        }
    }
    var query by kept("settings search", "")
    Column(Modifier.fillMaxSize().verticalScroll(keptScroll("settings")).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
        Text("Settings", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMedium)
        TextField(
            query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search settings") }, singleLine = true, shape = CircleShape,
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            trailingIcon = { if (query.isNotEmpty()) SignButton({ query = "" }) { Icon(painterResource(R.drawable.ic_close), "Clear search") } },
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
        Card { Link("Themes", "Ready-made ones and your own.", "brush", 0xFFE07A3A, onClick = actions.themes) }
        Card { Link("Presets and backup", "Layouts and backups, and files of those and of themes.", "wand", 0xFFD9534A, onClick = actions.presets) }
        for (one in SettingsPart.entries) Tab(hint = Color(one.color)) { Link(one.title, one.about, one.glyph, one.color) { onPart(one) } }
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
private fun Card(content: @Composable ColumnScope.() -> Unit) = Tab(content = content)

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
    /** The same for a choice that may be none at all. */
    var picked by remember { mutableStateOf<Pair<Set<String>, (Set<String>) -> Unit>?>(null) }
    picked?.let { (now, then) -> AppsDialog(apps, now, "Save", { picked = null }, least = 0) { picked = null; then(it) } }
    @Composable fun Only(only: Set<String>?, then: (Set<String>?) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (only == null) "All apps" else "${only.size} of ${apps.size} apps", Modifier.weight(1f), quiet, style = MaterialTheme.typography.bodyMedium)
        WordButton({ choosing = only to then }) { Text("Choose which") }
    }
    val parts = SettingsPart.entries.associateWith { part -> ArrayList<Setting>() }
    fun add(part: SettingsPart, group: String, title: String, words: String = "", content: @Composable () -> Unit) { parts[part]!! += Setting(part, group, title, words, content) }

    add(SettingsPart.Look, "Themes", "Themes", "theme make own random palette kousmouli style ready-made") { Link("Themes", "Ready-made ones and your own, with colors for each app.", "brush", 0xFFE07A3A, onClick = actions.themes) }
    add(SettingsPart.Look, "Colors and font", "Theme and colors", "gradient vibrancy menu buttons pages dark black saved mix") { Link("Theme and colors", "One color or gradient for everything, or a different one for each part.", "palette", 0xFF7A63E8, onClick = actions.theme) }
    add(SettingsPart.Look, "Colors and font", "Palettes", "colors share import install glass gradients recent saved") { Link("Palettes", "Which colors are on offer, and palettes from other people.", "color-swatch", 0xFF2FA866, onClick = actions.palettes) }
    add(SettingsPart.Look, "Colors and font", "Font", "text size letters writing") { Link("Font", "The font and size of everything Kousmouli writes.", "writing", 0xFFD99A26, onClick = actions.font) }
    add(SettingsPart.Look, "Buttons", "Buttons", "hexagon 3d height round color idle unselected not selected chosen chips") {
        Block("Buttons", "All buttons look like this, on every page.") {
            var option by remember { mutableIntStateOf(0) }
            FlowRow(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
                MainButton({}) { Text("Main") }
                SideButton({}) { Text("Quieter") }
                listOf("One", "Two").forEachIndexed { i, name -> Chip(option == i, { option = i }, { Text(name) }) }
            }
            Measure("Height", look.buttonHeight, Look.BUTTON_HEIGHT, Steps.button, "Height of buttons", { "${(it * 2).roundToInt() / 2f} dp" }) { onLook(look.copy(buttonHeight = (it * 2).roundToInt() / 2f)) }
            Toggle("Their own roundness", "Otherwise they are as round as the hexagons.", look.buttonCorner != null, 0.dp) { onLook(look.copy(buttonCorner = if (it) look.feel.corner else null)) }
            look.buttonCorner?.let { now -> Measure("Roundness", now, Feel.CORNER, Steps.corner, "Roundness of buttons") { onLook(look.copy(buttonCorner = (it * 50).roundToInt() / 50f)) } }
            val skin = LocalSkin.current
            BlendChoice(look.areas[Area.Buttons]?.own?.takeIf { look.fill(Area.Buttons).from == From.Own }, skin.buttons ?: Blend(MaterialTheme.colorScheme.primary), null, "Buttons: ", "Main and chosen", "As in Theme and colors") { onLook(look.copy(areas = if (it == null) look.areas - Area.Buttons else look.areas + (Area.Buttons to Fill(From.Own, it)))) }
            BlendChoice(look.areas[Area.Idle]?.own?.takeIf { look.fill(Area.Idle).from == From.Own }, idleBlend(), null, "Not chosen: ", "Not chosen and quieter", "Toned down by itself") { onLook(look.copy(areas = if (it == null) look.areas - Area.Idle else look.areas + (Area.Idle to Fill(From.Own, it)))) }
        }
    }
    add(SettingsPart.Look, "Background", "Background", "wallpaper picture black crop darken dim photo") {
        Block("Background") {
            Pick("Behind the hexagons", Backdrop.entries, look.backdrop, { it.title }) { option -> if (option == Backdrop.Picture && look.picture == null) cropper.pick() else onLook(look.copy(backdrop = option)) }
            unreadable?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (look.backdrop == Backdrop.Picture) Row {
                WordButton(cropper.pick) { Text("Choose another picture") }
                WordButton({ look.picture?.let(whole)?.let { cropper.again(it.first, it.second) } }, Modifier.padding(start = 16.dp)) { Text("Crop it") }
            }
            if (look.backdrop == Backdrop.Black && look.theme == null) Chip(look.tint, { onLook(look.copy(tint = !look.tint)) }, { Text("Color the menus like the phone's wallpaper") })
            if (look.backdrop != Backdrop.Black) {
                Measure("Darken it", look.dim, 0f..(.85f), Steps.dim, "Darken the background") { onLook(look.copy(dim = it)) }
            }
        }
    }

    if (look.themed) add(SettingsPart.Icons, "App icons", "Your theme decides", "theme random kousmouli") { Link("Your theme decides", "${look.themeName?.let { "“$it”" } ?: "Your look"} gives each app its colors. What you choose for all apps below takes over from it.", "brush", 0xFFE07A3A, onClick = actions.themes) }
    if (look.themed && actions.model != null) add(SettingsPart.Icons, "App icons", "Shuffle colors", "random other") {
        Block("Shuffle colors", if (look.dice.on) "For every app whose colors you didn't choose yourself." else "For basic apps and logos that are only white, gray or black.") { SideButton(actions.model::shuffle) { Text("Shuffle") } }
    }
    if (look.duo) add(SettingsPart.Icons, "App icons", "Icons of projects too", "github") { Toggle("Icons of projects too", "Otherwise they keep their own colors.", look.duoProjects, 20.dp) { onLook(look.copy(duoProjects = it)) } }
    actions.model?.let { model ->
        val locks = apps.count { it.key in model.iconLocks }
        add(SettingsPart.Icons, "App icons", "Locked icons", "keep protect") { Link("Locked icons", (if (locks == 0) "None" else if (locks == 1) "1 app" else "$locks apps") + ". They keep their icon, colors and background in every theme. You can also hold an app to lock it.", "shield", 0xFF7A63E8) { picked = model.iconLocks.filter { key -> apps.any { it.key == key } }.toSet() to { chosen -> model.lockIcons(chosen + model.iconLocks.filter { key -> apps.none { it.key == key } }) } } }
    }
    add(SettingsPart.Icons, "App icons", "Ready-made looks", "brand mono original style") {
        Block("Ready-made looks") {
            if (samples.isNotEmpty()) Samples(samples, Modifier.padding(vertical = 6.dp))
            Pick("Look of app icons", IconMix.entries, IconMix.entries.find { it.apply(look) == look }, { it.title }) { onLook(it.apply(look)) }
        }
    }
    add(SettingsPart.Icons, "App icons", "Thickness of app logos", "width stroke letter bold thin weight") {
        Block("Thickness of app logos", "For logos made of a letter or strokes. Hold an app to change only that one.") { Measure("Thickness", look.weight, -1f..1f, Steps.weight, "Thickness of app logos", ::signed) { onLook(look.copy(weight = (it * 10).roundToInt() / 10f)) } }
    }
    add(SettingsPart.Icons, "App icons", "Color of app logos", "brand theme tint shading mono gradient") {
        Block("Color of app logos", "Only the logo, not what is behind it.") {
            Pick("Logos", LogoPaint.entries, look.logos, { it.title }) { onLook(look.copy(logos = it, duo = false, dice = look.dice.copy(logo = null))) }
            if (look.logos == LogoPaint.Chosen) BlendChoice(look.logoBlend, LocalSkin.current.theme, Paints, "Logos: ") { onLook(look.copy(logoBlend = it)) }
            if (look.logos != LogoPaint.Own) {
                Toggle("Keep light and dark places", "For logos with details, which would turn into one flat shape.", look.shaded, 0.dp) { onLook(look.copy(shaded = it)) }
                Only(look.logosOnly) { onLook(look.copy(logosOnly = it)) }
            }
        }
    }
    add(SettingsPart.Icons, "App icons", "Background of every app icon", "zoom gradient color") { Link("Background of every app icon", "A color, gradient and zoom for all apps you haven't changed yourself.", "palette", 0xFFE5774B, onClick = actions.icons) }
    add(SettingsPart.Icons, "Drawn by Kousmouli", "Kousmouli's own icons", "camera clock files calculator symbols") { Toggle("Kousmouli's own icons", "For basic apps such as the camera, clock and files. The clock shows the real time.", look.symbols, 20.dp) { onLook(look.copy(symbols = it)) } }
    add(SettingsPart.Icons, "Drawn by Kousmouli", "How icons are drawn", "lines two-tone filled thickness color") {
        Block("How icons are drawn", "Also for buttons and the menu.") {
            Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { for (name in listOf("calculator", "files", "camera", "message-dots", "calendar")) Box(Modifier.size(48.dp).clipHex()) { GlyphBadge(name) } }
            Pick("Style", SymbolDraw.entries, look.draw, { it.title }) { onLook(look.copy(draw = it)) }
            // Choosing one of these takes back a color set for them on the theme page.
            Pick("Colors", SymbolLook.entries, look.symbolLook.takeIf { Area.Symbols !in look.areas }, { it.title }, none = "Chosen in Theme and colors") { onLook(look.copy(symbolLook = it, areas = look.areas - Area.Symbols)) }
            Measure("Line thickness", look.line, 1f..3f, Steps.line, shown = { "${(it * 10).roundToInt() / 10f}" }) { onLook(look.copy(line = (it * 10).roundToInt() / 10f)) }
        }
    }

    val model = actions.model
    if (model != null) add(SettingsPart.Look, "Day and night", "Another look at night", "dark mode schedule evening") {
        Block("Another look at night", if (model.dusk == Dusk.Never) null else "Everything in Look, Icons and Shape is kept apart for day and night. Now you are changing the one for the ${if (model.night) "night" else "day"}.") {
            Pick("Change", Dusk.entries, model.dusk, { it.title }) { model.setDusk(it) }
            if (model.dusk == Dusk.Hours) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Pick("From", (0..23).toList(), model.nightFrom, { "$it:00" }, Modifier.weight(1f)) { model.setDusk(Dusk.Hours, from = it) }
                Pick("Until", (0..23).toList(), model.nightTo, { "$it:00" }, Modifier.weight(1f)) { model.setDusk(Dusk.Hours, until = it) }
            }
        }
    }
    add(SettingsPart.Feel, "All at once", "Overall feel", "calm playful snappy compact chunky flat static preset") { Block("Overall feel") { FeelPick(look, onLook) } }
    fun measure(group: String, title: String, words: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: List<Pair<String, Float>>, about: String? = null, change: Feel.(Float) -> Feel) = add(SettingsPart.Feel, group, title, words) {
        Block(title, about) { Measure("Amount", value, range, steps, title) { onLook(look.copy(feel = look.feel.change((it * 50).roundToInt() / 50f))) } }
    }
    add(SettingsPart.Feel, "Shape", "Sides of hexagons and buttons", "3d light shadow shade color top edge") { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Pick("Sides of hexagons and buttons", Sides.entries, look.sides, { it.title }) { onLook(look.copy(sides = it)) } } }
    look.feel.run {
        measure("Shape", "Size", "big small hexagons home", size, Feel.SIZE, Steps.size, "On the home tab. Workspaces zoom with two fingers.") { copy(size = it) }
        measure("Shape", "Space between", "gap spacing close apart", gap, Feel.GAP, Steps.gap) { copy(gap = it) }
        measure("Shape", "Roundness", "corners sharp soft circle", corner, Feel.CORNER, Steps.corner) { copy(corner = it) }
        measure("Shape", "Height", "3d tall flat blocks thick", height, Feel.HEIGHT, Steps.height) { copy(height = it) }
        measure("Movement", "Tilt", "lean static gentle 3d perspective", lean, Feel.LEAN, Steps.lean, "How far it leans toward your finger.") { copy(lean = it) }
        measure("Movement", "Wobble", "jelly bounce spring rock", wobble, Feel.WOBBLE, Steps.wobble, "How long it rocks after you let go.") { copy(wobble = it) }
        measure("Movement", "Speed of pages and menus", "animation fast slow instant", speed, Feel.SPEED, Steps.speed) { copy(speed = it) }
    }

    add(SettingsPart.Feel, "Under your finger", "Bring the app under your finger to the middle", "snap center follow hover") { Toggle("Bring the app under your finger to the middle", "When your finger rests on it for a moment while sliding. It works with Slide to open on or off: when that is off, the app stays in the middle until you tap it.", look.snap, 20.dp) { onLook(look.copy(snap = it)) } }

    run {
        val page = SettingsPart.Rest
        add(page, "Hiding", "Pull down to hide everything", "clean background enjoy shelf") { Toggle("Pull down to hide everything", "From just below the status bar. Swipe up anywhere to bring it all back. On the home tab a swipe down anywhere does the same, unless you choose something else for it.", look.hiding, 20.dp) { onLook(look.copy(hiding = it)) } }
        if (look.hiding) add(page, "Hiding", "Where the pull can start", "height zone distance top") { Block("Where the pull can start", "How far below the status bar. Further down, a swipe does what you chose for it.") { Measure("Down to", look.hideZone, 60f..500f, Steps.zone, "Where the pull can start", { "${it.roundToInt()} dp" }) { onLook(look.copy(hideZone = (it / 10).roundToInt() * 10f)) } } }
        if (model != null) add(page, "Hiding", "Try it", "") { Link("Try it now", "Hides everything until you swipe up.", "eye-off", 0xFF5C6FD6) { model.rest(true) } }
        add(page, "Background", "Blur of the background", "blurry sharp focus dim darken") {
            Block("Blur of the background", if (look.backdrop == Backdrop.Picture) null else "For a picture you choose in Look. Android doesn't let Kousmouli read the phone's own wallpaper.") {
                if (look.backdrop == Backdrop.Picture) {
                    Measure("With the icons there", look.showBlur, 0f..1f, Steps.glass) { onLook(look.copy(showBlur = (it * 20).roundToInt() / 20f)) }
                    Measure("With everything hidden", look.hideBlur, 0f..1f, Steps.glass) { onLook(look.copy(hideBlur = (it * 20).roundToInt() / 20f)) }
                }
                if (look.backdrop != Backdrop.Black) Measure("Darken it while hidden", look.hideDim, 0f..(.85f), Steps.dim) { onLook(look.copy(hideDim = (it * 20).roundToInt() / 20f)) }
            }
        }
        add(page, "Lock", "A lock to pull down", "secure child keep hidden") { Toggle("A lock to pull down", "Pull down again while everything is hidden and press the hexagon. Until you do that again, nothing comes back. This only locks Kousmouli, not your phone.", look.lock, 20.dp) { onLook(look.copy(lock = it)) } }
        if (look.lock) add(page, "Lock", "Ask for your fingerprint or PIN", "security password unlock") { Toggle("Ask for your fingerprint or PIN", "Before it unlocks.", look.lockAsk, 20.dp) { onLook(look.copy(lockAsk = it)) } }
        add(page, "Clock", "Show the time", "clock lock screen text") { Toggle("Show the time", "In plain large numbers, while everything is hidden. It moves a little every minute to protect the screen.", look.clock, 20.dp) { onLook(look.copy(clock = it)) } }
        if (look.clock) {
            add(page, "Clock", "Look of the clock", "font size place color position") {
                val fonts = listOf(FontChoice("Same as everywhere", null)) + Fonts.own
                val faces = remember { fonts.associateWith { Fonts.family(context, it.key) } }
                Block("Look of the clock") {
                    Box(Modifier.fillMaxWidth().height(210.dp).clip(CardShape).background(Brush.linearGradient(listOf(Color(0xFF25304A), Color(0xFF6A4A63))))) { RestClock(look.copy(clockAt = .5f, clockSize = look.clockSize.coerceAtMost(1f), clockEvent = false), true) }
                    Measure("Size", look.clockSize, .5f..1.8f, Steps.clock, "Size of the clock") { onLook(look.copy(clockSize = (it * 20).roundToInt() / 20f)) }
                    Measure("Height", look.clockAt, 0f..1f, Steps.place, "Height of the clock") { onLook(look.copy(clockAt = (it * 50).roundToInt() / 50f)) }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Pick("Side", ClockSide.entries, look.clockSide, { it.title }, Modifier.weight(1f)) { onLook(look.copy(clockSide = it)) }
                        Pick("Clock font", fonts, fonts.find { it.key == look.clockFont }, { it.title }, Modifier.weight(1f), lead = { Text("12", fontFamily = faces[it]) }) { onLook(look.copy(clockFont = it.key)) }
                    }
                    BlendChoice(look.clockColor, Blend(-1), null, "Clock: ", "Color of the clock", autoName = "White") { onLook(look.copy(clockColor = it)) }
                }
            }
            add(page, "Clock", "Show the date", "day month") { Toggle("Show the date", "Under the time.", look.clockDate, 20.dp) { onLook(look.copy(clockDate = it)) } }
            add(page, "Clock", "Show what is next in your calendar", "event appointment") { Toggle("Show what is next in your calendar", "Within a week. Android asks whether Kousmouli may read your calendar.", look.clockEvent, 20.dp) { on -> if (on) actions.calendar(); onLook(look.copy(clockEvent = on)) } }
        }
    }

    for (gesture in Gesture.entries) add(SettingsPart.Home, "Gestures on the home tab", gesture.title, "swipe gesture tap double notification search") {
        var picking by remember { mutableStateOf(false) }
        val now = look.deed(gesture)
        val deeds = Deed.all + model?.workspaces.orEmpty().map { Deed("grid/${it.id}", it.name) }
        fun set(to: String) = onLook(look.copy(gestures = if (to == gesture.usual) look.gestures - gesture else look.gestures + (gesture to to)))
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Pick(gesture.title, deeds, deeds.find { it.id == now }, { it.title }, none = apps.find { now == "app:${it.key}" }?.let { "Open ${it.label}" } ?: "Nothing", more = "Open an app…" to { picking = true }) { set(it.id) } }
        if (picking) AppPick(apps, { picking = false }) { picking = false; set("app:${it.key}") }
    }

    add(SettingsPart.Home, "Hexagons", "Use as my home screen", "default launcher") { Toggle("Use as my home screen", "What the Home button opens.", isDefaultHome, 20.dp, onChange = actions.home) }
    for (ring in 0..HOME_RINGS) {
        val name = if (ring == 0) "Middle hexagon" else "Ring $ring"
        val on = ring in look.rings
        add(SettingsPart.Home, "Rings of the home tab", name, "rings first second third fourth fifth center more hexagons bigger size spacing remove") {
            Toggle(name, if (on && look.rings.size == 1) "The last one that shows, so it stays." else if (ring == 0) "One hexagon in the center." else "${6 * ring} hexagons. What you put there is kept while it is off.", on, 20.dp) {
                if (it) onLook(look.copy(rings = look.rings + ring)) else if (look.rings.size > 1) onLook(look.copy(rings = look.rings - ring))
            }
            if (on) Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp)) {
                Measure("Size", look.sizeOf(ring), Look.RING_SIZE, Steps.ringSize, "Size of ${name.lowercase()}") { onLook(look.copy(ringSize = look.ringSize + (ring to (it * 20).roundToInt() / 20f))) }
                if (ring > 0) Measure("Distance from the middle", look.gapOf(ring), Look.RING_GAP, Steps.ringGap, "Distance of ${name.lowercase()}") { onLook(look.copy(ringGap = look.ringGap + (ring to (it * 20).roundToInt() / 20f))) }
            }
        }
    }
    add(SettingsPart.Home, "Rings of the home tab", "About widgets and rings", "even aligned") { Block("With a widget on the home tab", "Widgets cover several rings, so while there is one the sizes and distances above wait and all rings line up evenly.") {} }

    add(SettingsPart.Home, "Gestures on the home tab", "How easily a swipe counts", "sensitivity trigger smooth swipe light") {
        Block("How easily a swipe counts", "On the home tab and in All apps.") { Measure("Swipe", look.swipe, Look.SWIPE, Steps.swipe, "How easily a swipe counts") { onLook(look.copy(swipe = (it * 10).roundToInt() / 10f)) } }
    }
    add(SettingsPart.Home, "Gestures on the home tab", "Slide to open on the home tab", "let go release press tap hold folder") { Toggle("Slide to open on the home tab", "Rest your finger a moment, slide to a hexagon and let go. Off means only a tap opens. Letting go on empty space never opens anything. Also for folders and centered workspaces.", look.slideHome, 20.dp) { onLook(look.copy(slideHome = it)) } }

    /** How a group of hexagons comes in. */
    @Composable fun ShowChoice(now: Show, name: String, set: (Show) -> Unit) {
        Pick("Style", Entrance.entries, now.style, { it.title }) { set(now.copy(style = it)) }
        if (now.style == Entrance.None) return
        Pick("Order", Turns.entries, now.turns, { it.title }) { set(now.copy(turns = it)) }
        fun ms(value: Float) = "${value.roundToInt()} ms"
        fun ten(value: Float) = (value / 10).roundToInt() * 10f
        Measure("From one to the next", now.pace, Show.PACE, Steps.pace, "Time between hexagons $name", ::ms) { set(now.copy(pace = (it / 5).roundToInt() * 5f)) }
        Measure("Time for each", now.each, Show.EACH, Steps.each, "Time for each hexagon $name", ::ms) { set(now.copy(each = ten(it))) }
        Measure("All of it takes at most", now.most, Show.MOST, Steps.most, "Longest time $name", { "${(it / 100).roundToInt() / 10f} s" }) { set(now.copy(most = (it / 100).roundToInt() * 100f)) }
    }
    add(SettingsPart.Home, "Opening animation", "How the home tab appears", "animation random float roll drop pop entrance") {
        Block("How the home tab appears", "Touching the screen finishes it at once.") { ShowChoice(look.showHome, "on the home tab") { onLook(look.copy(showHome = it)) } }
    }
    add(SettingsPart.Home, "Opening animation", "Move when an app closes", "animation return back again") { Toggle("Move when an app closes", "They are there at once, and grow into place very quickly.", look.showAgain, 20.dp) { onLook(look.copy(showAgain = it)) } }

    val disk = look.disk
    fun disk(change: DiskLook.() -> DiskLook) = onLook(look.copy(disk = disk.change()))
    fun tenths(value: Float) = (value * 10).roundToInt() / 10f
    add(SettingsPart.Disks, "Layout", "How your apps are laid out", "disk pie chart folders honeycomb genre color view layout") {
        Block("How your apps are laid out") {
            Pick("Layout", AppsView.entries, disk.view, { it.title }) { disk { copy(view = it) } }
            Text(disk.view.about, color = quiet, style = MaterialTheme.typography.bodyMedium)
            if (disk.view == AppsView.Disks || disk.view == AppsView.Folders) {
                Pick("Rings on a disk, at most", (1..6).toList(), disk.rings, { "$it, for ${roomIn(it)} hexagons" }) { disk { copy(rings = it) } }
                Pick("From one disk to the next", DiskTurn.entries, disk.turn, { it.title }) { disk { copy(turn = it) } }
            }
        }
    }
    add(SettingsPart.Disks, "Layout", "Size and space in All apps", "padding sides top bottom margin minimum size") {
        Block("Size and space", "For All apps only.") {
            fun dp(value: Float) = "${value.roundToInt()} dp"
            if (disk.view != AppsView.Honeycomb) {
                Measure("Size of hexagons", disk.size, DiskLook.SIZE, Steps.disk, "Size of hexagons in All apps") { disk { copy(size = (it * 20).roundToInt() / 20f) } }
                Measure("Never smaller than", disk.least, DiskLook.LEAST, Steps.least, "Smallest hexagon in All apps", ::dp) { disk { copy(least = it.roundToInt().toFloat()) } }
            }
            Measure("Space at the sides", disk.sides, DiskLook.PAD, Steps.pad, shown = ::dp) { disk { copy(sides = it.roundToInt().toFloat()) } }
            Measure("Space at the top", disk.top, DiskLook.PAD, Steps.pad, shown = ::dp) { disk { copy(top = it.roundToInt().toFloat()) } }
            Measure("Space at the bottom", disk.bottom, DiskLook.PAD, Steps.pad, shown = ::dp) { disk { copy(bottom = it.roundToInt().toFloat()) } }
        }
    }
    add(SettingsPart.Disks, "Layout", "Slices and names", "pie label letters gap tint legend") {
        Block("Slices", "A to Z and the pie are cut into these. Neighboring letters share one when they have few apps.") { Measure("Space between slices", disk.gap, DiskLook.GAP, Steps.slices) { disk { copy(gap = (it * 20).roundToInt() / 20f) } } }
        Toggle("Name at each slice", "The letters, genre or color, around the edge.", disk.labels, 20.dp) { disk { copy(labels = it) } }
        Toggle("Color behind each slice", "", disk.tint, 20.dp) { disk { copy(tint = it) } }
        Toggle("Name under every app", "Otherwise you see it when you touch one, or when they are large.", disk.names, 20.dp) { disk { copy(names = it) } }
    }
    add(SettingsPart.Disks, "Opening an app", "Slide to open in All apps", "let go release press tap") { Toggle("Slide to open in All apps", "Rest your finger a moment, slide to an app and let go. Off means only a tap opens.", look.slideApps, 20.dp) { onLook(look.copy(slideApps = it)) } }
    add(SettingsPart.Disks, "Animation", "How apps roll out", "animation speed roll unroll clockwise order style time") {
        Block("How apps roll out") {
            ShowChoice(look.showApps, "in All apps") { onLook(look.copy(showApps = it)) }
            if (disk.turn == DiskTurn.Roll) Measure("Rolling back up takes at most", disk.back, DiskLook.BACK, Steps.back, shown = { "${it.roundToInt()} ms" }) { disk { copy(back = (it / 20).roundToInt() * 20f) } }
        }
    }
    add(SettingsPart.Disks, "Animation", "Start close to the middle", "zoom in out") {
        Toggle("Start close to the middle", "Then back away while the apps roll out.", disk.zoom, 20.dp) { disk { copy(zoom = it) } }
        if (disk.zoom) Box(Modifier.padding(horizontal = 20.dp)) { Measure("Backing away takes", disk.zoomTime, DiskLook.ZOOM, Steps.most, shown = { "${tenths(it / 1000)} s" }) { disk { copy(zoomTime = (it / 100).roundToInt() * 100f) } } }
    }
    /** What a middle hexagon does when it is tapped and held, other than going to [here], the page it is on. */
    @Composable fun HubDeeds(here: String, tap: String, hold: String, onTap: (String) -> Unit, onHold: (String) -> Unit) {
        val deeds = Deed.all.filter { it.id != here && (here != "apps" || it.id != "search") } + model?.workspaces.orEmpty().map { Deed("grid/${it.id}", it.name) }
        var forHold by remember { mutableStateOf<Boolean?>(null) }
        fun nameless(id: String) = apps.find { id == "app:${it.key}" }?.let { "Open ${it.label}" } ?: "Nothing"
        Pick("When you tap it", deeds, deeds.find { it.id == tap }, { it.title }, none = nameless(tap), more = "Open an app…" to { forHold = false }) { onTap(it.id) }
        Pick("When you hold it", deeds, deeds.find { it.id == hold }, { it.title }, none = nameless(hold), more = "Open an app…" to { forHold = true }) { onHold(it.id) }
        forHold?.let { held -> AppPick(apps, { forHold = null }) { forHold = null; if (held) onHold("app:${it.key}") else onTap("app:${it.key}") } }
    }
    add(SettingsPart.Disks, "Middle hexagon", "Middle hexagon of All apps", "hub center button home decoration icon hold tap") {
        Toggle("Show it", "The one that the others roll out of.", disk.hub, 20.dp) { disk { copy(hub = it) } }
        if (disk.hub) Block("What it does") {
            var drawing by remember { mutableStateOf(false) }
            HubDeeds("apps", disk.hubTap, disk.hubHold, { disk { copy(hubTap = it) } }, { disk { copy(hubHold = it) } })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clipHex()) { GlyphBadge(disk.hubIcon) }
                WordButton({ drawing = true }, Modifier.padding(start = 12.dp)) { Text("Choose an icon") }
            }
            Text("Its color is in Look, Theme and colors, under “${Area.Hub.title}”. With “Nothing” for both it is only decoration.", color = quiet, style = MaterialTheme.typography.bodyMedium)
            if (drawing) GlyphPicker(disk.hubIcon, { drawing = false }) { drawing = false; disk { copy(hubIcon = it.key) } }
        }
    }
    add(SettingsPart.Disks, "Folders", "How folders open", "folder roll size speed animation") {
        Block("How folders open", "Everywhere: on the home tab, in workspaces and in All apps.") {
            Measure("Size of hexagons", disk.folderSize, DiskLook.SIZE, Steps.disk, "Size of hexagons in folders") { disk { copy(folderSize = (it * 20).roundToInt() / 20f) } }
            ShowChoice(look.showFolder, "in folders") { onLook(look.copy(showFolder = it)) }
        }
    }
    add(SettingsPart.Home, "Hexagons", "Light rim on hexagons", "shine edge 3d white line") { Toggle("Light rim on hexagons", "A line of light along the edge of each hexagon.", look.shine, 20.dp) { onLook(look.copy(shine = it)) } }
    add(SettingsPart.Home, "Side menu", "Logo as the menu button", "three lines hamburger kousmouli") { Toggle("Logo as the menu button", "At the top left. Off brings back the three lines.", look.logoMenu, 20.dp) { onLook(look.copy(logoMenu = it)) } }
    add(SettingsPart.Disks, "Projects", "Hexagons in Projects", "github size round shape repositories") {
        Block("Hexagons in Projects", "They follow Shape and movement, and the layout and opening animation of All apps. These are only for them.") {
            Measure("Size", look.projectSize, DiskLook.SIZE, Steps.disk, "Size of hexagons in Projects") { onLook(look.copy(projectSize = (it * 20).roundToInt() / 20f)) }
            Toggle("Their own roundness", "Otherwise they are as round as everywhere.", look.projectCorner != null, 0.dp) { onLook(look.copy(projectCorner = if (it) look.feel.corner else null)) }
            look.projectCorner?.let { now -> Measure("Roundness", now, Feel.CORNER, Steps.corner, "Roundness in Projects") { onLook(look.copy(projectCorner = (it * 50).roundToInt() / 50f)) } }
        }
    }
    add(SettingsPart.Disks, "Projects", "Middle hexagon of Projects", "github hub center button icon logo color size label hold tap") {
        val hub = look.projectHub
        fun hub(change: HubLook.() -> HubLook) = onLook(look.copy(projectHub = hub.change()))
        Toggle("Middle hexagon of Projects", if (disk.view == AppsView.Honeycomb) "One honeycomb has no middle, so it only shows in the other layouts." else "The one that your projects roll out of.", hub.show, 20.dp) { hub { copy(show = it) } }
        if (hub.show) Block("What it shows and does") {
            var drawing by remember { mutableStateOf(false) }
            var borrowing by remember { mutableStateOf(false) }
            val face = apps.find { it.key == hub.face }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (face != null) HexBadge(face.icon, face.label, face.icon?.color ?: MaterialTheme.colorScheme.primary, 56) else HexBadge(hubIcon(hub.icon, look.duo, hub.color), "", MaterialTheme.colorScheme.primary, 56)
                Column(Modifier.padding(start = 12.dp)) {
                    WordButton({ drawing = true }) { Text("Choose an icon") }
                    WordButton({ borrowing = true }) { Text("Use an app's icon") }
                }
            }
            if (face == null) BlendChoice(hub.color, LocalSkin.current.hub ?: LocalSkin.current.theme, null, "Middle: ", "Its color", "Like the middle of All apps") { hub { copy(color = it) } }
            Measure("Size", hub.size, HubLook.SIZE, Steps.ringSize, "Size of the middle of Projects") { hub { copy(size = (it * 20).roundToInt() / 20f) } }
            androidx.compose.material3.OutlinedTextField(hub.label, { hub { copy(label = it.take(20)) } }, Modifier.fillMaxWidth(), label = { Text("Name on it") }, singleLine = true)
            HubDeeds("projects", hub.tap, hub.hold, { hub { copy(tap = it) } }, { hub { copy(hold = it) } })
            if (drawing) GlyphPicker(hub.icon, { drawing = false }) { drawing = false; hub { copy(icon = it.key) } }
            if (borrowing) AppPick(apps, { borrowing = false }) { borrowing = false; hub { copy(icon = "app:${it.key}") } }
        }
    }
    add(SettingsPart.Home, "Workspaces", "Keep workspaces centered", "move pan drag fixed middle wobble") { Toggle("Keep workspaces centered", "They stay in the middle and lean like the home tab, with the same swipes, instead of being dragged around. Each workspace can have its own way.", look.centered, 20.dp) { onLook(look.copy(centered = it)) } }
    add(SettingsPart.Home, "Side menu", "Side menu as hexagons", "grid list drawer") { Toggle("Side menu as hexagons", "Instead of a list.", look.menuGrid, 20.dp) { onLook(look.copy(menuGrid = it)) } }

    add(SettingsPart.Apps, "When you close an app", "Stay on All apps and Projects", "back home") { Toggle("Stay on All apps and Projects", "They are still there when you close an app. Pressing Home again goes to the home tab.", look.stay, 20.dp) { onLook(look.copy(stay = it)) } }
    add(SettingsPart.Apps, "When you close an app", "Show an app's workspace when you close it", "behind") { Toggle("Show an app's workspace when you close it", "For apps that have one, when you open them from the home tab or a workspace.", look.behind, 20.dp) { onLook(look.copy(behind = it)) } }
    add(SettingsPart.Apps, "Workspaces", "Give every app a workspace", "automatic") { Toggle("Give every app a workspace", "One is made the first time you open an app, with the app in the middle.", look.autoWorkspace, 20.dp) { onLook(look.copy(autoWorkspace = it)) } }

    if (model != null) {
        fun which(now: Set<String>, then: (Set<String>) -> Unit) { picked = now to then }
        fun count(set: Set<String>) = apps.count { it.key in set }.let { if (it == 0) "None" else if (it == 1) "1 app" else "$it apps" }
        add(SettingsPart.Apps, "Private apps", "Hidden apps", "hide secret invisible") { Link("Hidden apps", "${count(model.hidden)}. Left out of All apps. They still open from a hexagon you put them on.", "eye-off", 0xFF4A5563) { if (model.locked.any { it in model.hidden }) actions.unlocked("Change hidden apps") { which(model.hidden, model::hide) } else which(model.hidden, model::hide) } }
        add(SettingsPart.Apps, "Private apps", "Locked apps", "lock fingerprint pin password private") { Link("Locked apps", "${count(model.locked)}. Ask for the phone's fingerprint or PIN when opened from Kousmouli. Opening them from elsewhere isn't stopped.", "lock", 0xFFD9534A) { if (model.locked.isEmpty()) which(model.locked, model::lock) else actions.unlocked("Change locked apps") { which(model.locked, model::lock) } } }
        add(SettingsPart.Help, "If something goes wrong", "Safe mode", "plain reset broken look") { Toggle("Safe mode", "Shows the plainest look, without other apps' widgets, so you can undo a setting that causes trouble. Nothing of yours is lost.", model.safe, 20.dp) { actions.safe() } }
    }

    add(SettingsPart.People, "Pictures", "Find pictures for all contacts", "photo face profile whatsapp viber") { Link("Find pictures for all contacts", "Takes them from your phone's contacts for everyone on your hexagons.", "user", 0xFFC94F8D, onClick = actions.faces) }
    add(SettingsPart.People, "Pictures", "A picture from a chat app", "whatsapp viber telegram profile share photo") {
        Block("A picture from a chat app", "Open the picture in that app, press Share and choose “Use in Kousmouli”. If the app has no Share button, take a screenshot and share that, then crop it.") {}
    }

    add(SettingsPart.Help, "If something goes wrong", "Offer help when it freezes", "stuck restart") { Toggle("Offer help when it freezes", "A window lets you restart Kousmouli or go back to your normal home screen.", look.watch, 20.dp) { onLook(look.copy(watch = it)) } }
    add(SettingsPart.Help, "If something goes wrong", "Crash log", "report error share") { Link("Crash log", "What went wrong and when, to read or share.", "bug", 0xFF35A9C9, onClick = actions.troubles) }
    add(SettingsPart.Help, "About", "Version", "about license tabler") {
        Block("Kousmouli Launcher ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}", "Icon library by Tabler (MIT License). Built-in fonts under the SIL Open Font License.") {}
    }
    return parts.values.flatten()
}

/** Chooses one of the ready-made feels. */
@Composable
fun FeelPick(look: Look, onLook: (Look) -> Unit) {
    val now = Feeling.entries.find { it.feel == look.feel }
    Pick("Feel", Feeling.entries, now, { it.title }) { onLook(look.copy(feel = it.feel)) }
    if (now != null) Text(now.about, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** A drawing on a rounded square in a color of its own. */
@Composable
private fun Badge(glyph: String, color: Long) {
    val own = LocalSkin.current.badges
    val brush = own?.brush ?: Brush.linearGradient(listOf(lerp(Color(color), Color.White, .14f), lerp(Color(color), Color.Black, .2f)))
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(brush), Alignment.Center) { Glyphs.find(glyph)?.let { GlyphIcon(it, 25.dp, own?.ink ?: Color.White) } }
}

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
