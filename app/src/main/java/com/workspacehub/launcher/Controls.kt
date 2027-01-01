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
import androidx.compose.ui.graphics.lerp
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
    /** See [Look.styles] and those after it. */
    val styles: Map<String, HexStyle> = emptyMap(), val guard: Boolean = true, val fitLeast: Float = .65f, val fitEqual: Boolean = true,
)

val LocalSkin = staticCompositionLocalOf { Skin() }
/** Null where colors can't be saved, such as in a test. */
val LocalSwatches = staticCompositionLocalOf<Swatches?> { null }

/** One of the tabs in Settings, in the shape and color chosen for them, with everything on it readable. [hint] is a color of its own to start with. */
@Composable
fun Tab(modifier: Modifier = Modifier, hint: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val skin = LocalSkin.current
    val colors = MaterialTheme.colorScheme
    val shape = LongHex(most = skin.cardRound.dp)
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
    val colors = MaterialTheme.colorScheme
    val own = LocalSkin.current.buttons
    HexButton(Kind.Main, faceOf(Kind.Main, own ?: Blend(colors.primary), own?.ink ?: colors.onPrimary, depth = 3.dp), onClick, modifier, enabled, side = 24.dp, wide = 64.dp, content = content)
}

/** A quieter button beside it. */
@Composable
fun SideButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val own = LocalSkin.current.buttons
    HexButton(Kind.Side, faceOf(Kind.Side, Blend(lerp(colors.surface, colors.onSurface, .09f)), colors.primary, own ?: Blend(colors.outline), 1.5f, 2.dp), onClick, modifier, enabled, side = 22.dp, wide = 64.dp, content = content)
}

/** One of a few choices. [idle] is its background while it isn't chosen. */
@Composable
fun Chip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, idle: Color = Color.Transparent) {
    val blend = LocalSkin.current.switches
    val colors = MaterialTheme.colorScheme
    val face = faceOf(Kind.Chip, if (selected) blend ?: Blend(colors.secondaryContainer) else Blend(idle), if (!selected) colors.onSurfaceVariant else blend?.ink ?: colors.onSecondaryContainer, if (selected) null else Blend(colors.outlineVariant), if (selected) 0f else 1f)
    // A color chosen for all of them still has to tell which one is on.
    val shown = if (selected || hexStyle(Kind.Chip).fill == null) face else Face(Blend(idle), colors.onSurfaceVariant, face.edge ?: face.fill, face.edgeWidth.coerceAtLeast(1.dp), face.corner, face.tip, face.depth, face.size, face.text, null)
    HexButton(Kind.Chip, shown, onClick, modifier, high = 34.dp, side = 14.dp, role = Role.Checkbox, state = selected) { label() }
}

/** A switch that only shows a setting; its row is what you press. */
@Composable
fun Flip(on: Boolean) = HexFlip(on)

@Composable
fun Slide(value: Float, onChange: (Float) -> Unit, name: String, range: ClosedFloatingPointRange<Float> = 0f..1f) = HexSlider(value, onChange, Modifier.semantics { contentDescription = name }, range)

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
    val face = faceOf(Kind.Drop, Blend(colors.onSurface.copy(alpha = .07f)), colors.onSurface)
    val shape = face.long()
    Box(modifier) {
        CompositionLocalProvider(LocalContentColor provides face.ink) { Row(
            Modifier.fillMaxWidth().clip(shape).then(if (face.fill != null) Modifier.pane(face.fill) else Modifier).then(if (face.edge != null && face.edgeWidth > 0.dp) Modifier.border(face.edgeWidth, face.edge.brush, shape) else Modifier)
                .clickable(role = Role.DropdownList) { open = true }.heightIn(min = 54.dp * face.size).padding(start = 22.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                FitText(label, color = face.ink.copy(alpha = .78f), style = MaterialTheme.typography.labelMedium)
                FitText(if (selected == null) none else title(selected), style = MaterialTheme.typography.bodyLarge)
            }
            if (selected != null) lead?.invoke(selected)
            Canvas(Modifier.size(12.dp).rotate(turn)) {
                val arrow = Path().apply { moveTo(0f, size.height * .3f); lineTo(size.width / 2, size.height * .78f); lineTo(size.width, size.height * .3f) }
                drawPath(arrow, accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        } }
        HexMenu(open, { open = false }) {
            for (option in options) {
                val on = option == selected
                HexMenuItem(title(option), { open = false; onPick(option) }, Modifier.semantics { this.selected = on }, if (on) accent else colors.onSurface, on, lead?.let { { it(option) } })
            }
            if (more != null) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                HexMenuItem(more.first, { open = false; more.second() }, color = accent)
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
        FitText(title, Modifier.weight(1f).padding(end = 8.dp), colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Box {
            Row(
                Modifier.clip(PillShape).background(colors.onSurface.copy(alpha = .07f)).clickable(role = Role.DropdownList) { open = true }.semantics { contentDescription = "$name presets" }.padding(horizontal = 14.dp, vertical = 7.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Text(now?.first ?: shown(value), style = MaterialTheme.typography.labelLarge)
                Text("▾", color = colors.onSurfaceVariant)
            }
            HexMenu(open, { open = false }) {
                for (step in steps) HexMenuItem(step.first, { open = false; onChange(step.second.coerceIn(range)) }, selected = step == now) { Text(shown(step.second), color = colors.onSurfaceVariant) }
            }
        }
    }
    Slide(value, onChange, name, range)
}
