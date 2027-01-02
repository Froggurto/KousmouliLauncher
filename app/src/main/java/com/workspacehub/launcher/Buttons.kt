package com.workspacehub.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What color the sides of hexagons and buttons get. */
enum class Sides(val title: String) { Top("Same color as the top"), Shaded("Light and shadow") }

/** A thin line where a top meets sides in the same color, so that the height still shows. */
fun edgeOn(color: Color): Color = if (color.luminance() > .45f) Color.Black.copy(alpha = .26f) else Color.White.copy(alpha = .22f)

/** The color of buttons that aren't the main one or aren't chosen: the one from Settings, or else the color of buttons toned down. */
@Composable
fun idleBlend(): Blend {
    val skin = LocalSkin.current
    val colors = MaterialTheme.colorScheme
    return skin.idle ?: (skin.buttons ?: Blend(colors.primary)).solid.map { lerp(colors.surfaceContainerHigh, it, .2f) }
}

/** The color of main and chosen buttons, and of what is written on them. */
@Composable
fun mainBlend(): Pair<Blend, Color> = LocalSkin.current.buttons.let { own -> if (own == null) MaterialTheme.colorScheme.run { Blend(primary) to onPrimary } else own to own.ink }

/** How far the tips of a stretched hexagon reach in. */
private fun tipOf(size: Size) = minOf(size.height * .29f, size.width / 4)

/** A hexagon that fills [size], stretched sideways between its left and right tips, or with [upright] a plain one that stands on a tip. */
private fun hexagonIn(size: Size, corner: Float, upright: Boolean): Path {
    val (w, h) = size
    val tip = tipOf(size)
    val points = if (upright) HexPlate.simpleOutline(corner.coerceAtLeast(.02f)).map { Offset(w / 2 * (1 + it.x / .8661f), h / 2 * (1 + it.y)) }
    else listOf(Offset(tip, 0f), Offset(w - tip, 0f), Offset(w, h / 2), Offset(w - tip, h), Offset(tip, h), Offset(0f, h / 2))
    return Path().apply {
        if (upright) points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        else for (i in points.indices) {
            val p = points[i]
            fun toward(other: Offset) = (other - p).let { way -> p + way / way.getDistance().coerceAtLeast(1f) * minOf(h * corner, way.getDistance() / 2) }
            toward(points[(i + 5) % 6]).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
            toward(points[(i + 1) % 6]).let { quadraticTo(p.x, p.y, it.x, it.y) }
        }
        close()
    }
}

/** A raised hexagon in [fill] behind what is there, [deep] tall, and sunk by [press] from 0 to 1. */
@Composable
fun Modifier.raised(fill: Blend, deep: Dp, press: () -> Float, upright: Boolean = false): Modifier {
    val skin = LocalSkin.current
    val corner = skin.buttonCorner ?: Feel.now.corner
    val shaded = skin.sides == Sides.Shaded
    return drawWithCache {
        val down = deep.toPx().coerceAtMost(size.height / 2)
        val face = Size(size.width, size.height - down)
        val top = hexagonIn(face, corner, upright)
        val brush = fill.brushIn(Offset.Zero, Offset(face.width, face.height))
        val dark = fill.map { lerp(Color.Black, it, .58f) }.brushIn(Offset.Zero, Offset(face.width, face.height))
        val line = edgeOn(fill.middle)
        // Round tips end a little further in than sharp ones would.
        val inset = if (upright) 0f else (tipOf(face) to face.height / 2).let { (x, y) -> hypot(x, y).let { slant -> minOf(face.height * corner, slant / 2) * x / slant / 2 } }
        onDrawBehind {
            val sunk = down * press()
            val left = down - sunk
            if (left > .5f && !fill.isClear) {
                val side = if (shaded) dark else brush
                translate(top = down) { drawPath(top, side) }
                // What lies between the top and the foot, from tip to tip.
                drawRect(side, Offset(inset, sunk + face.height / 2), Size(face.width - 2 * inset, left))
            }
            translate(top = sunk) {
                drawPath(top, brush)
                // Only along the edge that the sides hang from.
                if (left > .5f && !shaded && !fill.isClear) clipRect(top = face.height * .5f) { drawPath(top, line, style = Stroke(1.dp.toPx())) }
                if (fill.isClear) drawPath(top, Color.White.copy(alpha = .3f), style = Stroke(1.dp.toPx()))
            }
        }
    }
}

/**
 * What every button is made of: a raised hexagon that sinks under a finger, in the shape, height and colors that Settings has for buttons.
 * With [selected] it is one of several choices.
 */
@Composable
fun HexButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, fill: Blend, ink: Color, high: Dp = 42.dp, side: Dp = 24.dp, style: TextStyle = MaterialTheme.typography.labelLarge,
    upright: Boolean = false, selected: Boolean? = null, role: Role = Role.Button, content: @Composable RowScope.() -> Unit,
) {
    val deep = LocalSkin.current.buttonHeight.dp
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else if (selected == true) .45f else 0f, spring(.55f, 900f), label = "press")
    val click = if (selected == null) Modifier.clickable(touch, null, enabled, role = role, onClick = onClick) else Modifier.selectable(selected, touch, null, enabled, role, onClick)
    CompositionLocalProvider(LocalContentColor provides ink) { ProvideTextStyle(style) {
        Row(
            modifier.minimumInteractiveComponentSize().then(click).alpha(if (enabled) 1f else .42f).raised(fill, deep, { press }, upright)
                .then(if (upright) Modifier.size(high * .8661f, high + deep) else Modifier.defaultMinSize(high * 1.4f, high + deep))
                .graphicsLayer { translationY = deep.toPx() * press }.padding(bottom = deep).padding(horizontal = if (upright) 0.dp else side).then(if (upright) Modifier else Modifier.shrinkToFit(middle = true)),
            Arrangement.Center, Alignment.CenterVertically, content,
        )
    } }
}

/** The button for what you most likely want. */
@Composable
fun MainButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    mainBlend().let { (fill, ink) -> HexButton(onClick, modifier, enabled, fill, ink, content = content) }

/** A quieter button beside it. */
@Composable
fun SideButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    idleBlend().let { fill -> HexButton(onClick, modifier, enabled, fill, quietInk(fill), content = content) }

/** The smallest one, for what goes along with something else. */
@Composable
fun WordButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    idleBlend().let { fill -> HexButton(onClick, modifier, enabled, fill, quietInk(fill), high = 34.dp, side = 17.dp, content = content) }

/** The color of words on a button that isn't the main one: that of buttons as far as it can be read there, or black or white on a color you chose. */
@Composable
private fun quietInk(fill: Blend) = if (fill.isClear || LocalSkin.current.idle != null) fill.words else readable(MaterialTheme.colorScheme.primary, fill.middle)

/** One of a few choices. */
@Composable
fun Chip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val idle = idleBlend()
    val (fill, ink) = if (selected) mainBlend() else idle to idle.words
    HexButton(onClick, modifier, true, fill, ink, high = 34.dp, side = 15.dp, selected = selected, role = Role.Checkbox) { label() }
}

/** A single hexagon with a sign on it. With [on] it is a switch. */
@Composable
fun SignButton(onClick: () -> Unit, modifier: Modifier = Modifier, on: Boolean? = null, high: Dp = 34.dp, content: @Composable () -> Unit) {
    val idle = idleBlend()
    val (fill, ink) = if (on == true) mainBlend() else idle to idle.words
    HexButton(onClick, modifier, true, fill, ink, high = high, upright = true, selected = on, role = if (on == null) Role.Button else Role.Checkbox) {
        // Signs come in many sizes, and all have to stay clear of the edge.
        androidx.compose.foundation.layout.Box(Modifier.sizeIn(maxWidth = high * .56f, maxHeight = high * .56f), Alignment.Center) { content() }
    }
}

/** The smallest that words get before they are cut off. */
private const val LEAST = .6f

/** Makes what is too wide smaller, as long as it can still be read, unless that is turned off in Settings. With more room than it needs, it starts at the left or is in the [middle]. */
@Composable
fun Modifier.shrinkToFit(middle: Boolean = false): Modifier = if (!LocalSkin.current.fitText) this else layout { measurable, limits ->
    if (!limits.hasBoundedWidth) return@layout measurable.measure(limits).run { layout(width, height) { place(0, 0) } }
    val made = measurable.measure(Constraints(0, (limits.maxWidth / LEAST).toInt(), 0, limits.maxHeight))
    val by = if (made.width <= limits.maxWidth) 1f else limits.maxWidth / made.width.toFloat()
    val width = (made.width * by).roundToInt().coerceIn(limits.minWidth, limits.maxWidth)
    val height = (made.height * by).roundToInt().coerceIn(limits.minHeight, limits.maxHeight)
    layout(width, height) { made.placeWithLayer(if (middle) (width - (made.width * by).roundToInt()) / 2 else 0, (height - (made.height * by).roundToInt()) / 2) { scaleX = by; scaleY = by; transformOrigin = TransformOrigin(0f, 0f) } }
}
