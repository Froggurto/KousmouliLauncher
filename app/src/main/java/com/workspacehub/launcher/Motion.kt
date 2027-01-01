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

/** How one page gives way to another. [way] is 1 when a swipe brings the next page from the right, -1 from the left. */
fun turning(from: Panel, to: Panel, way: Int?, instant: Boolean = false): ContentTransform = when {
    // An app is about to cover it, and an animation would stop halfway behind it.
    instant -> EnterTransition.None togetherWith ExitTransition.None
    // All apps lies beside the other tabs.
    from.isTab && to.isTab && (from == Panel.AllApps || to == Panel.AllApps) -> {
        val side = way ?: if (to == Panel.AllApps) 1 else -1
        slideInHorizontally(tween(Feel.ms(TURN), easing = Settle)) { it * side } + fadeIn(tween(Feel.ms(TURN))) togetherWith slideOutHorizontally(tween(Feel.ms(TURN), easing = Settle)) { -it * side } + fadeOut(tween(Feel.ms(TURN)))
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

/** Whether a finger that went by [moved] swiped sideways, rather than wandered. */
fun Density.sideways(moved: Offset) = abs(moved.x) > 72.dp.toPx() && abs(moved.x) > abs(moved.y) * 1.6f

/** The same for up and down. */
fun Density.upright(moved: Offset) = abs(moved.y) > 90.dp.toPx() && abs(moved.y) > abs(moved.x) * 1.8f

/** Whether it was still moving sideways fast when it let go, at [speed] pixels a second. */
fun Density.flicked(moved: Offset, speed: Float) = sideways(moved) && speed * moved.x > 0 && abs(speed) > 650.dp.toPx()
