package com.workspacehub.launcher

import android.app.Application
import android.content.Context
import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import androidx.compose.ui.graphics.Color as Shade

/** Themes of your own and the colors they give each app, the sides of hexagons, buttons, and the middle of Projects. */
class ThemeTest : PhoneTest() {
    private val grounds = Pool("Deep", listOf(0xFF102A6B, 0xFF0B4F3A, 0xFF5A1230).map { Blend(it.toInt()) })
    private val logos = Pool("Light", listOf(0xFFFFE15C, 0xFF9BE8FF, 0xFF121A3A).map { Blend(it.toInt()) })
    private fun key(name: String) = model().apps!!.first { it.label == name }.key
    private fun icon(name: String) = model().icons[key(name)]!!
    private fun settle(ready: () -> Boolean) { compose.waitUntil(15_000, ready); compose.waitForIdle() }
    private fun change(to: (Look) -> Look) { compose.runOnUiThread { model().change(to(model().own)) }; compose.waitForIdle() }
    private fun use(name: String) {
        compose.runOnUiThread { model().tryPreset((model().themes + Presets.builtIn).first { it.name == name }) }
        settle { model().trying == name }
        compose.runOnUiThread { model().keepPreset() }
        compose.waitForIdle()
    }

    @Test fun `each app keeps its random colors, and its logo can be seen`() {
        val dice = Dice(grounds, logos)
        val keys = List(200) { "app.$it/.Main" }
        for (key in keys) dice.of(key, null).let { roll ->
            assertEquals(roll, dice.of(key, null))
            assertTrue(roll.ground in grounds.colors && roll.logo in logos.colors)
            assertTrue(Dice.apart(roll.ground!!, roll.logo!!) >= Dice.SEEN)
        }
        // All of them are used, and another seed gives others.
        assertEquals(grounds.colors.toSet(), keys.map { dice.of(it, null).ground }.toSet())
        assertTrue(keys.count { dice.copy(seed = 1).of(it, null) != dice.of(it, null) } > 80)
        // Where nothing can be seen well, the best there is.
        assertEquals(Blend(Shade.White), Dice.seen(Pool("", listOf(Blend(Shade.Gray), Blend(Shade.White))), 0, Blend(Shade(0xFFBBBBBB))))
        val mine = dice.copy(seed = 4, picks = mapOf(keys[0] to Roll(Blend(1, 2, 90), null), keys[1] to Roll(null, Blend(Color.RED))))
        assertEquals(mine, Look.read(Look(dice = mine).toMap()).dice)
        assertEquals(Blend(1, 2, 90), mine.of(keys[0], null).ground)
        assertEquals(Dice(), Dice.read(mapOf("dice.ground" to "x|", "dice.picks" to "{", "dice.seed" to "y")))
    }

    @Test fun `a theme remembers the colors chosen for an app`() {
        fill()
        change { it.copy(dice = Dice(grounds, logos)) }
        settle { icon("Maps").edge in grounds.colors.map { it.middle } }
        shot("t-random")
        compose.runOnUiThread { model().saveTheme("Mine", null) }
        val red = Blend(Color.RED)
        compose.runOnUiThread { model().setRoll(key("Maps"), Roll(red, null)) }
        settle { icon("Maps").edge == Shade.Red }
        val camera = model().rollOf(key("Camera"))
        // Shuffling leaves it alone.
        compose.runOnUiThread { repeat(3) { model().shuffle() } }
        settle { model().own.dice.seed == 3 }
        assertEquals(red, model().rollOf(key("Maps")).ground)
        val shuffled = model().rollOf(key("Camera"))
        // It is still there after another theme, and not in that one.
        use("Ocean")
        assertFalse(model().own.dice.on)
        settle { icon("Maps").edge != Shade.Red }
        use("Mine")
        settle { icon("Maps").edge == Shade.Red }
        assertEquals(shuffled, model().rollOf(key("Camera")))
        assertTrue(camera.ground in grounds.colors)
        // Also in a file, and in what is saved on the phone.
        assertTrue("Mine" in ApplicationProvider.getApplicationContext<Application>().getSharedPreferences("home", Context.MODE_PRIVATE).getString("presets", "")!!)
        assertEquals(red, Dice.read(Presets.settings(org.json.JSONObject(model().describe("x", PresetKind.Look, false)).getJSONObject("look").toString())).picks[key("Maps")]!!.ground)
        // And back to what the theme picks.
        compose.runOnUiThread { model().setRoll(key("Maps"), null) }
        settle { icon("Maps").edge != Shade.Red }
        assertTrue(model().own.dice.picks.isEmpty())
    }

    @Test fun `themes that come with the launcher remember too, and a locked icon stays`() {
        fill()
        use("Kousmouli")
        settle { icon("Maps").duo }
        val pink = Blend(0xFFFF5CA8.toInt(), 0xFFB14DFF.toInt())
        compose.runOnUiThread { model().setRoll(key("Maps"), Roll(null, pink)) }
        settle { icon("Maps").color == pink.middle }
        compose.runOnUiThread { model().lockIcons(setOf(key("Phone"))) }
        val phone = icon("Phone").bitmap
        use("Original")
        settle { !icon("Maps").duo }
        assertTrue(icon("Phone").duo && icon("Phone").bitmap.sameAs(phone))
        use("Kousmouli")
        settle { icon("Maps").duo && icon("Maps").color == pink.middle }
        // Changing everything about an icon takes it out of the theme.
        compose.runOnUiThread { model().setStyle(key("Maps"), IconStyle(Color.GREEN)) }
        settle { icon("Maps").edge == Shade.Green }
        assertFalse(model().isThemed(key("Maps")))
    }

    @Test fun `making a theme and changing one app on its page`() {
        fill()
        compose.runOnUiThread { model().show(Panel.Themes) }
        compose.waitForIdle()
        press("Make your own theme")
        compose.onNodeWithText("Theme name").performTextReplacement("Ocean")
        compose.onNodeWithText("There is already one with this name.").assertExists()
        compose.onNodeWithText("Save theme").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Theme name").performScrollTo().performTextReplacement("Party")
        choose("Background", "Random from a palette")
        choose("Background: palette", "Icons")
        choose("Logo", "Random from a palette")
        settle { model().own.dice.run { ground?.name == "Icons" && logo != null } && model().icons.values.all { it.bitmap.width > 0 } }
        shot("t-make")
        flip("Save theme")
        assertEquals(Panel.Themes, model().panel)
        assertEquals("Party", model().themes.single().name)
        shot("t-mine")
        compose.runOnUiThread { model().show(Panel.Home) }
        compose.waitForIdle()
        hold("Maps")
        press("Its colors in this theme")
        shot("t-app")
        val third = model().own.dice.ground!!.colors[2]
        compose.onNode(hasContentDescription("Background 3, ", substring = true)).performScrollTo().performClick()
        settle { icon("Maps").edge == third.middle }
        assertEquals(third, model().own.dice.picks[key("Maps")]!!.ground)
        assertTrue(third.toString() in model().themes.single().text.substringAfter("dice.picks"))
        flip("Another random pick")
        assertNotEquals(third, model().own.dice.picks[key("Maps")]!!.ground)
        flip("Undo mine")
        assertTrue(model().own.dice.picks.isEmpty())
        // Its name can change, and it stays one theme.
        compose.runOnUiThread { model().show(Panel.MakeTheme("Party")) }
        compose.waitForIdle()
        compose.onNodeWithText("Theme name").performTextReplacement("Fete")
        flip("Save theme")
        assertEquals("Fete", model().themes.single().name)
        hexagon("Delete Fete").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(model().themes.isEmpty())
    }

    @Test fun `sides have the color of the top unless you choose light and shadow`() {
        assertEquals(Sides.Top, Look.read(emptyMap<String, Any>()).sides)
        // Whoever had the old style has the theme now, with the rim as it was there.
        Look.read(mapOf("duo" to true, "shine" to true, "duoRim" to false, "theme" to Blend(5).toString())).let { assertEquals(listOf("Kousmouli", false, true, Blend(5)), listOf(it.themeName, it.shine, it.duo, it.theme)) }
        assertNull(Look().toMap()["duoRim"])
        fill()
        compose.runOnUiThread { model().setStyle(key("Maps"), IconStyle(Color.rgb(200, 40, 60))) }
        settle { icon("Maps").edge == Shade(0xFFC8283C) }
        change { it.copy(shine = false) }
        fun count(): Int {
            val picture = compose.onRoot().captureToImage().let { androidx.compose.ui.graphics.PixelMap(IntArray(it.width * it.height).also { all -> it.readPixels(all) }, it.width, it.height, 0, it.width) }
            return (0 until picture.width step 3).sumOf { x -> (0 until picture.height step 3).count { y -> picture[x, y].let { c -> kotlin.math.abs(c.red - 200 / 255f) < .02f && kotlin.math.abs(c.green - 40 / 255f) < .02f } } }
        }
        val same = count()
        shot("t-sides-top")
        change { it.copy(sides = Sides.Shaded) }
        val lit = count()
        shot("t-sides-lit")
        assertTrue("$same and $lit", same > lit * 1.04f)
    }

    @Test fun `all buttons follow the same settings`() {
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Look)) }
        compose.waitForIdle()
        compose.onNodeWithText("Quieter").performScrollTo()
        shot("t-buttons")
        fun colors(text: String) = compose.onNodeWithText(text).captureToImage().let { it.readPixelsAt(it.width / 2, 14) }
        change { it.copy(areas = it.areas + (Area.Buttons to Fill(From.Own, Blend(Color.RED))) + (Area.Idle to Fill(From.Own, Blend(Color.BLUE)))) }
        compose.onNodeWithText("Quieter").performScrollTo()
        shot("t-buttons-own")
        assertEquals(listOf(Color.RED, Color.BLUE, Color.RED, Color.BLUE), listOf("Main", "Quieter", "One", "Two").map(::colors))
        press("Two")
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf(Color.BLUE, Color.RED), listOf("One", "Two").map(::colors))
        assertEquals(.4f to 8f, Look.read(Look(buttonCorner = .4f, buttonHeight = 8f).toMap()).run { buttonCorner to buttonHeight })
        // Without a color of its own, one that isn't chosen is the other toned down.
        change { it.copy(areas = it.areas - Area.Idle) }
        assertTrue(colors("One").let { Color.red(it) in 30..200 && Color.red(it) > Color.blue(it) })
    }

    private fun androidx.compose.ui.graphics.ImageBitmap.readPixelsAt(x: Int, y: Int) = IntArray(1).also { readPixels(it, x, y, 1, 1) }[0]

    @Test fun `the middle of Projects has settings of its own, and its title fits`() {
        model().projects.connect = { GitHub { path -> if (path.startsWith("user/repos")) (1..9).joinToString(",", "[", "]") { """{"full_name":"sam/project-number-$it","pushed_at":"2026-07-01T10:00:00Z"}""" } else """{"tree":[]}""" } }
        // It starts out as the middle of All apps, for whoever changed that one before.
        assertEquals(HubLook(tap = "apps", icon = "camera"), Look.read(mapOf("disk.hubTap" to "apps", "disk.hubIcon" to "camera")).projectHub)
        compose.runOnUiThread { model().projects.signIn("x"); model().show(Panel.Projects) }
        compose.waitUntil(10_000) { model().projects.repos.isNotEmpty() }
        compose.waitForIdle()
        shot("t-projects")
        change { it.copy(projectHub = HubLook(tap = "settings", icon = "app:${key("Maps")}", size = 1.1f, label = "Start"), textSize = 1.4f) }
        shot("t-projects-own")
        assertEquals("home", model().own.disk.hubTap)
        compose.onNodeWithText("Projects").fetchSemanticsNode().let { title ->
            val refresh = compose.onNodeWithText("Refresh").fetchSemanticsNode().boundsInRoot
            assertTrue("${title.boundsInRoot} $refresh", title.boundsInRoot.right <= refresh.left && title.boundsInRoot.height < refresh.height * 1.6f)
        }
        hexagon("Start").performClick()
        compose.waitForIdle()
        assertEquals(Panel.Settings, model().panel)
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Disks)) }
        compose.waitForIdle()
        compose.onNodeWithText("Name on it").performScrollTo()
        shot("t-hub-settings")
        flip("Middle hexagon of Projects")
        assertFalse(model().own.projectHub.show)
        compose.runOnUiThread { model().show(Panel.Projects) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Start").assertDoesNotExist()
    }
}
