package com.workspacehub.launcher

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.ceil
import kotlin.math.roundToInt

// Shapes

/** How far the slanted side of a hexagon goes across for each pixel it goes down. */
private const val SLANT = .57735f

/**
 * A hexagon made as wide as it has to be: its left and right ends keep their angle and only the middle stretches. Something taller than twice [most] gets
 * upright sides between the slanted ones, so that cards with a lot on them keep their room. [tip] is how far the ends reach out, and null for [corner] is as round as Settings says.
 */
class LongHex(private val tip: Float = 1f, private val corner: Float? = null, private val most: Dp = 26.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.minDimension <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        return Outline.Generic(longHex(size, with(density) { most.toPx() }, tip, corner ?: Feel.now.corner))
    }
    override fun equals(other: Any?) = other is LongHex && other.tip == tip && other.corner == corner && other.most == most
    override fun hashCode() = (tip.hashCode() * 31 + corner.hashCode()) * 31 + most.hashCode()
}

/** The corners of a [LongHex], clockwise from the upper left. */
fun longCorners(size: Size, most: Float, tip: Float): List<Offset> {
    val down = minOf(size.height / 2, most)
    val across = (down * SLANT * tip).coerceIn(0f, size.width / 2)
    val (w, h) = size
    // Corners that fall together count once, or they couldn't be rounded.
    return listOf(Offset(across, 0f), Offset(w - across, 0f), Offset(w, down), Offset(w, h - down), Offset(w - across, h), Offset(across, h), Offset(0f, h - down), Offset(0f, down))
        .let { all -> all.filterIndexed { i, p -> (p - all[(i + all.size - 1) % all.size]).getDistance() > .5f } }
}

fun longHex(size: Size, most: Float, tip: Float, corner: Float): Path {
    val points = longCorners(size, most, tip)
    // As round as a true hexagon of this height would be, whatever the width.
    val round = corner * minOf(size.height / 2, most) * 1.1547f
    return Path().apply {
        points.forEachIndexed { i, p ->
            val before = points[(i + points.size - 1) % points.size] - p
            val after = points[(i + 1) % points.size] - p
            fun near(way: Offset) = p + way * (minOf(round, way.getDistance() / 2) / way.getDistance())
            val (from, to) = near(before) to near(after)
            if (i == 0) moveTo(from.x, from.y) else lineTo(from.x, from.y)
            quadraticTo(p.x, p.y, to.x, to.y)
        }
        close()
    }
}

/** For small things that hold words. */
val PillShape: Shape = LongHex()

/** A true hexagon with corners of its own. */
private class PointyHex(private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(Path().apply {
        HexPlate.outline(corner).forEachIndexed { i, p -> (size.width / 2 * (1 + p.x) to size.height / 2 * (1 + p.y)).let { (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) } }
        close()
    })
    override fun equals(other: Any?) = other is PointyHex && other.corner == corner
    override fun hashCode() = corner.hashCode()
}

fun hexShape(corner: Float?): Shape = if (corner == null) HexShape else PointyHex(corner)

// Words that fit

/** Words that belong together, such as a row of choices, and so are all as large as the one with the least room. */
class FitGroup { val sizes = mutableStateMapOf<Any, Float>() }
private val LocalFit = staticCompositionLocalOf<FitGroup?> { null }

@Composable
fun Together(content: @Composable () -> Unit) {
    val skin = LocalSkin.current
    CompositionLocalProvider(LocalFit provides if (skin.fitEqual) remember { FitGroup() } else null, content = content)
}

/** Keeps what is in it on one line: it shrinks as far as Settings allows, and what still doesn't fit fades out at the end. */
@Composable
fun Fit(modifier: Modifier = Modifier, align: Alignment.Horizontal = Alignment.Start, content: @Composable () -> Unit) {
    val least = LocalSkin.current.fitLeast
    val group = LocalFit.current
    val me = remember { Any() }
    var over by remember { mutableStateOf(false) }
    DisposableEffect(group) { onDispose { group?.sizes?.remove(me) } }
    Layout(content, modifier.then(if (!over) Modifier else Modifier.clipToBounds().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val far = minOf(20.dp.toPx(), size.width / 2)
        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - far, size.width), blendMode = BlendMode.DstIn)
    })) { parts, limits ->
        val made = parts.map { it.measure(Constraints(maxHeight = limits.maxHeight)) }
        val wide = made.maxOfOrNull { it.width } ?: 0
        val high = made.maxOfOrNull { it.height } ?: 0
        val own = if (!limits.hasBoundedWidth || wide <= limits.maxWidth) 1f else (limits.maxWidth / wide.toFloat()).coerceAtLeast(least)
        // Without a limit this is only a question about how wide it would like to be, and answering that must not change anything.
        if (limits.hasBoundedWidth && group != null && group.sizes[me] != own) group.sizes[me] = own
        val by = minOf(own, group?.sizes?.values?.minOrNull() ?: own)
        val needed = ceil(wide * by - .01f).toInt()
        if (limits.hasBoundedWidth) (needed > limits.maxWidth + 1).let { if (over != it) over = it }
        val width = limits.constrainWidth(needed)
        val height = limits.constrainHeight(high)
        layout(width, height) {
            for (part in made) part.placeWithLayer(maxOf(0, align.align((part.width * by).roundToInt(), width, layoutDirection)), ((height - part.height * by) / 2).roundToInt()) { scaleX = by; scaleY = by; transformOrigin = TransformOrigin(0f, 0f) }
        }
    }
}

/** Words that never wrap. See [Fit]. */
@Composable
fun FitText(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current, fontWeight: FontWeight? = null, align: Alignment.Horizontal = Alignment.Start) =
    Fit(modifier, align) { Text(text, color = color, style = style, fontWeight = fontWeight, maxLines = 1, softWrap = false) }

// Faces

/** What a control is drawn with, once all its choices and the usual for its kind are put together. */
@Immutable
class Face(val fill: Blend?, val ink: Color, val edge: Blend?, val edgeWidth: Dp, val corner: Float?, val tip: Float, val depth: Dp, val size: Float, val text: Float, val icon: String?) {
    fun long(most: Dp = 26.dp): Shape = LongHex(tip, corner, most)
    val hex get() = hexShape(corner)
}

/** The look of a [kind] of control here. The rest says what is usual for it. */
@Composable
fun faceOf(kind: Kind, fill: Blend? = null, ink: Color? = null, edge: Blend? = null, edgeWidth: Float = 0f, depth: Dp = 0.dp): Face {
    val style = hexStyle(kind)
    val skin = LocalSkin.current
    val ground = style.fill ?: fill
    val behind = MaterialTheme.colorScheme.surface
    val on = ground?.on(LocalGlass.current.tone)
    val wanted = style.ink?.middle ?: (if (style.fill != null) on!!.words else ink) ?: on?.words ?: LocalContentColor.current
    return Face(
        ground, if (skin.guard && (style.ink != null || style.fill != null)) readable(wanted, on?.middle ?: behind, 4.5f) else wanted,
        style.edge ?: edge, (style.edgeWidth ?: if (style.edge != null && edgeWidth == 0f) 1.5f else edgeWidth).dp, style.corner, style.tip ?: 1f,
        (style.depth?.let { (if (depth > 0.dp) depth else 3.dp) * it } ?: depth) * Feel.now.shade.coerceAtLeast(.0f), style.size ?: 1f, style.text ?: 1f, style.icon,
    )
}

/** Draws a [shape] as a block: its side below, the face on it, and light along the edge that faces the light. [down] is how far it is pressed in, from 0 to 1. */
@Composable
private fun Modifier.block(face: Face, shape: Shape, down: Float): Modifier {
    val fill = face.fill
    val shine = LocalShine.current && face.depth > 0.dp && fill != null && !fill.isClear
    val side = fill?.middle?.let { lerp(it, Color.Black, .45f) }
    val way = Feel.now.light
    return then(if (face.depth > 0.dp && side != null) Modifier.drawBehind {
        val tall = face.depth.toPx()
        val body = Size(size.width, size.height - tall)
        // The foot, and what is between it and the face, which has the same outline further up.
        val outline = shape.createOutline(body, layoutDirection, this)
        for (step in 1..tall.roundToInt().coerceAtLeast(1)) translate(0f, minOf(step.toFloat(), tall)) { drawOutline(outline, side.copy(alpha = fill.alpha)) }
    } else Modifier)
        .padding(bottom = face.depth).offset(y = face.depth * down)
        .clip(shape).then(if (fill != null) Modifier.pane(fill) else Modifier)
        .then(if (face.edge != null && face.edgeWidth > 0.dp) Modifier.border(face.edgeWidth, face.edge.brush, shape) else if (shine) Modifier.border(BorderStroke(1.dp, rimBrush(way)), shape) else Modifier)
}

/** Light that catches an edge from [way], in degrees clockwise from the top. */
fun rimBrush(way: Float, strong: Float = .5f): Brush = object : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val (x, y) = lightWay(way)
        val (dx, dy) = x * size.width / 2 to y * size.height / 2
        return LinearGradientShader(Offset(size.width / 2 + dx, size.height / 2 + dy), Offset(size.width / 2 - dx, size.height / 2 - dy), listOf(Color.White.copy(alpha = strong), Color.White.copy(alpha = .05f)))
    }
}

/** Where light from [way] comes from, as a direction on the screen. */
fun lightWay(way: Float): Offset = Math.toRadians(way.toDouble()).let { Offset(kotlin.math.sin(it).toFloat(), -kotlin.math.cos(it).toFloat()) }

/** What holding a control shows: its look, to change, copy, paste or reset. */
@Composable
private fun StyleMenu(open: Boolean, kind: Kind, onClose: () -> Unit) {
    val styler = LocalStyler.current ?: return
    val where = LocalWhere.current
    val key = HexStyles.key(where, kind)
    fun set(to: HexStyle?) = styler.change(styler.look().let { it.copy(styles = if (to == null || to == HexStyle()) it.styles - key else it.styles + (key to to)) })
    HexMenu(open, onClose) {
        HexMenuItem("Change how it looks", { onClose(); styler.edit(where, kind) })
        HexMenuItem("Copy its look", { onClose(); Copied.take(HexStyles.of(styler.look().styles, where, kind)) })
        Copied.hex?.let { look -> HexMenuItem("Paste a look", { onClose(); set(look.copy(icon = styler.look().styles[key]?.icon)) }) }
        if (key in styler.look().styles) HexMenuItem("Back to the usual look", { onClose(); set(null) })
    }
}

// Buttons

/** A control on a hexagon as long as its words. Holding it changes its look, unless it does something else then. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HexButton(
    kind: Kind, face: Face, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, high: Dp = 40.dp, side: Dp = 20.dp, role: Role = Role.Button, wide: Dp = 0.dp, state: Boolean? = null, content: @Composable RowScope.() -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val down by animateFloatAsState(if (pressed) 1f else 0f, spring(.5f, 420f), label = "press")
    var menu by remember { mutableStateOf(false) }
    val held = LocalStyler.current != null
    val style = MaterialTheme.typography.labelLarge.let { if (face.text == 1f) it else it.copy(fontSize = it.fontSize * face.text, lineHeight = it.lineHeight * face.text) }
    Box(modifier.minimumInteractiveComponentSize().alpha(if (enabled) 1f else .42f), propagateMinConstraints = true) {
        Box(
            Modifier.block(face, face.long(), down).combinedClickable(touch, LocalIndication.current, enabled, role = role, onLongClickLabel = if (held) "Change its look" else null, onLongClick = if (held) ({ menu = true }) else null, onClick = onClick)
                .then(if (state != null) Modifier.semantics { selected = state } else Modifier).defaultMinSize(wide, high * face.size).padding(horizontal = side * face.size, vertical = 6.dp), Alignment.Center,
        ) { CompositionLocalProvider(LocalContentColor provides face.ink, LocalTextStyle provides style) { Fit(align = Alignment.CenterHorizontally) { Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content) } } }
        if (menu) StyleMenu(true, kind) { menu = false }
    }
}

/** A button that is only words, on the faintest of hexagons. */
@Composable
fun WordButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    HexButton(Kind.Word, faceOf(Kind.Word, Blend(colors.primary.copy(alpha = .1f)), colors.primary), onClick, modifier, enabled, high = 36.dp, side = 16.dp, content = content)
}

/** A drawing on a small hexagon. [kind] is for those with a look of their own. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HexIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, kind: Kind = Kind.Icon, face: Face = faceOf(kind, Blend(MaterialTheme.colorScheme.onSurface.copy(alpha = .09f)), LocalContentColor.current), size: Dp = 40.dp, role: Role = Role.Button, on: Boolean? = null, content: @Composable () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val down by animateFloatAsState(if (pressed) 1f else 0f, spring(.5f, 420f), label = "press")
    var menu by remember { mutableStateOf(false) }
    val held = LocalStyler.current != null
    Box(modifier.minimumInteractiveComponentSize().alpha(if (enabled) 1f else .42f), Alignment.Center) {
        Box(
            Modifier.size(size * face.size, size * face.size + face.depth).block(face, face.hex, down)
                .combinedClickable(touch, LocalIndication.current, enabled, role = role, onLongClickLabel = if (held) "Change its look" else null, onLongClick = if (held) ({ menu = true }) else null, onClick = onClick)
                .then(if (on != null) Modifier.semantics { toggleableState = ToggleableState(on) } else Modifier), Alignment.Center,
        ) { CompositionLocalProvider(LocalContentColor provides face.ink) { if (face.icon != null) ChosenIcon(face.icon, size * .56f * face.size, face.ink, size * face.size) else content() } }
        if (menu) StyleMenu(true, kind) { menu = false }
    }
}

/** An icon that was chosen for something: a drawing in [tint] and as large as [size], or an app's icon or picture on a whole hexagon of [whole]. */
@Composable
fun ChosenIcon(icon: String, size: Dp, tint: Color = LocalContentColor.current, whole: Dp = size) {
    val picture = iconKeyIn(icon)?.let { LocalFaces.current[it] }
    if (picture != null) Image(remember(picture) { picture.bitmap.asImageBitmap() }, null, Modifier.size(whole).clipHex())
    else Glyphs.find(icon.takeIf { it.startsWith("@") || ':' !in it } ?: "hexagon")?.let { GlyphIcon(it, size, tint) }
}

/** What the picture of a chosen icon is stored under, or null if it is a drawing. */
fun iconKeyIn(icon: String?) = icon?.let { if (it.startsWith("app:")) it.drop(4) else it.takeIf { it.startsWith("file:") } }

// Switches, sliders and boxes to tick

/** A switch: a hexagon that slides along a long one. */
@Composable
fun HexFlip(on: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val style = hexStyle(Kind.Flip)
    val full = style.fill ?: LocalSkin.current.switches ?: Blend(colors.primary)
    val thumb = style.ink?.middle ?: full.ink
    val at by animateFloatAsState(if (on) 1f else 0f, spring(.62f, 420f), label = "flip")
    val corner = style.corner ?: Feel.now.corner
    val size = style.size ?: 1f
    Canvas(modifier.size(54.dp * size, 30.dp * size)) {
        val track = longHex(this.size, this.size.height / 2, style.tip ?: 1f, corner)
        drawPath(track, colors.onSurface.copy(alpha = .1f))
        drawPath(track, full.brush, alpha = at)
        drawPath(track, style.edge?.brush ?: SolidColor(colors.outline), alpha = if (style.edge != null) 1f else 1 - at, style = Stroke((style.edgeWidth ?: 1.5f).dp.toPx()))
        val r = this.size.height * (.3f + .07f * at)
        knob(Offset(this.size.height * .56f + (this.size.width - this.size.height * 1.12f) * at, this.size.height / 2), r, lerp(colors.onSurfaceVariant, thumb, at), corner, (style.depth ?: 1f) * Feel.now.shade)
    }
}

/** A small standing hexagon to push around. */
private fun DrawScope.knob(at: Offset, r: Float, color: Color, corner: Float, depth: Float) {
    fun hex(c: Offset) = Path().apply { HexPlate.simpleOutline(corner).forEachIndexed { i, p -> (c + p * r).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
    val tall = r * .22f * depth
    if (tall > .5f) drawPath(hex(at + Offset(0f, tall)), lerp(color, Color.Black, .5f))
    drawPath(hex(at), color)
}

/** A hexagon to tick. Its row is what you press. */
@Composable
fun HexCheck(on: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val style = hexStyle(Kind.Flip)
    val full = style.fill ?: LocalSkin.current.switches ?: Blend(colors.primary)
    val shape = hexShape(style.corner)
    Box(modifier.size(26.dp).clip(shape).then(if (on) Modifier.pane(full) else Modifier.border(1.5.dp, colors.outline, shape)), Alignment.Center) { if (on) Glyphs.find("check")?.let { GlyphIcon(it, 17.dp, style.ink?.middle ?: full.ink) } }
}

/** A slider with a hexagon to push. [rail] is what it runs on, or null for one that fills up. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HexSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier, range: ClosedFloatingPointRange<Float>, rail: Brush? = null, knob: Color? = null) {
    val colors = MaterialTheme.colorScheme
    val style = hexStyle(Kind.Slide)
    val full = style.fill ?: LocalSkin.current.switches ?: Blend(colors.primary)
    val corner = style.corner ?: Feel.now.corner
    val color = knob ?: style.ink?.middle ?: readable(full.middle, colors.surface, 3f)
    val size = style.size ?: 1f
    Slider(
        value, onChange, modifier, valueRange = range,
        thumb = { Canvas(Modifier.size(28.dp * size)) { knob(center, this.size.height * .44f, lerp(color, Color.White, .2f), corner, (style.depth ?: 1f) * Feel.now.shade); knob(center, this.size.height * .3f, color, corner, 0f) } },
        track = {
            Canvas(Modifier.fillMaxWidth().height(14.dp * size)) {
                val whole = longHex(this.size, this.size.height / 2, style.tip ?: 1f, corner)
                if (rail != null) drawPath(whole, rail) else {
                    drawPath(whole, colors.onSurface.copy(alpha = .14f))
                    val share = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                    if (share > 0f) clipRect(right = this.size.width * share) { drawPath(whole, full.brush) }
                }
                drawPath(whole, style.edge?.brush ?: SolidColor(colors.outlineVariant), style = Stroke((style.edgeWidth ?: 1f).dp.toPx()))
            }
        },
    )
}

// Words to type

@Composable
fun HexTextField(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null, singleLine: Boolean = false, isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1, prefix: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None, keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = MaterialTheme.colorScheme
    val face = faceOf(Kind.Field, Blend(colors.onSurface.copy(alpha = .05f)), colors.onSurface)
    val ground = face.fill?.middle ?: Color.Transparent
    val line = face.edge?.middle
    OutlinedTextField(
        value, onChange, modifier, label = label, placeholder = placeholder, singleLine = singleLine, isError = isError, supportingText = supportingText, maxLines = maxLines, minLines = minLines, prefix = prefix, trailingIcon = trailingIcon,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, shape = face.long(20.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = face.ink, unfocusedTextColor = face.ink, focusedContainerColor = ground, unfocusedContainerColor = ground, errorContainerColor = ground, unfocusedBorderColor = line ?: colors.outline, focusedBorderColor = line ?: colors.primary),
    )
}

/** Something to look for. */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier, keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default) {
    val face = faceOf(Kind.Field, Blend(MaterialTheme.colorScheme.surfaceContainerHighest), MaterialTheme.colorScheme.onSurface)
    val ground = face.fill?.middle ?: Color.Transparent
    TextField(
        query, onQuery, modifier.then(if (face.edge != null && face.edgeWidth > 0.dp) Modifier.border(face.edgeWidth, face.edge.brush, face.long(28.dp)) else Modifier), placeholder = { FitText(hint) }, singleLine = true, shape = face.long(28.dp), keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.padding(start = 8.dp)) },
        trailingIcon = { if (query.isNotEmpty()) HexIconButton({ onQuery("") }, size = 34.dp) { Icon(painterResource(R.drawable.ic_close), "Clear search", Modifier.size(18.dp)) } },
        colors = TextFieldDefaults.colors(focusedTextColor = face.ink, unfocusedTextColor = face.ink, focusedContainerColor = ground, unfocusedContainerColor = ground, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
    )
}

// Windows and lists

/** The launcher's own window for a question, in place of Android's. */
@Composable
fun HexDialog(
    onDismiss: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier, dismissButton: (@Composable () -> Unit)? = null, icon: (@Composable () -> Unit)? = null, title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null,
) = Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalWhere provides Where.PopUps, LocalStyler provides null, LocalFit provides null) { PopGround { ground, face ->
    val colors = MaterialTheme.colorScheme
    val shape = face.long(28.dp)
    Column(
        Modifier.padding(20.dp).widthIn(280.dp, 420.dp).growIn().then(modifier).shadow(16.dp, shape).clip(shape).pane(ground).border(maxOf(1.dp, face.edgeWidth), face.edge?.brush ?: SolidColor(colors.outlineVariant), shape).padding(24.dp), Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) Box(Modifier.align(Alignment.CenterHorizontally).size(54.dp).clipHex().border(1.5.dp, colors.primary, HexShape), Alignment.Center) { icon() }
        if (title != null) ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
        if (text != null) Box(Modifier.weight(1f, false)) { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() } }
        Together { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) { dismissButton?.let { Box(Modifier.weight(1f, false)) { it() } }; Box(Modifier.weight(1f, false)) { confirmButton() } } }
    }
} } }

/** Everything in it can be read on the color of pop-ups, which it gets along with the look of windows. */
@Composable
fun PopGround(content: @Composable (Blend, Face) -> Unit) {
    val face = faceOf(Kind.Card, LocalSkin.current.popUps ?: Blend(MaterialTheme.colorScheme.surfaceContainerHigh))
    // Nothing shines through a window of its own, so it is as solid as what would be behind it.
    val ground = face.fill!!.on(LocalGlass.current.tone)
    Over(ground.takeIf { LocalSkin.current.popUps != null || hexStyle(Kind.Card).fill != null }, hexStyle(Kind.Card).ink) { content(ground, face) }
}

/** A list that opens below what was pressed. */
@Composable
fun HexMenu(open: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = PopGround { ground, face ->
    DropdownMenu(
        open, onDismiss, shape = face.long(18.dp), containerColor = ground.middle, border = BorderStroke(maxOf(1.dp, face.edgeWidth), face.edge?.brush ?: SolidColor(MaterialTheme.colorScheme.outlineVariant)),
    ) { CompositionLocalProvider(LocalWhere provides Where.PopUps, LocalFit provides null) { content() } }
}

@Composable
fun HexMenuItem(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Color.Unspecified, selected: Boolean = false, end: (@Composable () -> Unit)? = null) {
    val mark = if (color.isSpecified) color else MaterialTheme.colorScheme.primary
    DropdownMenuItem(
        { FitText(text, color = color, fontWeight = if (selected) FontWeight.Bold else null) }, onClick, modifier,
        leadingIcon = if (selected) ({ Box(Modifier.size(10.dp).clipHex().drawBehind { drawRect(mark) }) }) else null, trailingIcon = end,
    )
}

// Messages

/** Something to tell you, which shows for a moment at the bottom of the launcher in place of Android's own. */
object Say {
    var text by mutableStateOf<String?>(null)
        private set
    /** Counts up, so that the same words twice show twice. */
    var count by mutableIntStateOf(0)
        private set
    fun show(what: String) { text = what; count++ }
    fun clear() { text = null }
}

/** Words on a hexagon that float over the page. */
@Composable
fun Bubble(modifier: Modifier = Modifier, side: Dp = 20.dp, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val face = faceOf(Kind.Notice, Blend(colors.surfaceContainerHighest), colors.onSurface)
    Row(
        modifier.clip(face.long()).then(if (face.fill != null) Modifier.pane(face.fill) else Modifier).then(if (face.edge != null && face.edgeWidth > 0.dp) Modifier.border(face.edgeWidth, face.edge.brush, face.long()) else Modifier).heightIn(min = 44.dp).padding(horizontal = side, vertical = 6.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) { CompositionLocalProvider(LocalContentColor provides face.ink) { content() } }
}

@Composable
fun SayHost(modifier: Modifier = Modifier) {
    LaunchedEffect(Say.count) { if (Say.text != null) { kotlinx.coroutines.delay(2_400L + 45L * (Say.text?.length ?: 0)); Say.clear() } }
    RisingBar(Say.text, modifier) { words -> Box(Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth(), Alignment.Center) { Bubble(Modifier.semantics { paneTitle = words }) { Text(words) } } }
}
