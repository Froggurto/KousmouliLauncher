package com.workspacehub.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The colors of each part of the launcher, or null for those left as they are, and the chosen font. */
@Immutable
data class Skin(
    val theme: Blend = Blend(Color(0xFFE9ECEF)), val menu: Blend? = null, val pages: Blend? = null, val menuButton: Blend? = null, val buttons: Blend? = null,
    val switches: Blend? = null, val outlines: Blend? = null, val widgets: Blend? = null, val symbols: Blend? = null, val symbolLook: SymbolLook = SymbolLook.Wallpaper,
    val font: FontFamily? = null, val textSize: Float = 1f, val draw: SymbolDraw = SymbolDraw.Line, val line: Float = 2f,
    /** The background picture, to pick a color from. */
    val picture: Bitmap? = null,
)

val LocalSkin = staticCompositionLocalOf { Skin() }
/** Null where colors can't be saved, such as in a test. */
val LocalSwatches = staticCompositionLocalOf<Swatches?> { null }

/** The launcher's look around [content]. */
@Composable
fun LauncherTheme(colors: ColorScheme = BlackScheme, shine: Boolean = true, skin: Skin = Skin(), swatches: Swatches? = null, content: @Composable () -> Unit) =
    MaterialTheme(shifting(colors), typography = remember(skin.font, skin.textSize) { Typography().with(skin.font, skin.textSize) }) {
        CompositionLocalProvider(LocalShine provides shine, LocalSkin provides skin, LocalSwatches provides swatches, content = content)
    }

/** A background with everything on it in colors that can be read there. Null changes nothing. */
@Composable
fun Over(ground: Blend?, content: @Composable () -> Unit) {
    if (ground == null) return content()
    val scheme = MaterialTheme.colorScheme
    val over = remember(scheme, ground) { scheme.over(ground) }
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
