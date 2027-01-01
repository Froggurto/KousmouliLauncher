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

/** A made-up app icon's front layer: one letter. */
private class LetterLayer(val letter: String) : Drawable() {
    override fun draw(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = bounds.width() * .34f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawText(letter, bounds.exactCenterX(), bounds.exactCenterY() + bounds.width() * .12f, paint)
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** The simulated Android can list apps but not start them, so this turns a start into a plain one. */
@Implements(LauncherApps::class)
class StartingLauncherApps : ShadowLauncherApps() {
    @Implementation
    fun startMainActivity(component: ComponentName, user: UserHandle, bounds: Rect?, options: Bundle?) =
        ApplicationProvider.getApplicationContext<Application>()
            .startActivity(Intent(Intent.ACTION_MAIN).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * Drives the real activity in a simulated Android with made-up apps, and saves pictures of each
 * screen to app/build/outputs/roborazzi.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Without the watchdog, which would take the simulated phone for a frozen one.
@Config(application = Application::class, sdk = [35], shadows = [StartingLauncherApps::class], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenTest {
    private val sample = listOf(
        "Browser" to 0xFF2F7BE5, "Calendar" to 0xFFE5574B, "Camera" to 0xFF4A4F57, "Mail" to 0xFFD9483B, "Maps" to 0xFF2FA866,
        "Messages" to 0xFF3E8EF0, "Music" to 0xFF8B4FE0, "Notes" to 0xFFE8A92E, "Phone" to 0xFF27A35A, "Weather" to 0xFF35A9C9,
    )
    private val compose = createAndroidComposeRule<MainActivity>()

    // The apps must exist before the activity starts and reads them.
    private val installApps = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            // Left alone, this keeps the first test's application, and with it that test's saved tiles.
            ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
            val launcherApps = shadowOf(app.getSystemService(LauncherApps::class.java))
            sample.forEach { (name, color) ->
                val icon = AdaptiveIconDrawable(ColorDrawable(color.toInt()), LetterLayer(name.take(1)))
                val info = object : ActivityInfo() {
                    override fun loadIcon(packages: PackageManager): Drawable = icon
                    override fun loadLabel(packages: PackageManager): CharSequence = name
                }
                info.packageName = "sample.${name.lowercase()}"
                info.name = "sample.Main"
                info.applicationInfo = ApplicationInfo().apply { packageName = info.packageName }
                launcherApps.addActivity(Process.myUserHandle(), launcherActivity(app, info))
            }
        }
    }

    /** Android builds these itself and hides the constructors, so the test has to reach in. */
    private fun launcherActivity(context: Context, info: ActivityInfo): LauncherActivityInfo {
        val states = Class.forName("android.content.pm.IncrementalStatesInfo")
        val inner = Class.forName("android.content.pm.LauncherActivityInfoInternal")
        val details = inner.getConstructor(ActivityInfo::class.java, states, UserHandle::class.java)
            .newInstance(info, null, Process.myUserHandle())
        return LauncherActivityInfo::class.java.getDeclaredConstructor(Context::class.java, inner)
            .apply { isAccessible = true }.newInstance(context, details)
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(installApps).around(compose)

    private fun shot(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    private fun wait(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun hexagon(name: String) = compose.onNodeWithContentDescription(name)
    private fun started() = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
    private fun tap(name: String) {
        hexagon(name).performTouchInput { click() }
        compose.waitForIdle()
    }
    private fun hold(name: String) {
        hexagon(name).performTouchInput { longClick() }
        compose.waitForIdle()
    }
    private fun press(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }
    private fun pickApp(name: String) {
        compose.waitUntil(10_000) { model().apps != null && compose.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(name))
        press(name)
    }
    private fun fill() = listOf("Phone", "Camera", "Messages", "Music", "Maps").forEachIndexed { i, name ->
        hold("Empty hexagon ${i + 1}")
        pickApp(name)
    }
    private fun model() = ViewModelProvider(compose.activity)[LauncherViewModel::class.java]
    private fun tab() = (model().panel as Panel.Grid).id
    private fun grid() = model().grid(tab())
    private fun openApps() {
        compose.runOnUiThread { model().nameWorkspace(null, "Grid") }
        compose.waitForIdle()
    }
    /** Where a grid hexagon's center is on screen, given in its radius from the middle one. */
    private fun at(cell: Cell, off: Offset = Offset.Zero): Offset {
        val bounds = compose.onNodeWithTag("grid").fetchSemanticsNode().boundsInRoot
        val unit = 40 * compose.density.density * model().view(tab()).zoom
        return bounds.center + (cell.center + off) * unit + model().view(tab()).pan
    }
    private fun touch(block: TouchInjectionScope.() -> Unit) {
        compose.onRoot().performTouchInput(block)
        compose.waitForIdle()
    }
    private fun addToGrid(cell: Cell, name: String) {
        touch { longClick(at(cell)) }
        pickApp(name)
    }

    @Test fun `empty home`() {
        hexagon("Empty hexagon 6").assertExists()
        shot("home-empty")
    }

    @Test fun `holding an empty hexagon adds to it`() {
        fill()
        tap("Empty hexagon 6")
        compose.onNodeWithText("Hold a hexagon to add something").assertExists()
        hold("Empty hexagon 6")
        wait("Website")
        shot("add")
        press("Claude artifact")
        compose.onNodeWithText("Name").performTextInput("Budget")
        compose.onNodeWithText("Link").performTextInput("example.com/abc")
        compose.onNodeWithText("Add").assertIsNotEnabled()
        compose.onNodeWithText("Link").performTextReplacement("https://claude.ai/artifact/abc")
        press("Add")
        shot("home-full")
        tap("Budget")
        assertEquals("https://claude.ai/artifact/abc", started().dataString)
        assertNull(started())
    }

    @Test fun `a second ring holds twelve more and keeps them when it is off`() {
        fill()
        compose.runOnUiThread { model().change(model().look.copy(twoRings = true)) }
        compose.waitForIdle()
        hold("Empty hexagon 18")
        pickApp("Weather")
        hold("Empty hexagon 7")
        pickApp("Notes")
        shot("home-two-rings")
        tap("Weather")
        assertEquals("sample.weather", started().component!!.packageName)
        compose.runOnUiThread { model().change(model().look.copy(twoRings = false)) }
        compose.waitForIdle()
        hexagon("Weather").assertDoesNotExist()
        assertEquals(7, model().tiles.slots.count { it != null })
    }

    @Test fun `dragging leans toward an app and letting go opens it`() {
        fill()
        val to = hexagon("Camera").fetchSemanticsNode().boundsInRoot.center
        val from = hexagon("Maps").fetchSemanticsNode().boundsInRoot.center
        touch { down((to + from) / 2f); moveTo((to * 3f + from) / 4f); moveTo(to) }
        shot("home-leaning")
        assertNull(started())
        touch { up() }
        assertEquals("sample.camera", started().component!!.packageName)
    }

    @Test fun `letting go elsewhere opens nothing`() {
        fill()
        val to = hexagon("Camera").fetchSemanticsNode().boundsInRoot.center
        touch { down(to); moveTo(to + Offset(40f, 300f)); moveTo(Offset(width / 2f, height * .95f)); up() }
        assertNull(started())
    }

    @Test fun `a tap opens, a long press shows options, and removing empties the hexagon`() {
        fill()
        tap("Phone")
        assertEquals("sample.phone", started().component!!.packageName)
        hexagon("Phone").performTouchInput { longClick() }
        press("Remove")
        hexagon("Empty hexagon 1").assertExists()
        assertNull(started())
    }

    @Test fun `moving swaps two hexagons`() {
        fill()
        hexagon("Phone").performTouchInput { longClick() }
        press("Move")
        tap("Empty hexagon 6")
        hexagon("Empty hexagon 1").assertExists()
        hexagon("Phone").assertExists()
    }

    @Test fun `the menu leads to all apps, and opening one from there works`() {
        hexagon("Menu").performClick()
        compose.waitForIdle()
        shot("menu")
        press("All apps")
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Weather").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Search apps").performTextInput("ma")
        compose.waitForIdle()
        hexagon("Browser").assertDoesNotExist()
        shot("all-apps-search")
        tap("Mail")
        assertEquals("sample.mail", started().component!!.packageName)
    }

    @Test fun `the apps tab fills the hexagon you pick, then opens, moves and removes it`() {
        openApps()
        shot("apps-empty")
        touch { down(at(Cell(1, -2))); moveBy(Offset.Zero, 380) }
        shot("apps-holding")
        touch { moveBy(Offset.Zero, 400); up() }
        pickApp("Music")
        assertEquals(setOf(Cell(1, -2)), grid().items.keys)
        assertTrue(model().panel is Panel.Grid)
        touch { click(at(Cell(1, -2))) }
        assertEquals("sample.music", started().component!!.packageName)
        touch { longClick(at(Cell(1, -2))) }
        press("Move")
        touch { click(at(Cell(-1, 1))) }
        assertEquals(setOf(Cell(-1, 1)), grid().items.keys)
        touch { longClick(at(Cell(-1, 1))) }
        press("Remove")
        assertTrue(grid().items.isEmpty())
        assertNull(started())
    }

    @Test fun `the apps tab drags and pinches, within limits`() {
        openApps()
        val view = model().view(tab())
        touch { down(center); moveBy(Offset(60f, 0f)); moveBy(Offset(200f, 0f)); moveBy(Offset.Zero, 300); up() }
        assertTrue("${view.pan}", view.pan.x > 200)
        touch { pinch(center - Offset(60f, 0f), center - Offset(300f, 0f), center + Offset(60f, 0f), center + Offset(300f, 0f)) }
        assertTrue("${view.zoom}", view.zoom > 2)
        repeat(3) { touch { pinch(center - Offset(400f, 0f), center - Offset(50f, 0f), center + Offset(400f, 0f), center + Offset(50f, 0f)) } }
        assertTrue("${view.zoom}", view.zoom in .1f..<.5f)
        shot("apps-zoomed-out")
        repeat(6) { touch { down(center); moveBy(Offset(-500f, -500f)); up() } }
        // However hard you fling it, part of the big hexagon stays on screen.
        assertTrue("${view.pan}", kotlin.math.abs(view.pan.x) < 2000 * view.zoom + 600)
    }

    @Test fun `the brush paints whole hexagons, and a second finger takes the dab back`() {
        openApps()
        hexagon("Paint hexagons").performClick()
        compose.waitForIdle()
        touch { click(at(Cell(0, 0))) }
        assertEquals(FieldItem.Painted(Paints[0].second), grid().items[Cell(0, 0)])
        // One stroke across three hexagons, faster than one event per hexagon.
        hexagon("Red").performClick()
        touch { down(at(Cell(-1, -3))); moveTo(at(Cell(1, -3))); up() }
        assertEquals(setOf(Cell(0, 0), Cell(-1, -3), Cell(0, -3), Cell(1, -3)), grid().items.keys)
        press("Undo")
        assertEquals(setOf(Cell(0, 0)), grid().items.keys)
        touch { pinch(center, center - Offset(200f, 0f), center + Offset(30f, 0f), center + Offset(300f, 0f)) }
        assertEquals(setOf(Cell(0, 0)), grid().items.keys)
        press("Erase")
        touch { click(at(Cell(0, 0))) }
        assertTrue(grid().items.isEmpty())
        press("Done")
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test fun `a website keeps its picture and can be edited`() {
        openApps()
        val picture = android.graphics.Bitmap.createBitmap(200, 100, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        model().putLink(Spot.Grid(tab(), Cell(0, 0)), Tile.Link("Wiki", "https://wikipedia.org", WebsiteBlue), Picked(picture))
        compose.waitUntil(5_000) { grid().tile(Cell(0, 0)) != null }
        val icon = (grid().tile(Cell(0, 0)) as Tile.Link).icon!!
        assertTrue(java.io.File(compose.activity.filesDir, "icons/$icon").length() > 0)
        assertEquals(Color.RED, model().icons["file:$icon"]!!.bitmap.getPixel(100, 100))
        touch { longClick(at(Cell(0, 0))) }
        press("Edit name, link or icon")
        compose.onNodeWithText("Name").performTextReplacement("Encyclopedia")
        shot("website")
        press("Save")
        assertEquals(Tile.Link("Encyclopedia", "https://wikipedia.org", WebsiteBlue, icon), grid().tile(Cell(0, 0)))
        touch { click(at(Cell(0, 0))) }
        assertEquals("https://wikipedia.org", started().dataString)
    }

    @Test fun `a finished apps tab, for the picture`() {
        openApps()
        listOf("Messages" to Cell(-1, -1), "Mail" to Cell(0, -1), "Phone" to Cell(1, -1), "Notes" to Cell(-1, 3), "Calendar" to Cell(0, 3), "Music" to Cell(-2, 4), "Weather" to Cell(-1, 4))
            .forEach { (name, cell) -> addToGrid(cell, name) }
        model().put(Spot.Grid(tab(), Cell(0, 4)), Tile.Link("Wiki", "https://wikipedia.org", Paints[6].second))
        hexagon("Paint hexagons").performClick()
        compose.waitForIdle()
        fun stroke(color: String, vararg points: Pair<Cell, Offset>) {
            hexagon(color).performScrollTo().performClick()
            compose.waitForIdle()
            touch { down(at(points[0].first, points[0].second)); points.drop(1).forEach { moveTo(at(it.first, it.second)) }; up() }
        }
        val o = Offset.Zero
        stroke("Orange", Cell(1, -5) to o, Cell(4, -5) to o)
        stroke("Orange", Cell(2, -4) to o, Cell(0, 0) to o)
        stroke("Teal", Cell(-3, 2) to o, Cell(0, 2) to o)
        shot("apps-painting")
        press("Done")
        shot("apps-finished")
    }

    /** Puts a widget over an area whose left end is [cell]: a bar, or three rows when [tall]. */
    private fun widget(cell: Cell, kind: WidgetKind, width: Int = kind.width, tall: Boolean = kind.tall, color: Int = SLATE, vararg data: Pair<String, String>) {
        compose.runOnUiThread {
            model().putWidget(Spot.Grid(tab(), cell), FieldItem.Widget(kind, color = color, data = mapOf(*data)), true, null)
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            model().select(footprint(width, tall).map { cell + it }.toSet())
            model().place()
        }
        compose.waitForIdle()
        assertEquals("$kind at $cell", kind, (grid().items[grid().owner(cell)] as? FieldItem.Widget)?.kind)
    }

    @Test fun `an app with a workspace opens over it, and home comes back to it once`() {
        fill()
        hexagon("Music").performTouchInput { longClick() }
        shot("tile-menu")
        press("Give it a workspace")
        assertEquals(Panel.Grid("ws:" + model().tiles.slots[3]!!.iconKey), model().panel)
        addToGrid(Cell(0, 0), "Notes")
        hexagon("Menu").performClick()
        compose.waitForIdle()
        shot("menu-workspaces")
        press("Home")
        tap("Music")
        assertEquals("sample.music", started().component!!.packageName)
        hexagon("Notes").assertExists()
        press("Open")
        assertEquals("sample.music", started().component!!.packageName)
        hexagon("Menu").performClick()
        compose.waitForIdle()
        hexagon("Edit Music workspace").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Name").performTextReplacement("Studio")
        press("Save")
        assertEquals("Studio", model().workspaces.single().name)
        assertEquals(Panel.Grid("ws:" + model().tiles.slots[3]!!.iconKey), model().panel)
        shot("workspace-renamed")

        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        fun pressHome() = compose.runOnUiThread { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(compose.activity, home) }
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        pressHome()
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        assertTrue(model().panel is Panel.Grid)
        pressHome()
        assertEquals(Panel.Home, model().panel)

        hexagon("Menu").performClick()
        compose.waitForIdle()
        hexagon("Delete Studio workspace").performClick()
        press("Delete")
        assertTrue(model().workspaces.isEmpty())
        assertEquals(Field(), model().grid("ws:" + model().tiles.slots[3]!!.iconKey))
    }

    @Test fun `a search bar covers the hexagons you drag over, and searches`() {
        openApps()
        touch { longClick(at(Cell(0, 0))) }
        wait("Widget")
        press("Widget")
        shot("widget-list")
        press("Search bar")
        press("DuckDuckGo")
        shot("widget-form")
        press("Choose its area")
        assertEquals(5, model().placing!!.cells.size)
        // Taking the ends away and adding a bump on top makes a shape of its own.
        touch { click(at(Cell(-2, 0))) }
        touch { down(at(Cell(1, -1))); moveTo(at(Cell(2, -1))); up() }
        shot("widget-area")
        assertEquals(setOf(Cell(-1, 0), Cell(0, 0), Cell(1, 0), Cell(2, 0), Cell(1, -1), Cell(2, -1)), model().placing!!.cells)
        press("Done")
        assertNull(model().placing)
        shot("widget-shaped")
        touch { click(at(Cell(2, -1))) }
        compose.onNodeWithText("Search or web address").performTextInput("hex grid")
        press("Search")
        assertEquals(searchAddress("DuckDuckGo", "hex grid"), started().dataString)
        touch { longClick(at(Cell(1, 0))) }
        press("Change its area")
        touch { click(at(Cell(0, 0))) }
        // Now in two pieces, so it stays put until that is mended.
        press("Done")
        assertNotNull(model().placing)
        press("Cancel")
        assertEquals(6, grid().widgets.single().second.shape.size)
        touch { longClick(at(Cell(1, 0))) }
        press("Remove")
        assertTrue(grid().items.isEmpty())
    }

    @Test fun `widgets do their jobs when tapped`() {
        openApps()
        widget(Cell(-1, -4), WidgetKind.Clock)
        touch { click(at(Cell(0, -4))) }
        assertEquals("android.intent.action.SHOW_ALARMS", started().action)
        widget(Cell(-1, 0), WidgetKind.Contact, data = arrayOf("name" to "Sam", "number" to "+1 555 0100"))
        touch { click(at(Cell(-1, 0))) }
        press("Cancel")
        assertNull(started())
        touch { click(at(Cell(-1, 0))) }
        shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.CALL_PHONE)
        press("Call")
        assertEquals("tel:+15550100", android.net.Uri.decode(started().dataString))
        widget(Cell(-2, 3), WidgetKind.Todo)
        val id = tab()
        touch { click(at(Cell(-2, 3))) }
        compose.onNodeWithText("New task").performTextInput("Buy milk")
        press("Add")
        press("Buy milk")
        shot("todo")
        assertEquals(listOf(Task("Buy milk", true)), readTasks(model().grid(id).widgets.first { it.second.kind == WidgetKind.Todo }.second.data["tasks"]))
        press("Clear finished tasks")
        assertEquals(emptyList<Task>(), readTasks(model().grid(id).widgets.first { it.second.kind == WidgetKind.Todo }.second.data["tasks"]))
    }

    @Test fun `every widget on one grid, for the picture`() {
        openApps()
        widget(Cell(1, -6), WidgetKind.Search, 5, data = arrayOf("engine" to "Google"))
        widget(Cell(-1, -3), WidgetKind.Clock, 5)
        widget(Cell(-2, 0), WidgetKind.Month, 5)
        widget(Cell(-3, 2), WidgetKind.Battery, 3)
        widget(Cell(0, 2), WidgetKind.Storage, 2)
        widget(Cell(-5, 5), WidgetKind.Todo, 4, data = arrayOf("tasks" to "x Buy milk\n- Fix level 3\n- Call Sam"))
        widget(Cell(-1, 5), WidgetKind.Countdown, 3, data = arrayOf("title" to "Launch", "date" to java.time.LocalDate.now().plusDays(34).toString()))
        shot("widgets-1")
        model().view(tab()).zoom = .62f
        compose.waitForIdle()
        shot("widgets-2")
    }

    @Test fun `the rest of the widgets, for the picture`() {
        openApps()
        widget(Cell(1, -5), WidgetKind.Date)
        widget(Cell(-1, -2), WidgetKind.Analog)
        widget(Cell(2, -2), WidgetKind.Note, data = arrayOf("text" to "Boss fight needs a second phase"))
        widget(Cell(-2, 1), WidgetKind.Events, 4)
        widget(Cell(2, 1), WidgetKind.Torch)
        widget(Cell(-3, 3), WidgetKind.Music, 5)
        widget(Cell(-4, 5), WidgetKind.Contact, 3, data = arrayOf("name" to "Sam", "number" to "1"))
        widget(Cell(-1, 5), WidgetKind.Clock, 2, tall = false, data = arrayOf("zone" to "Asia/Tokyo"))
        model().view(tab()).zoom = .75f
        compose.waitForIdle()
        shot("widgets-3")
    }

    private val reposJson = """[{"full_name":"sam/hexmate","description":null,"private":true,"language":"C#","pushed_at":"2026-12-30T10:00:00Z"},
        {"full_name":"sam/site","description":"My site","private":false,"language":null,"pushed_at":"2026-11-02T10:00:00Z"}]"""

    @Test fun `projects connects to GitHub, lists repositories and gives one a logo and chat`() {
        val asked = mutableListOf<String>()
        model().projects.connect = { token ->
            GitHub { path: String ->
                asked += path
                if (token != "good") throw HttpError(401)
                when {
                    path.startsWith("user/repos") -> reposJson
                    "actions" in path -> """{"workflow_runs":[{"name":"Android","head_branch":"main","status":"completed","conclusion":"success","created_at":"2026-12-30T10:00:00Z","html_url":"https://github.com/sam/hexmate/actions/runs/1"}]}"""
                    "releases" in path -> """[{"name":"Version 2","tag_name":"v2","published_at":"2026-12-30T10:00:00Z","html_url":"https://github.com/r","assets":[{"name":"Game.apk","browser_download_url":"https://github.com/g.apk"}]},
                        {"name":"Version 1","tag_name":"v1","published_at":"2026-12-01T10:00:00Z","html_url":"https://github.com/r1","assets":[]}]"""
                    "commits" in path -> """[{"html_url":"https://github.com/c","commit":{"message":"Fix the jump on level 3","author":{"name":"Sam","date":"2026-12-30T10:00:00Z"}}},
                        {"html_url":"https://github.com/c2","commit":{"message":"Add a boss","author":{"name":"Sam","date":"2026-12-29T10:00:00Z"}}}]"""
                    "pulls" in path -> """[{"number":12,"title":"New level","user":{"login":"sam"},"created_at":"2026-12-29T10:00:00Z","html_url":"https://github.com/p"}]"""
                    else -> throw HttpError(403)
                }
            }
        }
        hexagon("Menu").performClick()
        press("Projects")
        shot("projects-sign-in")
        press("Make a token on GitHub")
        assertEquals(GitHub.NEW_TOKEN, started().dataString)
        compose.onNodeWithText("Token").performTextInput("bad")
        press("Connect")
        wait("GitHub didn't accept that token. It may have expired, so make a new one.")
        compose.onNodeWithText("Token").performTextReplacement(" good ")
        press("Connect")
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("hexmate").fetchSemanticsNodes().isNotEmpty() }
        // Nothing readable is ever saved.
        val saved = compose.activity.getSharedPreferences("projects", Context.MODE_PRIVATE).all.toString()
        assertFalse(saved, "good" in saved)
        hexagon("hexmate").performClick()
        compose.waitForIdle()
        fun go(text: String) { compose.onNodeWithText(text).performScrollTo().performClick(); compose.waitForIdle() }
        press("Activity")
        wait("Android passed")
        shot("project-activity")
        press("Fix the jump on level 3")
        assertEquals("https://github.com/c", started().dataString)
        press("Issues")
        compose.onNodeWithText("#12 New level").assertExists()
        shot("project-issues")
        press("Open my tokens")
        assertEquals(GitHub.MY_TOKENS, started().dataString)
        press("Releases")
        shot("project-releases")
        press("Download app")
        assertEquals("https://github.com/g.apk", started().dataString)
        press("Work")
        press("Start a new Claude Code chat")
        assertEquals("claude://code/new?repo=sam/hexmate", started().dataString)
        press("Set logo and chats")
        compose.onNodeWithText("Chat 1 name").performTextInput("Level design")
        compose.onNodeWithText("Chat 1 link").performTextInput("https://claude.ai/chat/abc")
        go("Add another chat")
        compose.onNodeWithText("Chat 2 link").performScrollTo().performTextInput("https://claude.ai/chat/def")
        shot("project-form")
        hexagon("Purple").performScrollTo().performClick()
        go("Save")
        press("Claude chat 2")
        assertEquals("https://claude.ai/chat/def", started().dataString)
        press("Level design")
        assertEquals("https://claude.ai/chat/abc", started().dataString)
        compose.onNodeWithText("New task").performScrollTo().performTextInput("Boss music")
        go("Add")
        compose.onNodeWithText("Ideas, links, anything").performScrollTo().performTextInput("Second phase at half health")
        press("Make favorite")
        fun kept() = model().projects.projects["sam/hexmate"]!!
        assertEquals(listOf("Boss music"), readTasks(kept().tasks).map { it.text })
        assertEquals("Second phase at half health", kept().notes)
        assertTrue(kept().favorite)
        // On a hexagon it follows changes to its logo, opens the project, and Back returns home.
        model().put(Spot.Home(0), model().projects.repos[0].tile(kept()))
        val picture = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        model().setProject(model().projects.repos[0], kept(), Picked(picture))
        compose.waitUntil(5_000) { kept().logo != null && (model().tiles.slots[0] as Tile.Link).icon == kept().logo }
        assertNotNull(model().icons["file:" + kept().logo])
        compose.waitForIdle()
        tap("hexmate")
        wait("Level design")
        shot("project")
        hexagon("Back").performClick()
        compose.waitForIdle()
        assertEquals(Panel.Home, model().panel)
        hold("Empty hexagon 2")
        wait("Project")
        press("Project")
        press("site")
        assertEquals("sam/site", (model().tiles.slots[1] as Tile.Link).project)
        compose.runOnUiThread { model().show(Panel.Projects) }
        compose.waitForIdle()
        shot("projects")
        hexagon("site").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)
        compose.waitForIdle()
        press("Add to favorites")
        assertTrue(model().projects.projects["sam/site"]!!.favorite)
        press("Sign out")
        assertTrue(model().projects.repos.isEmpty())
    }

    @Test fun `a contact opens a chat in its app`() {
        fill()
        hold("Empty hexagon 6")
        wait("Contact")
        press("Contact")
        shot("contact-form")
        press("WhatsApp")
        compose.onNodeWithText("Name").performTextInput("Sam")
        compose.onNodeWithText("Phone number").performTextInput("sam")
        compose.onNodeWithText("Add").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Phone number").performScrollTo().performTextReplacement("+357 99 123456")
        compose.onNodeWithText("Add").performScrollTo().performClick()
        compose.waitForIdle()
        tap("Sam on WhatsApp")
        started().let { assertEquals("https://wa.me/35799123456", it.dataString); assertEquals("com.whatsapp", it.`package`) }
        openApps()
        for ((i, app) in ChatApp.entries.withIndex()) model().put(Spot.Grid(tab(), Cell(i % 4 - 1 - i / 4, i / 4 * 2 - 3)), Tile.Link(listOf("Sam", "Maria", "Alex", "Zoe")[i % 4], "https://a.com", app.color, null, app.name, "x"))
        compose.waitForIdle()
        shot("contacts")
        hexagon("Sam on WhatsApp").assertDoesNotExist()
        hexagon("Call Sam").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)
        compose.waitForIdle()
        press("Edit contact")
        compose.onNodeWithText("Name").performScrollTo().performTextReplacement("Samuel")
        compose.onNodeWithText("Phone number").performScrollTo().performTextReplacement("112")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitForIdle()
        shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.CALL_PHONE)
        tap("Call Samuel")
        compose.onNodeWithText("Call Samuel?").assertExists()
        assertNull(started())
        shot("call-confirm")
        press("Call")
        started().let { assertEquals(android.content.Intent.ACTION_CALL, it.action); assertEquals("tel:112", it.dataString) }
    }

    @Test fun `a number picked from contacts keeps its country code`() {
        val phone = compose.activity.getSystemService(android.telephony.TelephonyManager::class.java)
        shadowOf(phone).setSimCountryIso("cy")
        assertEquals("+35799123456", compose.activity.withCountryCode("99 123456"))
        assertEquals("+35799123456", international("99 123456", compose.activity::withCountryCode))
    }

    @Test fun `settings has a home screen switch that asks Android`() {
        hexagon("Menu").performClick()
        press("Settings")
        shot("settings")
        val on = model() to compose.onNodeWithText("Use as my home screen")
        val wasHome = runCatching { on.second.assertIsOn() }.isSuccess
        on.second.performClick()
        compose.waitForIdle()
        val action = started().action
        assertTrue("$action, was home: $wasHome", action == android.provider.Settings.ACTION_HOME_SETTINGS || action == "android.app.role.action.REQUEST_ROLE")
    }

    private fun manyApps(count: Int): List<AppEntry> {
        val names = listOf("Bank", "Books", "Browser", "Calculator", "Camera", "Chat", "Chess", "Clock", "Drive", "Email", "Files", "Gallery", "Maps", "Music", "News", "Notes", "Phone", "Podcasts", "Racing", "Shop", "Solitaire", "Taxi", "Translate", "Video", "Wallet", "Weather")
        return List(count) { i ->
            val name = names[i * names.size / count]
            val color = if (i % 4 == 0) Color.rgb(200 + i % 50, 200 + i % 50, 205 + i % 50) else if (i % 9 == 0) Color.rgb(20, 20, 24) else Color.HSVToColor(floatArrayOf(i * 47f % 360, .7f, .85f))
            AppEntry("many.$i/.Main", "$name ${i + 1}", hexIcon(AdaptiveIconDrawable(ColorDrawable(color), LetterLayer(name.take(1))), 200), Genre.entries[i * 7 % 13])
        }
    }

    @Test fun `every app fits on one screen in each order`() {
        // Real phones hold far more apps than the ten made up above.
        val apps = manyApps(120)
        var sort by androidx.compose.runtime.mutableStateOf(AppSort.Name)
        compose.runOnUiThread { compose.activity.setContentForTest { AllApps(apps, sort, false, { it.genre }, { sort = it }, {}, {}, {}, {}) } }
        for (order in AppSort.entries) {
            press(order.title)
            val space = compose.onNodeWithTag("honeycomb").fetchSemanticsNode().boundsInRoot
            val boxes = apps.map { hexagon(it.label).fetchSemanticsNode().boundsInRoot }
            for (box in boxes) assertTrue("$order $box in $space", box.left >= space.left && box.right <= space.right && box.top >= space.top && box.bottom <= space.bottom)
            assertEquals("$order", 120, boxes.map { it.center }.distinct().size)
            shot("all-apps-${order.name.lowercase()}")
        }
    }

    @Test fun `sliding shows names, letting go opens, and a long press changes the genre`() {
        hexagon("Menu").performClick()
        press("All apps")
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Weather").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val from = hexagon("Browser").fetchSemanticsNode().boundsInRoot.center
        val to = hexagon("Notes").fetchSemanticsNode().boundsInRoot.center
        touch { down(from); moveTo((from + to) / 2f); moveTo(to) }
        shot("all-apps-sliding")
        assertNull(started())
        touch { advanceEventTime(300); up() }
        assertEquals("sample.notes", started().component!!.packageName)
        model().show(Panel.AllApps)
        press("Genre")
        hexagon("Notes").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Change genre", substring = true).performClick()
        press("Games")
        assertEquals(Genre.Games, model().genreOf(model().apps!!.first { it.label == "Notes" }))
        assertEquals(AppSort.Genre, model().sort)
    }

    @Test fun `every sky and season, for the picture`() {
        openApps()
        for ((i, code) in listOf(0, 2, 61, 71, 95, 45).withIndex()) {
            val icon = paintScene(Scene(WidgetKind.Weather, footprint(3, true), SLATE, hour = listOf(12f, 16.5f, 12f, 12f, 21f, 7f)[i], weather = code), 120f)
            java.io.File("build/outputs/roborazzi/scene-weather-$i.png").outputStream().use { icon.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        for ((i, hour) in listOf(3f, 6.6f, 12f, 18f, 19.5f, 22f).withIndex()) {
            val icon = paintScene(Scene(WidgetKind.Clock, footprint(3, true), SLATE, hour = hour), 120f)
            java.io.File("build/outputs/roborazzi/scene-clock-$i.png").outputStream().use { icon.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        for ((i, month) in listOf(1, 4, 7, 10).withIndex()) {
            val icon = paintScene(Scene(WidgetKind.Month, footprint(4, true), SLATE, month = month), 120f)
            java.io.File("build/outputs/roborazzi/scene-month-$i.png").outputStream().use { icon.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun `workspaces need no app and can be renamed`() {
        hexagon("Menu").performClick()
        press("New workspace")
        compose.onNodeWithText("Name").performTextInput("Games")
        press("Create")
        assertEquals(listOf("Games"), model().workspaces.map { it.name })
        addToGrid(Cell(0, 0), "Notes")
        compose.onAllNodesWithText("Games")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Name").performTextReplacement("Play")
        press("Save")
        assertEquals("Play", model().workspaces.single().name)
        assertEquals(Tile.App(model().apps!!.first { it.label == "Notes" }.key), grid().tile(Cell(0, 0)))
    }

    @Test fun `the app asks for nothing Play Protect blocks`() {
        val info = compose.activity.packageManager.getPackageInfo(
            compose.activity.packageName, android.content.pm.PackageManager.GET_PERMISSIONS or android.content.pm.PackageManager.GET_SERVICES,
        )
        val asked = info.requestedPermissions.orEmpty().toList() + info.services.orEmpty().mapNotNull { it.permission }
        for (blocked in listOf("SMS", "NOTIFICATION_LISTENER", "ACCESSIBILITY", "CONTACTS", "PHONE_STATE")) assertTrue(asked.none { blocked in it })
    }

    private fun background(vararg colors: Int) {
        val picture = android.graphics.Bitmap.createBitmap(700, 1400, android.graphics.Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 700f, 1400f, colors, null, android.graphics.Shader.TileMode.CLAMP) }
        Canvas(picture).drawRect(0f, 0f, 700f, 1400f, paint)
        compose.runOnUiThread { model().useWallpaper(picture) }
        compose.waitUntil(5_000) { model().wallpaper != null && model().tone != null }
        compose.waitForIdle()
    }

    @Test fun `a dark picture gives light controls in its colors`() {
        fill()
        background(Color.rgb(20, 60, 140), Color.rgb(240, 120, 90))
        assertFalse(model().tone!!.isLight(model().look.dim))
        shot("home-dark")
        openApps()
        shot("grid-dark")
        tap("Menu")
        shot("menu-dark")
        val kept = model().look.picture!!
        assertEquals(model().look, Look.fromPrefs(compose.activity.getSharedPreferences("home", Context.MODE_PRIVATE)))
        assertTrue(java.io.File(compose.activity.filesDir, "icons/$kept").exists())
    }

    @Test fun `a bright picture gives dark controls in its colors`() {
        fill()
        background(Color.rgb(250, 252, 255), Color.rgb(150, 225, 235), Color.rgb(255, 235, 215))
        compose.runOnUiThread { model().change(model().look.copy(dim = 0f)) }
        compose.waitForIdle()
        assertTrue(model().tone!!.isLight(0f))
        shot("home-bright")
        openApps()
        shot("grid-bright")
        tap("Menu")
        shot("menu-bright")
        compose.onNodeWithText("All apps").performClick()
        compose.waitForIdle()
        shot("all-bright")
        compose.runOnUiThread { model().show(Panel.Settings) }
        compose.waitForIdle()
        shot("settings-bright")
        // Darkening it far enough turns the controls light again.
        assertFalse(model().tone!!.isLight(.6f))
    }

    @Test fun `a picture with light and dark stripes stays readable`() {
        fill()
        background(Color.WHITE, Color.BLACK, Color.WHITE, Color.BLACK, Color.WHITE)
        shot("home-stripes")
        openApps()
        shot("grid-stripes")
    }

    @Test fun `the phone's wallpaper colors are used`() {
        compose.runOnUiThread { model().change(model().look.copy(backdrop = Backdrop.Phone)) }
        compose.waitForIdle()
        compose.runOnUiThread { model().phoneTone = Tone.of(android.app.WallpaperColors(android.graphics.Color.valueOf(Color.rgb(20, 90, 60)), null, null)) }
        compose.waitForIdle()
        assertEquals(154f, model().tone!!.hue, 4f)
        assertFalse(model().tone!!.isLight(0f))
        openApps()
        shot("grid-phone")
        // Over plain black the colors stay, unless that is turned off.
        compose.runOnUiThread { model().change(model().look.copy(backdrop = Backdrop.Black)) }
        compose.waitForIdle()
        shot("grid-black-tinted")
        compose.runOnUiThread { model().show(Panel.Settings) }
        compose.waitForIdle()
        shot("settings-black-tinted")
        press("Color the menus like the phone's wallpaper")
        assertNull(model().tone)
    }

    private val finger = Offset(60f, 0f)

    @Test fun `swiping sideways turns to all apps and back`() {
        fill()
        // From the clear space above the hexagons, either way, slowly or not.
        for (way in listOf(1f, -1f)) {
            touch { down(Offset(width / 2f - way * 300, height * .2f)); repeat(10) { moveBy(finger * way, 40) }; up() }
            assertEquals(Panel.AllApps, model().panel)
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Weather").fetchSemanticsNodes().isNotEmpty() }
            val from = hexagon("Browser").fetchSemanticsNode().boundsInRoot.center
            touch { down(from); repeat(8) { moveBy(finger) }; up() }
            assertEquals(Panel.Home, model().panel)
        }
        // A flick that crosses apps turns the page too, but only a sideways one.
        val from = hexagon("Maps").fetchSemanticsNode().boundsInRoot.center
        touch { down(from); repeat(8) { moveBy(finger) }; up() }
        assertEquals(Panel.AllApps, model().panel)
        compose.runOnUiThread { model().leave() }
        compose.waitForIdle()
        touch { down(Offset(width / 2f, height * .1f)); repeat(5) { moveBy(Offset(10f, 60f)) }; up() }
        assertEquals(Panel.Home, model().panel)
        assertNull(started())
    }

    @Test fun `turning the page is animated`() {
        fill()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { model().swipe(Panel.AllApps, 1) }
        compose.mainClock.advanceTimeByFrame()
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(7) { compose.mainClock.advanceTimeByFrame() }
        shot("turning")
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnUiThread { model().show(Panel.Home) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        hexagon("Menu").performClick()
        compose.mainClock.advanceTimeBy(120)
        shot("menu-opening")
        compose.mainClock.autoAdvance = true
    }

    @Test fun `every side of a hexagon shows as the finger moves`() {
        fill()
        for ((name, off) in listOf("down" to Offset(0f, 1f), "left" to Offset(-1f, 0f), "right" to Offset(1f, 0f), "up" to Offset(0f, -1f))) {
            touch { down(center + Offset(0f, 0f)); moveTo(center + off * 480f) }
            shot("lean-$name")
            touch { moveTo(center); advanceEventTime(300); up() }
        }
        compose.runOnUiThread { model().change(model().look.copy(shine = false)) }
        compose.waitForIdle()
        touch { down(center); moveTo(center + Offset(0f, 480f)) }
        shot("lean-down-no-shine")
        touch { cancel() }
    }

    @Test fun `an icon's color and zoom can be changed everywhere at once`() {
        fill()
        val key = model().tiles.slots[0]!!.iconKey!!
        fun corner() = model().icons[key]!!.bitmap.let { it.getPixel(it.width / 2, 4) }
        val before = corner()
        hold("Phone")
        press("Icon and background")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Save").fetchSemanticsNodes().isNotEmpty() }
        shot("icon")
        hexagon("Any color").performClick()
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
        hexagon(colors[1].first).performClick()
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

    /** An icon drawn by a phone maker: a finished picture on a plain background. */
    private fun adaptive(back: Int, draw: (Canvas, Paint) -> Unit) = AdaptiveIconDrawable(ColorDrawable(back), object : Drawable() {
        // From 0 to 108, of which a phone shows the middle 72.
        override fun draw(canvas: Canvas) { canvas.save(); canvas.scale(bounds.width() / 108f, bounds.height() / 108f); draw(canvas, Paint(Paint.ANTI_ALIAS_FLAG)); canvas.restore() }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    })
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
    private fun near(message: String, wanted: Int, seen: Int, by: Float = 6f) { for (part in listOf(Color::red, Color::green, Color::blue)) assertEquals(message, part(wanted).toFloat(), part(seen).toFloat(), by) }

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

    private fun flip(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun `WorkspaceHub's own icons can be used for all basic apps or one`() {
        fill()
        val (phone, music) = model().tiles.slots[0]!!.iconKey!! to model().tiles.slots[3]!!.iconKey!!
        val before = model().icons[phone]!!
        val brand = model().icons[music]!!.bitmap
        compose.runOnUiThread { model().show(Panel.Settings) }
        compose.waitForIdle()
        flip("WorkspaceHub's own icons")
        compose.onNodeWithText("Your theme").performScrollTo()
        flip("A color each")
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
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Gradient").fetchSemanticsNodes().isNotEmpty() }
        flip("Gradient")
        flip("Diagonal ↘")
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

    /** A round logo with three clear lines through it, as Spotify's is. */
    private fun lined() = adaptive(Color.BLACK) { canvas, paint ->
        canvas.saveLayer(0f, 0f, 108f, 108f, null)
        canvas.drawCircle(54f, 54f, 32f, paint.apply { color = Color.rgb(30, 215, 96) })
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR); strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }
        for (y in listOf(43f, 54f, 65f)) canvas.drawLine(38f, y, 70f, y, clear)
        canvas.restore()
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
        flip("Black menu, colored buttons")
        assertEquals(Fill(From.Own, Blend(Color.BLACK)), model().look.fill(Area.Menu))
        shot("theme-page")
        flip("App icons")
        flip("Follow theme")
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
        hexagon("Any color").performScrollTo().performClick()
        compose.waitForIdle()
        hexagon("Color code").performScrollTo().performTextReplacement("#3366cc")
        compose.waitForIdle()
        assertEquals(Color.rgb(0x33, 0x66, 0xCC), model().look.theme!!.first)
        flip("Gradient")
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
        press("Choose an icon")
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
        press("Choose an icon")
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
        compose.runOnUiThread { model().show(Panel.Settings) }
        compose.waitForIdle()
        flip("Crash log")
        press("The launcher crashed: Example")
        compose.onNodeWithText("at somewhere", substring = true).assertExists()
        shot("crash-log")
        press("Clear")
        compose.onNodeWithText("Nothing has gone wrong", substring = true).assertExists()
        compose.runOnUiThread { model().leave() }
        assertEquals(Panel.Settings, model().panel)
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

private fun MainActivity.setContentForTest(content: @androidx.compose.runtime.Composable () -> Unit) =
    setContent { LauncherTheme { androidx.compose.material3.Surface(color = androidx.compose.ui.graphics.Color.Black, content = content) } }
