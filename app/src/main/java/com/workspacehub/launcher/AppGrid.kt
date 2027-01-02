package com.workspacehub.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Every app, on disks that roll out of the middle or in one of the other ways of [AppsView], with search and a choice of order. */
@Composable
fun AllApps(
    apps: List<AppEntry>?, sort: AppSort, backdrop: Boolean, genre: (AppEntry) -> Genre, onSort: (AppSort) -> Unit,
    onOpen: (AppEntry) -> Unit, onMenu: (AppEntry, Rect) -> Unit, onSwipe: (way: Int) -> Unit, onClose: () -> Unit, searching: Boolean = false,
    look: Look = Look(), icons: Map<String, HexIcon> = emptyMap(), hubName: String = "Home", onHub: () -> Unit = onClose, onHubHold: () -> Unit = {},
) = Box(Modifier.fillMaxSize()) {
    /** The genre, color or letters that are open as a folder. */
    var opened by remember { mutableStateOf<Tile.Folder?>(null) }
    val byKey = remember(apps) { apps.orEmpty().associateBy { it.key } }
    val own = remember(apps, icons) { icons + apps.orEmpty().mapNotNull { app -> app.icon?.let { app.key to it } } }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
        var query by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (searching) runCatching { focus.requestFocus() } }
        val results = searchApps(apps.orEmpty(), query)
        val plate = MaterialTheme.colorScheme.bar(backdrop)
        Column(Modifier.statusBarsPadding()) {
            // Nothing but the background behind these, so each has its own backing over a picture.
            Row(Modifier.padding(start = 10.dp, top = 4.dp, bottom = 8.dp).background(if (backdrop) plate else Color.Transparent, CircleShape).padding(end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                SignButton(onClose) { Icon(painterResource(R.drawable.ic_back), "Back to home") }
                Text("All apps", Modifier.shrinkToFit(), maxLines = 1, style = MaterialTheme.typography.titleLarge)
            }
            TextField(
                query, { query = it }, Modifier.focusRequester(focus).fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Search apps") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                trailingIcon = { if (query.isNotEmpty()) SignButton({ query = "" }) { Icon(painterResource(R.drawable.ic_close), "Clear search") } },
                singleLine = true, shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (query.isNotBlank()) results.firstOrNull()?.let(onOpen) }),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                for (option in AppSort.entries) Chip(option == sort, { onSort(option) }, { Text(option.title, maxLines = 1) }, Modifier.weight(1f))
            }
        }
        if (results.isEmpty()) return@Column Text(
            if (apps == null) "Reading your apps…" else if (query.isBlank()) "No apps found on this phone." else "No app matches “${query.trim()}”.",
            Modifier.padding(24.dp).background(MaterialTheme.colorScheme.bar(backdrop), CircleShape).padding(horizontal = 16.dp, vertical = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val disk = look.disk
        val room = Modifier.weight(1f).fillMaxWidth().padding(start = disk.sides.dp, end = disk.sides.dp, top = disk.top.dp, bottom = disk.bottom.dp)
        if (disk.view == AppsView.Honeycomb) return@Column Honeycomb(arrange(results, sort, genre), backdrop, onOpen, onMenu, room, onSwipe, look.slideApps, look.swipe, look.snap)
        val asked = query.isNotBlank()
        val genres = apps.orEmpty().map(genre)
        val shades = apps.orEmpty().map { it.icon?.shade }
        val folders = remember(apps, sort, genres, shades, disk.view) {
            if (disk.view != AppsView.Folders) emptyMap() else groupsOf(apps.orEmpty(), sort, genre).let { if (sort == AppSort.Name) joinLetters(it, 4) else it }
                .associate { group -> "group:${group.title}" to Tile.Folder(group.title, group.keys.map { Tile.App(it) }, Blend(group.color ?: SLATE), "group:${group.title}") }
        }
        val disks = remember(results.map { it.key }, asked, sort, genres, shades, disk.view, disk.rings) {
            // What you search for gathers around the middle, the best match first.
            if (asked) return@remember listOf(spiral("", results.map { it.key }))
            val groups = groupsOf(results, sort, genre)
            when (disk.view) {
                AppsView.Pie -> listOf(pieOf(groups, sort))
                AppsView.Folders -> folders.keys.chunked(roomIn(disk.rings)).map { spiral("", it) }
                else -> disksOf(groups, sort, disk.rings)
            }
        }
        DiskView(
            disks, { folders[it] ?: byKey[it]?.let { app -> Tile.App(app.key) } }, { folders[it]?.name ?: byKey[it]?.label.orEmpty() }, own, if (disk.hub) hubIcon(disk.hubIcon, look.duo) else null, hubName,
            look.showApps, if (disk.view == AppsView.Folders && !asked) disk.copy(names = true) else disk, look.slideApps, look.swipe, backdrop,
            { key -> folders[key]?.let { opened = it } ?: byKey[key]?.let(onOpen) }, { key, at -> byKey[key]?.let { onMenu(it, at) } ?: folders[key]?.let { opened = it } },
            onHub, onHubHold, room, morph = asked, onSwipe = onSwipe, snap = look.snap,
        )
    }
    opened?.let { folder -> FolderView(folder, apps, own, look, { opened = null }, { tile -> byKey[tile.iconKey]?.let(onOpen) }, { tile, at -> byKey[tile.iconKey]?.let { onMenu(it, at) } }) }
}

/** A drawing from the library as the middle hexagon, in the color chosen for that. */
@Composable
internal fun hubIcon(name: String, duo: Boolean, color: Blend? = null): HexIcon? {
    val skin = LocalSkin.current
    val scheme = MaterialTheme.colorScheme
    return remember(name, duo, color, skin.hub, skin.symbols, skin.symbolLook, skin.theme, skin.draw, skin.line, scheme.primary, scheme.surface) {
        val glyph = Glyphs.find(name) ?: return@remember null
        val (ground, ink) = symbolColors(glyph, skin.symbolLook, scheme, skin.theme, color ?: skin.hub ?: skin.symbols)
        Logo.ofSymbol(drawGlyph(glyph, 192, skin.draw, skin.line), ground, ink).at(if (duo) IconStyle(duo = true).with(color).painted(if (color == null) Duo.OWN else Blend(color.ink)) else IconStyle(), 192)
    }
}

/**
 * Slide over the apps to see their names and let go to open one (or with [slide] off, tap one), or swipe sideways to leave. Pinch to zoom, then drag to move around.
 * With [snap] the app under a resting finger comes to the middle.
 */
@Composable
fun Honeycomb(groups: List<Pair<String?, List<AppEntry>>>, backdrop: Boolean, onOpen: (AppEntry) -> Unit, onMenu: (AppEntry, Rect) -> Unit, modifier: Modifier, onSwipe: ((way: Int) -> Unit)? = null, slide: Boolean = true, ease: Float = 1f, snap: Boolean = false, corner: Float? = null) =
    BoxWithConstraints(modifier.clipToBounds().testTag("honeycomb")) {
        val density = LocalDensity.current
        val haptics = LocalHapticFeedback.current
        val measurer = rememberTextMeasurer()
        val scope = rememberCoroutineScope()
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val middle = Offset(width / 2, height / 2)
        val keys = groups.map { (title, members) -> title to members.map { it.key } }
        val layout = remember(keys, width, height) {
            with(density) { layoutApps(keys, width - 16.dp.toPx(), height - 12.dp.toPx(), 46.dp.toPx(), 24.dp.toPx()) }
        }
        val byKey = remember(groups) { groups.flatMap { it.second }.associateBy { it.key } }

        // Apps slide from their old places when the order or the space changes.
        val progress = remember { Animatable(1f) }
        var old by remember { mutableStateOf(layout) }
        var shown by remember { mutableStateOf(layout) }
        var zoom by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        fun placeOf(key: String): Offset {
            val to = shown.places[key] ?: return Offset.Zero
            val from = old.places[key] ?: return to
            return from + (to - from) * progress.value
        }
        fun radius() = old.radius + (shown.radius - old.radius) * progress.value
        val lean = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
        val centering = remember { Centering(scope, { pan }, { scope.launch { lean.animateTo(Offset.Zero, spring(.7f, 200f)) } }) { pan = it } }
        val opens by rememberUpdatedState(slide)
        val centers by rememberUpdatedState(snap)
        LaunchedEffect(layout) {
            if (layout === shown) return@LaunchedEffect
            centering.reset()
            old = AppLayout(radius(), shown.places.keys.associateWith(::placeOf), emptyList())
            progress.snapTo(0f)
            shown = layout
            zoom = 1f
            pan = Offset.Zero
            progress.animateTo(1f, spring(.8f, 220f))
        }

        var origin by remember { mutableStateOf(Offset.Zero) }
        var pressed by remember { mutableStateOf<String?>(null) }
        val open by rememberUpdatedState(onOpen)
        val menu by rememberUpdatedState(onMenu)
        val swipe by rememberUpdatedState(onSwipe)
        /** Whether a finger that rests first slides over the apps, to open one or only to bring it to the middle. */
        val sliding by rememberUpdatedState(slide || snap)
        val light by rememberUpdatedState(ease)
        val entries by rememberUpdatedState(byKey)
        fun plate() = HexPlate(radius() * zoom / HexPlate.GAP, lean.value, maxOf(width, height) * 2.6f, lean.value / .3f)
        fun appAt(finger: Offset, pan: Offset): String? {
            val at = (plate().unproject(centering.at(finger) - middle) - pan) / zoom
            return shown.places.keys.minByOrNull { (placeOf(it) - at).getDistanceSquared() }?.takeIf { (placeOf(it) - at).getDistance() < radius() }
        }
        fun boxOf(key: String) = boxAround(listOf(origin + middle + (placeOf(key) * zoom + pan).let { plate().project(it.x, it.y, radius() * zoom * BLOCK_HEIGHT) }), radius() * zoom)
        fun moveTo(to: Offset) {
            val x = width / 2 * (zoom - 1)
            val y = height / 2 * (zoom - 1)
            pan = Offset(to.x.coerceIn(-x, x), to.y.coerceIn(-y, y))
        }
        fun leanTo(finger: Offset) {
            val raw = (finger - middle) / (minOf(width, height) / 2)
            val far = raw.getDistance()
            scope.launch { lean.animateTo((if (far > 1) raw / far else raw) * .3f * Feel.now.lean, spring(.6f, 200f)) }
        }

        Box(Modifier.fillMaxSize().pointerInput(width, height) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var moved = false
                var two = false
                var swiping = false
                var last = down.position
                var stay = false
                centering.begin(down.position)
                val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                pressed = appAt(down.position, pan)
                leanTo(down.position)
                try {
                    while (true) {
                        val event = try {
                            if (moved || two) awaitPointerEvent()
                            else {
                                val waited = currentEvent.changes[0].uptimeMillis - down.uptimeMillis
                                withTimeout(maxOf(1L, viewConfiguration.longPressTimeoutMillis - waited)) { awaitPointerEvent() }
                            }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            val app = pressed?.let(entries::get)
                            if (app == null) { moved = true; continue }
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            menu(app, boxOf(app.key))
                            break
                        }
                        val fingers = event.changes.filter { it.pressed }
                        // The phone took the finger over, for its own back gesture for example.
                        if (event.changes.all { it.isConsumed }) break
                        if (fingers.size > 1) {
                            two = true
                            pressed = null
                            val centroid = event.calculateCentroid(useCurrent = false) - middle
                            val before = zoom
                            zoom = (before * event.calculateZoom()).coerceIn(1f, maxOf(1f, 64.dp.toPx() / shown.radius))
                            moveTo(centroid + (pan - centroid) * (zoom / before) + event.calculatePan())
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        if (fingers.isEmpty()) {
                            event.changes.find { it.id == down.id }?.let { speed.addPosition(it.uptimeMillis, it.position) }
                            val went = last - down.position
                            if (swiping) { if (swipe != null && !two && carried(went.x, speed.calculateVelocity().x, light)) swipe?.invoke(if (went.x < 0) 1 else -1) }
                            else if (!two && moved && !opens) pressed?.let { stay = true; centering.center(placeOf(it) * zoom) }
                            else if (!two) pressed?.let(entries::get)?.let(open)
                            break
                        }
                        val change = event.changes.find { it.id == down.id }
                        if (two || change == null) continue
                        last = change.position
                        speed.addPosition(change.uptimeMillis, last)
                        val way = change.position - down.position
                        if (!moved && way.getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            swiping = zoom <= 1.02f && kotlin.math.abs(way.x) > kotlin.math.abs(way.y) && (!sliding || change.uptimeMillis - down.uptimeMillis <= REST)
                        }
                        if (moved) {
                            if (swiping || !sliding && zoom <= 1.02f) pressed = null
                            else if (zoom > 1.02f) {
                                pressed = null
                                moveTo(pan + change.position - change.previousPosition)
                            } else appAt(change.position, centering.goal).let {
                                if (it != null && it != pressed) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                pressed = it
                            }
                        }
                        if (moved && centers) centering.rest(change.position, viewConfiguration.touchSlop, middle, drags = zoom > 1.02f) { (if (zoom > 1.02f) appAt(change.position, pan) else pressed)?.let { placeOf(it) * zoom } }
                        leanTo(centering.at(change.position))
                        change.consume()
                    }
                } finally {
                    pressed = null
                    centering.end(stay || zoom > 1.02f)
                    scope.launch { lean.animateTo(Offset.Zero, spring((Feel.now.calm + .07f).coerceAtMost(1f), 160f)) }
                }
            }
        })

        val painter = rememberPainter(corner)
        val fit = LocalSkin.current.fitText
        val font = LocalSkin.current.font
        val colors = MaterialTheme.colorScheme
        val quiet = if (backdrop) colors.onSurface else colors.onSurfaceVariant
        val shade = if (backdrop) Shadow(colors.surface, blurRadius = 8f) else null
        Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
            val plate = plate()
            val top = plate.radius * BLOCK_HEIGHT
            // Small hexagons get simpler corners, which look the same and keep a full screen smooth.
            val shape = if (plate.radius < 34.dp.toPx()) painter.simpleOutline else painter.outline
            fun spot(p: Offset) = middle + (p * zoom + pan).let { plate.project(it.x, it.y, top) }
            for (title in shown.titles) {
                val text = measurer.measure(
                    title.text, TextStyle(quiet.copy(alpha = quiet.alpha * progress.value.coerceIn(0f, 1f)), 12.sp * zoom, FontWeight.Medium, fontFamily = font, shadow = shade),
                    TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (title.width * zoom).toInt().coerceAtLeast(1)),
                )
                drawText(text, topLeft = spot(title.at) - Offset(0f, text.size.height / 2f))
            }
            val names = plate.radius >= 36.dp.toPx()
            fun app(key: String, lift: Float) {
                val app = byKey[key] ?: return
                val at = placeOf(key) * zoom + pan
                val seen = spot(placeOf(key))
                val far = plate.radius * 2
                if (seen.x < -far || seen.y < -far || seen.x > width + far || seen.y > height + far) return
                painter.block(this, plate, at, lift, app.icon?.color ?: Color(0xFF30353B), app.icon, shape, glow = lift > 0)
                if (names && lift == 0f) label(colors, measurer, font, app.label, seen + Offset(0f, plate.radius * .62f), plate.radius * 1.3f, 10.dp.toPx(), fit = fit)
            }
            for (key in shown.places.keys.sortedBy { plate.depth(placeOf(it)) }) if (key != pressed) app(key, 0f)
            pressed?.let { key ->
                app(key, 1f)
                byKey[key]?.let { label(colors, measurer, font, it.label, spot(placeOf(key)) - Offset(0f, plate.radius + 34.dp.toPx()), width * .8f, 16.dp.toPx(), fit = fit) }
            }
        }

        // Invisible, for screen readers: the drawing itself means nothing to them.
        for ((key, app) in byKey) key(key) {
            Box(
                Modifier.offset {
                    val p = middle + placeOf(key) * zoom + pan - Offset(radius(), radius()) * .5f
                    IntOffset(p.x.roundToInt(), p.y.roundToInt())
                }.size(with(density) { layout.radius.toDp() }).semantics {
                    contentDescription = app.label
                    role = Role.Button
                    onClick { onOpen(app); true }
                    onLongClick("Options") { onMenu(app, boxOf(key)); true }
                }
            )
        }
    }

/** A name on a pill, kept on screen. */
fun DrawScope.label(colors: ColorScheme, measurer: TextMeasurer, font: FontFamily?, name: String, at: Offset, widest: Float, size: Float, edge: Color = Color.Transparent, fit: Boolean = true) {
    fun style(by: Float) = TextStyle(colors.onSurface, (size * by / density / fontScale).sp, FontWeight.Medium, fontFamily = font)
    // A name that is too wide gets smaller first, and is only cut off when it couldn't be read any smaller.
    val by = if (!fit) 1f else (widest / measurer.measure(name, style(1f), maxLines = 1, softWrap = false).size.width.coerceAtLeast(1)).coerceIn(.7f, 1f)
    val text = measurer.measure(name, style(by), TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = widest.toInt().coerceAtLeast(1)))
    val box = Size(text.size.width + size, text.size.height + size * .4f)
    val x = (at.x - box.width / 2).coerceIn(0f, maxOf(0f, this.size.width - box.width))
    val y = (at.y - box.height / 2).coerceIn(0f, maxOf(0f, this.size.height - box.height))
    drawRoundRect(colors.surfaceContainer.copy(alpha = .92f), Offset(x, y), box, CornerRadius(box.height / 2))
    if (edge.alpha > 0) drawRoundRect(edge, Offset(x, y), box, CornerRadius(box.height / 2), style = Stroke(1.5.dp.toPx()))
    drawText(text, topLeft = Offset(x + size / 2, y + size * .2f))
}
