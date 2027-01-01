package com.workspacehub.launcher

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a finger has to stay still before the app under it comes to the middle. */
private const val REST_MS = 280L

/**
 * Brings the app that a finger rests on to the middle of the screen. [pan] is how far the view is moved now and [move] moves it.
 * The finger itself stays where it is, so from then on it counts as being over the app in the middle.
 */
class Centering(private val scope: CoroutineScope, private val pan: () -> Offset, /** An app is on its way to the middle, with the finger in effect above it. */ private val onRest: () -> Unit = {}, private val move: (Offset) -> Unit) {
    /** Where the view is or is going to. What is under the finger goes by this, so that it doesn't change on the way. */
    var goal = Offset.Zero
        private set
    private var slip = Offset.Zero
    private var still = Offset.Zero
    private var last = Offset.Zero
    private var waiting: Job? = null
    private var moving: Job? = null

    /** A finger came down. */
    fun begin(finger: Offset) { slip = Offset.Zero; still = finger; last = finger; waiting?.cancel() }

    /** The place that [finger] counts as. */
    fun at(finger: Offset) = finger + slip

    /** The finger moved to [finger]. If it stays within [near] of there, what is at [place] goes to the [middle]. When [drags], the finger also moves the view itself. */
    fun rest(finger: Offset, near: Float, middle: Offset, drags: Boolean = false, place: () -> Offset?) {
        last = finger
        if ((finger - still).getDistance() < near && waiting != null) return
        still = finger
        waiting?.cancel()
        if (drags) moving?.cancel()
        waiting = scope.launch {
            delay(REST_MS)
            val to = place() ?: return@launch
            if ((pan() + to).getDistance() < 1f) return@launch
            if (!drags) { slip = middle - last; onRest() }
            center(to)
        }
    }

    /** Moves the view so that [place] is in the middle. */
    fun center(place: Offset) {
        goal = -place
        moving?.cancel()
        moving = scope.launch { AnimationState(Offset.VectorConverter, pan()).animateTo(goal, spring(.78f, 170f)) { move(value) } }
    }

    /** The finger let go. Unless the view should [stay], it goes back. */
    fun end(stay: Boolean) {
        waiting?.cancel()
        waiting = null
        if (!stay && (goal != Offset.Zero || pan() != Offset.Zero)) center(Offset.Zero)
    }

    /** Forgets everything without moving. */
    fun reset() { waiting?.cancel(); waiting = null; moving?.cancel(); goal = Offset.Zero; slip = Offset.Zero }
}
