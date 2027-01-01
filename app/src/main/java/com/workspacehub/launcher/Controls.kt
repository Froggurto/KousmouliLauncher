package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** The colors of each part of the launcher, or null for those left as they are, and the chosen font. */
@Immutable
data class Skin(
    val theme: Blend = Blend(Color(0xFFE9ECEF)), val menu: Blend? = null, val pages: Blend? = null, val menuButton: Blend? = null, val buttons: Blend? = null,
    val switches: Blend? = null, val outlines: Blend? = null, val widgets: Blend? = null, val symbols: Blend? = null, val popUps: Blend? = null, val symbolLook: SymbolLook = SymbolLook.Wallpaper,
    val font: FontFamily? = null, val textSize: Float = 1f, val draw: SymbolDraw = SymbolDraw.Line, val line: Float = 2f,
    /** The background picture, to pick a color from. */
    val picture: Bitmap? = null,
    /** The tabs in Settings, the small squares on them, the words on pages and the middle of All apps. */
    val cards: Blend? = null, val badges: Blend? = null, val words: Blend? = null, val hub: Blend? = null,
    /** See [Look.pageSolid] and those after it. */
    val pageSolid: Float = 1f, val cardSolid: Float = 1f, val cardRound: Float = 22f, val cardEdge: Float = 0f, val cardTint: Boolean = true,
)

val LocalSkin = staticCompositionLocalOf { Skin() }
/** Null where colors can't be saved, such as in a test. */
val LocalSwatches = staticCompositionLocalOf<Swatches?> { null }

/** One of the tabs in Settings, in the shape and color chosen for them, with everything on it readable. [hint] is a color of its own to start with. */
@Composable
fun Tab(modifier: Modifier = Modifier, hint: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val skin = LocalSkin.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(skin.cardRound.dp)
    val face = skin.cards ?: Blend(colors.surfaceContainer)
    val glass = LocalGlass.current.tone
    val brush = if (skin.cards == null && hint != null && skin.cardTint) androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(colors.surfaceContainer, hint, .26f), colors.surfaceContainer)) else face.brush
    // Words have to show on the tab together with whatever shines through it.
    val ground = if (skin.cards == null && skin.cardSolid == 1f) null else face.on(glass).map { androidx.compose.ui.graphics.lerp(colors.background, it, skin.cardSolid) }
    Over(ground, skin.words.takeIf { ground != null }) {
        Column(
            modifier.fillMaxWidth().clip(shape).then(if (face.isClear) Modifier.pane(face) else Modifier.background(brush, alpha = skin.cardSolid)).then(if (skin.cardEdge > 0) Modifier.border(skin.cardEdge.dp, (skin.outlines ?: skin.theme).brush, shape) else Modifier),
            content = content,
        )
    }
}

/** The launcher's look around [content]. */
@Composable
fun LauncherTheme(colors: ColorScheme = BlackScheme, shine: Boolean = true, skin: Skin = Skin(), swatches: Swatches? = null, glass: Glass = Glass(), content: @Composable () -> Unit) =
    MaterialTheme(shifting(colors), typography = remember(skin.font, skin.textSize) { Typography().with(skin.font, skin.textSize) }) {
        CompositionLocalProvider(LocalShine provides shine, LocalSkin provides skin, LocalSwatches provides swatches, LocalGlass provides glass, content = content)
    }

/** A background with everything on it in colors that can be read there. Null changes nothing. [words] is a color for text, which gives way as far as needed to be read. */
@Composable
fun Over(ground: Blend?, words: Blend? = null, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (ground == null && words == null) return content()
    val behind = LocalGlass.current.tone
    val over = remember(scheme, ground, behind, words) {
        val base = if (ground == null) scheme else scheme.over(ground, behind)
        if (words == null) base else readable(words.middle, base.surface, 3.5f).let { base.copy(onSurface = it, onBackground = it, onSurfaceVariant = androidx.compose.ui.graphics.lerp(base.surface, it, .84f)) }
    }
    MaterialTheme(over) { CompositionLocalProvider(LocalContentColor provides over.onSurface, content = content) }
}

/** The button for what you most likely want. */
@Composable
fun MainButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val blend = LocalSkin.current.buttons
    if (blend == null || !enabled) return Button(onClick, modifier, enabled, content = content)
    Surface(onClick, modifier.semantics { role = Role.Button }, shape = ButtonDefaults.shape, color = Color.Transparent, contentColor = blend.ink) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(Modifier.background(blend.brush).defaultMinSize(ButtonDefaults.MinWidth, ButtonDefaults.MinHeight).padding(ButtonDefaults.ContentPadding), Arrangement.Center, Alignment.CenterVertically, content = content)
        }
    }
}

/** A quieter button beside it. */
@Composable
fun SideButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val blend = LocalSkin.current.buttons
    OutlinedButton(
        onClick, modifier, enabled, content = content, colors = if (blend == null) ButtonDefaults.outlinedButtonColors() else ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        border = if (blend == null || !enabled) ButtonDefaults.outlinedButtonBorder(enabled) else BorderStroke(1.5.dp, blend.brush),
    )
}

/** One of a few choices. [idle] is its background while it isn't chosen. */
@Composable
fun Chip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, idle: Color = Color.Transparent) {
    val blend = LocalSkin.current.switches
    val colors = MaterialTheme.colorScheme
    // See-through until chosen, unless it floats over a picture.
    val ground = blend ?: Blend(colors.secondaryContainer)
    Surface(
        selected, onClick, modifier.semantics { role = Role.Checkbox }, shape = RoundedCornerShape(10.dp), color = idle, contentColor = if (!selected) colors.onSurfaceVariant else if (blend != null) blend.ink else colors.onSecondaryContainer,
        border = if (selected) null else BorderStroke(1.dp, colors.outlineVariant),
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Box(Modifier.then(if (selected) Modifier.background(ground.brush) else Modifier).defaultMinSize(minHeight = 32.dp).padding(horizontal = 16.dp, vertical = 5.dp), Alignment.Center) { label() }
        }
    }
}

/** A switch that only shows a setting; its row is what you press. */
@Composable
fun Flip(on: Boolean) {
    val blend = LocalSkin.current.switches
    if (blend == null) Switch(on, null) else Switch(
        on, null, if (on) Modifier.background(blend.brush, CircleShape) else Modifier,
        colors = SwitchDefaults.colors(checkedTrackColor = Color.Transparent, checkedThumbColor = blend.ink, checkedBorderColor = Color.Transparent),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Slide(value: Float, onChange: (Float) -> Unit, name: String, range: ClosedFloatingPointRange<Float> = 0f..1f) {
    val blend = LocalSkin.current.switches
    val modifier = Modifier.semantics { contentDescription = name }
    if (blend == null) return Slider(value, onChange, modifier, valueRange = range)
    val end = blend.middle
    Slider(
        value, onChange, modifier, valueRange = range, colors = SliderDefaults.colors(thumbColor = readable(end, MaterialTheme.colorScheme.surface, 3f)),
        track = {
            Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)) {
                Box(Modifier.fillMaxWidth(((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)).fillMaxHeight().background(blend.brush))
            }
        },
    )
}

/** A drawing from the library, in one color. */
@Composable
fun GlyphIcon(glyph: Glyph, size: Dp, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier) {
    val skin = LocalSkin.current
    val picture = remember(glyph, skin.draw, skin.line) { drawGlyph(glyph, 132, skin.draw, skin.line, fit = .96f).asImageBitmap() }
    Image(picture, null, modifier.size(size).alpha(tint.alpha), colorFilter = ColorFilter.tint(tint.copy(alpha = 1f)))
}

/** One of several choices, which open in a list below it. [lead] is a small picture of a choice, and [more] something else the list offers at its end. */
@Composable
fun <T> Pick(
    label: String, options: List<T>, selected: T?, title: (T) -> String, modifier: Modifier = Modifier, none: String = "Your own mix", lead: (@Composable (T) -> Unit)? = null, more: Pair<String, () -> Unit>? = null, onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val accent = LocalSkin.current.switches?.let { readable(it.middle, colors.surfaceContainerHigh, 3f) } ?: colors.primary
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "turn")
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.onSurface.copy(alpha = .07f)).clickable(role = Role.DropdownList) { open = true }.heightIn(min = 52.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                Text(if (selected == null) none else title(selected), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            }
            if (selected != null) lead?.invoke(selected)
            Canvas(Modifier.size(12.dp).rotate(turn)) {
                val arrow = Path().apply { moveTo(0f, size.height * .3f); lineTo(size.width / 2, size.height * .78f); lineTo(size.width, size.height * .3f) }
                drawPath(arrow, accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = colors.surfaceContainerHigh) {
            for (option in options) {
                val on = option == selected
                DropdownMenuItem(
                    { Text(title(option), color = if (on) accent else colors.onSurface, fontWeight = if (on) FontWeight.Bold else null) }, { open = false; onPick(option) },
                    Modifier.semantics { this.selected = on }, trailingIcon = lead?.let { { it(option) } },
                )
            }
            if (more != null) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                DropdownMenuItem({ Text(more.first, color = accent) }, { open = false; more.second() })
            }
        }
    }
}

/** A slider with its value, and names for the values most people want. [name] is for screen readers. */
@Composable
fun Measure(title: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: List<Pair<String, Float>>, name: String = title, shown: (Float) -> String = { "${(it * 100).roundToInt()}%" }, onChange: (Float) -> Unit) = Column(Modifier.fillMaxWidth()) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val now = steps.find { abs(it.second - value) < .001f }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Box {
            Row(
                Modifier.clip(CircleShape).background(colors.onSurface.copy(alpha = .07f)).clickable(role = Role.DropdownList) { open = true }.semantics { contentDescription = "$name presets" }.padding(horizontal = 14.dp, vertical = 7.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Text(now?.first ?: shown(value), style = MaterialTheme.typography.labelLarge)
                Text("▾", color = colors.onSurfaceVariant)
            }
            DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = colors.surfaceContainerHigh) {
                for (step in steps) DropdownMenuItem({ Text(step.first, fontWeight = if (step == now) FontWeight.Bold else null) }, { open = false; onChange(step.second.coerceIn(range)) }, trailingIcon = { Text(shown(step.second), color = colors.onSurfaceVariant) })
            }
        }
    }
    Slide(value, onChange, name, range)
}
