package com.workspacehub.launcher

import android.graphics.Color as Rgb
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
fun ColorChoice(selected: Int?, auto: Color, presets: List<Pair<String, Int>>, onPick: (Int?) -> Unit) = Column {
    val own = selected != null && presets.none { it.second == selected }
    var mixing by remember { mutableStateOf(own) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        ColorHexagon("Automatic color", selected == null, Brush.linearGradient(listOf(auto, auto)), { mixing = false; onPick(null) }) {
            Text("A", color = if (auto.luminance() > .4f) Color.Black else Color.White, fontWeight = FontWeight.Medium)
        }
        for ((name, color) in presets) ColorHexagon(name, selected == color && !mixing, Brush.linearGradient(listOf(Color(color), Color(color))), { mixing = false; onPick(color) })
        ColorHexagon("Any color", mixing, Brush.sweepGradient(rainbow), { mixing = true; if (selected == null) onPick(auto.toArgb()) })
    }
    AnimatedVisibility(mixing, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { ColorMixer(selected ?: auto.toArgb(), onPick) }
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
private fun ColorMixer(color: Int, onPick: (Int) -> Unit) {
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
        ).forEachIndexed { i, (name, most, track) -> ColorSlider(name, parts[i], most, track) { parts[i] = it; onPick(now()) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorSlider(name: String, value: Float, most: Float, track: List<Color>, onChange: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.width(88.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    Slider(
        value, onChange, Modifier.weight(1f).semantics { contentDescription = name }, valueRange = 0f..most,
        track = { Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(Brush.horizontalGradient(track)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)) },
    )
}

/** The color around an icon and how far it is zoomed in. */
@Composable
fun IconLook(logo: Logo, style: IconStyle, onStyle: (IconStyle) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text("Color around it", color = quiet, style = MaterialTheme.typography.labelLarge)
    ColorChoice(style.fill, logo.plate, remember(logo) { named(logo.colors) }) { onStyle(style.copy(fill = it)) }
    Text("Zoom, ${(style.zoom * 100).roundToInt()}%", color = quiet, style = MaterialTheme.typography.labelLarge)
    Slider(style.zoom, { onStyle(style.copy(zoom = (it * 20).roundToInt() / 20f)) }, Modifier.semantics { contentDescription = "Zoom" }, valueRange = IconStyle.ZOOM)
}

/** Changes how an icon that is already in use looks. */
@Composable
fun IconPage(name: String, load: suspend () -> Logo?, old: IconStyle, onSave: (IconStyle) -> Unit, onBack: () -> Unit) {
    var style by remember { mutableStateOf(old) }
    var missing by remember { mutableStateOf(false) }
    val logo by produceState<Logo?>(null) { value = load(); missing = value == null }
    FormPage("Icon for $name", onBack) {
        val shown = logo
        if (shown == null) Text(if (missing) "That icon couldn't be read." else "Reading the icon…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            val icon = remember(shown, style) { shown.at(style, 360) }
            val shine = LocalShine.current
            val painter = remember(shine) { HexPainter(shine) }
            Canvas(Modifier.fillMaxWidth().height(210.dp)) { painter.block(this, HexPlate(84.dp.toPx()), Offset.Zero, 0f, icon.color, icon) }
            IconLook(shown, style) { style = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ onSave(style) }) { Text("Save") }
                TextButton({ style = IconStyle() }, enabled = style != IconStyle()) { Text("Start over") }
            }
        }
    }
}
