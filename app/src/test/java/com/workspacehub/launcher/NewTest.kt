package com.workspacehub.launcher

import android.Manifest
import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** What came with 0.10. See [PhoneTest]. */
class NewTest : PhoneTest() {
    private fun art(draw: Canvas.(Paint) -> Unit): Bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).also { Canvas(it).draw(Paint(Paint.ANTI_ALIAS_FLAG)) }

    /** Made-up logos of the kinds that real ones come in. */
    private val logos: List<Pair<String, Logo>> get() = listOf(
        "lines in a circle" to Logo.of(lined(), 400),
        "letter on a square" to Logo.ofIcon(art { p ->
            p.color = Color.WHITE; drawRoundRect(RectF(20f, 20f, 380f, 380f), 80f, 80f, p)
            p.color = Color.BLACK; p.textSize = 270f; p.isFakeBoldText = true; p.textAlign = Paint.Align.CENTER; drawText("R", 200f, 296f, p)
        }),
        "shield" to Logo.ofIcon(art { p ->
            p.color = Color.rgb(251, 84, 43)
            drawPath(Path().apply { moveTo(110f, 50f); lineTo(290f, 50f); lineTo(350f, 120f); lineTo(330f, 250f); lineTo(200f, 370f); lineTo(70f, 250f); lineTo(50f, 120f); close() }, p)
            p.color = Color.WHITE
            drawPath(Path().apply { moveTo(120f, 130f); lineTo(280f, 130f); lineTo(260f, 200f); lineTo(225f, 230f); lineTo(240f, 280f); lineTo(200f, 310f); lineTo(160f, 280f); lineTo(175f, 230f); lineTo(140f, 200f); close() }, p)
        }),
        "four colors" to Logo.ofIcon(art { p ->
            listOf(Color.rgb(234, 67, 53), Color.rgb(251, 188, 5), Color.rgb(52, 168, 83), Color.rgb(66, 133, 244)).forEachIndexed { i, c -> p.color = c; drawArc(RectF(40f, 40f, 360f, 360f), i * 90f - 135, 90f, true, p) }
            p.color = Color.WHITE; drawCircle(200f, 200f, 70f, p)
        }),
        "gradient plate" to Logo.ofIcon(art { p ->
            p.shader = LinearGradient(0f, 0f, 400f, 400f, Color.rgb(250, 190, 60), Color.rgb(190, 40, 170), Shader.TileMode.CLAMP); drawRoundRect(RectF(10f, 10f, 390f, 390f), 90f, 90f, p)
            p.shader = null; p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 26f
            drawRoundRect(RectF(90f, 90f, 310f, 310f), 60f, 60f, p); drawCircle(200f, 200f, 56f, p)
        }),
        "bird" to Logo.ofIcon(bird),
    )

    private val bird get() = art { p ->
        p.color = Color.rgb(88, 204, 2); drawCircle(200f, 210f, 160f, p)
        p.color = Color.WHITE; drawCircle(140f, 170f, 58f, p); drawCircle(260f, 170f, 58f, p)
        p.color = Color.rgb(60, 60, 60); drawCircle(146f, 174f, 26f, p); drawCircle(254f, 174f, 26f, p)
        p.color = Color.rgb(255, 180, 0); drawPath(Path().apply { moveTo(165f, 235f); lineTo(235f, 235f); lineTo(200f, 285f); close() }, p)
    }


    @Test fun `logos turn into lines, for the picture`() {
        val began = System.nanoTime()
        val rows = listOf<(Logo) -> HexIcon>(
            { it.at(IconStyle(), 240) }, { it.lines(SymbolDraw.Line, 2f, .5f)!!.at(IconStyle(), 240) }, { it.lines(SymbolDraw.TwoTone, 2f, .5f)!!.at(IconStyle(), 240) }, { it.lines(SymbolDraw.Filled, 2f, .5f)!!.at(IconStyle(), 240) },
            { logo -> Blend(Color.BLACK).let { logo.lines(SymbolDraw.Line, 2f, .5f, it)!!.at(IconStyle().with(it), 240) } },
            { logo -> Blend(Color.rgb(90, 60, 220), Color.rgb(230, 70, 150)).let { logo.lines(SymbolDraw.Line, 2f, .5f, it)!!.at(IconStyle().with(it).painted(Blend(Color.WHITE)), 240) } },
            { it.at(IconStyle(Color.BLACK, brand = true, shaded = true), 240) },
            { it.at(IconStyle(Color.BLACK, shaded = true).painted(Blend(Color.rgb(90, 200, 255), Color.rgb(255, 90, 200))), 240) },
        ).map { make -> logos.map { make(it.second) } }
        println("LINES took ${(System.nanoTime() - began) / 1_000_000} ms for 36 and others")
        compose.activity.setContentForTest {
            Column(Modifier.background(androidx.compose.ui.graphics.Color(0xFF16181C)).fillMaxSize().padding(8.dp)) {
                for (row in rows) Row { for (icon in row) Image(icon.bitmap.asImageBitmap(), null, Modifier.padding(4.dp).size(56.dp).clipHex()) }
            }
        }
        compose.waitForIdle()
        shot("line-logos")
        // Each has something drawn on it and keeps its ground.
        for ((name, picture) in logos) {
            val lines = picture.lines(SymbolDraw.Line, 2f, .5f)!!
            assertTrue(name, colorGroups(lines.at(IconStyle(), 200).bitmap).size > 1)
        }
        assertEquals(androidx.compose.ui.graphics.Color.White, logos[1].second.lines(SymbolDraw.Line, 2f, .5f)!!.ground.middle)
        assertNull(LineArt.trace(Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888), null, SymbolDraw.Line, 2f, .5f))
    }

    @Test fun `all app logos can become lines or one color, or just one`() {
        fill()
        val phone = model().tiles.slots[0]!!.iconKey!!
        val before = model().icons[phone]!!.bitmap
        val theme = Blend(Color.rgb(124, 58, 237), Color.rgb(236, 72, 153))
        var last = before
        for (mix in IconMix.entries - IconMix.Original) {
            compose.runOnUiThread { model().change(mix.apply(model().look.copy(theme = theme))) }
            compose.waitUntil(10_000) { model().icons[phone]!!.bitmap.let { !it.sameAs(last) } }
            repeat(12) { Thread.sleep(200); compose.waitForIdle() }
            compose.waitForIdle()
            last = model().icons[phone]!!.bitmap
            shot("icons-${mix.name.lowercase()}")
        }
        assertEquals(model().look, Look.fromPrefs(compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)))
        compose.runOnUiThread { model().change(IconMix.Original.apply(model().look).copy(theme = null)) }
        compose.waitUntil(10_000) { model().icons[phone]!!.bitmap.sameAs(before) }
        hold("Phone")
        press("Icon and background")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Line icon").fetchSemanticsNodes().isNotEmpty() }
        flip("Line icon")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Detail, 50%").fetchSemanticsNodes().isNotEmpty() }
        repeat(8) { Thread.sleep(150); compose.mainClock.advanceTimeBy(100); compose.waitForIdle() }
        shot("icon-lines")
        flip("Its strongest color")
        flip("Save")
        assertEquals(IconStyle(symbol = IconStyle.LINES, brand = true, shaded = true), model().styleOf(phone))
        compose.waitUntil(5_000) { !model().icons[phone]!!.bitmap.sameAs(before) }
    }

    @Test fun `styles are read back as they were saved`() {
        val style = IconStyle(5, 1.2f, 6, 90, true, false, "lines", 7, 8, true, 9, 45, true, true, .3f)
        assertEquals(style, IconStyle.read(style.toString()))
        assertEquals(IconStyle(5, 1.2f, 6, 90, symbol = "Camera"), IconStyle.read("5 1.2 6 90 false auto Camera auto auto false"))
        val cut = Cut(.1f, -.2f, 1.5f, 30f, true)
        assertEquals(cut, Cut.read(cut.toString()))
        assertEquals(homeCell(0), Cell(1, -1))
        for (slot in 0 until ALL_SLOTS) {
            val plate = HexPlate(100f)
            assertEquals(0f, (plate.center(slot) - homeCell(slot).center * (100 * HexPlate.GAP)).getDistance(), .1f)
            assertEquals(slot, slotOf(homeCell(slot)))
        }
        for ((wide, high) in listOf(40 to 40, 110 to 40, 110 to 110, 180 to 110, 250 to 110, 250 to 180, 300 to 300)) {
            val shape = shapeFor(wide, high)
            assertTrue("$wide x $high", joined(shape.toSet()) && shape.size < 40)
            println("SHAPE $wide x $high: ${shape.size} hexagons, box ${contentBox(shape).run { "${width * 40} x ${height * 40}" }}")
        }
    }

    private val halves get() = art { p -> p.color = Color.RED; drawRect(0f, 0f, 200f, 400f, p); p.color = Color.BLUE; drawRect(200f, 0f, 400f, 400f, p) }

    @Test fun `a picture is cropped, and can be cropped again`() {
        // Moved a quarter to the left, only the right half and a little of the left are in sight.
        assertEquals(Color.BLUE, Cut(x = -.25f).of(halves, 200, 200).getPixel(60, 100))
        assertEquals(Color.RED, Cut().of(halves, 200, 200).getPixel(60, 100))
        assertEquals(Color.BLUE, Cut(flip = true).of(halves, 200, 200).getPixel(60, 100))
        assertEquals(Color.RED, Cut(turn = 90f).of(halves, 200, 200).getPixel(100, 60))
        var done: Cut? = null
        compose.activity.setContentForTest { LauncherTheme { CropDialog(bird.let { bird -> art { it.color = Color.rgb(90, 160, 220); drawPaint(it); drawBitmap(bird, 0f, 0f, null) } }, Frame.Hexagon, onClose = {}) { done = it } } }
        compose.waitForIdle()
        hexagon("Picture to crop").performTouchInput { swipe(center, center + Offset(0f, 120f)) }
        hexagon("Crop zoom").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(1.6f) }
        compose.waitForIdle()
        shot("crop")
        press("Mirror")
        press("Done")
        assertTrue("$done", done!!.let { it.flip && it.zoom == 1.6f && it.y > .05f && kotlin.math.abs(it.x) < .01f })
    }

    @Test fun `a shared picture goes to a contact everywhere and is kept whole`() {
        compose.runOnUiThread {
            model().put(Spot.Home(0), Tile.Link("Sam", "https://wa.me/35799123456", ChatApp.WhatsApp.color, via = "WhatsApp", to = "+35799123456"))
            model().nameWorkspace(null, "Grid")
        }
        compose.waitForIdle()
        widget(Cell(0, 0), WidgetKind.Contact, 3, data = arrayOf("name" to "Sam", "via" to "Viber", "to" to "+35799123456"))
        compose.runOnUiThread { model().receive(bird) }
        compose.waitForIdle()
        shot("shared-picture")
        press("Sam")
        press("Done")
        compose.waitUntil(5_000) { (model().tiles.slots[0] as Tile.Link).icon != null }
        val name = (model().tiles.slots[0] as Tile.Link).icon!!
        compose.waitForIdle()
        assertEquals(name, model().grids().single().second.data["face"])
        assertEquals(Cut() to 400, model().wholeOf(name)!!.let { it.second to it.first.width })
        compose.runOnUiThread { model().show(Panel.Grid(model().workspaces.single().id)) }
        compose.waitForIdle()
        shot("contact-face")
        compose.runOnUiThread { model().show(Panel.Home) }
        compose.waitForIdle()
        shot("contact-face-home")
        hold("Sam on WhatsApp")
        press("Icon and background")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Use their contact picture").fetchSemanticsNodes().isNotEmpty() }
        shot("contact-icon-page")
    }
    private fun LauncherViewModel.grids() = workspaces.flatMap { grid(it.id).widgets }

    @Test fun `contact pictures come from the phone, once that is allowed`() {
        val context = compose.activity
        assertNull(contactPhoto(context, "Sam", "+35799123456"))
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.READ_CONTACTS)
        val rows = org.robolectric.fakes.RoboCursor().apply { setColumnNames(listOf("_id")); setResults(arrayOf(arrayOf<Any>(7L))) }
        val contacts = shadowOf(context.contentResolver)
        contacts.setCursor(android.net.Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode("+35799123456")), rows)
        // The simulated phone has no pictures, but asking for one must not fail.
        assertNull(contactPhoto(context, "Sam", "+35799123456"))
    }

    @Test fun `a widget covers hexagons on the home tab too`() {
        fill()
        hold("Empty hexagon 6")
        wait("Widget")
        press("Widget")
        shot("widget-kinds")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Battery"))
        press("Battery")
        press("Choose its area")
        val spot = homeCell(5)
        // Only the middle and the sixth are free.
        assertEquals(setOf(Cell(0, 0), spot), model().placing!!.cells)
        shot("home-placing")
        // An app in the way isn't taken up by the finger.
        val app = hexagon("Maps").fetchSemanticsNode().boundsInRoot.center
        touch { down(app); up() }
        assertEquals(2, model().placing!!.cells.size)
        press("Done")
        shot("home-widget")
        assertEquals(WidgetKind.Battery, model().grid(HOME_GRID).widgets.single().second.kind)
        hexagon("Empty hexagon 6").assertDoesNotExist()
        // It works like one in a workspace: a tap uses it, and holding it shows its options.
        tap("Battery")
        assertEquals(Intent.ACTION_POWER_USAGE_SUMMARY, started().action)
        hold("Battery")
        press("Remove")
        assertTrue(model().grid(HOME_GRID).widgets.isEmpty())
        hexagon("Empty hexagon 6").assertExists()
    }

    /** A widget as another app would draw it, with something to press. */
    private class Streak(context: Context, val onPress: () -> Unit) : FrameLayout(context) {
        init {
            setBackgroundColor(Color.rgb(255, 150, 0))
            addView(Button(context).apply { text = "128 day streak"; setTextColor(Color.WHITE); setBackgroundColor(Color.TRANSPARENT); textSize = 20f; setOnClickListener { onPress() } }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    @Test fun `widgets of other apps are shown whole and can be pressed`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName("sample.owl", "sample.owl.Streak"); minWidth = (110 * app.resources.displayMetrics.density).toInt(); minHeight = minWidth
            initialLayout = android.R.layout.simple_list_item_1
            AppWidgetProviderInfo::class.java.getField("providerInfo").set(this, ActivityInfo().apply { packageName = "sample.owl"; name = "sample.owl.Streak"; nonLocalizedLabel = "Streak"; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "sample.owl"; uid = android.os.Process.myUid() } })
        }
        manager.addInstalledProvider(info)
        val widgets = model().widgets
        assertEquals(listOf("sample.owl"), widgets.all().map { it.info.provider.packageName })
        openApps()
        val found = widgets.all().single()
        assertEquals(110 to 110, found.wide to found.high)
        val id = widgets.reserve()
        manager.setAllowedToBindAppWidgets(true)
        assertTrue(widgets.bind(id, info))
        var pressed = 0
        compose.runOnUiThread { model().putWidget(Spot.Grid(tab(), Cell(-1, 0)), FieldItem.Widget(WidgetKind.Phone, shapeFor(110, 110), data = mapOf("id" to "$id", "name" to "Streak", "wide" to "110", "high" to "110")), true, null) }
        compose.waitForIdle()
        press("Done")
        val view = widgets.viewOf(id) as FrameLayout
        compose.runOnUiThread { view.removeAllViews(); view.addView(Streak(compose.activity) { pressed++ }); view.requestLayout() }
        compose.waitUntil(5_000) { compose.waitForIdle(); shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)); widgets.edges[id] == Color.rgb(255, 150, 0) }
        compose.waitForIdle()
        shot("phone-widget")
        val middle = hexagon("Streak").fetchSemanticsNode().boundsInRoot.center
        touch { click(middle) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, pressed)
        // Dragging over it moves the grid instead.
        val pan = model().view(tab()).pan
        touch { down(middle); moveBy(Offset(0f, 60f)); moveBy(Offset(0f, 90f)); up() }
        assertEquals(1, pressed)
        assertNotEquals(pan, model().view(tab()).pan)
        touch { longClick(hexagon("Streak").fetchSemanticsNode().boundsInRoot.center) }
        press("Edit widget")
        shot("phone-widget-form")
        flip("Fill the whole shape")
        flip("Your theme")
        flip("Save")
        shot("phone-widget-filled")
        assertEquals(WidgetFit.Filled, grid().widgets.single().second.fit)
        compose.runOnUiThread { widgets.keepOnly(emptySet()) }
        assertNull(widgets.viewOf(id))
    }

    @Test fun `every page of settings, and finding one by a word`() {
        fill()
        compose.runOnUiThread { model().show(Panel.Settings) }
        compose.waitForIdle()
        shot("settings-front")
        compose.onNodeWithText("Search settings").performTextInput("thickness")
        compose.waitForIdle()
        compose.onNodeWithText("How icons are drawn").assertExists()
        compose.onNodeWithText("Second ring on the home tab").assertDoesNotExist()
        shot("settings-search")
        for (part in SettingsPart.entries) {
            compose.runOnUiThread { model().show(Panel.Settings) }
            compose.waitForIdle()
            hexagon("Clear search").let { runCatching { it.performClick() } }
            flip(part.title)
            assertEquals(Panel.Part(part), model().panel)
            shot("settings-${part.name.lowercase()}")
            compose.runOnUiThread { model().leave() }
            assertEquals(Panel.Settings, model().panel)
        }
    }

    @Test fun `the side menu folds, shows hexagons and is put in another order`() {
        fill()
        compose.runOnUiThread {
            model().nameWorkspace(null, "Games", icon = "@device-gamepad-2"); model().nameWorkspace(null, "Studio", icon = "@palette"); model().nameWorkspace(null, "School", icon = "@school"); model().visit(Panel.Home)
        }
        compose.waitForIdle()
        tap("Menu")
        shot("menu-list")
        hexagon("Drag to move Games").performTouchInput { down(center); repeat(6) { moveBy(Offset(0f, 20.dp.toPx())) }; up() }
        compose.waitForIdle()
        assertEquals(listOf("Studio", "School", "Games"), model().workspaces.map { it.name })
        hexagon("Show as hexagons").performClick()
        compose.waitForIdle()
        shot("menu-grid")
        compose.onNodeWithText("Studio").performTouchInput { longClick() }
        compose.waitForIdle()
        press("Move later")
        assertEquals(listOf("School", "Studio", "Games"), model().workspaces.map { it.name })
        press("Workspaces")
        compose.onNodeWithText("Games").assertDoesNotExist()
        press("Projects")
        assertEquals(Panel.Projects, model().panel)
    }
}
