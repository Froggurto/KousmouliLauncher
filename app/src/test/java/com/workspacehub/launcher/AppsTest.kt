package com.workspacehub.launcher

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

class AppsTest : PhoneTest() {
    private var sort by mutableStateOf(AppSort.Name)
    private var look by mutableStateOf(Look())
    private val opened = ArrayList<String>()
    private val done = ArrayList<String>()

    private fun show(count: Int) {
        val apps = manyApps(count)
        compose.runOnUiThread { compose.activity.setContentForTest { AllApps(apps, sort, false, { it.genre }, { sort = it }, { opened += it.label }, { app, _ -> done += "menu ${app.label}" }, { done += "swipe $it" }, {}, look = look, onHub = { done += "hub" }, onHubHold = { done += "hub held" }) } }
        compose.waitForIdle()
    }
    private fun view(to: DiskLook.() -> DiskLook) { compose.runOnUiThread { look = look.copy(disk = look.disk.to()) }; compose.waitForIdle() }
    private fun drag(by: Offset) = touch { down(compose.onNodeWithTag("disk").fetchSemanticsNode().boundsInRoot.center + Offset(100f, 0f)); repeat(8) { moveBy(by / 8f) }; up() }

    @Test fun `each order has its disks, and a drag goes on to the next`() {
        show(120)
        shot("disks-name")
        hexagon("Bank 1").assertExists()
        drag(Offset(0f, -500f))
        shot("disks-name-2")
        hexagon("Bank 1").assertDoesNotExist()
        drag(Offset(0f, 500f))
        hexagon("Bank 1").assertExists()
        // At the first disk there is nothing before it.
        drag(Offset(0f, 500f))
        hexagon("Bank 1").assertExists()
        press("Genre")
        shot("disks-genre")
        hexagon("Go to Tools").performClick()
        compose.waitForIdle()
        shot("disks-genre-tools")
        press("Color")
        shot("disks-color")
        assertEquals(emptyList<String>(), opened)
        drag(Offset(-500f, 0f))
        assertEquals(listOf("swipe 1"), done)
    }

    @Test fun `the middle and the apps do what you ask`() {
        show(20)
        tap("Home")
        hold("Home")
        tap("Bank 1")
        hold("Books 2")
        assertEquals(listOf("hub", "hub held", "menu Books 2"), done)
        assertEquals(listOf("Bank 1"), opened)
        view { copy(hub = false, names = true) }
        hexagon("Home").assertDoesNotExist()
        shot("disks-no-middle")
    }

    @Test fun `a pie has slices for letters, genres and colors`() {
        show(120)
        view { copy(view = AppsView.Pie) }
        for (order in AppSort.entries) {
            press(order.title)
            val boxes = compose.onAllNodesWithContentDescription(" ", substring = true).fetchSemanticsNodes().map { it.boundsInRoot.center }.distinct()
            assertTrue("$order ${boxes.size}", boxes.size >= 120)
            shot("pie-${order.name.lowercase()}")
        }
        view { copy(gap = 0f, labels = false, size = 1.5f) }
        shot("pie-zoomed")
    }

    @Test fun `genres are folders that roll out`() {
        show(120)
        view { copy(view = AppsView.Folders) }
        press("Genre")
        shot("apps-folders")
        tap("Games")
        shot("apps-folder-open")
        hexagon("Close Games").assertExists()
        hexagon("Close Games").performClick()
        hexagon("Close Games").assertDoesNotExist()
        press("Color")
        shot("apps-folders-color")
        press("A to Z")
        shot("apps-folders-name")
    }

    @Test fun `what you search for gathers in the middle`() {
        show(120)
        compose.mainClock.autoAdvance = false
        compose.onNode(hasSetTextAction()).performTextInput("ch")
        compose.mainClock.advanceTimeBy(140)
        shot("disks-searching")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        shot("disks-found")
        hexagon(manyApps(120).first { it.label.startsWith("Chess") }.label).assertExists()
        hexagon("Bank 1").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.waitForIdle()
        hexagon("Bank 1").assertExists()
    }

    @Test fun `apps roll out one after another, and a touch finishes it`() {
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { look = look.copy(disk = look.disk.copy(zoom = true)) }
        val apps = manyApps(60)
        compose.runOnUiThread { compose.activity.setContentForTest { AllApps(apps, sort, false, { it.genre }, { sort = it }, { opened += it.label }, { _, _ -> }, {}, {}, look = look) } }
        for (i in 1..4) { compose.mainClock.advanceTimeBy(300); shot("rolling-$i") }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        shot("rolling-5")
        press("Genre")
        compose.mainClock.autoAdvance = false
        hexagon("Go to Work").performClick()
        compose.mainClock.advanceTimeBy(200)
        shot("rolling-over")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test fun `only a tap opens when sliding is off`() {
        show(20)
        val (from, to) = listOf("Bank 1", "Calculator 4").map { hexagon(it).fetchSemanticsNode().boundsInRoot.center }
        fun slide() = touch { down(from); advanceEventTime(300); moveTo((from + to) / 2f); moveTo(to); advanceEventTime(300); up() }
        slide()
        assertEquals(listOf("Calculator 4"), opened)
        compose.runOnUiThread { look = look.copy(slideApps = false) }
        slide()
        assertEquals(1, opened.size)
        tap("Bank 1")
        assertEquals(2, opened.size)
    }

    @Test fun `settings tabs take their colors`() {
        compose.runOnUiThread { model().visit(Panel.Settings) }
        compose.waitForIdle()
        shot("tabs-standard")
        compose.runOnUiThread { model().change(model().own.copy(theme = Blend(Color(0xFF2266DD)), cardRound = 8f, cardEdge = 2f, cardSolid = .5f, areas = mapOf(Area.Cards to Fill(From.Own, Blend(Color(0xFFFFE08A))), Area.Badges to Fill(From.Theme), Area.Words to Fill(From.Own, Blend(Color(0xFF7FFFD4)))))) }
        compose.waitForIdle()
        shot("tabs-colored")
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Disks)) }
        compose.waitForIdle()
        shot("settings-disks")
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Home)) }
        compose.waitForIdle()
        shot("settings-home")
        compose.onNodeWithText("Ring 5").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(setOf(0, 1, 5), model().look.rings)
    }
}
