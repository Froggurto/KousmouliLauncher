package com.workspacehub.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The shape of the hexagons and how they move. */
data class Feel(
    /** How large the home tab's hexagons are, where 1 fills the screen's width comfortably. */
    val size: Float = 1f,
    /** How far apart they are: 1 is touching. */
    val gap: Float = 1.09f,
    /** How round their corners are, as a share of each side. */
    val corner: Float = .17f,
    /** How tall the blocks are, as a share of their radius. */
    val height: Float = .34f,
    /** How far everything leans toward the finger. */
    val lean: Float = 1f,
    /** How long it rocks afterwards, from 0 to 1. */
    val wobble: Float = .8f,
    /** How fast pages and menus move, where 1 is normal. */
    val speed: Float = 1f,
    /** How strongly the sides of blocks are shaded, and where the light comes from, in degrees clockwise from the top. */
    val shade: Float = 1f, val light: Float = LIGHT,
) {
    /** How soon rocking dies down, as springs measure it. */
    val calm get() = (1 - .9f * wobble).coerceIn(.1f, 1f)

    fun toMap(): Map<String, Any?> = mapOf("feel.size" to size, "feel.gap" to gap, "feel.corner" to corner, "feel.height" to height, "feel.lean" to lean, "feel.wobble" to wobble, "feel.speed" to speed, "feel.shade" to shade, "feel.light" to light)

    companion object {
        val SIZE = .6f..1.1f
        val GAP = 1f..1.35f
        val CORNER = .02f..(.48f)
        val HEIGHT = 0f..(.7f)
        val LEAN = 0f..1.6f
        val WOBBLE = 0f..1f
        val SPEED = .5f..4f
        val SHADE = 0f..2.2f
        val TURN = 0f..359f
        /** From the upper left. */
        const val LIGHT = 311f

        /** The one in use. Kept here rather than passed around, since every hexagon depends on it. */
        var now by mutableStateOf(Feel())

        fun read(from: Map<String, *>) = Feel().let { base ->
            fun part(key: String, usual: Float, range: ClosedFloatingPointRange<Float>) = ((from["feel.$key"] as? Number)?.toFloat() ?: usual).takeIf { it.isFinite() }?.coerceIn(range) ?: usual
            Feel(part("size", base.size, SIZE), part("gap", base.gap, GAP), part("corner", base.corner, CORNER), part("height", base.height, HEIGHT), part("lean", base.lean, LEAN), part("wobble", base.wobble, WOBBLE), part("speed", base.speed, SPEED), part("shade", base.shade, SHADE), part("light", base.light, TURN))
        }

        /** How long something that usually takes [ms] should take now. */
        fun ms(ms: Int) = (ms / now.speed).toInt()
    }
}

/** Ready-made feels. */
enum class Feeling(val title: String, val about: String, val feel: Feel) {
    Standard("Standard", "As it comes", Feel()),
    Calm("Calm", "Hardly moves", Feel(lean = .45f, wobble = .2f, height = .26f, speed = .8f)),
    Playful("Playful", "Round, tall and wobbly", Feel(corner = .32f, height = .46f, lean = 1.4f, wobble = .95f, gap = 1.12f)),
    Snappy("Snappy", "Quick, without rocking", Feel(lean = .7f, wobble = .3f, speed = 2f)),
    Compact("Compact", "Small and close together", Feel(size = .8f, gap = 1.04f, height = .24f, speed = 1.3f)),
    Chunky("Chunky", "Thick blocks that nearly touch", Feel(size = 1.06f, gap = 1.05f, height = .62f, corner = .2f)),
    Flat("Flat and still", "No height and no movement", Feel(height = 0f, lean = 0f, wobble = 0f, speed = 1.6f)),
}

/** Names for values of the sliders, so that nobody has to hunt for a good one. */
object Steps {
    val size = listOf("Tiny" to .65f, "Small" to .82f, "Normal" to 1f, "Big" to 1.08f)
    val gap = listOf("Touching" to 1f, "Close" to 1.04f, "Normal" to 1.09f, "Airy" to 1.18f, "Far apart" to 1.3f)
    val corner = listOf("Sharp" to .02f, "Crisp" to .08f, "Normal" to .17f, "Soft" to .3f, "Nearly a circle" to .48f)
    val height = listOf("Flat" to 0f, "Low" to .18f, "Normal" to .34f, "Tall" to .5f, "Towers" to .68f)
    val lean = listOf("Static" to 0f, "Gentle" to .45f, "Normal" to 1f, "Strong" to 1.5f)
    val wobble = listOf("None" to 0f, "A little" to .4f, "Wobbly" to .8f, "Jelly" to 1f)
    val shade = listOf("None" to 0f, "Soft" to .6f, "Normal" to 1f, "Deep" to 1.5f, "Dramatic" to 2.1f)
    val light = listOf("Above" to 0f, "Upper right" to 49f, "Right" to 90f, "Below" to 180f, "Left" to 270f, "Upper left" to 311f)
    val tip = listOf("Box" to 0f, "Blunt" to .5f, "Hexagon" to 1f, "Long" to 1.5f)
    val fit = listOf("Hardly" to .9f, "A little" to .8f, "Normal" to .65f, "Very small" to .45f)
    val line2 = listOf("On the edge" to 0f, "Just above" to 24f, "Above" to 72f, "High" to 140f)
    val speed = listOf("Slow" to .6f, "Normal" to 1f, "Quick" to 1.8f, "Instant" to 4f)
    val zoom = listOf("Tiny" to .6f, "Small" to .8f, "Normal" to 1f, "Big" to 1.3f, "Huge" to 1.7f)
    val weight = listOf("Hairline" to -1f, "Thin" to -.5f, "As it is" to 0f, "Bold" to .5f, "Heavy" to 1f)
    val line = listOf("Fine" to 1.2f, "Normal" to 2f, "Bold" to 2.5f, "Heavy" to 3f)
    val vibrancy = listOf("Gray" to 0f, "Muted" to .6f, "Normal" to 1f, "Vivid" to 1.4f, "Neon" to 2f)
    val dim = listOf("Not at all" to 0f, "A little" to .2f, "Medium" to .35f, "Dark" to .6f, "Very dark" to .8f)
    val text = listOf("Small" to .85f, "Normal" to 1f, "Big" to 1.15f, "Huge" to 1.35f)
    val strength = listOf("Hint" to .2f, "Soft" to .4f, "Medium" to .7f, "Full" to 1f)
    val clear = listOf("Solid" to 0f, "A little" to .25f, "Half" to .5f, "Glass" to .8f, "Clear" to .95f)
    val glass = listOf("None" to 0f, "A little" to .25f, "Medium" to .5f, "Strong" to 1f)
    val zone = listOf("Only the top" to 70f, "Normal" to 130f, "Upper third" to 260f, "Upper half" to 420f)
    val clock = listOf("Small" to .7f, "Normal" to 1f, "Big" to 1.3f, "Huge" to 1.7f)
    val place = listOf("Top" to 0f, "High" to .12f, "Middle" to .5f, "Low" to .8f, "Bottom" to 1f)
    val content = listOf("Small" to .7f, "Normal" to 1f, "Big" to 1.25f, "Huge" to 1.5f)
    val round = listOf("Square" to 0f, "Soft" to 16f, "Round" to 28f, "Very round" to 40f)
    val solid = listOf("See-through" to 0f, "Glass" to .4f, "Milky" to .75f, "Solid" to 1f)
    val edge = listOf("None" to 0f, "Fine" to 1f, "Bold" to 2f, "Heavy" to 4f)
    val ringGap = listOf("Overlapping" to .85f, "Normal" to 1f, "Loose" to 1.2f, "Far out" to 1.5f)
    val ringSize = listOf("Tiny" to .6f, "Small" to .8f, "Normal" to 1f, "Big" to 1.1f)
    val swipe = listOf("Firm" to .6f, "Normal" to 1f, "Light" to 1.5f, "Very light" to 2.2f)
    val pad = listOf("None" to 0f, "Small" to 12f, "Medium" to 32f, "Large" to 64f, "Huge" to 120f)
    val disk = listOf("Small" to .7f, "Fits the screen" to 1f, "Big" to 1.25f, "Huge" to 1.5f)
    val least = listOf("Anything" to 12f, "Small" to 20f, "Easy to hit" to 28f, "Large" to 38f)
    val slices = listOf("None" to 0f, "Small" to .2f, "Normal" to .35f, "Wide" to .8f)
    val pace = listOf("Instant" to 0f, "Quick" to 20f, "Normal" to 45f, "Slow" to 100f, "Very slow" to 200f)
    val each = listOf("Snappy" to 220f, "Normal" to 460f, "Gentle" to 800f, "Dreamy" to 1_300f)
    val most = listOf("Half a second" to 500f, "Short" to 1_000f, "Normal" to 1_600f, "Long" to 3_000f, "No hurry" to 6_000f)
    val back = listOf("At once" to 0f, "Quick" to 200f, "Normal" to 320f, "Slow" to 800f)
    val side = listOf("Tiny" to 2f, "Small" to 4f, "Medium" to 7f, "Normal" to 10f, "Huge" to 16f)
}
