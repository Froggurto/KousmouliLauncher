package com.workspacehub.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private fun twentieths(value: Float) = (value * 20).roundToInt() / 20f

/** Changes how controls look: all of them, those of one kind, those on one screen, or one kind on one screen. */
@Composable
fun StylePage(look: Look, apps: List<AppEntry>, at: Pair<Where?, Kind?>, onAt: (Where?, Kind?) -> Unit, onLook: (Look) -> Unit, onBack: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val (where, kind) = at
    val key = HexStyles.key(where, kind)
    val own = look.styles[key] ?: HexStyle()
    val above = HexStyles.above(look.styles, where, kind)
    val now = own.over(above)
    fun set(to: HexStyle) = onLook(look.copy(styles = if (to == HexStyle()) look.styles - key else look.styles + (key to to)))
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    /** A choice, with a way back to what the level above says while it has one of its own. */
    @Composable fun One(mine: Boolean, reset: () -> Unit, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        content()
        if (mine) WordButton(reset) { Text("Same as above it") }
    }
    FormPage("Buttons and windows", onBack, keep = true) {
        Text("What you choose for everything counts everywhere, until you choose something else for a screen or for one kind of control. You can also hold most buttons to get here.", color = quiet)
        Pick("On", listOf<Where?>(null) + Where.entries, where, { it?.title ?: "Every screen" }, none = "Every screen") { onAt(it, kind) }
        Pick("Which", listOf<Kind?>(null) + Kind.entries.filter { one -> one.drawn.let { !it || where == Where.Apps || where == Where.Projects } }, kind, { it?.title ?: "Everything" }, none = "Everything") { onAt(where, it) }

        Box(Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .05f)).padding(16.dp), Alignment.Center) { CompositionLocalProvider(LocalWhere provides where, LocalStyler provides null) { Example(kind, where, look) } }
        if (kind?.icon != null) {
            Heading("Icon")
            IconSource(own.icon, kind.icon, apps, usual = "The usual one") { set(own.copy(icon = it)) }
        }
        Heading("Colors")
        One(own.fill != null, { set(own.copy(fill = null)) }) { BlendChoice(own.fill, above.fill ?: LocalSkin.current.theme, null, "Fill: ", "Fill", if (above.fill != null) "As above it" else "The usual") { set(own.copy(fill = it)) } }
        One(own.ink != null, { set(own.copy(ink = null)) }) { BlendChoice(own.ink, above.ink ?: Blend(MaterialTheme.colorScheme.onSurface), null, "Words: ", "Words and drawings", if (above.ink != null) "As above it" else "Whatever can be read", gradients = kind?.drawn == true) { set(own.copy(ink = it)) } }
        if (kind?.drawn != true) {
            One(own.edge != null, { set(own.copy(edge = null)) }) { BlendChoice(own.edge, above.edge ?: LocalSkin.current.theme, null, "Edge: ", "Edge", if (above.edge != null) "As above it" else "The usual") { set(own.copy(edge = it)) } }
            One(own.edgeWidth != null, { set(own.copy(edgeWidth = null)) }) { Measure("Thickness of the edge", now.edgeWidth ?: if (now.edge != null) 1.5f else 0f, HexStyle.EDGE, Steps.edge, shown = { "${(it * 2).roundToInt() / 2f} dp" }) { set(own.copy(edgeWidth = (it * 2).roundToInt() / 2f)) } }
            Heading("Shape")
            One(own.corner != null, { set(own.copy(corner = null)) }) { Measure("Roundness", now.corner ?: look.feel.corner, Feel.CORNER, Steps.corner) { set(own.copy(corner = (it * 50).roundToInt() / 50f)) } }
            if (kind !in setOf(Kind.Icon, Kind.Paint, Kind.Menu)) One(own.tip != null, { set(own.copy(tip = null)) }) { Measure("How pointed the ends are", now.tip ?: 1f, HexStyle.TIP, Steps.tip) { set(own.copy(tip = twentieths(it))) } }
            if (kind == null || kind.solid || kind in setOf(Kind.Flip, Kind.Slide, Kind.Word, Kind.Icon, Kind.Chip, Kind.Title, Kind.Open)) One(own.depth != null, { set(own.copy(depth = null)) }) { Measure("How tall they stand", now.depth ?: if (kind == null || kind.solid || kind == Kind.Flip || kind == Kind.Slide) 1f else 0f, HexStyle.DEPTH, Steps.shade) { set(own.copy(depth = twentieths(it))) } }
        }
        One(own.size != null, { set(own.copy(size = null)) }) { Measure("Size", now.size ?: 1f, HexStyle.SIZE, Steps.content) { set(own.copy(size = twentieths(it).coerceIn(HexStyle.SIZE))) } }
        if (kind == null || kind in setOf(Kind.Main, Kind.Side, Kind.Word, Kind.Chip, Kind.Title, Kind.Open)) One(own.text != null, { set(own.copy(text = null)) }) { Measure("Size of the words", now.text ?: 1f, HexStyle.TEXT, Steps.content) { set(own.copy(text = twentieths(it).coerceIn(HexStyle.TEXT))) } }

        Together { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            SideButton({ Copied.take(now) }, Modifier.weight(1f)) { Text("Copy") }
            SideButton({ Copied.hex?.let { set(it.copy(icon = own.icon)) } }, Modifier.weight(1f), enabled = Copied.hex != null) { Text("Paste") }
            SideButton({ set(HexStyle()) }, Modifier.weight(1f), enabled = own != HexStyle()) { Text("Reset") }
        } }

        Heading("For all hexagons, apps too")
        Shading(look, onLook)
        Heading("Words")
        Toggle("Keep words readable", "Colors you choose for words give way as far as needed on the color behind them.", look.guard, 0.dp) { onLook(look.copy(guard = it)) }
        Measure("How small words may get to fit", look.fitLeast, Look.FIT, Steps.fit) { onLook(look.copy(fitLeast = twentieths(it))) }
        Toggle("Words side by side are equally large", "As large as the one with the least room.", look.fitEqual, 0.dp) { onLook(look.copy(fitEqual = it)) }
        if (look.styles.isNotEmpty()) {
            var asking by remember { mutableStateOf(false) }
            SideButton({ asking = true }) { Text("Reset every button and window") }
            if (asking) Ask("Reset every button and window?", "All ${look.styles.size} looks you chose here go back to the usual.", "Reset", { asking = false }) { onLook(look.copy(styles = emptyMap())) }
        }
    }
}

/** A question with a yes and a no. */
@Composable
fun Ask(title: String, text: String?, yes: String, onClose: () -> Unit, no: String = "Keep", danger: Boolean = true, onYes: () -> Unit) = HexDialog(
    onClose, { if (danger) WordButton({ onYes(); onClose() }) { Text(yes, color = MaterialTheme.colorScheme.error) } else MainButton({ onYes(); onClose() }) { Text(yes) } },
    dismissButton = { WordButton(onClose) { Text(no) } }, title = { Text(title) }, text = text?.let { { Text(it) } },
)

/** What a control looks like now. */
@Composable
private fun Example(kind: Kind?, where: Where?, look: Look) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        @Composable fun Show(one: Kind) {
            when (one) {
                Kind.Main -> MainButton({}) { Text("Main button") }
                Kind.Side -> SideButton({}) { Text("Quieter button") }
                Kind.Word -> WordButton({}) { Text("Word button") }
                Kind.Icon -> HexIconButton({}) { Icon(painterResource(R.drawable.ic_edit), null) }
                Kind.Chip -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip(true, {}, { Text("Chosen") }); Chip(false, {}, { Text("Not chosen") }) }
                Kind.Field -> HexTextField("Words you type", {}, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                Kind.Drop -> Pick("A list", listOf("First", "Second"), "First", { it }) {}
                Kind.Notice -> Bubble { Text("A message") }
                Kind.Card -> PopGround { ground, face -> Column(Modifier.clip(face.long()).pane(ground).border(maxOf(1.dp, face.edgeWidth), (face.edge ?: Blend(colors.outlineVariant)).brush, face.long()).padding(20.dp)) { Text("A window", style = MaterialTheme.typography.titleMedium); Text("With words in it.") } }
                Kind.Flip -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { HexFlip(true); HexFlip(false); HexCheck(true) }
                Kind.Slide -> Slide(.6f, {}, "Example")
                Kind.Menu -> MenuButton(false) {}
                Kind.Paint -> HexIconButton({}, kind = Kind.Paint, face = faceOf(Kind.Paint, Blend(colors.surfaceContainerHighest), colors.onSurface, depth = 3.dp), size = 44.dp) { Icon(painterResource(R.drawable.ic_brush), null) }
                Kind.Title, Kind.Open -> HexButton(one, faceOf(one, Blend(colors.surfaceContainerLow), colors.primary), {}) { Text(if (one == Kind.Title) "Workspace" else "Open") }
                Kind.Row, Kind.PageHome, Kind.PageApps, Kind.PageProjects, Kind.PageSettings -> CompositionLocalProvider(LocalWhere provides Where.Menu) { PageRow(one, if (one == Kind.Row) "A row" else one.title.substringBefore(" in the"), true) {} }
                Kind.Hub -> hubIcon(look.disk.hubIcon, look.duo, where ?: Where.Apps)?.let { HexBlock(it, 84.dp) }
            }
        }
        if (kind != null) Show(kind) else for (one in listOf(Kind.Main, Kind.Side, Kind.Chip, Kind.Flip)) Show(one)
    }
}

/** How the sides of every hexagon are shaded. This is the same wherever it shows. */
@Composable
fun Shading(look: Look, onLook: (Look) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val feel = look.feel
    Measure("Shading of the sides", feel.shade, Feel.SHADE, Steps.shade) { onLook(look.copy(feel = feel.copy(shade = twentieths(it)))) }
    Measure("Where the light comes from", feel.light, Feel.TURN, Steps.light, shown = { "${it.roundToInt()}°" }) { onLook(look.copy(feel = feel.copy(light = it.roundToInt().toFloat()))) }
    Toggle("Light rim", "A line of light along the edge that faces it.", look.rim, 0.dp) { onLook(if (look.duo) look.copy(duoRim = it) else look.copy(shine = it)) }
}

/** Everything about the Kousmouli style, the same for one icon as for all of them. Without [onZoom] the size is somewhere else. */
@Composable
fun DuoChoice(on: Boolean, title: String, about: String, paint: Blend?, auto: Blend?, presets: List<Pair<String, Int>>?, zoom: Float, side: androidx.compose.ui.unit.Dp = 0.dp, onPaint: (Blend?) -> Unit, onZoom: (Float) -> Unit, onFlip: (Boolean) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Toggle(title, about, on, side, onChange = onFlip)
    if (on) Column(Modifier.padding(horizontal = side), Arrangement.spacedBy(8.dp)) {
        BlendChoice(paint, auto ?: LocalSkin.current.theme, presets, title = "Its two shades", autoName = "From each logo") { onPaint(it) }
        Measure("Zoom", zoom, IconStyle.ZOOM, Steps.zoom) { onZoom(twentieths(it)) }
        LocalStyler.current?.let { styler -> Shading(styler.look(), styler.change) }
    }
}

/** An icon as the block it is on the home tab, sides and light included. */
@Composable
fun HexBlock(icon: HexIcon, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val painter = rememberPainter()
    androidx.compose.foundation.Canvas(modifier.size(size * .87f, size * (1f + BLOCK_HEIGHT * .26f))) {
        val r = size.toPx() / 2
        painter.block(this, HexPlate(r), androidx.compose.ui.geometry.Offset(0f, -(this.size.height - r * 2) / 2), 0f, icon.color, icon, glow = false)
    }
}

/** Says something in small quiet words. */
@Composable
fun Quiet(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) = Text(text, modifier, MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align, style = MaterialTheme.typography.bodyMedium)
