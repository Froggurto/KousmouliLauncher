package com.workspacehub.launcher

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLauncherApps

/** See [PhoneTest]. */
@OptIn(ExperimentalRoborazziApi::class)
class LookTest : PhoneTest() {
    @Test fun `an icon's color and zoom can be changed everywhere at once`() {
        fill()
        val key = model().tiles.slots[0]!!.iconKey!!
        fun corner() = model().icons[key]!!.bitmap.let { it.getPixel(it.width / 2, 4) }
        val before = corner()
        hold("Phone")
        press("Icon and background")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Save").fetchSemanticsNodes().isNotEmpty() }
        shot("icon")
        unfold("Background")
        hexagon("Any color").performScrollTo().performClick()
        compose.waitForIdle()
        hexagon("Color").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(300f) }
        hexagon("Zoom").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(1.6f) }
        compose.waitForIdle()
        shot("icon-any-color")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitUntil(5_000) { corner() != before }
        compose.waitForIdle()
        assertEquals(Panel.Home, model().panel)
        assertEquals(1.6f, model().styleOf(key).zoom, .01f)
        assertEquals(model().styleOf(key).fill, corner())
        assertEquals(corner(), model().apps!!.first { it.key == key }.icon!!.bitmap.let { it.getPixel(it.width / 2, 4) })
        shot("home-own-icon")
        model().setStyle(key, IconStyle())
        compose.waitUntil(5_000) { corner() == before }
    }

    @Test fun `a theme color comes from the wallpaper or anywhere`() {
        fill()
        background(Color.rgb(20, 60, 140), Color.rgb(240, 120, 90))
        compose.runOnUiThread { model().show(Panel.Theme) }
        compose.waitForIdle()
        val colors = model().themeColors
        assertTrue("$colors", colors.size in 2..6 && colors !== Paints)
        unfold("Theme")
        hexagon(colors[1].first).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(Blend(colors[1].second), model().look.theme)
        hexagon("Any color").performClick()
        compose.waitForIdle()
        hexagon("Color").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(140f) }
        hexagon("Strength").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(.9f) }
        compose.waitForIdle()
        shot("settings-theme")
        assertEquals(140f, model().tone!!.hue, 3f)
        assertEquals(model().look, Look.fromPrefs(compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)))
        compose.runOnUiThread { model().show(Panel.Home) }
        tap("Menu")
        shot("menu-theme")
    }

    @Test fun `a workspace can be made larger or smaller`() {
        openApps()
        addToGrid(Cell(0, -2), "Notes")
        compose.onAllNodesWithText("Grid")[0].performClick()
        compose.waitForIdle()
        hexagon("Size").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(3f) }
        compose.waitForIdle()
        shot("workspace-size")
        press("Save")
        assertEquals(3, grid().side)
        shot("grid-small")
        touch { click(at(Cell(0, -2))) }
        assertEquals("sample.notes", started().component!!.packageName)
        // There is nothing past the edge to hold.
        touch { longClick(at(Cell(0, -3))) }
        assertTrue(model().panel is Panel.Grid)
        compose.runOnUiThread { model().nameWorkspace(tab(), "Grid", 16) }
        compose.waitForIdle()
        assertEquals(16, grid().side)
        assertNotNull(grid().tile(Cell(0, -2)))
    }

    @Test fun `old round and square icons are shown whole, on a color of their own`() {
        fun old(draw: (Canvas, Paint) -> Unit) = android.graphics.drawable.BitmapDrawable(
            compose.activity.resources, android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888).also { draw(Canvas(it), Paint(Paint.ANTI_ALIAS_FLAG)) },
        )
        val round = old { canvas, paint -> paint.color = Color.rgb(37, 180, 90); canvas.drawCircle(96f, 96f, 80f, paint); paint.color = Color.WHITE; canvas.drawRect(70f, 60f, 90f, 130f, paint) }
        val square = old { canvas, paint -> paint.color = Color.rgb(37, 90, 180); canvas.drawRoundRect(20f, 20f, 172f, 172f, 24f, 24f, paint) }
        for ((drawable, color) in listOf(round to Color.rgb(37, 180, 90), square to Color.rgb(37, 90, 180))) {
            val icon = hexIcon(drawable, 200).bitmap
            assertEquals(color, icon.getPixel(100, 100))
            for (corner in corners) (Offset(100f, 100f) + corner * 96f).let {
                val seen = icon.getPixel(it.x.toInt(), it.y.toInt())
                for (part in listOf(Color::red, Color::green, Color::blue)) assertEquals(part(color).toFloat(), part(seen).toFloat(), 3f)
            }
        }
        // A plain shape gets a darker shade, or it would vanish, and none of it is cut off.
        val star = old { canvas, paint ->
            paint.color = Color.rgb(230, 60, 60)
            canvas.drawRect(20f, 86f, 172f, 106f, paint)
            canvas.drawRect(86f, 20f, 106f, 172f, paint)
        }
        val icon = hexIcon(star, 200).bitmap
        val fill = icon.getPixel(4, 4)
        assertNotEquals(Color.rgb(230, 60, 60), fill)
        assertTrue(Color.red(fill) > Color.blue(fill))
        for (x in listOf(13, 186)) assertEquals("$x", fill, icon.getPixel(x, 100))
        assertEquals(Color.rgb(230, 60, 60), icon.getPixel(30, 100))
        assertEquals(Color.GREEN, hexIcon(star, 200, IconStyle(Color.GREEN)).bitmap.getPixel(4, 4))
    }

    private val sky = Color.rgb(60, 185, 250)
    private val sea = Color.rgb(40, 90, 230)
    private fun gallery() = adaptive(Color.WHITE) { canvas, paint ->
        canvas.clipPath(android.graphics.Path().apply { addCircle(54f, 54f, 34f, android.graphics.Path.Direction.CW) })
        paint.color = sky; canvas.drawRect(0f, 0f, 108f, 54f, paint)
        paint.color = Color.rgb(250, 190, 70); canvas.drawCircle(66f, 54f, 8f, paint)
        paint.color = sea; canvas.drawRect(0f, 54f, 108f, 108f, paint)
    }
    private fun camera() = adaptive(Color.rgb(236, 237, 240)) { canvas, paint ->
        paint.shader = android.graphics.LinearGradient(26f, 26f, 82f, 82f, Color.rgb(238, 239, 242), Color.rgb(205, 207, 214), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRoundRect(25f, 25f, 83f, 83f, 14f, 14f, paint)
        paint.shader = null; paint.color = Color.rgb(25, 27, 32); canvas.drawRoundRect(41f, 44f, 67f, 65f, 4f, 4f, paint)
        paint.color = Color.rgb(120, 125, 135); canvas.drawCircle(54f, 54f, 7f, paint)
    }
    private fun disc() = adaptive(Color.BLACK) { canvas, paint ->
        paint.color = Color.rgb(30, 215, 96); canvas.drawCircle(54f, 54f, 29f, paint)
        paint.color = Color.BLACK; canvas.drawRect(40f, 48f, 68f, 52f, paint); canvas.drawRect(42f, 58f, 66f, 62f, paint)
    }

    @Test fun `an icon's own two colors and gradients go on to the edges`() {
        val icon = hexIcon(gallery(), 400).bitmap
        for (x in listOf(30, 100, 200, 370)) { near("sky $x", sky, icon.getPixel(x, 120)); near("sea $x", sea, icon.getPixel(x, 290)) }
        near("top", sky, icon.getPixel(200, 3))
        near("bottom", sea, icon.getPixel(200, 396))
        // The line between them stays level right up to the side.
        near("above the line", sky, icon.getPixel(30, 192))
        near("below the line", sea, icon.getPixel(30, 208))
        val lens = hexIcon(camera(), 400).bitmap
        fun gray(x: Int, y: Int) = Color.green(lens.getPixel(x, y))
        assertTrue("${gray(60, 110)} ${gray(340, 290)}", gray(60, 110) > gray(340, 290) + 15)
        // A plain circle on another color is meant to be one, unless you say otherwise.
        near("disc", Color.BLACK, hexIcon(disc(), 400).bitmap.getPixel(200, 4))
        near("disc", Color.rgb(30, 215, 96), hexIcon(disc(), 400, IconStyle(carry = true)).bitmap.getPixel(200, 4))
        near("gallery as it was", Color.WHITE, hexIcon(gallery(), 400, IconStyle(carry = false)).bitmap.getPixel(200, 4))
    }

    @Test fun `any icon's own background can be swapped for a color or gradient`() {
        val red = Color.rgb(200, 30, 60)
        val icon = hexIcon(gallery(), 400, IconStyle(red)).bitmap
        for ((x, y) in listOf(200 to 4, 200 to 100, 120 to 260, 200 to 300)) near("$x $y", red, icon.getPixel(x, y))
        near("the sun stays", Color.rgb(250, 190, 70), icon.getPixel(247, 185), 12f)
        near("kept", sky, hexIcon(gallery(), 400, IconStyle(red, keep = true)).bitmap.getPixel(200, 100))
        near("camera", red, hexIcon(camera(), 400, IconStyle(red)).bitmap.getPixel(200, 120))
        val blue = Color.rgb(20, 40, 220)
        fun ends(angle: Int) = hexIcon(camera(), 400, IconStyle(red, second = blue, angle = angle)).let { listOf(it.bitmap.getPixel(200, 6), it.bitmap.getPixel(200, 394), it.bitmap.getPixel(30, 200), it.bitmap.getPixel(370, 200)) }
        ends(180).let { near("top", red, it[0], 25f); near("bottom", blue, it[1], 25f) }
        ends(0).let { near("top", blue, it[0], 25f); near("bottom", red, it[1], 25f) }
        ends(90).let { near("left", red, it[2], 25f); near("right", blue, it[3], 25f) }
    }

    @Test fun `icons before and after, for the picture`() {
        val looks = listOf(IconStyle(carry = false), IconStyle(), IconStyle(Color.rgb(24, 26, 32)), IconStyle(Color.rgb(120, 60, 230), second = Color.rgb(250, 110, 90), angle = 135))
        val sheet = android.graphics.Bitmap.createBitmap(1000, 780, android.graphics.Bitmap.Config.ARGB_8888)
        val paper = Canvas(sheet).apply { drawColor(Color.rgb(90, 80, 76)) }
        fun place(icon: HexIcon, column: Int, row: Int, size: Float) {
            val middle = Offset(column * (size + 10) + size / 2 + 10, row * (size + 10) + size / 2 + 10)
            val shape = android.graphics.Path().apply { HexPlate.outline.forEachIndexed { i, p -> (middle + p * (size / 2)).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
            paper.save(); paper.clipPath(shape); paper.drawBitmap(icon.bitmap, null, android.graphics.RectF(middle.x - size / 2, middle.y - size / 2, middle.x + size / 2, middle.y + size / 2), Paint(Paint.FILTER_BITMAP_FLAG)); paper.restore()
        }
        listOf(gallery(), camera(), disc()).forEachIndexed { row, icon -> looks.forEachIndexed { column, look -> place(hexIcon(icon, 400, look), column, row, 236f) } }
        java.io.File("build/outputs/roborazzi/icon-looks.png").outputStream().use { sheet.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        paper.drawColor(Color.rgb(90, 80, 76))
        Symbol.entries.forEachIndexed { i, symbol ->
            val (ground, ink) = symbolColors(Glyphs.find(symbol.glyph)!!, if (i % 2 == 0) SymbolLook.Colorful else SymbolLook.Dark, BlackScheme, Blend(-1))
            place(Logo.ofSymbol(drawGlyph(Glyphs.find(symbol.glyph)!!, 400, time = java.time.LocalTime.of(10, 9)), ground, ink).at(IconStyle(), 400), i % 5, i / 5, 180f)
        }
        java.io.File("build/outputs/roborazzi/symbols.png").outputStream().use { sheet.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        paper.drawColor(Color.rgb(20, 22, 26))
        SymbolDraw.entries.forEachIndexed { row, draw -> listOf("calculator", "files", "camera", "message-dots", "calendar", "settings", "device-gamepad-2", "rocket").forEachIndexed { i, name ->
            val theme = Blend(Color.rgb(56, 132, 255), Color.rgb(150, 70, 240))
            place(Logo.ofSymbol(drawGlyph(Glyphs.find(name)!!, 400, draw, time = java.time.LocalTime.of(10, 9)), theme, theme.ink).at(IconStyle(), 400), i, row, 112f)
        } }
        java.io.File("build/outputs/roborazzi/glyph-styles.png").outputStream().use { sheet.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pressHome() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        compose.runOnUiThread { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(compose.activity, home) }
        compose.waitForIdle()
    }

    @Test fun `all apps and projects stay when an app is closed, and home goes home after that`() {
        fill()
        val phone = Tile.App("sample.phone/sample.Main")
        compose.runOnUiThread { model().addWorkspace("Phone", phone); model().show(Panel.AllApps) }
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Phone").fetchSemanticsNodes().isNotEmpty() }
        tap("Phone")
        assertEquals("sample.phone", started().component!!.packageName)
        assertEquals(Panel.AllApps, model().panel)
        // Closed so quickly that the launcher was never told it was hidden.
        pressHome()
        assertEquals(Panel.AllApps, model().panel)
        pressHome()
        assertEquals(Panel.Home, model().panel)

        // From the home tab its workspace is there at once, however quickly it is closed.
        tap("Phone")
        assertTrue(model().panel is Panel.Grid)
        pressHome()
        assertTrue(model().panel is Panel.Grid)
        pressHome()
        assertEquals(Panel.Home, model().panel)

        compose.runOnUiThread { model().change(model().look.copy(stay = false, behind = false)); model().show(Panel.AllApps) }
        compose.waitForIdle()
        tap("Phone")
        assertEquals(Panel.Home, model().panel)
        tap("Phone")
        assertEquals(Panel.Home, model().panel)
    }

    @Test fun `the workspace is still there when the phone ended the launcher behind an app`() {
        fill()
        compose.runOnUiThread { model().addWorkspace("Phone", model().tiles.slots[0]!!); model().show(Panel.Home) }
        compose.waitForIdle()
        fun fresh(): LauncherViewModel { lateinit var it: LauncherViewModel; compose.runOnUiThread { it = LauncherViewModel(compose.activity.application) }; return it }
        assertEquals(Panel.Home, fresh().panel)
        tap("Phone")
        val again = fresh()
        assertEquals(model().panel, again.panel)
        assertTrue(again.panel is Panel.Grid)
        compose.runOnUiThread { again.home(hidden = false) }
        assertTrue(again.panel is Panel.Grid)
        assertEquals(Panel.Home, fresh().panel)
    }

    @Test fun `every app can be given a workspace`() {
        fill()
        compose.runOnUiThread { model().change(model().look.copy(autoWorkspace = true)) }
        tap("Camera")
        tap("Menu")
        assertEquals(listOf("Camera"), model().workspaces.map { it.name })
        assertEquals(Panel.Grid(model().workspaces.single().id), model().panel)
    }


    @Test fun `Kousmouli's own icons can be used for all basic apps or one`() {
        fill()
        val (phone, music) = model().tiles.slots[0]!!.iconKey!! to model().tiles.slots[3]!!.iconKey!!
        val before = model().icons[phone]!!
        val brand = model().icons[music]!!.bitmap
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Icons)) }
        compose.waitForIdle()
        flip("Kousmouli's own icons")
        choose("Colors", "A color each")
        shot("settings-icons")
        compose.waitUntil(5_000) { model().icons[phone]!!.bitmap.getPixel(20, 180) == Symbol.Phone.color.toInt() }
        assertTrue(model().icons[music]!!.bitmap.sameAs(brand))
        compose.waitUntil(5_000) { model().apps!!.first { it.key == phone }.icon!!.bitmap.let { it.getPixel(it.width / 20, it.height / 2) } == Symbol.Phone.color.toInt() }
        compose.runOnUiThread { model().show(Panel.Home) }
        compose.waitForIdle()
        shot("home-symbols")
        compose.runOnUiThread { model().setStyle(phone, IconStyle(symbol = IconStyle.ORIGINAL)); model().setStyle(music, IconStyle(symbol = Symbol.Music.name)) }
        compose.waitUntil(5_000) { model().icons[phone]!!.bitmap.sameAs(before.bitmap) && model().icons[music]!!.bitmap.getPixel(20, 180) == Symbol.Music.color.toInt() }
    }

    @Test fun `a gradient is made on the icon page and copied to other apps`() {
        fill()
        hold("Phone")
        press("Icon and background")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Background").fetchSemanticsNodes().isNotEmpty() }
        unfold("Background")
        choose("Fill", "Gradient")
        choose("Goes", "Diagonal ↘")
        shot("icon-gradient")
        flip("Swap the two colors")
        flip("Use this background on other apps")
        shot("icon-copy")
        press("Camera")
        press("Save and copy")
        val made = model().styleOf(model().tiles.slots[0]!!.iconKey!!)
        assertEquals(135, made.angle)
        assertNotNull(made.second)
        assertEquals(made, model().styleOf(model().tiles.slots[1]!!.iconKey!!))
        assertEquals(IconStyle(), model().styleOf(model().tiles.slots[2]!!.iconKey!!))
        // A look for every app leaves alone the ones with their own.
        compose.runOnUiThread { model().setStyle(EVERY_APP, IconStyle(Color.RED)) }
        assertEquals(Color.RED, model().styleOf(model().tiles.slots[2]!!.iconKey!!).fill)
        assertEquals(made, model().styleOf(model().tiles.slots[1]!!.iconKey!!))
        compose.waitUntil(5_000) { model().icons[model().tiles.slots[2]!!.iconKey!!]!!.bitmap.getPixel(180, 4) == Color.RED }
        shot("home-gradient")
    }


    @Test fun `the lines inside a round logo keep their color unless they are joined`() {
        val (purple, white, green) = listOf(Color.rgb(120, 60, 230), Color.WHITE, Color.rgb(30, 215, 96))
        fun at(style: IconStyle) = hexIcon(lined(), 400, style).bitmap.let { listOf(it.getPixel(200, 200), it.getPixel(200, 110), it.getPixel(200, 8)) }
        at(IconStyle(purple)).let { near("line", Color.BLACK, it[0]); near("circle", green, it[1]); near("around", purple, it[2]) }
        at(IconStyle(purple, joined = true)).let { near("line", purple, it[0]); near("circle", green, it[1]) }
        at(IconStyle(purple, shape = white, inner = Color.RED)).let { near("line", Color.RED, it[0]); near("circle", white, it[1]); near("around", purple, it[2]) }
        // The logo on a filled circle works the same.
        val keep = IconStyle(purple, keep = true)
        near("sky", sky, hexIcon(gallery(), 400, keep).bitmap.getPixel(200, 100))
        near("inside", Color.RED, hexIcon(gallery(), 400, keep.copy(inner = Color.RED)).bitmap.getPixel(247, 185), 12f)
        near("joined", purple, hexIcon(gallery(), 400, keep.copy(joined = true)).bitmap.getPixel(247, 185), 12f)
        val sheet = android.graphics.Bitmap.createBitmap(1230, 250, android.graphics.Bitmap.Config.ARGB_8888)
        listOf(IconStyle(), IconStyle(purple), IconStyle(purple, joined = true), IconStyle(purple, shape = white), IconStyle(white, shape = purple, inner = Color.rgb(255, 200, 60), second = Color.rgb(250, 110, 90))).forEachIndexed { i, style ->
            Canvas(sheet).run {
                clipPath(android.graphics.Path().apply { HexPlate.outline.forEachIndexed { n, p -> if (n == 0) moveTo(125f + i * 245 + p.x * 118, 125 + p.y * 118) else lineTo(125f + i * 245 + p.x * 118, 125 + p.y * 118) }; close() })
                drawBitmap(hexIcon(lined(), 236, style).bitmap, 7f + i * 245, 7f, null)
            }
        }
        java.io.File("build/outputs/roborazzi/lines-inside.png").outputStream().use { sheet.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `each mix and each way of drawing, for the pictures`() {
        fill()
        background(Color.rgb(20, 60, 140), Color.rgb(240, 120, 90))
        compose.runOnUiThread { model().nameWorkspace(null, "Games", icon = "@device-gamepad-2"); model().nameWorkspace(null, "Studio"); model().visit(Panel.Home) }
        val theme = Blend(Color.rgb(124, 58, 237), Color.rgb(236, 72, 153))
        for (mix in Mix.entries - Mix.Standard) {
            compose.runOnUiThread { model().change(mix.apply(model().look.copy(backdrop = Backdrop.Black, theme = theme), theme)) }
            compose.waitForIdle()
            if (mix == Mix.Full) compose.waitUntil(8_000) { model().tiles.slots.filterNotNull().all { model().icons[it.iconKey]!!.flow != null } }
            if (mix == Mix.One) compose.waitUntil(8_000) { model().tiles.slots.filterNotNull().all { model().icons[it.iconKey]!!.bitmap.getPixel(180, 4) == theme.first } }
            shot("mix-${mix.name.lowercase()}-home")
            tap("Menu")
            shot("mix-${mix.name.lowercase()}-menu")
            press("Settings")
            shot("mix-${mix.name.lowercase()}-settings")
            compose.runOnUiThread { model().visit(Panel.Home) }
            compose.waitForIdle()
        }
    }

    @Test fun `parts of the launcher get colors of their own`() {
        fill()
        val phone = model().tiles.slots[0]!!.iconKey!!
        compose.runOnUiThread { model().show(Panel.Theme) }
        compose.waitForIdle()
        choose("Mix", "Black menu, colored buttons")
        assertEquals(Fill(From.Own, Blend(Color.BLACK)), model().look.fill(Area.Menu))
        shot("theme-page")
        flip("App icons")
        choose("Color of app icons", "Follow theme")
        flip("Choose which apps")
        compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Phone"))
        press("Phone")
        press("Save")
        assertEquals(false, phone in model().look.appsOnly!!)
        assertNull(model().baseOf(phone).fill)
        assertEquals(model().theme.first, model().baseOf(model().tiles.slots[1]!!.iconKey!!).fill)
        shot("theme-apps")
        assertEquals(model().look, Look.fromPrefs(compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)))
    }

    @Test fun `colors are remembered, saved under a name and typed as a code`() {
        compose.runOnUiThread { model().show(Panel.Theme) }
        compose.waitForIdle()
        unfold("Theme")
        hexagon("Any color").performScrollTo().performClick()
        compose.waitForIdle()
        hexagon("Color code").performScrollTo().performTextReplacement("#3366cc")
        compose.waitForIdle()
        assertEquals(Color.rgb(0x33, 0x66, 0xCC), model().look.theme!!.first)
        choose("Fill", "Gradient")
        flip("Save this gradient")
        compose.onNodeWithText("Name for it").performScrollTo().performTextInput("Evening")
        flip("Save color")
        val made = model().look.theme!!
        assertEquals(listOf("Evening" to made), model().swatches.saved)
        compose.runOnUiThread { model().leave() }
        compose.waitForIdle()
        compose.runOnUiThread { model().change(model().look.copy(theme = null)) }
        compose.waitForIdle()
        assertEquals(made, model().swatches.recent.first())
        compose.runOnUiThread { model().show(Panel.Theme) }
        compose.waitForIdle()
        unfold("Theme")
        choose("Palette", "Saved")
        hexagon("Saved Evening").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(made, model().look.theme)
        shot("theme-saved")
        hexagon("Saved Evening").performTouchInput { longClick() }
        press("Remove")
        assertTrue(model().swatches.saved.isEmpty())
    }

    @Test fun `a color can be taken from the background picture, and a theme from before 0_9 still loads`() {
        val prefs = compose.activity.getSharedPreferences("before", Context.MODE_PRIVATE)
        prefs.edit().putInt("look.theme", -5).apply()
        assertEquals(Blend(-5), Look.fromPrefs(prefs).theme)
        background(Color.rgb(20, 60, 140), Color.rgb(240, 120, 90))
        compose.runOnUiThread { model().show(Panel.Theme) }
        compose.waitForIdle()
        unfold("Theme")
        hexagon("Any color").performScrollTo().performClick()
        compose.waitForIdle()
        flip("Pick from background")
        hexagon("Background picture").performTouchInput { click(Offset(width / 2f, height * .97f)) }
        compose.waitForIdle()
        shot("pick-from-picture")
        val picture = model().wallpaper!!
        press("Use it")
        near("picked", picture.getPixel(picture.width / 2, (picture.height * .97f).toInt()), model().look.theme!!.first, 8f)
    }

    @Test fun `an icon page for a round logo with something inside, for the picture`() {
        compose.activity.setContentForTest {
            IconPage("Spotify", { Logo.of(lined(), 400) }, IconStyle(Color.rgb(120, 60, 230)), onSave = {}, onBack = {})
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Background shows through the middle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Color inside the shape").performScrollTo()
        shot("icon-inside")
        flip("Background shows through the middle")
        compose.onNodeWithText("Color inside the shape").assertDoesNotExist()
    }

    @Test fun `a button leads to a workspace and back`() {
        fill()
        compose.runOnUiThread { model().nameWorkspace(null, "Games"); model().visit(Panel.Home) }
        compose.waitForIdle()
        val games = model().workspaces.single()
        hold("Empty hexagon 6")
        pickApp("Workspace or page")
        shot("add-page")
        compose.onAllNodesWithText("Games").onFirst().performClick()
        compose.waitForIdle()
        choose("Icon", "A drawing")
        compose.onNodeWithText("Search icons").performTextInput("controller")
        compose.waitForIdle()
        hexagon("Controller icon").performClick()
        compose.waitForIdle()
        press("Add")
        compose.waitUntil(5_000) { model().icons[model().tiles.slots[5]!!.iconKey] != null }
        shot("home-button")
        tap("Games")
        assertEquals(Panel.Grid(games.id), model().panel)
        compose.runOnUiThread { model().leave() }
        assertEquals(Panel.Home, model().panel)
        // Renaming the workspace renames the button, but leaves the icon that was chosen for it.
        compose.runOnUiThread { model().nameWorkspace(games.id, "Play", icon = "@trophy"); model().visit(Panel.Home) }
        compose.waitForIdle()
        assertEquals("Play" to "@device-gamepad-2", (model().tiles.slots[5] as Tile.Link).let { it.name to it.icon })
        tap("Menu")
        hexagon("Delete Play workspace").performClick()
        compose.onNodeWithText("The button that leads to it goes too", substring = true).assertExists()
        press("Delete")
        assertNull(model().tiles.slots[5])
    }

    @Test fun `the icon library, for the picture`() {
        compose.runOnUiThread { model().show(Panel.NameWorkspace(null)) }
        compose.waitForIdle()
        choose("Icon", "A drawing")
        shot("icon-library")
    }

    @Test fun `the font and text size change everywhere`() {
        compose.runOnUiThread { model().show(Panel.Font) }
        compose.waitForIdle()
        flip("Comfortaa")
        hexagon("Text size").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(1.2f) }
        compose.waitForIdle()
        shot("font-page")
        assertEquals("app:comfortaa" to 1.2f, model().look.let { it.font to it.textSize })
        for (choice in Fonts.own) assertNotNull(choice.title, Fonts.family(compose.activity, choice.key))
        assertNull(Fonts.family(compose.activity, "file:/nowhere.ttf"))
        compose.runOnUiThread { model().show(Panel.Settings) }
        compose.waitForIdle()
        shot("font-settings")
    }

    @Test fun `the crash log can be read and cleared`() {
        model().log.add("The launcher crashed: Example", "WorkspaceHub test\n    at somewhere")
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Help)) }
        compose.waitForIdle()
        flip("Crash log")
        press("The launcher crashed: Example")
        compose.onNodeWithText("at somewhere", substring = true).assertExists()
        shot("crash-log")
        press("Clear")
        compose.onNodeWithText("Nothing has gone wrong", substring = true).assertExists()
        compose.runOnUiThread { model().leave() }
        assertEquals(Panel.Part(SettingsPart.Help), model().panel)
    }

    @Test fun `the way out of a freeze leads to the home app page`() {
        val rescue = org.robolectric.Robolectric.buildActivity(RescueActivity::class.java, Intent().putExtra(RescueActivity.STUCK, "Animations stopped")).setup()
        compose.waitForIdle()
        rescue.get().window.decorView.captureRoboImage("build/outputs/roborazzi/rescue.png")
        compose.onNodeWithText("Use my normal home screen").performClick()
        assertEquals(android.provider.Settings.ACTION_HOME_SETTINGS, started().action)
        assertTrue(rescue.get().isFinishing)
    }
}
