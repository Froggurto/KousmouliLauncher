package com.workspacehub.launcher

import android.content.Context
import android.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

/** Hiding everything, the lock and clock that come with it, centered workspaces and what sliding does. */
class RestTest : PhoneTest() {
    private val dp get() = compose.density.density
    private fun prefs() = compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)
    private fun change(to: (Look) -> Look) { compose.runOnUiThread { model().change(to(model().own)) }; compose.waitForIdle() }

    /** Goes [by] dp up or down from [y] dp, slowly enough not to count as a flick unless [quick]. */
    private fun pull(y: Float, by: Float, quick: Boolean = false, lift: Boolean = true) = touch {
        down(Offset(centerX, y * dp))
        repeat(12) { moveBy(Offset(0f, by * dp / 12), if (quick) 8 else 60) }
        if (!quick) move(300)
        if (lift) up()
    }

    private fun dusk() = background(Color.rgb(30, 40, 110), Color.rgb(230, 110, 100), Color.rgb(250, 200, 120))

    @Test fun `pulling down from the top hides everything and swiping up brings it back`() {
        fill()
        dusk()
        // Halfway it follows the finger, and then springs back.
        pull(40f, 80f, lift = false)
        shot("hide-halfway")
        touch { up() }
        assertFalse(model().resting)
        hexagon("Phone").assertExists()
        pull(40f, 240f)
        assertTrue(model().resting)
        compose.onNodeWithContentDescription("Phone").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(600)
        shot("hidden")
        assertTrue(prefs().getBoolean("rest", false))
        // Pressing Home behind a dark screen leaves it that way, and pressing it here shows everything.
        compose.runOnUiThread { model().home(true) }
        assertTrue(model().resting)
        pull(600f, -240f)
        assertFalse(model().resting)
        hexagon("Phone").assertExists()
        // A flick is enough both ways.
        pull(60f, 110f, quick = true)
        assertTrue(model().resting)
        compose.runOnUiThread { model().home(false) }
        compose.waitForIdle()
        assertFalse(model().resting)
        // Further down the same move is the home tab's own swipe, which hides everything too unless you choose something else.
        pull(300f, 240f)
        assertTrue(model().resting)
        pull(600f, -240f)
        change { it.copy(gestures = mapOf(Gesture.Down to "none")) }
        pull(300f, 240f)
        assertFalse(model().resting)
        change { it.copy(hiding = false) }
        pull(40f, 240f)
        assertFalse(model().resting)
        assertNull(started())
    }

    @Test fun `it hides from every tab and a held finger still opens menus`() {
        openApps()
        for (panel in listOf(model().panel, Panel.AllApps, Panel.Projects, Panel.Settings)) {
            compose.runOnUiThread { model().show(panel) }
            compose.waitForIdle()
            val (pan, zoom) = (panel as? Panel.Grid)?.let { model().view(it.id).run { pan to zoom } } ?: (Offset.Zero to 1f)
            pull(30f, 240f)
            assertTrue("$panel", model().resting)
            assertEquals("$panel", panel, model().panel)
            if (panel is Panel.Grid) assertEquals(pan to zoom, model().view(panel.id).run { this.pan to this.zoom })
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            assertFalse("$panel", model().resting)
        }
        // A list can still be pulled down below the menu button.
        pull(90f, 240f)
        assertFalse(model().resting)
    }

    @Test fun `a lock drops in and keeps everything hidden until it is pressed again`() {
        fill()
        dusk()
        pull(40f, 240f)
        pull(200f, 130f, lift = false)
        shot("lock-falling")
        touch { up() }
        compose.mainClock.advanceTimeBy(1_500)
        shot("lock-open")
        compose.mainClock.autoAdvance = false
        hexagon("Lock").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(700)
        shot("lock-closed")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(model().restLocked)
        compose.mainClock.advanceTimeBy(6_000)
        compose.onNodeWithContentDescription("Unlock").assertDoesNotExist()
        pull(600f, -300f)
        assertTrue(model().resting)
        shot("lock-stuck")
        compose.runOnUiThread { model().home(false); compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertTrue(model().resting && prefs().getBoolean("rest.locked", false))
        pull(200f, 240f)
        tap("Unlock")
        assertFalse(model().restLocked)
        assertTrue(model().resting)
        pull(600f, -300f)
        assertFalse(model().resting)
    }

    @Test fun `the lock can ask for the phone's own`() {
        org.robolectric.Shadows.shadowOf(compose.activity.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(true)
        change { it.copy(lockAsk = true) }
        compose.runOnUiThread { model().rest(true); model().lockRest(true) }
        compose.waitForIdle()
        pull(200f, 240f)
        tap("Unlock")
        assertTrue(model().restLocked)
        assertNotNull(org.robolectric.Shadows.shadowOf(compose.activity).nextStartedActivityForResult)
    }

    @Test fun `the time can show over the background, blurred or not`() {
        fill()
        dusk()
        change { it.copy(clock = true, hideBlur = 0f, showBlur = .6f) }
        Thread.sleep(400)
        compose.waitForIdle()
        shot("blur-shown")
        pull(40f, 240f)
        shot("clock")
        change { it.copy(clockFont = "app:comfortaa", clockColor = Blend(Color.rgb(255, 220, 120), Color.rgb(255, 120, 160)), clockAt = .8f, clockSide = ClockSide.Left, clockSize = 1.3f, hideBlur = .5f, hideDim = .3f) }
        Thread.sleep(400)
        compose.waitForIdle()
        shot("clock-own")
        assertEquals(model().own, Look.fromPrefs(prefs()))
        compose.runOnUiThread { model().rest(false); model().show(Panel.Part(SettingsPart.Rest)) }
        compose.waitForIdle()
        shot("settings-hide")
        compose.onNodeWithText("Show the date").performScrollTo()
        shot("settings-clock")
        flip("Try it now")
        assertTrue(model().resting)
    }

    @Test fun `a centered workspace works like the home tab`() {
        openApps()
        change { it.copy(centered = true) }
        addMiddle("Camera" to Cell(0, 0), "Phone" to Cell(1, -1), "Maps" to Cell(0, 1), "Music" to Cell(-1, 0))
        dusk()
        shot("centered")
        val place = hexagon("Camera").fetchSemanticsNode().boundsInRoot.center
        assertEquals(compose.onRoot().fetchSemanticsNode().size.width / 2f, place.x, 3f)
        // Dragging doesn't move it. Sliding onto an app opens that.
        touch { down(center + Offset(0f, 250 * dp)); repeat(6) { moveBy(Offset(0f, -12 * dp), 60) }; up() }
        assertEquals(place, hexagon("Camera").fetchSemanticsNode().boundsInRoot.center)
        val to = hexagon("Maps").fetchSemanticsNode().boundsInRoot.center
        touch { down(center); repeat(6) { moveTo(center + (to - center) * ((it + 1) / 6f), 60) }; move(200) }
        shot("centered-slide")
        touch { up() }
        assertEquals("sample.maps", started().component!!.packageName)
        // Swipes over the empty part do what they do at home.
        touch { swipe(Offset(width * .9f, height * .85f), Offset(width * .2f, height * .85f), 200) }
        assertEquals(Panel.AllApps, model().panel)
        // One workspace can differ.
        val id = model().workspaces.single().id
        compose.runOnUiThread { model().nameWorkspace(id, "Loose") { it.copy(centered = false) } }
        compose.waitForIdle()
        touch { down(center + Offset(0f, 250 * dp)); repeat(6) { moveBy(Offset(20 * dp, 0f), 60) }; move(300); up() }
        assertTrue(model().view(id).pan.x > 60 * dp)
        assertEquals(model().workspaces, model().workspaces.map { one -> Workspace(one.name, one.tile, one.id, one.icon, one.color, one.first, one.centered) })
    }

    private fun addMiddle(vararg apps: Pair<String, Cell>) {
        compose.waitUntil(10_000) { model().apps != null }
        compose.runOnUiThread { for ((name, cell) in apps) model().put(Spot.Grid(tab(), cell), Tile.App(model().apps!!.first { it.label == name }.key)) }
        compose.waitForIdle()
    }

    @Test fun `the app under a resting finger comes to the middle`() {
        fill()
        change { it.copy(snap = true) }
        val middle = compose.onRoot().fetchSemanticsNode().boundsInRoot.center
        fun place(name: String) = hexagon(name).fetchSemanticsNode().boundsInRoot.center
        val camera = place("Camera")
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(middle); repeat(5) { moveTo(middle + (camera - middle) * ((it + 1) / 5f), 40) } }
        // Not before it has rested there.
        compose.mainClock.advanceTimeBy(150)
        assertEquals(camera, place("Camera"))
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        assertTrue("${place("Camera")}", (place("Camera") - middle).getDistance() < 4)
        shot("snap-home")
        touch { up() }
        assertEquals("sample.camera", started().component!!.packageName)
        assertEquals(camera, place("Camera"))

        // With sliding off it stays in the middle, and a tap opens it.
        change { it.copy(slideHome = false) }
        touch { down(middle); repeat(5) { moveTo(middle + (camera - middle) * ((it + 1) / 5f), 40) }; move(200); up() }
        assertNull(started())
        assertTrue((place("Camera") - middle).getDistance() < 4)
        tap("Camera")
        assertEquals("sample.camera", started().component!!.packageName)
        // With neither, only a tap does anything.
        change { it.copy(snap = false) }
        compose.waitForIdle()
        touch { down(camera); move(250); repeat(5) { moveBy(Offset(6 * dp, 0f), 40) }; move(400); up() }
        assertNull(started())
        assertEquals(camera, place("Camera"))
    }

    @Test fun `what 0_13 saved about sliding is still understood`() {
        assertEquals(listOf(true, true, false), Look.read(emptyMap<String, Any>()).run { listOf(slideHome, slideApps, snap) })
        assertEquals(listOf(false, false, true), Look.read(mapOf("slide" to false, "snap" to false)).run { listOf(slideHome, slideApps, snap) })
        val now = Look(slideHome = false, snap = false)
        assertEquals(now, Look.read(now.toMap() + ("slide" to false)))
    }

    @Test fun `on a disk the app under a resting finger comes to the middle too`() {
        compose.waitUntil(10_000) { model().apps != null }
        change { it.copy(snap = true, slideApps = false) }
        compose.runOnUiThread { model().show(Panel.AllApps) }
        compose.waitForIdle()
        fun place(name: String) = hexagon(name).fetchSemanticsNode().boundsInRoot.center
        val middle = hexagon("Home").fetchSemanticsNode().boundsInRoot.center
        val music = place("Music")
        touch { down(middle); move(250); repeat(5) { moveTo(middle + (music - middle) * ((it + 1) / 5f), 40) }; move(200); up() }
        assertNull(started())
        assertTrue("${place("Music")} $middle", (place("Music") - middle).getDistance() < 6)
        shot("snap-disk")
        tap("Music")
        assertEquals("sample.music", started().component!!.packageName)
        change { it.copy(slideApps = true) }
        compose.waitForIdle()
        val (from, to) = place("Music") to place("Camera")
        touch { down(from); move(250); repeat(5) { moveTo(from + (to - from) * ((it + 1) / 5f), 40) }; move(100); up() }
        assertEquals("sample.camera", started().component!!.packageName)
    }

    @Test fun `all apps and workspaces follow the finger too`() {
        compose.waitUntil(10_000) { model().apps != null }
        change { it.copy(snap = true, slideHome = false, slideApps = false, disk = it.disk.copy(view = AppsView.Honeycomb)) }
        compose.runOnUiThread { model().show(Panel.AllApps) }
        compose.waitForIdle()
        fun place(name: String) = hexagon(name).fetchSemanticsNode().boundsInRoot.center
        val middle = compose.onNodeWithTag("honeycomb").fetchSemanticsNode().boundsInRoot.center
        fun slideTo(at: Offset) = touch { down(middle); move(250); repeat(5) { moveTo(middle + (at - middle) * ((it + 1) / 5f), 40) }; move(200); up() }
        val music = place("Music")
        slideTo(music)
        assertNull(started())
        assertTrue((place("Music") - middle).getDistance() < 4)
        shot("snap-apps")
        tap("Music")
        assertEquals("sample.music", started().component!!.packageName)
        openApps()
        addMiddle("Camera" to Cell(0, 0), "Phone" to Cell(1, 0))
        val phone = place("Phone")
        // Dragging the workspace itself: once it rests, the app under the finger glides to the middle.
        touch { down(phone); repeat(4) { moveBy(Offset(0f, 15 * dp), 40) } }
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        touch { up() }
        assertTrue((place("Phone") - compose.onNodeWithTag("grid").fetchSemanticsNode().boundsInRoot.center).getDistance() < 4)
        assertNull(started())
    }

    @Test fun `an app can open its workspace first, with the app in the middle`() {
        fill()
        compose.runOnUiThread { val phone = model().tiles.slots[0]!!; model().addWorkspace("Calls", phone); model().openFirst(model().workspaces.single(), true); model().show(Panel.Home) }
        compose.waitForIdle()
        tap("Phone")
        assertNull(started())
        assertEquals(Panel.Grid(model().workspaces.single().id), model().panel)
        assertEquals(model().tiles.slots[0], grid().tile(Cell(0, 0)))
        tap("Phone")
        assertEquals("sample.phone", started().component!!.packageName)
        // All apps always opens the app itself.
        compose.runOnUiThread { model().show(Panel.AllApps) }
        compose.waitForIdle()
        tap("Phone")
        assertEquals("sample.phone", started().component!!.packageName)
        // It is in the menu too.
        compose.runOnUiThread { model().show(Panel.Home) }
        compose.waitForIdle()
        hold("Phone")
        press("Tapping opens the app")
        assertFalse(model().workspaces.single().first)
        // Another workspace can borrow an app's icon, and so can its button.
        compose.runOnUiThread { model().show(Panel.NameWorkspace(null)) }
        compose.waitForIdle()
        compose.onNodeWithText("Name").performTextInput("Trips")
        choose("Icon", "An app's icon")
        press("Maps")
        shot("workspace-form")
        flip("Create")
        val trips = model().workspaces.last()
        assertEquals("sample.maps", trips.face!!.substringBefore('/'))
        assertEquals(trips.face, Place.of(trips).tile.iconKey)
        compose.waitUntil(5_000) { model().icons[trips.face] != null }
        tap("Menu")
        shot("menu-app-icon")
    }

    @Test fun `an app's workspace offers its widgets to put around it`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val manager = org.robolectric.Shadows.shadowOf(android.appwidget.AppWidgetManager.getInstance(app))
        for ((name, size) in listOf("Hourly" to 250, "Today" to 110)) manager.addInstalledProvider(android.appwidget.AppWidgetProviderInfo().apply {
            provider = android.content.ComponentName("sample.weather", "sample.weather.$name"); minWidth = (size * app.resources.displayMetrics.density).toInt(); minHeight = (110 * app.resources.displayMetrics.density).toInt()
            initialLayout = android.R.layout.simple_list_item_1
            android.appwidget.AppWidgetProviderInfo::class.java.getField("providerInfo").set(this, android.content.pm.ActivityInfo().apply { packageName = "sample.weather"; this.name = "sample.weather.$name"; nonLocalizedLabel = name; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "sample.weather"; uid = android.os.Process.myUid() } })
        })
        manager.setAllowedToBindAppWidgets(true)
        hold("Empty hexagon 1")
        pickApp("Weather")
        hold("Weather")
        press("Add its widgets")
        wait("Hourly")
        shot("widget-offer")
        press("Today")
        compose.waitUntil(5_000) { model().placing != null }
        press("Done")
        val (at, widget) = grid().widgets.single()
        assertEquals(WidgetKind.Phone, widget.kind)
        assertTrue(Cell(0, 0) !in widget.cells(at))
        // Another one can follow right away.
        wait("Hourly")
        press("Done")
        compose.onNodeWithText("Hourly").assertDoesNotExist()
        // An app without widgets doesn't offer any.
        compose.runOnUiThread { model().show(Panel.Home) }
        compose.waitForIdle()
        hold("Empty hexagon 2")
        pickApp("Notes")
        hold("Notes")
        compose.onNodeWithText("Add its widgets").assertDoesNotExist()
    }
}
