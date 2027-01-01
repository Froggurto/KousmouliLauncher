package com.workspacehub.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** How long the arrow of a menu is. */
private val ARROW = 15.dp

/**
 * A small menu that pops out of what it belongs to, which is [at] this place in the window, with an arrow toward it. Without a place it is in the middle.
 * It is part of the page and not a window of its own, so the finger that opened it can still go on to drag.
 */
@Composable
fun PopMenu(title: String, at: Rect?, onDismiss: () -> Unit, wide: Boolean = false, content: @Composable ColumnScope.() -> Unit) = CompositionLocalProvider(LocalWhere provides Where.PopUps, LocalStyler provides null) { Over(hexStyle(Kind.Card).fill ?: LocalSkin.current.popUps, hexStyle(Kind.Card).ink) {
    BackHandler(onBack = onDismiss)
    val colors = MaterialTheme.colorScheme
    val style = hexStyle(Kind.Card)
    val ground = style.fill ?: LocalSkin.current.popUps ?: Blend(colors.surfaceContainerHigh)
    val behind = LocalGlass.current.tone
    /** Where the card is in the window. */
    var place by remember { mutableStateOf(Offset.Zero) }
    val grown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, spring(.68f, 520f * Feel.now.speed)) }
    /** Where the arrow's tip is, within the menu, and whether the menu hangs below it. */
    var tip by remember { mutableStateOf(Offset.Zero) }
    var below by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); onDismiss() } })
    Layout({
        val card = LongHex(style.tip ?: 1f, style.corner, 24.dp)
        Column(
            Modifier.graphicsLayer {
                alpha = (grown.value * 2).coerceIn(0f, 1f)
                scaleX = .55f + .45f * grown.value
                scaleY = scaleX
                transformOrigin = if (at == null || size.width == 0f) TransformOrigin.Center else TransformOrigin((tip.x / size.width).coerceIn(0f, 1f), if (below) 0f else 1f)
            }.shadow(12.dp, card).clip(card).pane(ground) { place }.border((style.edgeWidth ?: 1f).dp, style.edge?.brush ?: androidx.compose.ui.graphics.SolidColor(colors.outlineVariant.copy(alpha = .6f)), card)
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown() } }.semantics { paneTitle = title }.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        ) {
            FitText(title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), colors.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
            CompositionLocalProvider(LocalContentColor provides colors.onSurface) { content() }
        }
        Box(Modifier.graphicsLayer { alpha = (grown.value * 2 - 1).coerceIn(0f, 1f) }.drawBehind { arrow(below, ground.on(behind).at(.5f, if (below) 0f else 1f, size), colors.outlineVariant) })
    }, Modifier.fillMaxSize().safeDrawingPadding()) { (card, arrow), limits ->
        val edge = 12.dp.roundToPx()
        val point = if (at == null) 0 else ARROW.roundToPx()
        // The place is in the whole window, and this leaves out the bars.
        val width = minOf(limits.maxWidth - 2 * edge, (if (wide) 340.dp else 264.dp).roundToPx())
        layout(limits.maxWidth, limits.maxHeight) {
            val corner = coordinates?.localToRoot(Offset.Zero) ?: Offset.Zero
            val box = at?.translate(Offset.Zero - corner)
            val above = box?.let { (it.top - point - edge).roundToInt() } ?: 0
            val under = box?.let { (limits.maxHeight - it.bottom - point - edge).roundToInt() } ?: 0
            val most = if (box == null) limits.maxHeight - 2 * edge else maxOf(above, under)
            val made = card.measure(Constraints(width, width, 0, most.coerceAtLeast(1)))
            if (box == null) { ((limits.maxWidth - width) / 2 to (limits.maxHeight - made.height) / 2).let { (x, y) -> made.place(x, y); place = corner + Offset(x.toFloat(), y.toFloat()) }; return@layout }
            val hangs = made.height > above
            val x = (box.center.x - width / 2).roundToInt().coerceIn(edge, maxOf(edge, limits.maxWidth - edge - width))
            val y = if (hangs) box.bottom.roundToInt() + point else box.top.roundToInt() - point - made.height
            below = hangs
            tip = Offset(box.center.x - x, 0f)
            val half = 15.dp.roundToPx()
            val lap = 1.dp.roundToPx()
            arrow.measure(Constraints.fixed(half * 2, point + lap)).place(box.center.x.roundToInt().coerceIn(x + half + 20, maxOf(x + half + 20, x + width - half - 20)) - half, if (hangs) y - point else y + made.height - lap, 1f)
            made.place(x, y)
            place = corner + Offset(x.toFloat(), y.toFloat())
        }
    }
} }

/** The arrow from a menu to what it belongs to, with the menu's edge going on along it. */
private fun DrawScope.arrow(up: Boolean, fill: Color, line: Color) = scale(1f, if (up) -1f else 1f) {
    val (w, h) = size
    val path = Path().apply { lineTo(w * .4f, h * .82f); quadraticTo(w / 2, h * 1.08f, w * .6f, h * .82f); lineTo(w, 0f) }
    drawPath(path, fill)
    drawPath(path, line, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
}

/** One thing a [PopMenu] offers, with a [glyph] on a small hexagon. */
@Composable
fun MenuAction(text: String, glyph: String? = null, danger: Boolean = false, run: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = run).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    val colors = MaterialTheme.colorScheme
    val blend = LocalSkin.current.let { it.buttons ?: it.theme }
    if (glyph != null) Box(Modifier.size(34.dp).clipHex().then(if (danger) Modifier.background(colors.error) else Modifier.background(blend.brush)), Alignment.Center) {
        Glyphs.find(glyph)?.let { GlyphIcon(it, 19.dp, if (danger) colors.onError else blend.ink) }
    }
    FitText(text, Modifier.weight(1f).padding(start = if (glyph == null) 4.dp else 0.dp), if (danger) colors.error else colors.onSurface, style = MaterialTheme.typography.bodyLarge)
}
