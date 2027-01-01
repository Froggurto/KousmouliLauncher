package com.workspacehub.launcher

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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val rainbow = List(7) { Color.hsv(it * 60f % 360, .85f, .95f) }

/** Names for colors taken from a picture. */
fun named(colors: List<Color>): List<Pair<String, Int>> = colors.mapIndexed { i, color -> "${shadeOf(color.toArgb()).name}, color ${i + 1}" to color.toArgb() }

/** Chooses a color: [auto]matic (null), one of [presets], or any other with sliders. */
@Composable
fun ColorChoice(selected: Int?, auto: Color, presets: List<Pair<String, Int>>, label: String = "", onPick: (Int?) -> Unit) = Column {
    val own = selected != null && presets.none { it.second == selected }
    var mixing by remember { mutableStateOf(own) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        ColorHexagon("${label}Automatic color", selected == null, Brush.linearGradient(listOf(auto, auto)), { mixing = false; onPick(null) }) {
            Text("A", color = if (auto.luminance() > .4f) Color.Black else Color.White, fontWeight = FontWeight.Medium)
        }
        for ((name, color) in presets) ColorHexagon(label + name, selected == color && !mixing, Brush.linearGradient(listOf(Color(color), Color(color))), { mixing = false; onPick(color) })
        ColorHexagon("${label}Any color", mixing, Brush.sweepGradient(rainbow), { mixing = true; if (selected == null) onPick(auto.toArgb()) })
    }
    AnimatedVisibility(mixing, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { ColorMixer(selected ?: auto.toArgb(), label, onPick) }
}

@Composable
private fun ColorHexagon(name: String, selected: Boolean, fill: Brush, onClick: () -> Unit, content: @Composable () -> Unit = {}) =
    Box(Modifier.size(52.dp).selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name }, Alignment.Center) {
        Box(
            Modifier.size(42.dp).clip(HexShape).then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, HexShape).padding(5.dp) else Modifier.padding(4.dp))
                .clip(HexShape).background(fill), Alignment.Center,
        ) { content() }
    }

/** Sliders for hue, strength and brightness. */
@Composable
private fun ColorMixer(color: Int, label: String, onPick: (Int) -> Unit) {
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
    }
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

/** The background of an icon and how far it is zoomed in. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IconLook(logo: Logo, style: IconStyle, onStyle: (IconStyle) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun Heading(text: String) = Text(text, color = quiet, style = MaterialTheme.typography.labelLarge)
    val presets = remember(logo) { named(logo.colors) }
    val two = style.second != null
    Heading("Background")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!two, { onStyle(style.copy(second = null)) }, { Text("One color") })
        FilterChip(two, {
            val first = style.fill ?: logo.plate.toArgb()
            if (!two) onStyle(style.copy(fill = first, second = partner(Color(first)).toArgb()))
        }, { Text("Gradient") })
    }
    // Automatic means the icon's own background, which has no second color to shift into.
    ColorChoice(style.fill, logo.plate, presets) { onStyle(if (it == null) style.copy(fill = null, second = null) else style.copy(fill = it)) }
    val second = style.second
    if (second != null && style.fill != null) {
        Heading("Second color")
        val suited = partner(Color(style.fill))
        ColorChoice(second.takeIf { it != suited.toArgb() }, suited, presets, "Second: ") { onStyle(style.copy(second = it ?: suited.toArgb())) }
        TextButton({ onStyle(style.copy(fill = second, second = style.fill)) }, contentPadding = PaddingValues(0.dp)) { Text("Swap the two colors") }
        Heading("Direction, ${style.angle}°")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((name, angle) in ways) FilterChip(style.angle == angle, { onStyle(style.copy(angle = angle)) }, { Text(name) })
        }
        Slider(style.angle.toFloat(), { onStyle(style.copy(angle = it.roundToInt() % 360)) }, Modifier.semantics { contentDescription = "Direction" }, valueRange = 0f..359f)
    }
    if (style.fill == null && logo.canCarry) Toggle("Carry its own colors to the edges", "The icon's background goes on past its sides, two colors and gradients included.", style.carry ?: logo.carries, 0.dp) { onStyle(style.copy(carry = it)) }
    if (style.fill != null && logo.canCut) Toggle("Remove its own background", "Leaves only the logo on your color. Turn this off if it takes too much away.", !style.keep, 0.dp) { onStyle(style.copy(keep = !it)) }
    Heading("Zoom, ${(style.zoom * 100).roundToInt()}%")
    Slider(style.zoom, { onStyle(style.copy(zoom = (it * 20).roundToInt() / 20f)) }, Modifier.semantics { contentDescription = "Zoom" }, valueRange = IconStyle.ZOOM)
}

/** A color that makes a soft gradient with [color]: its neighbor on the color wheel, darker or lighter so that it shows. */
private fun partner(color: Color): Color {
    val hsv = FloatArray(3).also { Rgb.colorToHSV(color.toArgb(), it) }
    return Color(Rgb.HSVToColor(floatArrayOf((hsv[0] + 28) % 360, hsv[1], if (hsv[2] > .55f) hsv[2] * .6f else hsv[2] + .35f)))
}

/** Chooses between the app's own icon and WorkspaceHub's drawings. */
@Composable
private fun SymbolChoice(selected: String?, onPick: (String?) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    FilterChip(selected == null, { onPick(null) }, { Text("As in Settings") })
    FilterChip(selected == IconStyle.ORIGINAL, { onPick(IconStyle.ORIGINAL) }, { Text("Original") })
    val colors = MaterialTheme.colorScheme
    for (symbol in Symbol.entries) {
        val on = selected == symbol.name
        val drawing = remember(symbol) { drawSymbol(symbol, 144).asImageBitmap() }
        Box(
            Modifier.size(52.dp).selectable(on, role = Role.RadioButton) { onPick(symbol.name) }.semantics { contentDescription = "${symbol.title} symbol" }
                .clip(HexShape).background(if (on) colors.primary else colors.surfaceContainerHighest), Alignment.Center,
        ) { Image(drawing, null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(if (on) colors.onPrimary else colors.onSurface)) }
    }
}

/** Changes how an icon that is already in use looks. [base] is how it looks when left alone, and [others] can be given the same look. */
@Composable
fun IconPage(
    name: String, load: suspend (IconStyle) -> Logo?, old: IconStyle, base: IconStyle = IconStyle(), hasSymbols: Boolean = false,
    others: List<AppEntry> = emptyList(), onCopy: (IconStyle, Set<String>) -> Unit = { _, _ -> }, onSave: (IconStyle) -> Unit, onBack: () -> Unit,
) {
    var style by remember { mutableStateOf(old) }
    var missing by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    val logo by produceState<Logo?>(null, style.symbol) { value = load(style); missing = value == null }
    FormPage("Icon for $name", onBack) {
        val shown = logo
        if (shown == null) Text(if (missing) "That icon couldn't be read." else "Reading the icon…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            val icon = remember(shown, style) { shown.at(style, 360) }
            val shine = LocalShine.current
            val painter = remember(shine) { HexPainter(shine) }
            Canvas(Modifier.fillMaxWidth().height(210.dp)) { painter.block(this, HexPlate(84.dp.toPx()), Offset.Zero, 0f, icon.color, icon) }
            if (hasSymbols) SymbolChoice(style.symbol) { style = style.copy(symbol = it) }
            IconLook(shown, style) { style = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ onSave(style) }) { Text("Save") }
                TextButton({ style = base }, enabled = style != base) { Text("Start over") }
            }
            if (others.isNotEmpty()) OutlinedButton({ copying = true }) { Text("Use this background on other apps") }
        }
    }
    if (copying) CopyDialog(others, { copying = false }) { onCopy(style, it); copying = false; onSave(style) }
}

@Composable
private fun CopyDialog(apps: List<AppEntry>, onClose: () -> Unit, onCopy: (Set<String>) -> Unit) {
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    AlertDialog(
        onClose, modifier = Modifier.growIn(), title = { Text("Which apps?") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item { Choice("All of them", chosen.size == apps.size) { chosen = if (it) apps.map { app -> app.key }.toSet() else emptySet() } }
                items(apps, key = { it.key }) { app -> Choice(app.label, app.key in chosen) { chosen = if (it) chosen + app.key else chosen - app.key } }
            }
        },
        confirmButton = { Button({ onCopy(chosen) }, enabled = chosen.isNotEmpty()) { Text("Save and copy") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun Choice(text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Checkbox(on, null)
    Text(text)
}
