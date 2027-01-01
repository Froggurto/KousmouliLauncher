package com.workspacehub.launcher

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class RingTest : PhoneTest() {
    private fun look(change: Look.() -> Look) {
        compose.runOnUiThread { model().change(model().own.change()) }
        compose.waitForIdle()
    }
    private fun names() = model().tiles.slots.map { it?.let { tile -> tileName(tile, model().apps) } }
    private fun drag(from: Offset, by: Offset, steps: Int = 8) = touch { down(from); repeat(steps) { moveBy(by / steps.toFloat()) }; up() }
    private val middle get() = compose.onRoot().fetchSemanticsNode().boundsInRoot.center

    @Test fun `the middle holds an app, rings come and go, and what was on them stays`() {
        fill()
        hold("Empty middle hexagon")
        pickApp("Notes")
        assertEquals("Notes", names()[CENTER_SLOT])
        shot("home-middle")
        look { copy(rings = setOf(0, 2, 3, 4, 5)) }
        hexagon("Phone").assertDoesNotExist()
        hexagon("Notes").assertExists()
        assertEquals("Phone", names()[0])
        shot("home-no-first-ring")
        look { copy(rings = (0..5).toSet()) }
        shot("home-five-rings")
        hold("Empty hexagon 90")
        pickApp("Weather")
        assertEquals("Weather", names()[89])
        look { copy(rings = setOf(1, 2), ringSize = mapOf(1 to 1.15f, 2 to .6f), ringGap = mapOf(2 to 1.1f)) }
        hexagon("Notes").assertDoesNotExist()
        shot("home-sizes")
        tap("Phone")
        assertEquals("sample.phone", started().component!!.packageName)
    }

    @Test fun `pulling down hides the hexagons and a swipe up brings them back`() {
        fill()
        drag(Offset(middle.x, 500f), Offset(0f, 30f))
        assertFalse(model().resting)
        drag(hexagon("Phone").fetchSemanticsNode().boundsInRoot.center, Offset(0f, 500f))
        assertTrue(model().resting)
        shot("home-hidden")
        hexagon("Phone").assertDoesNotExist()
        drag(middle + Offset(0f, 300f), Offset(0f, -600f))
        assertFalse(model().resting)
        hexagon("Phone").assertExists()
        assertNull(started())
        // Halfway it fades along with the finger.
        touch { down(Offset(middle.x, 500f)); repeat(5) { moveBy(Offset(0f, 45f)) } }
        shot("home-pulling")
        touch { repeat(5) { moveBy(Offset(0f, -45f)) }; up() }
        assertFalse(model().resting)
    }

    @Test fun `it may pull down the notifications`() {
        val wanted = compose.activity.packageManager.getPackageInfo(compose.activity.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!
        assertTrue(Manifest.permission.EXPAND_STATUS_BAR in wanted)
    }

    @Test fun `a swipe over apps turns the page whatever is under it, and a rest slides`() {
        fill()
        drag(hexagon("Camera").fetchSemanticsNode().boundsInRoot.center, Offset(-420f, 0f))
        assertEquals(Panel.AllApps, model().panel)
        assertNull(started())
        compose.runOnUiThread { model().visit(Panel.Home) }
        compose.waitForIdle()
        drag(hexagon("Camera").fetchSemanticsNode().boundsInRoot.center, Offset(0f, -600f))
        assertEquals(Panel.AllApps, model().panel)
        compose.runOnUiThread { model().visit(Panel.Home) }
        compose.waitForIdle()
        val (from, to) = listOf("Phone", "Messages").map { hexagon(it).fetchSemanticsNode().boundsInRoot.center }
        look { copy(slideHome = false) }
        touch { down(from); advanceEventTime(300); moveTo((from + to) / 2f); moveTo(to); advanceEventTime(300); up() }
        assertNull(started())
        compose.runOnUiThread { model().rest(false); model().visit(Panel.Home) }
        look { copy(slideHome = true) }
        touch { down(from); advanceEventTime(300); moveTo((from + to) / 2f); moveTo(to); advanceEventTime(300); up() }
        assertEquals("sample.messages", started().component!!.packageName)
        // Letting go on nothing opens nothing.
        touch { down(from); advanceEventTime(300); moveTo((from + to) / 2f); moveTo(Offset(20f, 20f)); advanceEventTime(300); up() }
        assertNull(started())
    }

    @Test fun `hexagons come in one after another`() {
        fill()
        for (style in listOf(Entrance.Float, Entrance.Roll, Entrance.Fly)) {
            look { copy(rings = setOf(0, 1, 2), showHome = Show(style, if (style == Entrance.Float) Turns.Random else Turns.Clockwise, 80f, 500f, 2_000f)) }
            compose.runOnUiThread { model().visit(Panel.Settings) }
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { model().visit(Panel.Home) }
            repeat(3) { compose.mainClock.advanceTimeBy(400); compose.waitForIdle(); shot("home-entrance-${style.name.lowercase()}-$it") }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }

    @Test fun `the home tab is there quickly, and a tap on the way opens an app`() {
        assertTrue(Cue(Look().showHome, Look(rings = (0..5).toSet()).slots.map { homeCell(it).center }).total <= 400f)
        // Saved times that nobody chose give way, and chosen ones stay.
        assertEquals(Show.home, Look.read(Look(showHome = Show.slowHome).toMap()).showHome)
        assertEquals(900f, Look.read(Look(showHome = Show.slowHome.copy(each = 900f)).toMap()).showHome.each)
        assertFalse(Look.read(mapOf("showAgain" to true)).showAgain)
        fill()
        val phone = hexagon("Phone").fetchSemanticsNode().boundsInRoot.center
        for (frames in listOf(2, 6, 12, 24)) {
            compose.runOnUiThread { model().visit(Panel.Settings) }
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { model().visit(Panel.Home) }
            repeat(frames) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle() }
            compose.onRoot().performTouchInput { down(phone) }
            compose.mainClock.advanceTimeBy(48)
            compose.onRoot().performTouchInput { up() }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("after $frames frames", "sample.phone", started()?.component?.packageName)
        }
    }

    @Test fun `closing an app shows everything from the first frame`() {
        fill()
        for (again in listOf(false, true)) {
            look { copy(showAgain = again) }
            compose.mainClock.autoAdvance = false
            compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            compose.mainClock.advanceTimeByFrame()
            shot("home-back-$again")
            compose.mainClock.advanceTimeBy(300)
            shot("home-back-$again-after")
            compose.mainClock.autoAdvance = true
            val (first, last) = listOf("", "-after").map { android.graphics.BitmapFactory.decodeFile("build/outputs/roborazzi/home-back-$again$it.png") }
            if (first != null && last != null) {
                fun lit(b: android.graphics.Bitmap) = (0 until b.width step 9).sumOf { x -> (b.height / 4 until b.height * 3 / 4 step 9).count { y -> b.getPixel(x, y).let { (it shr 16 and 255) + (it shr 8 and 255) + (it and 255) > 200 } } }
                assertTrue("${lit(first)} of ${lit(last)}", lit(first) > lit(last) * .7f)
            }
        }
    }

    @Test fun `workspaces have the chosen shape, or one of their own`() {
        openApps()
        addToGrid(Cell(0, 0), "Phone")
        addToGrid(Cell(1, 0), "Camera")
        look { copy(feel = feel.copy(corner = .48f)) }
        shot("workspace-round")
        compose.runOnUiThread { model().nameWorkspace(tab(), "Grid", corner = .02f) }
        compose.waitForIdle()
        assertEquals(.02f, model().workspaces.single().corner!!, .0001f)
        shot("workspace-sharp")
        compose.runOnUiThread { model().show(Panel.NameWorkspace(tab())) }
        compose.waitForIdle()
        shot("workspace-shape-form")
    }

    @Test fun `menus are where you left them`() {
        compose.runOnUiThread { model().visit(Panel.Settings) }
        compose.waitForIdle()
        compose.onNodeWithText("Contacts").performScrollTo()
        compose.waitForIdle()
        val at = compose.onNodeWithText("Contacts").fetchSemanticsNode().boundsInRoot.top
        press("Contacts")
        compose.runOnUiThread { model().leave() }
        compose.waitForIdle()
        assertEquals(at, compose.onNodeWithText("Contacts").fetchSemanticsNode().boundsInRoot.top, 1f)
    }
}
