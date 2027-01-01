package com.workspacehub.launcher

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Starts briskly and settles softly. */
private val Settle = CubicBezierEasing(.2f, .0f, 0f, 1f)
private const val TURN = 460

/** Glides the side menu in or out. */
@Suppress("DEPRECATION") // Its replacement has no say in the speed, and the usual one is abrupt.
suspend fun DrawerState.glide(to: DrawerValue) = animateTo(to, tween(Feel.ms(TURN), easing = Settle))

/** Whether it is one of the places in the side menu, rather than a page opened from one. */
private val Panel.isTab get() = this == Panel.Home || this is Panel.Grid || this == Panel.AllApps || this == Panel.Projects || this == Panel.Settings

/**
 * How one page gives way to another. [way] is where a swipe brings the next page from: 1 is the right, -1 the left, 2 below and -2 above.
 * Without one, All apps grows out of the point you [touched] and shrinks back into it.
 */
fun turning(from: Panel, to: Panel, way: Int?, instant: Boolean = false, touched: TransformOrigin = TransformOrigin.Center): ContentTransform = when {
    // An app is about to cover it, and an animation would stop halfway behind it.
    instant -> EnterTransition.None togetherWith ExitTransition.None
    from.isTab && to.isTab && (from == Panel.AllApps || to == Panel.AllApps) -> {
        val side = way?.let { if (it > 0) 1 else -1 } ?: 0
        // The page that leaves moves less than the one that comes, as if it were farther away.
        fun <T> ease(ms: Int = TURN) = tween<T>(Feel.ms(ms), easing = Settle)
        when {
            way == null && to == Panel.AllApps -> scaleIn(ease(), .12f, touched) + fadeIn(ease(260)) togetherWith scaleOut(ease(), 1.12f, touched) + fadeOut(ease(260))
            way == null -> (fadeIn(ease()) + scaleIn(ease(), 1.12f, touched) togetherWith scaleOut(ease(), .12f, touched) + fadeOut(ease(380))).apply { targetContentZIndex = -1f }
            kotlin.math.abs(way) == 2 -> slideInVertically(ease()) { if (to == Panel.AllApps) it * side else it * side / 3 } + fadeIn(ease()) togetherWith slideOutVertically(ease()) { if (to == Panel.AllApps) -it * side / 3 else -it * side } + fadeOut(ease(320))
            else -> slideInHorizontally(ease()) { it * side } + fadeIn(ease()) togetherWith slideOutHorizontally(ease()) { -it * side * 2 / 3 } + fadeOut(ease())
        }
    }
    from.isTab && to.isTab -> fadeIn(tween(Feel.ms(340), Feel.ms(90))) + scaleIn(tween(Feel.ms(TURN), easing = Settle), .9f) togetherWith fadeOut(tween(Feel.ms(200))) + scaleOut(tween(Feel.ms(TURN), easing = Settle), 1.06f)
    // Pages rise over the tab they belong to and sink back.
    to.isTab -> (fadeIn(tween(Feel.ms(300))) togetherWith fadeOut(tween(Feel.ms(260))) + slideOutVertically(tween(Feel.ms(380), easing = Settle)) { it / 5 }).apply { targetContentZIndex = -1f }
    else -> fadeIn(tween(Feel.ms(260))) + slideInVertically(tween(Feel.ms(TURN), easing = Settle)) { it / 5 } togetherWith fadeOut(tween(Feel.ms(300)))
}

/** Lets a dialog grow in softly instead of appearing at once. */
fun Modifier.growIn() = composed {
    val grown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, tween(Feel.ms(380), easing = Settle)) }
    graphicsLayer {
        alpha = (grown.value * 1.6f).coerceAtMost(1f)
        scaleX = .82f + .18f * grown.value
        scaleY = scaleX
    }
}

/** Slides a bar up from the bottom while [value] is set, and keeps its last contents while it slides away. */
@Composable
fun <T : Any> RisingBar(value: T?, modifier: Modifier, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    AnimatedVisibility(value != null, modifier, slideInVertically(tween(Feel.ms(420), easing = Settle)) { it } + fadeIn(tween(Feel.ms(200))), slideOutVertically(tween(Feel.ms(320), easing = Settle)) { it } + fadeOut(tween(Feel.ms(320)))) { last?.let { content(it) } }
}

/** Shows a hint while [on], growing in and fading out. */
@Composable
fun Hint(on: Boolean, content: @Composable () -> Unit) =
    AnimatedVisibility(on, enter = fadeIn(tween(Feel.ms(240))) + scaleIn(tween(Feel.ms(320), easing = Settle), .85f), exit = fadeOut(tween(Feel.ms(220))) + scaleOut(tween(Feel.ms(220)), .92f)) { content() }

/** How long a finger may rest, in milliseconds, before moving it means sliding over the hexagons rather than swiping. */
const val REST = 160L

/** Whether a finger that went by [moved] swiped sideways, rather than wandered. More [ease] takes less of a move. */
fun Density.sideways(moved: Offset, ease: Float = 1f) = abs(moved.x) > 72.dp.toPx() / ease && abs(moved.x) > abs(moved.y) * 1.6f

/** Whether a swipe that went [moved] along its way and left at [speed] pixels a second should be carried out. A short quick one counts as much as a long slow one. */
fun Density.carried(moved: Float, speed: Float, ease: Float = 1f): Boolean {
    // Going back at the end is a change of mind.
    if (speed * moved < 0 && abs(speed) > 200.dp.toPx()) return false
    return abs(moved) > 84.dp.toPx() / ease || abs(moved) > 18.dp.toPx() && abs(speed) > 520.dp.toPx() / ease
}

/** How far a page follows a finger that went [moved]: closely at first, then less, so that it never runs away. */
fun Density.follow(moved: Float, far: Float): Float = far * kotlin.math.tanh(moved / far)
