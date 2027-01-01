package com.workspacehub.launcher

import android.content.Context
import android.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import org.junit.Assert.*
import org.junit.Test

/** See-through colors, palettes, folders and the colors of widgets. */
@OptIn(ExperimentalRoborazziApi::class)
class GlassTest : PhoneTest() {
    /** Something with edges, so that blur and bending can be seen. */
    private fun scenery() {
        val picture = android.graphics.Bitmap.createBitmap(1080, 2340, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(picture)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, 2340f, intArrayOf(Color.rgb(20, 40, 110), Color.rgb(230, 110, 100), Color.rgb(250, 200, 120), Color.rgb(20, 90, 110)), null, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        for (i in 0 until 26) { paint.color = Color.HSVToColor(200, floatArrayOf(i * 47f % 360, .7f, .95f)); canvas.drawCircle(i * 331f % 1080, i * 617f % 2340, 60f + i * 37 % 110, paint) }
        paint.color = Color.WHITE; paint.strokeWidth = 14f
        for (i in 0..8) canvas.drawLine(0f, i * 300f, 1080f, i * 300f + 260, paint)
        compose.runOnUiThread { model().useWallpaper(picture) }
        compose.waitUntil(5_000) { model().wallpaper != null && model().tone != null }
        compose.waitForIdle()
    }

    private fun settle() { Thread.sleep(500); compose.waitForIdle() }

    @Test fun `see-through icons, menus and the side menu become glass`() {
        fill()
        scenery()
        compose.runOnUiThread { model().change(Mix.Glass.apply(model().own, model().autoTheme).copy(dim = 0f)) }
        settle()
        shot("glass-home")
        compose.runOnUiThread { model().change(model().own.copy(glassBlur = .1f, glassBend = 1f)) }
        settle()
        shot("glass-clear")
        hold("Camera")
        shot("glass-menu")
        compose.runOnUiThread { model().menuFor = null }
        tap("Menu")
        shot("glass-side")
        assertEquals(model().own, Look.fromPrefs(compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)))
    }

    @Test fun `one line unfolds into everything about a color`() {
        compose.runOnUiThread { model().show(Panel.Theme) }
        compose.waitForIdle()
        shot("color-folded")
        unfold("Theme")
        choose("Fill", "Gradient")
        hexagon("Transparency").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(.6f) }
        compose.waitForIdle()
        shot("color-open")
        assertEquals(.4f, model().look.theme!!.alpha, .01f)
        assertNotNull(model().look.theme!!.second)
        // Another one folds it.
        flip("Side menu")
        choose("Color of side menu", "Its own")
        compose.onNodeWithContentDescription("Transparency").assertDoesNotExist()
        hexagon("Side menu: Transparency").performScrollTo().assertExists()
    }

    @Test fun `palettes are switched on, shared and taken from others`() {
        compose.runOnUiThread { model().show(Panel.Palettes) }
        compose.waitForIdle()
        shot("palettes-page")
        flip("Ocean")
        flip("Basic")
        assertTrue("Ocean" in model().swatches.shown && "Basic" !in model().swatches.shown)
        assertEquals(model().swatches.shown, Swatches(compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)).shown)
        compose.onNodeWithText("Palette or colors").performScrollTo().performTextInput("https://coolors.co/264653-2a9d8f-e9c46a-f4a261-e76f51")
        compose.waitForIdle()
        shot("palettes-add")
        flip("Add palette")
        assertEquals(5, model().swatches.palettes.single().colors.size)
        hexagon("Share New palette").performScrollTo().performClick()
        press("Send as text")
        assertEquals(model().swatches.palettes.single(), Palette.fromText(started().getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!.getStringExtra(android.content.Intent.EXTRA_TEXT)!!))
    }

    @Test fun `a folder opens as a honeycomb in its own color`() {
        fill()
        scenery()
        val apps = model().apps!!.map { Tile.App(it.key) }
        compose.runOnUiThread { model().set(Spot.Home(2), Tile.Folder("Play", apps.take(4), Blend(Color.rgb(90, 60, 220), Color.rgb(240, 90, 150)))); model().set(Spot.Home(5), Tile.Folder("Everything", apps, Blend(Color.WHITE).clear(.2f))) }
        settle()
        tap("Play")
        shot("folder-honeycomb")
        tap("Close Play")
        compose.onNodeWithContentDescription("Add to Play").assertDoesNotExist()
        tap("Everything")
        shot("folder-two-rings")
        hold("Close Everything")
        press("Name and color")
        unfold("Fill color")
        shot("folder-form")
    }

    @Test fun `widgets take exactly the color you choose`() {
        openApps()
        val kinds = listOf(WidgetKind.Clock, WidgetKind.Month, WidgetKind.Search, WidgetKind.Battery, WidgetKind.Countdown, WidgetKind.Storage, WidgetKind.Music, WidgetKind.Todo, WidgetKind.Events, WidgetKind.Note)
        for ((name, color, plain) in listOf(Triple("yellow", Blend(Color.rgb(255, 210, 40)), false), Triple("white", Blend(Color.WHITE), false), Triple("blue", Blend(Color.rgb(40, 110, 230)), false), Triple("plain", Blend(Color.rgb(255, 120, 90), Color.rgb(250, 210, 60)), true))) {
            compose.activity.setContentForTest {
                Column(Modifier.fillMaxSize().padding(10.dp)) {
                    val minute = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(java.time.LocalDateTime.of(2026, 7, 14, 10, 9)) }
                    for (row in kinds.chunked(2)) Row(Modifier.weight(1f)) { for (kind in row) {
                        val widget = FieldItem.Widget(kind, kind.shape, color, buildMap { if (plain) put("plain", "true"); put("text", "Buy milk"); put("title", "Trip"); put("date", "2026-08-01"); put("from", "2026-07-01") })
                        val box = contentBox(widget.shape)
                        Box(Modifier.weight(1f).fillMaxHeight(), androidx.compose.ui.Alignment.Center) {
                            val art = widgetArt(widget, minute, 90f)
                            val unit = 190f / (widget.shape.maxOf { it.center.x } - widget.shape.minOf { it.center.x } + 1.73f)
                            val outline = joinedOutline(widget.shape, Cell(0, 0))
                            val (wide, high) = (outline.maxOf { it.x } - outline.minOf { it.x }) to (outline.maxOf { it.y } - outline.minOf { it.y })
                            androidx.compose.foundation.Image(androidx.compose.runtime.remember(art) { art.bitmap.asImageBitmap() }, null, Modifier.size((wide * unit).dp, (high * unit).dp))
                            WidgetContent(widget, minute, box.width * unit, box.height * unit, Modifier.size((box.width * unit).dp, (box.height * unit).dp))
                        }
                    } }
                }
            }
            compose.waitForIdle()
            shot("widgets-$name")
        }
        val plain = paintScene(Scene(WidgetKind.Clock, footprint(3, true), Blend(Color.rgb(255, 210, 40)), plain = true), 60f).bitmap
        assertEquals(Color.rgb(255, 210, 40), plain.getPixel(plain.width / 2, plain.height / 2))
    }

    @Test fun `new icons, for the picture`() {
        compose.activity.setContentForTest {
            Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
                for (draw in SymbolDraw.entries) androidx.compose.runtime.CompositionLocalProvider(LocalSkin provides Skin(draw = draw, symbolLook = SymbolLook.Colorful)) {
                    Row(Modifier, Arrangement.spacedBy(8.dp)) { for (name in listOf("calculator", "files", "folder-tall", "share", "share-hexagons")) Box(Modifier.size(66.dp).clipHex()) { GlyphBadge(name) } }
                }
            }
        }
        compose.waitForIdle()
        shot("new-icons")
    }

    @Test fun `workspaces show their color in the menu`() {
        fill()
        val phone = model().tiles.slots[0]!!
        compose.runOnUiThread { model().addWorkspace("Calls", phone); model().nameWorkspace(null, "Work", color = Blend(Color.rgb(230, 120, 30))); model().nameWorkspace(null, "Plain") }
        compose.waitForIdle()
        assertNotNull(model().colorOf(model().workspaces.first { it.name == "Calls" }))
        assertNull(model().colorOf(model().workspaces.first { it.name == "Plain" }))
        assertEquals(Blend(Color.rgb(230, 120, 30)), model().colorOf(model().workspaces.first { it.name == "Work" }))
        tap("Menu")
        shot("menu-workspace-colors")
    }

    @Test fun `frosting blurs evenly and darkens`() {
        val half = android.graphics.Bitmap.createBitmap(400, 800, android.graphics.Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).run { drawColor(-1); drawRect(0f, 0f, 200f, 800f, android.graphics.Paint()) } }
        fun Int.light() = this and 255
        val soft = frosted(half, 1f, 0f)
        assertEquals(128f, soft.getPixel(soft.width / 2, soft.height / 2).light().toFloat(), 40f)
        assertTrue(soft.getPixel(0, 10).light() < 20 && soft.getPixel(soft.width - 1, 10).light() > 235)
        assertEquals(128f, frosted(half, 0f, .5f).run { getPixel(width - 5, 5) }.light().toFloat(), 3f)
    }
}
