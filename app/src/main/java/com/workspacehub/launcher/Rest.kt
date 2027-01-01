package com.workspacehub.launcher

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How much of the screen's height a finger goes to take everything away or bring it back. */
const val PULL = .32f

/** How far the icons and buttons are out of sight: 0 is there and 1 is gone. */
class Veil(private val scope: CoroutineScope, hidden: Boolean) {
    val away = Animatable(if (hidden) 1f else 0f)
    /** Whether anything is missing. */
    val on by derivedStateOf { away.value > 0f }
    fun drag(to: Float) { scope.launch { away.snapTo(to.coerceIn(0f, 1f)) } }
    fun settle(hidden: Boolean, speed: Float = 0f) { scope.launch { away.animateTo(if (hidden) 1f else 0f, spring(.9f, 210f), speed) } }

    /** Everything that goes away: it follows the finger down while it fades, unless it only fades,, and comes back up the same way. */
    fun Modifier.leaving(slides: Boolean = true) = graphicsLayer {
        val gone = away.value
        translationY = if (slides) gone * size.height * PULL else 0f
        alpha = (1 - gone * 1.1f).coerceIn(0f, 1f)
    }
}

/**
 * Takes everything away when a finger pulls down from the upper part of the screen, between [top] and [zone] pixels. Above that Android opens its own menu.
 * It looks at every touch before the hexagons do and only keeps those that go down.
 */
fun Modifier.pullAway(veil: Veil, top: Float, zone: Float, ready: () -> Boolean, onHide: () -> Unit) = composed {
    val haptics = LocalHapticFeedback.current
    val may by rememberUpdatedState(ready)
    val hide by rememberUpdatedState(onHide)
    pointerInput(top, zone) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.y !in top..zone || !may()) return@awaitEachGesture
            val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            val slop = viewConfiguration.touchSlop
            var pulling = false
            var far = false
            var done = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.find { it.id == down.id } ?: break
                    val by = change.position - down.position
                    speed.addPosition(change.uptimeMillis, change.position)
                    if (!pulling) {
                        if (event.changes.size > 1 || change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) break
                        if (by.getDistance() > slop) { if (by.y > abs(by.x) * 1.4f) pulling = true else break }
                    }
                    if (pulling) {
                        val part = (by.y - slop) / (size.height * PULL)
                        veil.drag(part)
                        // A tick where letting go starts to hide everything.
                        if (part > .4f != far) { far = !far; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        change.consume()
                    }
                    if (!change.pressed) {
                        if (pulling) {
                            val rate = speed.calculateVelocity().y
                            done = if (abs(rate) > 700 * density) rate > 0 else far
                            if (done) hide()
                            veil.settle(done, rate / (size.height * PULL))
                            pulling = false
                        }
                        break
                    }
                }
            } finally { if (pulling) veil.settle(false) }
        }
    }
}

/** The background picture, with more or less blur depending on whether the icons are away. */
@Composable
fun BackPicture(picture: Bitmap, look: Look, veil: Veil) {
    @Composable fun soft(blur: Float) = produceState<Bitmap?>(null, picture, blur) { value = if (blur == 0f) null else withContext(Dispatchers.Default) { runCatching { frosted(picture, blur, 0f) }.getOrNull() } }.value
    @Composable fun Layer(bitmap: Bitmap, modifier: Modifier = Modifier) = Image(remember(bitmap) { bitmap.asImageBitmap() }, null, modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    val (shown, hidden) = soft(look.showBlur) to soft(look.hideBlur)
    Box {
        Layer(shown ?: picture)
        if (veil.on && look.showBlur != look.hideBlur) Layer(hidden ?: picture, Modifier.graphicsLayer { alpha = veil.away.value })
    }
}

/** What is there while everything is hidden: the clock, the lock that can be pulled down, and a way back by swiping up. */
@Composable
fun RestLayer(look: Look, veil: Veil, locked: Boolean, hint: Boolean, backdrop: Boolean, onShow: () -> Unit, onLock: (Boolean) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val top = WindowInsets.statusBars.getTop(density).toFloat()
    val bottom = WindowInsets.systemGestures.getBottom(density).toFloat()
    val high = constraints.maxHeight.toFloat()
    val wide = constraints.maxWidth.toFloat()
    val closed by rememberUpdatedState(locked)
    val now by rememberUpdatedState(look)
    val show by rememberUpdatedState(onShow)

    /** How far the lock has come down, from 0 to 1, and how far it has turned. */
    val drop = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    val pop = remember { Animatable(1f) }
    var lockOut by remember { mutableStateOf(false) }
    /** Counts touches of the lock, as each keeps it here a little longer. */
    var stays by remember { mutableIntStateOf(0) }
    var stuck by remember { mutableIntStateOf(0) }
    fun lockGo(out: Boolean, speed: Float = 0f) {
        lockOut = out
        if (out) stays++
        scope.launch { drop.animateTo(if (out) 1f else 0f, if (out) spring(.48f, 170f) else spring(1f, 200f), speed) }
        scope.launch { if (out) spin.animateTo(360f, spring(.62f, 60f)) else spin.animateTo(0f, tween(300)) }
    }
    LaunchedEffect(lockOut, stays) { if (lockOut) { delay(4_500); lockGo(false) } }
    // Once it was pressed there is nothing left to wait for.
    LaunchedEffect(locked) { if (lockOut) { pop.snapTo(.72f); launch { spin.snapTo(0f); spin.animateTo(360f, spring(.62f, 60f)) }; pop.animateTo(1f, spring(.35f, 300f)); delay(900); lockGo(false) } }
    LaunchedEffect(stuck) { if (stuck > 0) { delay(2_200); stuck = 0 } }

    BackHandler { if (!locked) { onShow(); veil.settle(false) } else stuck++ }
    Box(
        Modifier.fillMaxSize().semantics {
            contentDescription = if (locked) "Background, locked" else "Background"
            onClick(if (locked) "Show the lock" else "Bring everything back") { if (locked) lockGo(true) else { onShow(); veil.settle(false) }; true }
        }.pointerInput(top, bottom) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                // The very top and bottom belong to Android.
                if (down.position.y < top || down.position.y > size.height - bottom) return@awaitEachGesture
                val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                val slop = viewConfiguration.touchSlop
                var way = 0
                var far = false
                var settled = false
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        val by = change.position.y - down.position.y
                        speed.addPosition(change.uptimeMillis, change.position)
                        if (way == 0 && abs(by) > slop) way = if (by < 0) -1 else 1
                        fun tick(on: Boolean) { if (on != far) { far = on; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
                        if (way < 0 && !closed) ((-by - slop) / (size.height * PULL)).let { veil.drag(1 - it); tick(it > .35f) }
                        if (way > 0 && now.lock) ((by - slop) / (size.height * .3f)).let { part ->
                            scope.launch { drop.snapTo(part.coerceIn(0f, .85f)) }
                            scope.launch { spin.snapTo(part.coerceIn(0f, 1f) * 150f) }
                            tick(part > .3f)
                        }
                        change.consume()
                        if (!change.pressed) {
                            val rate = speed.calculateVelocity().y
                            val quick = abs(rate) > 700 * density.density
                            settled = true
                            if (way < 0 && closed) { stuck++; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                            else if (way < 0) (if (quick) rate < 0 else far).let { back -> if (back) show(); veil.settle(!back, rate / (size.height * PULL)) }
                            else if (way > 0 && now.lock) lockGo(if (quick) rate > 0 else far)
                            else if (way == 0 && lockOut) lockGo(false)
                            break
                        }
                    }
                } finally { if (!settled && way < 0 && !closed) veil.settle(true) else if (!settled && way > 0) lockGo(false) }
            }
        },
    )

    if (look.clock) RestClock(look, backdrop, Modifier.graphicsLayer { alpha = ((veil.away.value - .4f) / .6f).coerceIn(0f, 1f) })

    val skin = LocalSkin.current
    val painter = rememberPainter()
    val radius = with(density) { 54.dp.toPx() }
    val at = Offset(wide / 2, high * .44f)
    val blend = skin.theme
    val coming by remember { derivedStateOf { drop.value > .001f } }
    if (coming) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            transformOrigin = TransformOrigin(.5f, at.y / size.height)
            translationY = (drop.value - 1) * (at.y + radius * 2)
            rotationY = spin.value
            cameraDistance = 14f
            scaleX = (.55f + .45f * drop.value) * pop.value
            scaleY = scaleX
        }) {
            val plate = remember(radius) { HexPlate(radius) }
            Canvas(Modifier.fillMaxSize()) { painter.block(this, plate, at - center, 0f, blend.middle, null, fill = blend) }
            val side = 46.dp
            Glyphs.find(if (locked) "lock" else "lock-open")?.let { glyph ->
                GlyphIcon(glyph, side, blend.ink, Modifier.offset { IntOffset((at.x - side.toPx() / 2).roundToInt(), (at.y - side.toPx() / 2).roundToInt()) })
            }
        }
        // The part to press stays put while the drawing turns.
        val side = with(density) { (radius * 2.2f).toDp() }
        if (lockOut) Box(Modifier.offset { IntOffset((at.x - radius * 1.1f).roundToInt(), (at.y - radius * 1.1f).roundToInt()) }.size(side).semantics { contentDescription = if (locked) "Unlock" else "Lock" }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            stays++
            onLock(!locked)
        })
    }

    // Said only the first times, so that nobody is stuck.
    var telling by remember { mutableStateOf(hint) }
    LaunchedEffect(Unit) { if (telling) { delay(5_000); telling = false } }
    Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 40.dp, start = 32.dp, end = 32.dp)) {
        Hint(stuck > 0 || telling && !locked) { Text(
            if (stuck > 0) "Locked. Pull down for the lock." else if (look.lock) "Swipe up to bring everything back, or pull down again for a lock." else "Swipe up to bring everything back.",
            color = Color.White, textAlign = TextAlign.Center, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black.copy(alpha = .7f), blurRadius = 12f)),
        ) }
    }
}

/** Where the words of the clock go. */
enum class ClockSide(val title: String, val bias: Float) { Left("Left", -1f), Middle("Middle", 0f), Right("Right", 1f) }

/** The time in plain large numbers, with the date and what comes next if you want them. */
@Composable
fun RestClock(look: Look, backdrop: Boolean, modifier: Modifier = Modifier, time: LocalDateTime = currentMinute().value) {
    val context = LocalContext.current
    val font = remember(look.clockFont) { Fonts.family(context, look.clockFont) } ?: LocalSkin.current.font
    val blend = (look.clockColor ?: Blend(-1))
    // Always in the same place it could burn into the screen, so it wanders a little.
    val (x, y) = time.minute.let { listOf(0 to 0, 4 to 3, -3 to 6, -6 to 1, 2 to -5, 6 to -2, -4 to -4, 1 to 5)[it % 8] }
    val (across, along) = animateDpAsState(x.dp, tween(4_000), label = "x").value to animateDpAsState(y.dp, tween(4_000), label = "y").value
    val scale = look.clockSize / LocalDensity.current.fontScale
    val shadow = if (backdrop) Shadow(Color.Black.copy(alpha = .35f), Offset(0f, 2f), 18f) else null
    fun style(size: Float, weight: FontWeight, strength: Float = 1f): TextStyle = TextStyle(
        brush = blend.run { Brush.linearGradient(listOf(Color(first).let { it.copy(alpha = it.alpha * strength) }, Color(second ?: first).let { it.copy(alpha = it.alpha * strength) })) },
        fontSize = (size * scale).sp, fontWeight = weight, fontFamily = font, lineHeight = 1.15.em, shadow = shadow,
    )
    val next by produceState<Event?>(null, look.clockEvent, time, CalendarAccess.version) {
        value = if (!look.clockEvent || context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) null
        else withContext(Dispatchers.IO) { nextEvents(context, 1).firstOrNull() }
    }
    val side = look.clockSide
    Box(modifier.fillMaxSize().safeDrawingPadding().padding(28.dp), BiasAlignment(side.bias, look.clockAt * 2 - 1)) {
        Column(Modifier.offset(across, along), Arrangement.spacedBy(2.dp), when (side) { ClockSide.Left -> Alignment.Start; ClockSide.Middle -> Alignment.CenterHorizontally; ClockSide.Right -> Alignment.End }) {
            Text(time.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm")), style = style(86f, FontWeight.Light), maxLines = 1, softWrap = false)
            if (look.clockDate) Text(time.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), style = style(18f, FontWeight.Medium, .92f), maxLines = 1)
            next?.let { Text("${it.title}, ${it.at(time, context)}", Modifier.padding(top = 6.dp), style = style(15f, FontWeight.Normal, .85f), maxLines = 2, textAlign = when (side) { ClockSide.Left -> TextAlign.Start; ClockSide.Middle -> TextAlign.Center; ClockSide.Right -> TextAlign.End }) }
        }
    }
}
