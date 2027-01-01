package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiskTest {
    private fun keys(count: Int, name: String = "k") = List(count) { "$name$it" }

    @Test fun `disks fill from the top, clockwise and ring by ring`() {
        val disk = spiral("", keys(20))
        assertEquals(keys(20), disk.seats.map { it.key })
        assertEquals(20, disk.seats.map { it.cell }.toSet().size)
        assertEquals(disk.seats.map { it.cell.ring }.sorted(), disk.seats.map { it.cell.ring })
        assertFalse(Cell(0, 0) in disk.seats.map { it.cell })
        for (ring in 1..3) disk.seats.filter { it.cell.ring == ring }.map { clockOf(it.cell.center) }.let { assertEquals(it.sorted(), it) }
        assertEquals(36, roomIn(3))
        assertEquals(3, ringsFor(36))
        assertEquals(4, ringsFor(37))
    }

    @Test fun `slices are as large as their groups and never share a hexagon`() {
        for (sizes in listOf(listOf(1, 40, 3, 9), listOf(5, 5), listOf(12, 1, 1, 1, 30, 2), List(13) { 4 + it })) {
            val groups = sizes.mapIndexed { i, size -> Group("g$i", keys(size, "g$i-")) }
            val disk = pie("", groups)
            assertEquals(sizes.sum(), disk.seats.map { it.cell }.toSet().size)
            assertEquals(groups.flatMap { it.keys }.toSet(), disk.seats.map { it.key }.toSet())
            assertEquals(ringsFor(sizes.sum()), disk.rings)
            assertEquals(sizes, sizes.indices.map { i -> disk.seats.count { it.slice == i } })
            assertEquals(disk.slices.map { it.clock }.sorted(), disk.slices.map { it.clock })
        }
    }

    @Test fun `neighboring letters share a slice when they have few apps`() {
        val letters = listOf("A" to 1, "B" to 1, "C" to 4, "D" to 6, "E" to 1).map { (name, size) -> Group(name, keys(size, name)) }
        assertEquals(listOf("A–C", "D–E"), joinLetters(letters, 4).map { it.title })
        assertEquals(13, joinLetters(letters, 4).sumOf { it.keys.size })
    }

    @Test fun `a disk holds whole letters, and every genre has its own`() {
        val letters = ('A'..'Z').map { Group("$it", keys(5, "$it")) }
        val disks = disksOf(letters, AppSort.Name, 3)
        assertEquals(130, disks.sumOf { it.seats.size })
        assertTrue(disks.all { it.rings <= 3 })
        for (letter in letters) assertEquals(1, disks.count { disk -> disk.seats.any { it.key in letter.keys } })
        val genres = disksOf(listOf(Group("Games", keys(80)), Group("Music", keys(3, "m"))), AppSort.Genre, 3)
        assertEquals(listOf("Games, 1 of 3", "Games, 2 of 3", "Games, 3 of 3", "Music"), genres.map { it.title })
        // One letter alone can be more than a disk holds.
        assertEquals(50, disksOf(listOf(Group("A", keys(50))), AppSort.Name, 3).sumOf { it.seats.size })
    }

    @Test fun `every animation starts hidden, ends in place and keeps to its longest time`() {
        val places = spiral("", keys(60)).seats.map { it.cell.center }
        for (turns in Turns.entries) for (style in Entrance.entries) {
            val cue = Cue(Show(style, turns, 250f, 500f, 2_000f), places, places.indices.map { it / 10 })
            assertTrue("$turns", cue.total <= 2_000.5f)
            for (i in places.indices) {
                assertEquals(1f, cue.of(i, 1f), .001f)
                if (style != Entrance.None) assertEquals(0f, cue.of(i, 0f), .001f)
                val end = style.at(1f, places[i], 10f)
                assertEquals(places[i], end.at)
                assertEquals(1f, end.scale, 0f)
                // No jump at the very end.
                style.at(.999f, places[i], 10f).let { if (style != Entrance.None) { assertTrue("$style ${it.at} ${places[i]}", (it.at - places[i]).getDistance() < .1f); assertEquals(1f, it.scale, .05f); assertEquals(1f, it.alpha, .05f) } }
            }
        }
        assertEquals(0f, Entrance.Roll.at(0f, places[5], 10f).at.getDistance(), 0f)
        assertEquals(0f, Cue(Show.apps, emptyList()).total, 0f)
    }

    @Test fun `the new choices are kept, and the old second ring carries over`() {
        val look = Look(
            rings = setOf(0, 2, 5), ringSize = mapOf(2 to .8f), ringGap = mapOf(5 to 1.3f), swipe = 1.5f, slideHome = false, slideApps = false, showAgain = false, showHome = Show(Entrance.Drop, Turns.Inward, 10f, 300f, 900f),
            disk = DiskLook(AppsView.Pie, 4, 1.2f, 30f, .6f, false, false, true, 10f, 20f, 30f, DiskTurn.Slide, 100f, true, 2_000f, false, "settings", "none", "star", 1.3f),
            pageSolid = .5f, cardSolid = .4f, cardRound = 10f, cardEdge = 2f, cardTint = false,
        )
        fun kept(map: Map<String, Any?>) = Look.read(map.filterValues { it != null })
        assertEquals(look, kept(look.toMap()))
        assertEquals(Look(), kept(Look().toMap()))
        assertEquals(setOf(0, 1, 2), kept(mapOf("twoRings" to true)).rings)
        assertEquals(setOf(0, 1), kept(mapOf("twoRings" to false)).rings)
        // Nothing at all would leave no way to put anything there.
        assertEquals(setOf(0, 1), kept(mapOf("rings" to emptySet<String>())).rings)
    }

    @Test fun `home hexagons keep their numbers and the middle is the last`() {
        assertEquals(91, ALL_SLOTS)
        assertEquals(Cell(0, 0), homeCell(CENTER_SLOT))
        for (slot in 0 until ALL_SLOTS) assertEquals(slot, slotOf(homeCell(slot)))
        assertEquals((0..5).toList() + CENTER_SLOT, slotsOf(setOf(0, 1)))
        assertEquals((6..17).toList(), slotsOf(setOf(2)))
    }
}
