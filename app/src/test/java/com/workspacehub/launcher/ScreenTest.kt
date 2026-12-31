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
@Config(sdk = [35], shadows = [StartingLauncherApps::class], qualifiers = "w411dp-h891dp-xxhdpi")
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
    private fun press(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }
    private fun pickApp(name: String) {
        wait(name)
        press(name)
    }
    private fun fill() = listOf("Phone", "Camera", "Messages", "Music", "Maps").forEachIndexed { i, name ->
        hexagon("Add").performClick()
        tap("Empty hexagon ${i + 1}")
        pickApp(name)
    }
    private fun model() = ViewModelProvider(compose.activity)[LauncherViewModel::class.java]
    private fun tab() = (model().panel as Panel.Grid).id
    private fun grid() = model().grid(tab())
    private fun openApps() {
        hexagon("Menu").performClick()
        press("Apps")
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
        hexagon("Add").performClick()
        compose.waitForIdle()
        touch { click(at(cell)) }
        pickApp(name)
    }

    @Test fun `empty home`() {
        hexagon("Empty hexagon 6").assertExists()
        shot("home-empty")
    }

    @Test fun `plus asks for a hexagon first, on a brighter grid`() {
        fill()
        hexagon("Add").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Tap a hexagon to fill").assertExists()
        shot("home-choosing")
        tap("Empty hexagon 6")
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
        // Choosing a full hexagon replaces what is there.
        hexagon("Add").performClick()
        tap("Phone")
        pickApp("Notes")
        hexagon("Notes").assertExists()
        hexagon("Phone").assertDoesNotExist()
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
        hexagon("Add").performClick()
        compose.waitForIdle()
        shot("apps-choosing")
        touch { click(at(Cell(1, -2))) }
        pickApp("Music")
        assertEquals(setOf(Cell(1, -2)), grid().items.keys)
        assertEquals(Panel.Grid(APPS_GRID), model().panel)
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

    @Test fun `the brush breaks hexagons and paints triangles, and a second finger takes the dab back`() {
        openApps()
        hexagon("Paint triangles").performClick()
        compose.waitForIdle()
        val right = Offset(.5f, 0f)
        touch { click(at(Cell(0, 0), right)) }
        val white = Paints[0].second
        assertEquals(FieldItem.Broken(listOf(0, white, 0, 0, 0, 0)), grid().items[Cell(0, 0)])
        // One stroke across three hexagons, faster than one event per triangle.
        hexagon("Red").performClick()
        touch { down(at(Cell(-1, -3))); moveTo(at(Cell(1, -3))); up() }
        assertEquals(setOf(Cell(0, 0), Cell(-1, -3), Cell(0, -3), Cell(1, -3)), grid().items.keys)
        press("Undo")
        assertEquals(setOf(Cell(0, 0)), grid().items.keys)
        touch { pinch(center, center - Offset(200f, 0f), center + Offset(30f, 0f), center + Offset(300f, 0f)) }
        assertEquals(setOf(Cell(0, 0)), grid().items.keys)
        press("Erase")
        touch { click(at(Cell(0, 0), right)) }
        assertEquals(FieldItem.Broken(), grid().items[Cell(0, 0)])
        press("Break")
        touch { click(at(Cell(0, 0))) }
        assertTrue(grid().items.isEmpty())
        touch { click(at(Cell(0, 0))) }
        assertEquals(FieldItem.Broken(), grid().items[Cell(0, 0)])
        press("Done")
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test fun `a website keeps its picture and can be edited`() {
        openApps()
        val picture = android.graphics.Bitmap.createBitmap(200, 100, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        model().putLink(Spot.Grid(APPS_GRID, Cell(0, 0)), Tile.Link("Wiki", "https://wikipedia.org", WebsiteBlue), picture)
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
        model().put(Spot.Grid(APPS_GRID, Cell(0, 4)), Tile.Link("Wiki", "https://wikipedia.org", Paints[6].second))
        hexagon("Paint triangles").performClick()
        compose.waitForIdle()
        fun stroke(color: String, vararg points: Pair<Cell, Offset>) {
            hexagon(color).performScrollTo().performClick()
            compose.waitForIdle()
            touch { down(at(points[0].first, points[0].second)); points.drop(1).forEach { moveTo(at(it.first, it.second)) }; up() }
        }
        val o = Offset.Zero
        // A "T" and an "I", then an underline for the lower section.
        stroke("Orange", Cell(0, -5) to Offset(-.4f, -.2f), Cell(2, -5) to Offset(.4f, -.2f))
        stroke("Orange", Cell(1, -5) to o, Cell(0, -3) to Offset(0f, .3f))
        stroke("Teal", Cell(-2, 2) to Offset(-.5f, 0f), Cell(1, 2) to Offset(.5f, 0f))
        shot("apps-painting")
        press("Done")
        shot("apps-finished")
    }

    private fun widget(cell: Cell, kind: WidgetKind, width: Int = kind.width, tall: Boolean = kind.startsTall && kind.rows != Rows.Bar, color: Int = SLATE, vararg data: Pair<String, String>) {
        model().putWidget(Spot.Grid(tab(), Cell(cell.q + width / 2, cell.r)), FieldItem.Widget(kind, width, tall, color, mapOf(*data)), true, null)
        compose.waitForIdle()
        assertTrue("$kind at $cell", (grid().items[cell] as? FieldItem.Widget)?.kind == kind)
    }

    @Test fun `an app with a workspace opens over it, and home comes back to it once`() {
        fill()
        hexagon("Music").performTouchInput { longClick() }
        shot("tile-menu")
        press("Give it a workspace")
        assertEquals(Panel.Grid("ws:" + model().tiles.slots[3]!!.iconKey), model().panel)
        addToGrid(Cell(0, 0), "Notes")
        assertTrue(model().grid(APPS_GRID).items.isEmpty())
        hexagon("Menu").performClick()
        compose.waitForIdle()
        shot("menu-workspaces")
        press("Home")
        tap("Music")
        assertEquals("sample.music", started().component!!.packageName)
        hexagon("Notes").assertExists()
        press("Open Music")
        assertEquals("sample.music", started().component!!.packageName)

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
        hexagon("Delete Music workspace").performClick()
        press("Delete")
        assertTrue(model().workspaces.isEmpty())
        assertEquals(Field(), model().grid("ws:" + model().tiles.slots[3]!!.iconKey))
    }

    @Test fun `a search bar is added at the width you pick and searches`() {
        openApps()
        hexagon("Add").performClick()
        compose.waitForIdle()
        touch { click(at(Cell(-2, 0))) }
        wait("Widget")
        press("Widget")
        shot("widget-list")
        press("Search bar")
        hexagon("7 wide").performClick()
        press("DuckDuckGo")
        shot("widget-form")
        press("Add")
        val bar = grid().items[Cell(-5, 0)] as FieldItem.Widget
        assertEquals(7, bar.width)
        // Its far end is part of it too.
        touch { click(at(Cell(1, 0))) }
        compose.onNodeWithText("Search or web address").performTextInput("hex grid")
        press("Search")
        assertEquals(searchAddress("DuckDuckGo", "hex grid"), started().dataString)
        assertEquals(Panel.Grid(APPS_GRID), model().panel)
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
        assertEquals("tel:+1 555 0100", android.net.Uri.decode(started().dataString))
        widget(Cell(-2, 3), WidgetKind.Todo)
        touch { click(at(Cell(-2, 3))) }
        compose.onNodeWithText("New task").performTextInput("Buy milk")
        press("Add")
        press("Buy milk")
        shot("todo")
        assertEquals(listOf(Task("Buy milk", true)), readTasks((grid0().items[Cell(-2, 3)] as FieldItem.Widget).data["tasks"]))
        press("Clear finished tasks")
        assertEquals(emptyList<Task>(), readTasks((grid0().items[Cell(-2, 3)] as FieldItem.Widget).data["tasks"]))
    }
    private fun grid0() = model().grid(APPS_GRID)

    @Test fun `every widget on one grid, for the picture`() {
        openApps()
        widget(Cell(1, -7), WidgetKind.Search, 6, data = arrayOf("engine" to "Google"))
        widget(Cell(0, -5), WidgetKind.Clock)
        widget(Cell(-1, -2), WidgetKind.Month)
        widget(Cell(-4, 2), WidgetKind.Todo, data = arrayOf("tasks" to "x Buy milk\n- Fix level 3\n- Call Sam"))
        widget(Cell(0, 2), WidgetKind.Note, color = Paints[3].second, data = arrayOf("text" to "Boss fight needs a second phase"))
        widget(Cell(-5, 4), WidgetKind.Battery)
        widget(Cell(-2, 4), WidgetKind.Torch)
        widget(Cell(-6, 6), WidgetKind.Music)
        widget(Cell(-2, 6), WidgetKind.Countdown, data = arrayOf("title" to "Launch", "date" to "2099-01-01"))
        shot("widgets-1")
        model().view(APPS_GRID).zoom = .62f
        compose.waitForIdle()
        shot("widgets-2")
    }

    @Test fun `the rest of the widgets, for the picture`() {
        openApps()
        widget(Cell(1, -6), WidgetKind.Date)
        widget(Cell(-1, -4), WidgetKind.Analog)
        widget(Cell(-2, -1), WidgetKind.Events)
        widget(Cell(-3, 2), WidgetKind.Contact, data = arrayOf("name" to "Sam", "number" to "1"))
        widget(Cell(-4, 4), WidgetKind.Storage)
        widget(Cell(-1, 4), WidgetKind.Clock, tall = false, data = arrayOf("zone" to "Asia/Tokyo"))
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
                    "actions" in path -> """{"workflow_runs":[{"name":"Android","status":"completed","conclusion":"success","html_url":"https://github.com/sam/hexmate/actions/runs/1"}]}"""
                    else -> """{"tag_name":"v2","assets":[{"name":"Game.apk","browser_download_url":"https://github.com/g.apk"}]}"""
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
        wait("hexmate")
        // Nothing readable is ever saved.
        val saved = compose.activity.getSharedPreferences("projects", Context.MODE_PRIVATE).all.toString()
        assertFalse(saved, "good" in saved)
        press("hexmate")
        wait("Android passed")
        press("Download the app, v2")
        assertEquals("https://github.com/g.apk", started().dataString)
        press("Start a new Claude Code chat")
        assertEquals("claude://code/new?repo=sam/hexmate", started().dataString)
        press("Set logo and chat")
        compose.onNodeWithText("Claude chat link").performTextInput("https://claude.ai/chat/abc")
        shot("project-form")
        hexagon("Purple").performClick()
        press("Save")
        press("Open its Claude chat")
        assertEquals("https://claude.ai/chat/abc", started().dataString)
        val picture = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        model().setProject(model().projects.repos[0], model().projects.projects["sam/hexmate"]!!, picture)
        compose.waitUntil(5_000) { model().projects.projects["sam/hexmate"]!!.logo != null }
        assertNotNull(model().icons["file:" + model().projects.projects["sam/hexmate"]!!.logo])
        compose.waitForIdle()
        shot("project")
        hexagon("Back").performClick()
        compose.waitForIdle()
        shot("projects")
        press("Sign out")
        assertTrue(model().projects.repos.isEmpty())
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
        compose.runOnUiThread { compose.activity.setContentForTest { AllApps(apps, sort, { it.genre }, { sort = it }, {}, {}, {}) } }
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
        touch { up() }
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
}

private fun MainActivity.setContentForTest(content: @androidx.compose.runtime.Composable () -> Unit) =
    setContent { LauncherTheme { androidx.compose.material3.Surface(color = androidx.compose.ui.graphics.Color.Black, content = content) } }
