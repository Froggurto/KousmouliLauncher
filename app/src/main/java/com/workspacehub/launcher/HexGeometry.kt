package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A block's height, as a share of the hexagon's radius. */
val BLOCK_HEIGHT get() = Feel.now.height

/**
 * A plate of hexagons in simple 3D. Positions are relative to the middle of the screen, in pixels,
 * with z pointing out of it. [lean] runs from -1 to 1 on each axis: which way the plate tips.
 * [eye] is how far away it is seen from; nearer looks more dramatic. [tip] is how far the blocks
 * themselves lean, which shows the sides away from the finger. A wide grid leans less than its blocks.
 */
class HexPlate(val radius: Float, val lean: Offset = Offset.Zero, private val eye: Float = radius * 9, private val tip: Offset = lean, private val base: Float = radius) {
    /** The same plate for a hexagon that is [by] times as large as the rest. */
    fun sized(by: Float) = if (by == 1f) this else HexPlate(radius * by, lean, eye, tip, base)

    private val sinX = sin(lean.x * MAX_LEAN)
    private val cosX = cos(lean.x * MAX_LEAN)
    private val sinY = sin(lean.y * MAX_LEAN)
    private val cosY = cos(lean.y * MAX_LEAN)
    /** How far a point moves for each pixel it stands above the top faces. At rest the lower sides show. */
    private val skew = Offset(tip.x * TIP_ACROSS, tip.y * (if (tip.y > 0) TIP_DOWN else TIP_UP) - RISE)
    /** The way the blocks lean on screen. */
    private val toward by lazy { project(0f, 0f, radius) - project(0f, 0f, 0f) }

    /** Sorts blocks for drawing: those farthest the way everything leans come first, since the rest cover their sides. */
    fun depth(at: Offset) = -(at.x * toward.x + at.y * toward.y)

    fun center(slot: Int): Offset = homeCell(slot).center * (radius * GAP)

    /**
     * Where a point lands on screen. A block's top face keeps its true place and its foot shows
     * below, like a keycap.
     */
    fun project(x: Float, y: Float, z: Float): Offset {
        val above = z - radius * BLOCK_HEIGHT
        val x0 = x + above * skew.x
        val y0 = y + above * skew.y
        val x1 = x0 * cosX + z * sinX
        val z1 = -x0 * sinX + z * cosX
        val y1 = y0 * cosY + z1 * sinY
        val z2 = -y0 * sinY + z1 * cosY
        val scale = eye / (eye - z2)
        return Offset((x1 + lean.x * base * SHIFT) * scale, (y1 + lean.y * base * SHIFT) * scale)
    }

    /** The point on the plate's top face that is drawn at [screen]. */
    fun unproject(screen: Offset): Offset {
        var p = screen
        // The lean is slight, so nudging by the leftover error closes in within a few rounds.
        repeat(6) { p += screen - project(p.x, p.y, radius * BLOCK_HEIGHT) }
        return p
    }

    /** The home slot under [point] as drawn right now, or null for the space outside. */
    fun slotAt(point: Offset, height: Float, slots: Int = HOME_SLOTS): Int? = (0 until slots).firstOrNull { covers(point, center(it), height) }

    /** Whether the hexagon at [c] is under [point] as drawn right now. */
    fun covers(point: Offset, c: Offset, height: Float = radius * BLOCK_HEIGHT): Boolean {
        val d = point - project(c.x, c.y, height * .75f)
        val x = abs(d.x)
        // A little larger than the drawn hexagon, so edges are forgiving.
        val r = radius * 1.06f
        return x <= r * sqrt(3f) / 2 && abs(d.y) <= r - x / sqrt(3f)
    }

    companion object {
        private const val RAD = (PI / 180).toFloat()
        private const val MAX_LEAN = 17 * RAD
        /** How far apart hexagons are, where 1 is touching. */
        val GAP get() = Feel.now.gap
        private const val RISE = .5f
        private const val TIP_ACROSS = .55f
        // More is needed downward, to get past the lower sides that show at rest.
        private const val TIP_DOWN = .95f
        private const val TIP_UP = .3f
        private const val SHIFT = .16f

        private class Outlines(val corner: Float) {
            private val points = List(6) { Offset(sin(60 * it * RAD), -cos(60 * it * RAD)) }
            val fine = roundCorners(points, corner = corner)
            val simple = roundCorners(points, 3, corner)
        }
        // A few, since a workspace can have a shape of its own.
        private var made = emptyList<Outlines>()
        @Synchronized private fun of(corner: Float) = made.find { it.corner == corner } ?: Outlines(corner).also { made = (listOf(it) + made).take(6) }
        private fun now() = of(Feel.now.corner)

        /** The same two outlines with corners as round as [corner]. */
        fun outline(corner: Float): List<Offset> = of(corner).fine
        fun simpleOutline(corner: Float): List<Offset> = of(corner).simple
        /** Whether a shape is one hexagon, rather than several joined. */
        fun isSingle(shape: List<Offset>) = made.any { it.fine === shape || it.simple === shape }

        /** A unit pointy-top hexagon with rounded corners, as points in order around the edge. */
        val outline: List<Offset> get() = now().fine
        /** The same with fewer points, for small hexagons. */
        val simpleOutline: List<Offset> get() = now().simple
    }
}

/** Replaces each corner of a closed shape with a small curve. */
fun roundCorners(points: List<Offset>, steps: Int = 6, corner: Float = Feel.now.corner): List<Offset> = buildList {
    for (i in points.indices) {
        val p = points[i]
        val a = p + (points[(i + points.size - 1) % points.size] - p) * corner
        val b = p + (points[(i + 1) % points.size] - p) * corner
        for (step in 0..steps) {
            val t = step / steps.toFloat()
            add(a * ((1 - t) * (1 - t)) + p * (2 * t * (1 - t)) + b * (t * t))
        }
    }
}
