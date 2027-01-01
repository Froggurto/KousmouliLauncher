package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StyleTest {
    private val red = Blend(Color(0xFFCC2233))
    private val blue = Blend(Color(0xFF2244CC))

    @Test fun `a control takes what it leaves open from the level above`() {
        val styles = mapOf(
            HexStyles.key(null, null) to HexStyle(fill = red, tip = .5f, size = 1.2f),
            HexStyles.key(null, Kind.Main) to HexStyle(size = 1.4f),
            HexStyles.key(Where.Home, null) to HexStyle(fill = blue),
            HexStyles.key(Where.Home, Kind.Main) to HexStyle(depth = 2f),
        )
        assertEquals(HexStyle(fill = blue, tip = .5f, size = 1.4f, depth = 2f), HexStyles.of(styles, Where.Home, Kind.Main))
        assertEquals(HexStyle(fill = red, tip = .5f, size = 1.4f), HexStyles.of(styles, Where.Apps, Kind.Main))
        assertNull(HexStyles.above(styles, Where.Home, Kind.Main).depth)
        assertEquals(styles, HexStyles.read(HexStyles.toText(styles)))
        assertEquals(emptyMap<String, HexStyle>(), HexStyles.read("nonsense"))
    }

    @Test fun `the new choices are kept`() {
        val look = Look(
            styles = mapOf(HexStyles.key(Where.Menu, Kind.PageHome) to HexStyle(ink = red, icon = "app:a/b")), guard = false, fitLeast = .5f, fitEqual = false, dragSide = true, dragDown = true, dragLine = 80f,
            projectHub = false, projectTap = "apps", projectHold = "torch", duoPaint = blue, duoZoom = 1.3f, feel = Feel(shade = 1.5f, light = 90f),
            nav = NavLook(NavMode.Floating, listOf(NavButton(NavDeed.Home, NavDeed.Lock, "@star")), 50f, 10f, .5f, red, blue, .2f, .3f, NavDeed.Home, NavDeed.Back, NavDeed.Recents, NavDeed.None, NavDeed.Shot, NavDeed.Notices, "@star"),
        )
        assertEquals(look, Look.read(look.toMap().filterValues { it != null }))
        // The style was without its light rim before anyone could choose that.
        assertTrue(Look.read(mapOf("duo" to true, "duoRim" to false)).rim)
        // Whoever turned the middle hexagon off had it off in Projects too.
        assertFalse(Look.read(mapOf("disk.hub" to false)).projectHub)
    }

    @Test fun `palettes that came along can be changed and brought back`() {
        val prefs = ApplicationProvider.getApplicationContext<android.app.Application>().getSharedPreferences("style test", 0)
        prefs.edit().clear().commit()
        val store = Swatches(prefs)
        val ocean = Palette.all.first { it.name == "Ocean" }
        fun now() = store.built.first { it.name == "Ocean" }.colors.map { it.second }
        val base = ocean.colors.map { it.second }
        store.add("Ocean", red)
        store.take("Ocean", base[0])
        assertEquals(base.drop(1) + red, now())
        assertEquals(now(), Swatches(prefs).built.first { it.name == "Ocean" }.colors.map { it.second })
        store.restoreBase("Ocean")
        assertEquals(base + red, now())
        store.take("Ocean", base[0])
        store.dropAdded("Ocean")
        assertEquals(base.drop(1), now())
        store.add("Ocean", base[0])
        assertEquals(base, now())
        assertTrue(store.edits.isEmpty())
        store.rework("Ocean", emptyList())
        assertEquals(emptyList<Blend>(), now())
    }

    @Test fun `long hexagons keep their angle and tall ones get upright sides`() {
        for (wide in listOf(120f, 400f)) longCorners(Size(wide, 40f), 78f, 1f).let { assertEquals(6, it.size); assertEquals(20f * .57735f, it[0].x, .01f) }
        assertEquals(8, longCorners(Size(300f, 400f), 66f, 1f).size)
        assertEquals(4, longCorners(Size(200f, 40f), 78f, 0f).filter { it.x == 0f || it.x == 200f }.count { it.y == 0f || it.y == 40f })
    }

    @Test fun `the home tab moves up only past the line`() {
        assertEquals(0f, pastLine(900f, 700f, 300f), 0f)
        assertEquals(-50f, pastLine(900f, 250f, 300f), 0f)
        assertEquals(-50f, pastLine(200f, 150f, 300f), 0f)
        assertEquals(0f, pastLine(900f, 950f, 300f), 0f)
    }

    @Test fun `a copied look goes from icons to buttons and back`() {
        Copied.take(IconStyle().with(red).painted(blue).copy(symbol = "@star"))
        assertEquals(red to blue, Copied.hex!!.let { it.fill to it.ink })
        assertNull(Copied.icon!!.symbol)
        Copied.take(HexStyle(fill = blue, icon = "@star"))
        assertEquals(blue, Copied.icon!!.blend)
        assertNull(Copied.hex!!.icon)
    }

    @Test fun `light comes from where it is set`() {
        assertEquals(0f, (lightWay(0f) - Offset(0f, -1f)).getDistance(), .001f)
        assertEquals(0f, (lightWay(90f) - Offset(1f, 0f)).getDistance(), .001f)
    }

    @Test fun `a report fits into a link`() {
        val link = issueFor(Trouble(0, "The launcher crashed: Oops & more", "at some.Place(Line.kt:1)\n".repeat(3_000)))
        assertTrue(link.length <= 6_500)
        assertTrue("Oops%20%26%20more" in link)
    }
}
