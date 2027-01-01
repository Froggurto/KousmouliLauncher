package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** How one hexagon comes in. */
enum class Entrance(val title: String) {
    Roll("Roll out around the middle"), Float("Float up from below"), Drop("Drop from above"), Fly("Fly in from outside"), Pop("Pop up"), Rise("Rise out of the plate"), Twirl("Twirl out of the middle"), Fade("Fade in"), None("No animation"),
}

/** Which hexagon comes first. */
enum class Turns(val title: String) {
    Clockwise("Clockwise, ring by ring"), Hand("Like the hand of a clock"), Slices("Slice by slice"), Random("In a random pattern"), Inward("From the outside in"), Together("All at once"),
}

/** How a group of hexagons appears. Times are in milliseconds. */
data class Show(
    val style: Entrance, val turns: Turns,
    /** The time from one hexagon to the next, how long each takes, and the longest that all of it may take. */
    val pace: Float = 45f, val each: Float = 460f, val most: Float = 1_600f,
) {
    fun toMap(name: String): Map<String, Any?> = mapOf("$name.style" to style.name, "$name.turns" to turns.name, "$name.pace" to pace, "$name.each" to each, "$name.most" to most)

    companion object {
        val PACE = 0f..250f
        val EACH = 120f..1_500f
        val MOST = 300f..6_000f
        val home = Show(Entrance.Float, Turns.Random, 20f, 260f, 400f)
        /** What [home] was in 0.14.0, where it took too long. */
        val slowHome = Show(Entrance.Float, Turns.Random, 60f, 620f, 1_500f)
        val apps = Show(Entrance.Roll, Turns.Clockwise)
        val folder = Show(Entrance.Roll, Turns.Clockwise, 55f, 420f, 1_200f)

        fun read(map: Map<String, *>, name: String, usual: Show): Show {
            fun number(key: String, usual: Float, range: ClosedFloatingPointRange<Float>) = (map["$name.$key"] as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(range) ?: usual
            return Show(
                Entrance.entries.find { it.name == map["$name.style"] } ?: usual.style, Turns.entries.find { it.name == map["$name.turns"] } ?: usual.turns,
                number("pace", usual.pace, PACE), number("each", usual.each, EACH), number("most", usual.most, MOST),
            )
        }
    }
}

/** The direction of a point as seen from the middle, in degrees clockwise from the top. */
fun clockOf(at: Offset): Float = if (at == Offset.Zero) 0f else (atan2(at.x, -at.y) * 180 / PI).toFloat().let { if (it < -.01f) it + 360 else it.coerceAtLeast(0f) }

/** When each of some hexagons comes in. [places] are in any unit, and [slices] says which slice each belongs to. */
class Cue(private val show: Show, places: List<Offset>, slices: List<Int> = emptyList()) {
    private val ranks = IntArray(places.size)

    init {
        // Hexagons of one ring aren't all equally far, so this counts rings as the grid does.
        val rings = places.map { at -> Cell.nearest(at).ring }
        val clock = places.map(::clockOf)
        val order = places.indices.sortedWith(when (show.turns) {
            Turns.Clockwise, Turns.Together -> compareBy({ rings[it] }, { clock[it] })
            Turns.Hand -> compareBy({ clock[it] }, { rings[it] })
            Turns.Slices -> compareBy({ slices.getOrElse(it) { 0 } }, { rings[it] }, { clock[it] })
            Turns.Inward -> compareBy({ -rings[it] }, { clock[it] })
            // Always the same pattern for as many hexagons, so that a redraw can't shuffle it halfway.
            Turns.Random -> List(places.size) { it }.shuffled(Random(places.size * 31 + 7)).let { mixed -> compareBy { mixed[it] } }
        })
        if (show.turns != Turns.Together) order.forEachIndexed { rank, i -> ranks[i] = rank }
    }

    private val last = ranks.maxOrNull() ?: 0
    private val each = minOf(show.each, show.most)
    private val gap = if (last == 0) 0f else minOf(show.pace, (show.most - each) / last)

    /** How long all of it takes at normal speed. */
    val total: Float = if (show.style == Entrance.None || places.isEmpty()) 0f else each + gap * last

    /** How far along number [i] is when [done] of the whole time has passed. Both run from 0 to 1. */
    fun of(i: Int, done: Float): Float = if (done >= 1f || total == 0f) 1f else ((done * total - ranks[i] * gap) / each).coerceIn(0f, 1f)
}

/** Where a hexagon is on its way in, next to its final place. [lift] is how far it stands out of the plate. */
data class Moment(val at: Offset, val scale: Float, val alpha: Float, val lift: Float)

private fun soft(t: Float) = 1 - (1 - t).pow(3)
private fun springy(t: Float) = 1 + 2.4f * (t - 1).pow(3) + 1.4f * (t - 1).pow(2)
private fun around(clock: Float, far: Float) = (clock * PI / 180).let { Offset((sin(it) * far).toFloat(), (-cos(it) * far).toFloat()) }

/** A hexagon bound for [place], [t] of the way from 0 to 1. [reach] is how far away the edge of the screen is, in the same unit. */
fun Entrance.at(t: Float, place: Offset, reach: Float): Moment {
    if (t >= 1f) return Moment(place, 1f, 1f, 0f)
    val e = soft(t)
    return when (this) {
        // Out of the middle to the top of its ring, then along that ring to its place.
        Entrance.Roll -> Moment(around(clockOf(place) * (t * t * (3 - 2 * t)), place.getDistance() * soft((t * 2.2f).coerceAtMost(1f))), .3f + .7f * soft((t * 1.8f).coerceAtMost(1f)), 1f, .5f * sin(PI * t).toFloat())
        Entrance.Twirl -> Moment(around(clockOf(place) - 200 * (1 - e), place.getDistance() * e), .2f + .8f * e, 1f, 0f)
        Entrance.Float -> Moment(place + Offset(sin(PI * 2 * t).toFloat() * (1 - t) * reach * .03f, (1 - e) * (reach - place.y)), .7f + .3f * e, (t * 3).coerceAtMost(1f), 0f)
        Entrance.Drop -> Moment(place - Offset(0f, (1 - e) * (reach + place.y)), 1.3f - .3f * e, (t * 3).coerceAtMost(1f), (1 - e))
        Entrance.Fly -> Moment(if (place == Offset.Zero) place else place + place / place.getDistance() * ((1 - e) * reach), .6f + .4f * e, (t * 3).coerceAtMost(1f), 0f)
        Entrance.Pop -> Moment(place, springy(t).coerceAtLeast(0f), 1f, 0f)
        Entrance.Rise -> Moment(place, .9f + .1f * e, (t * 4).coerceAtMost(1f), (springy(t) - 1) * 1.8f)
        Entrance.Fade -> Moment(place, 1f, t, 0f)
        Entrance.None -> Moment(place, 1f, 1f, 0f)
    }
}
