package com.workspacehub.launcher

import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Test

class BackTest : PhoneTest() {
    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }
    private fun menuShows() = compose.onNodeWithText("New workspace").fetchSemanticsNode().boundsInRoot.run { right > 1 && left >= 0 }

    @Test fun `back closes the side menu and nothing else`() {
        for (to in listOf(Panel.Home, Panel.Settings, Panel.Projects)) {
            compose.runOnUiThread { model().visit(to) }
            compose.waitForIdle()
            hexagon("Menu").performClick()
            compose.waitForIdle()
            assertEquals("$to", true, menuShows())
            back()
            assertEquals("$to", false, menuShows())
            assertEquals(to, model().panel)
        }
    }

    @Test fun `back also closes a side menu that is still gliding in`() {
        compose.runOnUiThread { model().visit(Panel.Settings) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        hexagon("Menu").performClick()
        compose.mainClock.advanceTimeBy(120)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(false, menuShows())
        assertEquals(Panel.Settings, model().panel)
    }
}
