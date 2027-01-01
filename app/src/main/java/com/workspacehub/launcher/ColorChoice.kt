package com.workspacehub.launcher

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.graphics.Bitmap
import android.graphics.Color as Rgb
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val rainbow = List(7) { Color.hsv(it * 60f % 360, .85f, .95f) }

/** Names for colors taken from a picture. */
fun named(colors: List<Color>): List<Pair<String, Int>> = colors.mapIndexed { i, color -> "${shadeOf(color.toArgb()).name}, color ${i + 1}" to color.toArgb() }

/**
 * Chooses a color: [auto]matic (null), one of the open palette's, or any other with sliders. [presets] are colors that suit what is being colored.
 * Without [whole] it is one of several colors and the palette is chosen elsewhere. [onBlend] takes a gradient from a palette that has them.
 */
@Composable
fun ColorChoice(selected: Int?, auto: Color, presets: List<Pair<String, Int>>, label: String = "", whole: Boolean = true, now: Blend? = selected?.let { Blend(it) }, onBlend: ((Blend) -> Unit)? = null, onPick: (Int?) -> Unit) = Column {
    val palettes = palettesFor(presets, gradients = onBlend != null)
    val open = openPalette(palettes)
    if (whole) { Remember(now); PalettePick(palettes, open) }
    var mixing by remember { mutableStateOf(now != null && palettes.none { palette -> palette.colors.any { it.second == now || it.second.first == selected && it.second.second == null } }) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        ColorHexagon("${label}Automatic color", selected == null, Brush.linearGradient(listOf(auto, auto)), { mixing = false; onPick(null) }) {
            Text("A", color = if (auto.luminance() > .4f) Color.Black else Color.White, fontWeight = FontWeight.Medium)
        }
        ColorHexagon("${label}Any color", mixing, Brush.sweepGradient(rainbow), { mixing = !mixing; if (selected == null) onPick(auto.toArgb()) })
        for ((name, color) in open.colors) {
            val on = !mixing && if (color.second == null) selected == color.first else now == color
            ColorHexagon(label + name, on, color.brush, { mixing = false; if (onBlend != null && (color.second != null || name.startsWith("Recent ") || name.startsWith("Saved "))) onBlend(color) else onPick(color.first) }, if (name.startsWith("Saved ")) ({ removing.value = name.removePrefix("Saved ") to color }) else null)
        }
    }
    AnimatedVisibility(mixing, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { ColorMixer(selected ?: auto.toArgb(), label, onPick) }
    if (whole) SaveColor(now)
}

/** A saved color that is about to be removed. */
private val removing = mutableStateOf<Pair<String, Blend>?>(null)

/** Adds what was chosen here to the recent colors once you are done. */
@Composable
private fun Remember(now: Blend?) {
    val store = LocalSwatches.current ?: return
    val first = remember { now }
    val last by rememberUpdatedState(now)
    DisposableEffect(store) { onDispose { last?.let { if (it != first) store.use(it) } } }
}

/** Keeps the color chosen [now] under a name, and removes saved ones that are held. */
@Composable
private fun SaveColor(now: Blend?) {
    val store = LocalSwatches.current ?: return
    var naming by remember { mutableStateOf(false) }
    if (now != null && store.saved.none { it.second == now }) {
        if (!naming) TextButton({ naming = true }, contentPadding = PaddingValues(0.dp)) { Text(if (now.second == null) "Save this color" else "Save this gradient") }
        else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            var name by remember { mutableStateOf("") }
            OutlinedTextField(name, { name = it.take(20) }, Modifier.weight(1f), label = { Text("Name for it") }, singleLine = true)
            MainButton({ store.save(name.trim(), now); naming = false }, enabled = name.isNotBlank()) { Text("Save color") }
        }
    }
    removing.value?.let { (name, blend) ->
        AlertDialog(
            { removing.value = null }, modifier = Modifier.growIn(), title = { Text("Remove $name from your saved colors?") },
            confirmButton = { TextButton({ store.forget(blend); removing.value = null }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ removing.value = null }) { Text("Keep") } },
        )
    }
}

/** Chooses one color or a gradient. Null means [auto]. */
@Composable
fun BlendChoice(selected: Blend?, auto: Blend, presets: List<Pair<String, Int>>, label: String = "", onPick: (Blend?) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun Heading(text: String) = Text(text, color = quiet, style = MaterialTheme.typography.labelLarge)
    Remember(selected)
    val second = selected?.second
    // Left alone, it shows what automatic gives.
    val shown = selected ?: auto
    val palettes = palettesFor(presets, gradients = true)
    PalettePick(palettes, openPalette(palettes))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Pick("${label}Fill", listOf("One color", "Gradient"), if (shown.second == null) "One color" else "Gradient", { it }, Modifier.weight(1f)) {
            if (it == "One color") { if (shown.second != null) onPick(shown.copy(second = null)) } else if (shown.second == null) onPick(shown.copy(second = partner(Color(shown.first)).toArgb()))
        }
        if (second != null) Pick("${label}Goes", ways, ways.find { it.second == selected.angle }, { it.first }, Modifier.weight(1f), none = "${selected.angle}°") { onPick(selected.copy(angle = it.second)) }
    }
    ColorChoice(selected?.first, Color(auto.first), presets, label, whole = false, now = selected, onBlend = onPick) { onPick(if (it == null) null else Blend(it, second, selected?.angle ?: auto.angle)) }
    if (second != null) {
        Heading("Second color")
        val suited = partner(Color(selected.first))
        ColorChoice(second.takeIf { it != suited.toArgb() }, suited, presets, "${label}Second: ", whole = false) { onPick(selected.copy(second = it ?: suited.toArgb())) }
        TextButton({ onPick(selected.copy(first = second, second = selected.first)) }, contentPadding = PaddingValues(0.dp)) { Text("Swap the two colors") }
        Heading("Direction, ${selected.angle}°")
        Slide(selected.angle.toFloat(), { onPick(selected.copy(angle = it.roundToInt() % 360)) }, "${label}Direction", 0f..359f)
    }
    SaveColor(selected)
}

@Composable
private fun ColorHexagon(name: String, selected: Boolean, fill: Brush, onClick: () -> Unit, onHold: (() -> Unit)? = null, content: @Composable () -> Unit = {}) =
    Box(Modifier.size(52.dp).combinedClickable(role = Role.RadioButton, onClick = onClick, onLongClick = onHold).semantics { contentDescription = name; this.selected = selected }, Alignment.Center) {
        Box(
            Modifier.size(42.dp).clip(HexShape).then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, HexShape).padding(5.dp) else Modifier.padding(4.dp))
                .clip(HexShape).background(fill).border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .6f), HexShape), Alignment.Center,
        ) { content() }
    }

/** Sliders for hue, strength and brightness. */
@Composable
fun ColorMixer(color: Int, label: String, onPick: (Int) -> Unit) {
    // Kept apart from the color itself, or gray would forget its hue.
    val parts = remember { FloatArray(3).also { Rgb.colorToHSV(color, it) }.toList().toMutableStateList() }
    fun now() = Rgb.HSVToColor(parts.toFloatArray())
    LaunchedEffect(color) { if (color != now()) FloatArray(3).also { Rgb.colorToHSV(color, it) }.forEachIndexed { i, part -> parts[i] = part } }
    val (hue, strength, light) = parts
    Column(Modifier.padding(top = 4.dp)) {
        listOf(
            Triple("Color", 360f, rainbow),
            Triple("Strength", 1f, listOf(Color.hsv(hue, 0f, light), Color.hsv(hue, 1f, light))),
            Triple("Brightness", 1f, listOf(Color.Black, Color.hsv(hue, strength, 1f))),
        ).forEachIndexed { i, (name, most, track) -> ColorSlider(name, label, parts[i], most, track) { parts[i] = it; onPick(now()) } }
        // Kept as typed until it is a whole code.
        var code by remember(color) { mutableStateOf("%06X".format(color and 0xFFFFFF)) }
        val picture = LocalSkin.current.picture
        var picking by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                code, { typed -> code = typed.removePrefix("#").filter { it.isLetterOrDigit() }.take(6).uppercase(); if (code.length == 6) code.toIntOrNull(16)?.let { onPick(it or (255 shl 24)) } },
                Modifier.width(150.dp).semantics { contentDescription = "${label}Color code" }, label = { Text("Color code") }, prefix = { Text("#") }, singleLine = true,
            )
            if (picture != null) TextButton({ picking = true }) { Text("Pick from background") }
        }
        if (picking && picture != null) PictureColor(picture, { picking = false }) { picking = false; onPick(it) }
    }
}

/** Takes a color from wherever you touch the background picture. */
@Composable
private fun PictureColor(picture: Bitmap, onClose: () -> Unit, onPick: (Int) -> Unit) {
    var color by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onClose, modifier = Modifier.growIn(), title = { Text("Touch a color") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fun take(at: Offset, width: Int, height: Int) { color = picture.getPixel((at.x / width * picture.width).toInt().coerceIn(0, picture.width - 1), (at.y / height * picture.height).toInt().coerceIn(0, picture.height - 1)) or (255 shl 24) }
            Image(
                remember(picture) { picture.asImageBitmap() }, "Background picture",
                Modifier.heightIn(max = 380.dp).aspectRatio(picture.width / picture.height.toFloat()).pointerInput(picture) {
                    awaitEachGesture {
                        take(awaitFirstDown().position, size.width, size.height)
                        do { val event = awaitPointerEvent(); event.changes.firstOrNull()?.let { take(it.position, size.width, size.height); it.consume() } } while (event.changes.any { it.pressed })
                    }
                },
            )
            Box(Modifier.fillMaxWidth().height(36.dp).clip(CircleShape).background(color?.let(::Color) ?: Color.Transparent).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        } },
        confirmButton = { MainButton({ color?.let(onPick) }, enabled = color != null) { Text("Use it") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorSlider(name: String, label: String, value: Float, most: Float, track: List<Color>, onChange: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.width(88.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    Slider(
        value, onChange, Modifier.weight(1f).semantics { contentDescription = label + name }, valueRange = 0f..most,
        track = { Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(Brush.horizontalGradient(track)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)) },
    )
}

/** Ways a gradient can go, in degrees clockwise from up. */
private val ways = listOf("Down" to 180, "Up" to 0, "Left to right" to 90, "Right to left" to 270, "Diagonal ↘" to 135, "Diagonal ↙" to 225, "Diagonal ↗" to 45, "Diagonal ↖" to 315)

/** The background of an icon, the colors of its logo and how far it is zoomed in. */
@Composable
fun IconLook(logo: Logo, style: IconStyle, onStyle: (IconStyle) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp), color = quiet, style = MaterialTheme.typography.labelLarge)
    val presets = remember(logo) { named(logo.colors) }
    Heading("Background")
    // Automatic means the icon's own background.
    BlendChoice(style.blend, logo.ground, presets) { onStyle(style.with(it)) }
    if (style.fill == null && logo.canCarry) Toggle("Carry its own colors to the edges", "The icon's background goes on past its sides, two colors and gradients included.", style.carry ?: logo.carries, 0.dp) { onStyle(style.copy(carry = it)) }
    if (style.fill != null && logo.canCut) Toggle("Remove its own background", "Leaves only the logo on your color. Turn this off if it takes too much away.", !style.keep, 0.dp) { onStyle(style.copy(keep = !it)) }

    val inside = logo.hasInner(style)
    var coloring by remember { mutableStateOf(style.shape != null) }
    Heading(if (inside) "Color of the shape around the logo" else "Color of the logo itself")
    val theme = LocalSkin.current.theme
    if (!coloring && style.shape != null) coloring = true
    val paint = if (style.brand) LogoPaint.Brand else if (!coloring) LogoPaint.Own else if (style.paint == theme) LogoPaint.Theme else LogoPaint.Chosen
    Pick("Its color", LogoPaint.entries, paint, { when (it) { LogoPaint.Own -> "As it is"; LogoPaint.Brand -> "Its strongest color"; LogoPaint.Theme -> "Your theme's"; LogoPaint.Chosen -> "Pick one" } }) {
        coloring = it == LogoPaint.Theme || it == LogoPaint.Chosen
        onStyle(style.painted(when (it) { LogoPaint.Theme -> theme; LogoPaint.Chosen -> Blend(logo.brand); else -> null }).copy(brand = it == LogoPaint.Brand, shaded = it != LogoPaint.Own))
    }
    if (coloring) BlendChoice(style.paint, Blend(logo.ground.ink), presets, "Logo: ") { if (it == null) { coloring = false; onStyle(style.painted(null)) } else onStyle(style.painted(it)) }
    if (coloring || style.brand) Toggle("Keep its light and dark places", "For logos with details, which would turn into one flat shape.", style.shaded, 0.dp) { onStyle(style.copy(shaded = it)) }
    if (inside) {
        Toggle("Background shows through the middle", "Joins what is inside the shape, like the three lines in Spotify's circle, with the background. Off keeps it in a color of its own.", style.joined, 0.dp) { onStyle(style.copy(joined = it)) }
        if (!style.joined) {
            Heading("Color inside the shape")
            ColorChoice(style.inner, logo.innerColor, presets, "Inside: ") { onStyle(style.copy(inner = it)) }
        }
    }
    if (logo.canWeigh) {
        Measure("Thickness of the logo", style.weight, -1f..1f, Steps.weight, shown = ::signed) { onStyle(style.copy(weight = (it * 10).roundToInt() / 10f)) }
        Text("Makes the strokes of a letter or drawing thicker or thinner.", color = quiet, style = MaterialTheme.typography.bodyMedium)
    }
    Measure("Zoom", style.zoom, IconStyle.ZOOM, Steps.zoom) { onStyle(style.copy(zoom = (it * 20).roundToInt() / 20f)) }
}

/** A share of more or less, such as +50%. */
fun signed(value: Float) = (value * 100).roundToInt().let { if (it > 0) "+$it%" else "$it%" }

/** Chooses between the app's own icon and WorkspaceHub's drawings. */
@Composable
private fun SymbolChoice(selected: String?, full: Boolean, onPicture: () -> Unit, onPick: (String?) -> Unit) {
    var all by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val chosen = LocalSkin.current.switches ?: Blend(colors.primary)
    val now = Symbol.glyph(selected)
    // One from the library that isn't among the basic ones comes first.
    val extra = now?.takeIf { glyph -> Symbol.entries.none { it.glyph == glyph.name } }
    val kinds = buildList { add(if (full) "As in Settings" else "As it is"); if (full) add("The app's own icon"); add("A picture"); if (now != null) add("One of WorkspaceHub's icons") }
    Pick("Shows", kinds, when { now != null -> kinds.last(); selected == null -> kinds[0]; selected == IconStyle.ORIGINAL -> kinds[1]; else -> "A picture" }, { it }) {
        when (it) { "A picture" -> onPicture(); "The app's own icon" -> onPick(IconStyle.ORIGINAL); kinds[0] -> onPick(null) }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        for ((glyph, name) in listOfNotNull(extra?.let { it to it.key }) + Symbol.entries.mapNotNull { symbol -> Glyphs.find(symbol.glyph)?.let { it to symbol.name } }) {
            val on = now == glyph
            Box(
                Modifier.size(52.dp).selectable(on, role = Role.RadioButton) { onPick(name) }.semantics { contentDescription = "${glyph.title} symbol" }
                    .clip(HexShape).background(if (on) chosen.brush else SolidColor(colors.surfaceContainerHighest)), Alignment.Center,
            ) { GlyphIcon(glyph, 28.dp, if (on) chosen.ink else colors.onSurface) }
        }
    }
    TextButton({ all = true }, contentPadding = PaddingValues(0.dp)) { Text("All ${Glyphs.all.size} icons") }
    if (all) GlyphPicker(now?.name, { all = false }) { onPick(it.key); all = false }
}

/** Changes how an icon that is already in use looks. [base] is how it looks when left alone, and [others] can be given the same look. */
@Composable
fun IconPage(
    name: String, load: suspend (IconStyle) -> Logo?, old: IconStyle, base: IconStyle = IconStyle(), hasSymbols: Boolean = false,
    /** Saves a picture to show instead and returns its name. Without it only the colors can be changed. */
    savePicture: (suspend (Picked) -> String)? = null, person: Person? = null,
    others: List<AppEntry> = emptyList(), onCopy: (IconStyle, Set<String>) -> Unit = { _, _ -> }, onSave: (IconStyle) -> Unit, onBack: () -> Unit,
) {
    var style by remember { mutableStateOf(old) }
    var missing by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    val logo by produceState<Logo?>(null, style.symbol) { value = load(style); missing = value == null }
    val scope = rememberCoroutineScope()
    val whole = LocalWhole.current
    var note by remember { mutableStateOf<String?>(null) }
    fun show(picked: Picked) { scope.launch { savePicture?.invoke(picked)?.let { style = style.copy(symbol = it, zoom = 1f) } } }
    val cropper = rememberCropper(Frame.Hexagon, note = { note = it }, onPicked = ::show)
    FormPage("Icon for $name", onBack) {
        val shown = logo
        if (shown == null) Text(if (missing) "That icon couldn't be read." else "Reading the icon…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            val icon = remember(shown, style) { shown.at(style, 360) }
            val painter = rememberPainter()
            Canvas(Modifier.fillMaxWidth().height(210.dp)) { painter.block(this, HexPlate(84.dp.toPx()), Offset.Zero, 0f, icon.color, icon) }
            if (savePicture != null) {
                SymbolChoice(style.symbol, hasSymbols, cropper.pick) { style = style.copy(symbol = it) }
                style.symbol?.takeIf { it.startsWith("file:") }?.removePrefix("file:")?.let { file ->
                    Row { TextButton(cropper.pick) { Text("Another picture") }; TextButton({ whole(file)?.let { cropper.again(it.first, it.second) } }) { Text("Crop it") } }
                }
                if (person != null) ContactPhotoButton(person.name, person.to) { show(Picked(it)) }
                note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            IconLook(shown, style) { style = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton({ onSave(style) }) { Text("Save") }
                TextButton({ style = base }, enabled = style != base) { Text("Start over") }
            }
            if (others.isNotEmpty()) SideButton({ copying = true }) { Text("Use this background on other apps") }
        }
    }
    if (copying) AppsDialog(others, emptySet(), "Save and copy", { copying = false }) { onCopy(style, it); copying = false; onSave(style) }
}

/** Chooses some of your apps. */
@Composable
fun AppsDialog(apps: List<AppEntry>, old: Set<String>, yes: String, onClose: () -> Unit, least: Int = 1, onYes: (Set<String>) -> Unit) {
    var chosen by remember { mutableStateOf(old) }
    AlertDialog(
        onClose, modifier = Modifier.growIn(), title = { Text("Which apps?") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item { Choice("All of them", chosen.size == apps.size) { chosen = if (it) apps.map { app -> app.key }.toSet() else emptySet() } }
                items(apps, key = { it.key }) { app -> Choice(app.label, app.key in chosen) { chosen = if (it) chosen + app.key else chosen - app.key } }
            }
        },
        confirmButton = { MainButton({ onYes(chosen) }, enabled = chosen.size >= least) { Text(yes) } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

/** Chooses one app. */
@Composable
fun AppPick(apps: List<AppEntry>, onClose: () -> Unit, onPick: (AppEntry) -> Unit) = AlertDialog(
    onClose, modifier = Modifier.growIn(), title = { Text("Which app?") },
    text = { LazyColumn(Modifier.heightIn(max = 380.dp)) { items(apps, key = { it.key }) { app -> ListRow(app.label, { onPick(app) }) { HexBadge(app.icon, app.label, app.icon?.color ?: Color.Gray, 40) } } } },
    confirmButton = { TextButton(onClose) { Text("Cancel") } },
)

@Composable
private fun Choice(text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Checkbox(on, null)
    Text(text)
}
