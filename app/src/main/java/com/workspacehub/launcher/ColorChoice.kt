package com.workspacehub.launcher

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.graphics.Bitmap
import android.graphics.Color as Rgb
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val rainbow = List(7) { Color.hsv(it * 60f % 360, .85f, .95f) }

/** Names for colors taken from a picture. */
fun named(colors: List<Color>): List<Pair<String, Int>> = colors.mapIndexed { i, color -> "${shadeOf(color.toArgb()).name}, color ${i + 1}" to color.toArgb() }

/** The color choice that is unfolded. There is never more than one, so that they don't push each other off the screen. */
private var unfolded by mutableStateOf<Any?>(null)

/** Folds it again, such as when painting begins. */
fun foldColors() { unfolded = null }

/** How a color is called, such as "Blue to Purple, 40% clear". */
fun describe(blend: Blend): String {
    val (first, second) = shadeOf(blend.first).name to blend.second?.let { shadeOf(it).name }
    return (if (second == null) first else if (second == first) "$first gradient" else "$first to $second") + if (blend.isClear) ", ${((1 - blend.alpha) * 100).roundToInt()}% see-through" else ""
}

/**
 * The one way to choose a color, used for everything: a line that shows the color and unfolds into palettes, mixing, gradients and transparency.
 * Null means [auto], or can't be chosen without one. [presets] are colors that suit what is being colored. Without [gradients] it is one solid color.
 */
@Composable
fun BlendChoice(
    selected: Blend?, auto: Blend?, presets: List<Pair<String, Int>>?, label: String = "", title: String = label.removeSuffix(": ").ifEmpty { "Color" }, autoName: String = "Automatic",
    gradients: Boolean = true, start: Boolean = false, onPick: (Blend?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val me = remember { Any() }
    val open = unfolded === me
    DisposableEffect(me) { if (start) unfolded = me; onDispose { if (unfolded === me) unfolded = null } }
    Remember(selected)
    // Left alone, it shows what automatic gives.
    val shown = selected ?: auto ?: Blend(Color.Black)
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "fold")
    Column(Modifier.fillMaxWidth().clip(CardShape).background(colors.onSurface.copy(alpha = .055f))) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Fold" else "Unfold", role = Role.Button) { unfolded = if (open) null else me }.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Swatch(shown, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                FitText(if (selected == null) autoName else describe(selected), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Text("▾", Modifier.rotate(turn), colors.onSurfaceVariant)
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) { Choosing(selected, auto, shown, presets, label, gradients, onPick) }
        }
    }
}

/** A hexagon in a color. What is see-through shows a light and a dark half behind it. */
@Composable
fun Swatch(blend: Blend, size: Dp) = Box(Modifier.size(size).clip(HexShape).then(if (blend.isClear) Modifier.background(Brush.linearGradient(.5f to Color(0xFFE2E5E9), .5f to Color(0xFF40454B))) else Modifier).background(blend.brush).border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .6f), HexShape))

@Composable
private fun Choosing(selected: Blend?, auto: Blend?, shown: Blend, presets: List<Pair<String, Int>>?, label: String, gradients: Boolean, onPick: (Blend?) -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun Heading(text: String) = Text(text, color = quiet, style = MaterialTheme.typography.labelLarge)
    // Only a gradient you chose yourself goes on when you pick another color.
    val second = selected?.second
    fun put(to: Blend) = onPick(to.clear(shown.alpha))
    val palettes = palettesFor(presets, gradients, gradients)
    PalettePick(palettes, openPalette(palettes))
    if (gradients) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Pick("${label}Fill", listOf("One color", "Gradient"), if (shown.second == null) "One color" else "Gradient", { it }, Modifier.weight(1f)) {
            if (it == "One color") { if (shown.second != null) onPick(shown.copy(second = null)) } else if (shown.second == null) onPick(shown.copy(second = partner(Color(shown.first)).toArgb()))
        }
        if (second != null) Pick("${label}Goes", ways, ways.find { it.second == shown.angle }, { it.first }, Modifier.weight(1f), none = "${shown.angle}°") { onPick(shown.copy(angle = it.second)) }
    }
    Hexagons(selected, auto, shown.solid.first, palettes, label, { onPick(null) }, { onPick(it) }) { put(Blend(it, second, shown.angle)) }
    if (second != null) {
        Heading("Second color")
        val suited = Blend(partner(Color(shown.solid.first)))
        val now = Blend(shown.solid.second!!)
        Hexagons(now.takeIf { it != suited }, suited, now.first, palettes, "${label}Second: ", { put(shown.copy(second = suited.first)) }, null) { put(shown.copy(second = it)) }
        WordButton({ onPick(shown.copy(first = second, second = shown.first)) }) { Text("Swap the two colors") }
        Heading("Direction, ${shown.angle}°")
        Slide(shown.angle.toFloat(), { onPick(shown.copy(angle = it.roundToInt() % 360)) }, "${label}Direction", 0f..359f)
    }
    if (gradients) Measure("Transparency", 1 - shown.alpha, 0f..1f, Steps.clear, "${label}Transparency") { onPick(shown.clear(1 - (it * 20).roundToInt() / 20f)) }
    SaveColor(selected, palettes)
}

/** The colors of the open palette, after "automatic" and one that mixes any color. [onWhole] takes those that come with a gradient or transparency of their own. */
@Composable
private fun Hexagons(selected: Blend?, auto: Blend?, color: Int, palettes: List<Palette>, label: String, onAuto: () -> Unit, onWhole: ((Blend) -> Unit)?, onPick: (Int) -> Unit) = Column {
    val open = openPalette(palettes)
    val store = LocalSwatches.current
    val first = selected?.solid?.first
    fun same(one: Blend) = if (one.second == null && !one.isClear) first == one.first else selected == one
    val custom = selected != null && palettes.none { palette -> palette.colors.any { same(it.second) } }
    var mixing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        if (auto != null) ColorHexagon("${label}Automatic color", selected == null, auto.brush, { mixing = false; onAuto() }) { Text("A", color = auto.ink, fontWeight = FontWeight.Medium) }
        ColorHexagon("${label}Any color", mixing || custom, Brush.sweepGradient(rainbow), { mixing = !mixing; if (selected == null) onPick(color) })
        for ((name, one) in open.colors) {
            val kept = name.startsWith("Recent ") || name.startsWith("Saved ")
            if (onWhole == null && one.second != null) continue
            ColorHexagon(
                label + name, !mixing && same(one), one.brush, { mixing = false; if (onWhole != null && (one.second != null || one.isClear || kept)) onWhole(one) else onPick(one.solid.first) },
                when {
                    store == null || open.name == SUGGESTED || open.name == RECENT -> null
                    name.startsWith("Saved ") -> ({ removing.value = Removal("Remove ${name.removePrefix("Saved ")} from your saved colors?") { store.forget(one) } })
                    else -> ({ removing.value = Removal("Take this color out of ${open.name}?") { store.take(open.name, one) } })
                },
            )
        }
    }
    AnimatedVisibility(mixing, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { ColorMixer(color, label, onPick) }
}

/** A color that is about to be removed from where it is kept. */
private class Removal(val title: String, val run: () -> Unit)
private val removing = mutableStateOf<Removal?>(null)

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
private fun SaveColor(now: Blend?, palettes: List<Palette>) {
    val store = LocalSwatches.current ?: return
    var naming by remember { mutableStateOf(false) }
    if (now != null && store.saved.none { it.second == now }) {
        if (!naming) WordButton({ naming = true }) { Text(if (now.second == null) "Save this color" else "Save this gradient") }
        else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            var name by remember { mutableStateOf("") }
            HexTextField(name, { name = it.take(20) }, Modifier.weight(1f), label = { Text("Name for it") }, singleLine = true)
            MainButton({ store.save(name.trim(), now); naming = false }, enabled = name.isNotBlank()) { Text("Save color") }
        }
    }
    val open = openPalette(palettes)
    if (now != null && open.name != SUGGESTED && open.name != RECENT && open.name != SAVED && open.colors.none { it.second == now }) WordButton({ store.add(open.name, now) }) { Text("Add to ${open.name}") }
    removing.value?.let { gone -> Ask(gone.title, "Whatever uses it keeps it.", "Remove", { removing.value = null }, onYes = gone.run) }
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
            HexTextField(
                code, { typed -> code = typed.removePrefix("#").filter { it.isLetterOrDigit() }.take(6).uppercase(); if (code.length == 6) code.toIntOrNull(16)?.let { onPick(it or (255 shl 24)) } },
                Modifier.width(150.dp).semantics { contentDescription = "${label}Color code" }, label = { Text("Color code") }, prefix = { Text("#") }, singleLine = true,
            )
            if (picture != null) WordButton({ picking = true }) { Text("Pick from background") }
        }
        if (picking && picture != null) PictureColor(picture, { picking = false }) { picking = false; onPick(it) }
    }
}

/** Takes a color from wherever you touch the background picture. */
@Composable
private fun PictureColor(picture: Bitmap, onClose: () -> Unit, onPick: (Int) -> Unit) {
    var color by remember { mutableStateOf<Int?>(null) }
    HexDialog(
        onClose, title = { Text("Touch a color") },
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
            Box(Modifier.fillMaxWidth().height(36.dp).clip(PillShape).background(color?.let(::Color) ?: Color.Transparent).border(1.dp, MaterialTheme.colorScheme.outlineVariant, PillShape))
        } },
        confirmButton = { MainButton({ color?.let(onPick) }, enabled = color != null) { Text("Use it") } },
        dismissButton = { WordButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun ColorSlider(name: String, label: String, value: Float, most: Float, track: List<Color>, onChange: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    FitText(name, Modifier.width(88.dp), MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.typography.bodyMedium)
    HexSlider(value, onChange, Modifier.weight(1f).semantics { contentDescription = label + name }, 0f..most, Brush.horizontalGradient(track), MaterialTheme.colorScheme.onSurface)
}

/** Ways a gradient can go, in degrees clockwise from up. */
private val ways = listOf("Down" to 180, "Up" to 0, "Left to right" to 90, "Right to left" to 270, "Diagonal ↘" to 135, "Diagonal ↙" to 225, "Diagonal ↗" to 45, "Diagonal ↖" to 315)

/** The background of an icon, the colors of its logo and how far it is zoomed in. */
@Composable
fun IconLook(logo: Logo, style: IconStyle, onStyle: (IconStyle) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp), color = quiet, style = MaterialTheme.typography.labelLarge)
    val presets = remember(logo) { named(logo.colors) }
    DuoChoice(
        style.duo, "Kousmouli style", "The logo in two shades on matte black. Parts with colors of their own stay apart.", style.paint, remember(logo) { if (Duo.colorful(logo.brand)) Duo.of(logo.brand) else logo.tone }, presets, style.zoom,
        onPaint = { onStyle(style.painted(it)) }, onZoom = { onStyle(style.copy(zoom = it)) },
    ) { onStyle(style.copy(duo = it)) }
    if (style.duo) return@Column
    BlendChoice(style.blend, logo.ground, presets, title = "Background", autoName = "The icon's own") { onStyle(style.with(it)) }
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
    if (coloring) BlendChoice(style.paint, Blend(logo.ground.ink), presets, "Logo: ", "Logo color") { if (it == null) { coloring = false; onStyle(style.painted(null)) } else onStyle(style.painted(it)) }
    if (coloring || style.brand) Toggle("Keep its light and dark places", "For logos with details, which would turn into one flat shape.", style.shaded, 0.dp) { onStyle(style.copy(shaded = it)) }
    if (inside) {
        Toggle("Background shows through the middle", "Joins what is inside the shape, like the three lines in Spotify's circle, with the background. Off keeps it in a color of its own.", style.joined, 0.dp) { onStyle(style.copy(joined = it)) }
        if (!style.joined) {
            BlendChoice(style.inner?.let { Blend(it) }, Blend(logo.innerColor), presets, "Inside: ", "Color inside the shape", gradients = false) { onStyle(style.copy(inner = it?.first)) }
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
    var packing by remember { mutableStateOf(false) }
    val keep = LocalKeep.current
    val scope = rememberCoroutineScope()
    val kinds = buildList { add(if (full) "As in Settings" else "As it is"); if (full) add("The app's own icon"); add("A picture"); if (keep != null) add("From an icon pack"); if (now != null) add("One of Kousmouli's icons") }
    Pick("Shows", kinds, when { now != null -> kinds.last(); selected == null -> kinds[0]; selected == IconStyle.ORIGINAL -> kinds[1]; else -> "A picture" }, { it }) {
        when (it) { "A picture" -> onPicture(); "From an icon pack" -> packing = true; "The app's own icon" -> onPick(IconStyle.ORIGINAL); kinds[0] -> onPick(null) }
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
    WordButton({ all = true }) { Text("All ${Glyphs.all.size} icons") }
    if (packing) PackPicker({ packing = false }) { picture -> packing = false; if (keep != null) scope.launch { onPick(keep(Picked(picture))) } }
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
                    Row { WordButton(cropper.pick) { Text("Another picture") }; WordButton({ whole(file)?.let { cropper.again(it.first, it.second) } }) { Text("Crop it") } }
                }
                if (person != null) ContactPhotoButton(person.name, person.to) { show(Picked(it)) }
                note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            IconLook(shown, style) { style = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton({ onSave(style) }) { Text("Save") }
                WordButton({ style = base }, enabled = style != base) { Text("Start over") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WordButton({ Copied.take(style) }) { Text("Copy this look") }
                WordButton({ Copied.icon?.let { style = it.copy(symbol = style.symbol) } }, enabled = Copied.icon != null) { Text("Paste a look") }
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
    HexDialog(
        onClose, title = { Text("Which apps?") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item { Choice("All of them", chosen.size == apps.size) { chosen = if (it) apps.map { app -> app.key }.toSet() else emptySet() } }
                items(apps, key = { it.key }) { app -> Choice(app.label, app.key in chosen) { chosen = if (it) chosen + app.key else chosen - app.key } }
            }
        },
        confirmButton = { MainButton({ onYes(chosen) }, enabled = chosen.size >= least) { Text(yes) } },
        dismissButton = { WordButton(onClose) { Text("Cancel") } },
    )
}

/** Chooses one app. */
@Composable
fun AppPick(apps: List<AppEntry>, onClose: () -> Unit, onPick: (AppEntry) -> Unit) = HexDialog(
    onClose, title = { Text("Which app?") },
    text = { LazyColumn(Modifier.heightIn(max = 380.dp)) { items(apps, key = { it.key }) { app -> ListRow(app.label, { onPick(app) }) { HexBadge(app.icon, app.label, app.icon?.color ?: Color.Gray, 40) } } } },
    confirmButton = { WordButton(onClose) { Text("Cancel") } },
)

@Composable
private fun Choice(text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    HexCheck(on)
    Text(text)
}
