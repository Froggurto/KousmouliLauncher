package com.workspacehub.launcher

import android.content.Context
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test

/** What came with 0.11: dragging, folders, palettes, presets and more. See [PhoneTest]. */
class FeelTest : PhoneTest() {
    private val prefs get() = compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)
    private fun middleOf(name: String) = hexagon(name).fetchSemanticsNode().boundsInRoot.center
    private fun names() = model().tiles.slots.take(6).map { tile -> tile?.let { tileName(it, model().apps) } }

    @Test fun `holding shows a menu by the app, and moving on drags it`() {
        fill()
        val (phone, maps) = middleOf("Phone") to middleOf("Maps")
        touch { down(phone); moveBy(Offset.Zero, 700) }
        compose.onNodeWithText("Icon and background").assertExists()
        shot("menu-pop")
        touch { moveBy(Offset(0f, 80f)); moveTo((phone + maps) / 2f) }
        compose.onNodeWithText("Icon and background").assertDoesNotExist()
        touch { moveTo(maps) }
        shot("dragging")
        touch { up() }
        assertEquals(listOf("Maps", "Camera", "Messages", "Music", "Phone", null), names())
        assertNull(started())
        // Onto an empty hexagon, and nowhere at all.
        val empty = middleOf("Empty hexagon 6")
        touch { down(maps); moveBy(Offset.Zero, 700); moveBy(Offset(0f, 60f)); moveTo(empty); up() }
        assertEquals(listOf("Maps", "Camera", "Messages", "Music", null, "Phone"), names())
        touch { down(empty); moveBy(Offset.Zero, 700); moveBy(Offset(0f, 60f)); moveTo(Offset(20f, 20f)); up() }
        assertEquals(listOf("Maps", "Camera", "Messages", "Music", null, "Phone"), names())
        // A tap beside the menu closes it.
        hold("Camera")
        compose.onNodeWithText("Remove").assertExists()
        touch { click(Offset(width / 2f, height * .97f)) }
        compose.onNodeWithText("Remove").assertDoesNotExist()
        for (name in listOf("Messages", "Music")) { hold(name); shot("menu-pop-${name.lowercase()}"); touch { click(Offset(width / 2f, height * .97f)) } }
    }

    @Test fun `apps are dragged around a workspace`() {
        openApps()
        addToGrid(Cell(0, 0), "Notes")
        addToGrid(Cell(1, 0), "Music")
        touch { longClick(at(Cell(0, 0))) }
        shot("grid-menu-pop")
        touch { click(Offset(10f, height * .5f)) }
        touch { down(at(Cell(0, 0))); moveBy(Offset.Zero, 700); moveBy(Offset(0f, 70f)); moveTo(at(Cell(0, 3))) }
        shot("grid-dragging")
        touch { up() }
        assertEquals(setOf(Cell(0, 3), Cell(1, 0)), grid().items.keys)
        widget(Cell(-1, -3), WidgetKind.Battery, 3)
        val from = grid().widgets.single().first
        touch { down(at(Cell(0, -3))); moveBy(Offset.Zero, 700); moveBy(Offset(0f, 70f)); moveTo(at(Cell(0, -5))); up() }
        assertNotEquals(from, grid().widgets.single().first)
        model().undo(tab())
        assertEquals(from, grid().widgets.single().first)
    }

    @Test fun `waiting over an app makes a folder, which opens and lets things out again`() {
        fill()
        val (phone, maps) = middleOf("Phone") to middleOf("Maps")
        touch { down(phone); moveBy(Offset.Zero, 700); moveBy(Offset(0f, 80f)); moveTo(maps) }
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        shot("folder-making")
        touch { up() }
        assertEquals(listOf(null, "Camera", "Messages", "Music", "Folder", null), names())
        val camera = middleOf("Camera")
        touch { down(camera); moveBy(Offset.Zero, 700); moveBy(Offset(0f, 80f)); moveTo(maps); up() }
        assertEquals(3, (model().tiles.slots[4] as Tile.Folder).tiles.size)
        assertEquals(model().tiles, HomeTiles.fromJson(prefs.getString("tiles", null)))
        compose.waitUntil(5_000) { model().icons.size >= 5 }
        shot("home-folder")
        tap("Folder")
        shot("folder-open")
        compose.onAllNodesWithContentDescription("Phone").onLast().performTouchInput { click() }
        compose.waitForIdle()
        assertEquals("sample.phone", started().component!!.packageName)
        tap("Folder")
        hexagon("Camera").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        press("Take it out")
        assertEquals("Camera", names()[0])
        assertEquals(2, (model().tiles.slots[4] as Tile.Folder).tiles.size)
        hexagon("Close Folder").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        press("Name and color")
        compose.onNodeWithText("Name").performTextReplacement("Travel")
        press("Save")
        assertEquals("Travel", names()[4])
    }

    @Test fun `palettes are picked from a list, and you can make your own`() {
        compose.runOnUiThread { model().show(Panel.Theme) }
        compose.waitForIdle()
        unfold("Theme")
        compose.runOnUiThread { Palette.all.forEach { model().swatches.offer(it.name, true) } }
        compose.waitForIdle()
        for (name in listOf("Icons", "Vibrant", "Neon", "Rustic", "Pastel")) { choose("Palette", name); shot("palette-${name.lowercase()}") }
        compose.onNode(hasText("Palette") and hasText("Pastel")).performClick()
        compose.waitForIdle()
        shot("palette-list")
        compose.onAllNodesWithText("Ocean").onLast().performClick()
        compose.waitForIdle()
        val ocean = Palette.all.first { it.name == "Ocean" }
        hexagon(ocean.colors[1].first).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ocean.colors[1].second, model().look.theme)
        choose("Palette", "Gradients")
        val sunset = Palette.all.first { it.name == "Gradients" }.colors[2]
        hexagon(sunset.first).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(sunset.second, model().look.theme)
        choose("Palette", "Make a new palette")
        compose.onNodeWithText("Name of the palette").performScrollTo().performTextInput("Mine")
        hexagon("Add a color").performScrollTo().performClick()
        compose.waitForIdle()
        hexagon("Add a color").performScrollTo().performClick()
        compose.waitForIdle()
        shot("palette-new")
        flip("Save palette")
        val mine = model().swatches.palettes.single()
        assertEquals("Mine" to 2, mine.name to mine.colors.size)
        hexagon(mine.colors[1].first).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(mine.colors[1].second.first, model().look.theme!!.first)
        assertEquals(listOf(mine), Swatches(prefs).palettes)
        hexagon("Change this palette").performScrollTo().performClick()
        compose.waitForIdle()
        flip("Delete")
        assertTrue(model().swatches.palettes.isEmpty())
        // Every palette has a name of its own for every color.
        for (palette in Palette.all) assertEquals(palette.name, palette.colors.size, palette.colors.map { it.first }.distinct().size)
    }

    @Test fun `each feel, for the pictures`() {
        fill()
        for (feeling in Feeling.entries) {
            compose.runOnUiThread { model().change(model().look.copy(feel = feeling.feel)) }
            compose.waitForIdle()
            touch { down(Offset(width / 2f, height / 2f)); moveTo(Offset(width * .9f, height * .6f)) }
            shot("feel-${feeling.name.lowercase()}")
            touch { moveTo(Offset(width * .95f, height * .05f)); cancel() }
            assertEquals(Panel.Home, model().panel)
            tap("Camera")
            assertEquals("${feeling.title} opens", "sample.camera", started()?.component?.packageName)
            assertEquals(model().look, Look.fromPrefs(prefs))
        }
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Feel)) }
        compose.waitForIdle()
        choose("Feel", "Calm")
        assertEquals(Feeling.Calm.feel, model().look.feel)
        hexagon("Height presets").performScrollTo().performClick()
        press("Towers")
        assertEquals(.68f, model().look.feel.height, .001f)
        assertEquals(.68f, BLOCK_HEIGHT, .001f)
    }

    @Test fun `presets keep what is private out, and can be taken back`() {
        fill()
        background(Color.rgb(20, 60, 140), Color.rgb(240, 120, 90))
        compose.runOnUiThread {
            model().put(Spot.Home(5), Tile.Link("Sam", "https://wa.me/35799123456", ChatApp.WhatsApp.color, via = "WhatsApp", to = "+35799123456"))
            model().addWorkspace("Sam", model().tiles.slots[5]!!)
            model().put(Spot.Home(6), Place.of(model().workspaces.single()).tile)
            model().nameWorkspace(null, "Plans")
        }
        compose.waitForIdle()
        widget(Cell(0, 0), WidgetKind.Note, 3, data = arrayOf("text" to "Secret plan"))
        addToGrid(Cell(0, 3), "Notes")
        val picture = model().look.picture!!
        for (kind in PresetKind.entries) model().describe("Test", kind, false).let { text ->
            for (part in listOf("35799", "99123456", "Secret", "Sam", picture)) assertFalse("$kind has $part", part in text)
            assertEquals(kind, Presets.read(text)!!.kind)
        }
        model().describe("Test", PresetKind.All, true).let { assertTrue("Secret plan" in it && "+35799123456" in it && picture !in it) }

        val all = Presets.read(model().describe("All", PresetKind.All, false))!!
        val (tiles, look) = model().tiles to model().look
        val neon = Presets.builtIn.first { it.name == "Midnight neon" }
        compose.runOnUiThread { model().tryPreset(neon) }
        compose.waitUntil(5_000) { model().trying != null }
        compose.waitForIdle()
        repeat(8) { Thread.sleep(150); compose.waitForIdle() }
        shot("preset-trying")
        assertEquals(tiles, model().tiles)
        // Your picture stays, since a preset has none.
        assertEquals(picture to Backdrop.Picture, model().look.picture to model().look.backdrop)
        assertNotEquals(look.theme, model().look.theme)
        press("Undo")
        compose.waitUntil(5_000) { model().look == look }
        assertFalse(model().canGoBack)

        // A layout from elsewhere, with an app this phone doesn't have and a link that could do harm.
        val other = Preset("Other", PresetKind.All, all.text.replace("sample.camera", "other.camera").replace("sample.maps/sample.Main\"", "sample.maps/sample.Main\",\"x\":1"))
        compose.runOnUiThread { model().tryPreset(other) }
        compose.waitUntil(5_000) { model().trying != null }
        compose.waitForIdle()
        shot("preset-missing")
        assertEquals("Camera, not installed", names()[1])
        assertNull(model().tiles.slots[5])
        assertEquals(listOf("Plans"), model().workspaces.map { it.name })
        tap("Camera, not installed")
        assertEquals("market://details?id=other.camera", started().dataString)
        press("Undo")
        compose.waitUntil(5_000) { model().tiles == tiles }
        assertEquals(listOf("Sam", "Plans"), model().workspaces.map { it.name })

        for (bad in listOf("", "{}", "[1]", "{\"workspacehub\":99,\"kind\":\"Look\"}", "{\"workspacehub\":1,\"kind\":\"Nope\"}")) assertNull(Presets.read(bad))
        val odd = Presets.read("""{"workspacehub":1,"kind":"All","look":{"dim":"x","feel.gap":{"float":900}},"tiles":[{"name":"Bad","url":"intent:#Intent;end"},{"name":"Good","url":"https://a.com"}],"settings":{"projects":"x","presets":"x"}}""")!!
        compose.runOnUiThread { model().tryPreset(odd) }
        compose.waitUntil(5_000) { model().trying != null }
        assertEquals(listOf(null, "Good"), names().take(2))
        assertEquals(Feel.GAP.endInclusive, model().look.feel.gap)
        assertFalse(prefs.contains("projects") || prefs.contains("presets"))
    }

    @Test fun `the presets page saves and brings back`() {
        fill()
        compose.runOnUiThread { model().show(Panel.Saved) }
        compose.waitForIdle()
        shot("presets")
        compose.onNodeWithText("Preset name").performScrollTo().performTextReplacement("Work")
        choose("What goes in it", "Layout only")
        shot("presets-save")
        flip("Save here")
        assertEquals("Work" to PresetKind.Layout, model().presets.single().let { it.name to it.kind })
        compose.runOnUiThread { model().remove(Spot.Home(0)) }
        compose.onAllNodesWithText("Work").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        press("Try it")
        compose.waitUntil(5_000) { model().trying != null }
        compose.waitForIdle()
        assertEquals("Phone", names()[0])
        press("Keep")
        compose.onNodeWithText("Keep").assertDoesNotExist()
        assertTrue(model().canGoBack)
    }

    @Test fun `gestures do what they are set to`() {
        fill()
        val step = Offset(0f, -60f)
        touch { down(Offset(width * .5f, height * .97f)); repeat(8) { moveBy(step) }; up() }
        assertEquals(Panel.AllApps, model().panel)
        compose.runOnUiThread { model().leave(); model().show(Panel.Part(SettingsPart.Home)) }
        compose.waitForIdle()
        shot("settings-gestures")
        choose("Tap an empty place twice", "Projects")
        choose("Swipe up", "Open an app…")
        compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Weather"))
        press("Weather")
        compose.waitForIdle()
        assertEquals("projects" to "app:sample.weather/sample.Main", model().look.run { deed(Gesture.Twice) to deed(Gesture.Up) })
        compose.runOnUiThread { model().visit(Panel.Home) }
        compose.waitForIdle()
        touch { down(Offset(width * .5f, height * .97f)); repeat(8) { moveBy(step) }; up() }
        assertEquals("sample.weather", started().component!!.packageName)
        touch { click(Offset(width * .5f, height * .95f)); advanceEventTime(80); click(Offset(width * .5f, height * .95f)) }
        assertEquals(Panel.Projects, model().panel)
    }

    @Test fun `day and night have looks of their own`() {
        val day = model().look
        compose.runOnUiThread { model().setDusk(Dusk.Hours, 21, 7); model().turnNight(true) }
        assertTrue(model().look.dim > day.dim)
        compose.runOnUiThread { model().change(model().look.copy(theme = Blend(Color.RED), twoRings = true)); model().turnNight(false) }
        // The ring isn't about looks, so it counts for both.
        assertEquals(day.copy(twoRings = true), model().look)
        compose.runOnUiThread { model().turnNight(true) }
        assertEquals(Blend(Color.RED), model().look.theme)
        assertEquals(listOf(true, true, false, false), listOf(23, 3, 7, 12).map { model().isNight(it, false) })
        compose.runOnUiThread { model().setDusk(Dusk.Never) }
        assertEquals(day.copy(twoRings = true), model().look)
    }

    @Test fun `apps can be hidden and locked`() {
        fill()
        compose.runOnUiThread { model().show(Panel.AllApps) }
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Weather").fetchSemanticsNodes().isNotEmpty() }
        hold("Weather")
        shot("all-apps-menu-pop")
        press("Hide it here")
        hexagon("Weather").assertDoesNotExist()
        hold("Camera")
        press("Lock it")
        assertEquals(setOf("sample.camera/sample.Main"), model().locked)
        val guard = org.robolectric.Shadows.shadowOf(compose.activity.getSystemService(android.app.KeyguardManager::class.java))
        guard.setIsDeviceSecure(true)
        compose.runOnUiThread { model().visit(Panel.Home) }
        compose.waitForIdle()
        tap("Camera")
        // The phone's own question comes first, not the app.
        assertNotEquals("sample.camera", started()?.component?.packageName)
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Apps)) }
        compose.waitForIdle()
        shot("settings-private")
    }

    @Test fun `safe mode is plain and leaves your look alone`() {
        fill()
        val mine = model().look.copy(theme = Blend(Color.RED), feel = Feeling.Chunky.feel)
        compose.runOnUiThread { model().change(mine); model().beSafe(true) }
        compose.waitForIdle()
        shot("safe-mode")
        assertNull(model().look.theme)
        assertEquals(mine, model().own)
        // What you change in Settings is still yours.
        compose.runOnUiThread { model().change(model().own.copy(theme = null)) }
        press("Leave")
        assertEquals(mine.copy(theme = null), model().look)
        assertEquals(Feeling.Chunky.feel.height, BLOCK_HEIGHT)
    }
}

/** The very first start. */
class WelcomeTest : PhoneTest() {
    override val fresh = true

    @Test fun `the first steps show once`() {
        assertEquals(Panel.Welcome, model().panel)
        compose.waitForIdle()
        choose("Look", "Ocean")
        choose("Feel", "Playful")
        shot("welcome")
        assertEquals(Feeling.Playful.feel, model().look.feel)
        compose.runOnUiThread { model().fillHome(model().apps!!.take(2).map { it.key }) }
        flip("Start")
        assertEquals(Panel.Home, model().panel)
        assertEquals(2, model().tiles.slots.count { it != null })
        lateinit var again: LauncherViewModel
        compose.runOnUiThread { again = LauncherViewModel(compose.activity.application) }
        assertEquals(Panel.Home, again.panel)
    }
}
