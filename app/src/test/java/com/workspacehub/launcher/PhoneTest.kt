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
class LetterLayer(val letter: String) : Drawable() {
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
 * screen to app/build/outputs/roborazzi. The tests are in several classes so that they can run at the same time.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Without the watchdog, which would take the simulated phone for a frozen one.
@Config(application = Application::class, sdk = [35], shadows = [StartingLauncherApps::class], qualifiers = "w411dp-h891dp-xxhdpi")
abstract class PhoneTest {
    val sample = listOf(
        "Browser" to 0xFF2F7BE5, "Calendar" to 0xFFE5574B, "Camera" to 0xFF4A4F57, "Mail" to 0xFFD9483B, "Maps" to 0xFF2FA866,
        "Messages" to 0xFF3E8EF0, "Music" to 0xFF8B4FE0, "Notes" to 0xFFE8A92E, "Phone" to 0xFF27A35A, "Weather" to 0xFF35A9C9,
    )
    val compose = createAndroidComposeRule<MainActivity>()
    /** Whether the first steps should show. */
    open val fresh = false

    // The apps must exist before the activity starts and reads them.
    val installApps = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            // Left alone, this keeps the first test's application, and with it that test's saved tiles.
            ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
            app.getSharedPreferences("home", Context.MODE_PRIVATE).edit().run { if (fresh) this else putBoolean("welcomed", true) }.commit()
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
    fun launcherActivity(context: Context, info: ActivityInfo): LauncherActivityInfo {
        val states = Class.forName("android.content.pm.IncrementalStatesInfo")
        val inner = Class.forName("android.content.pm.LauncherActivityInfoInternal")
        val details = inner.getConstructor(ActivityInfo::class.java, states, UserHandle::class.java)
            .newInstance(info, null, Process.myUserHandle())
        return LauncherActivityInfo::class.java.getDeclaredConstructor(Context::class.java, inner)
            .apply { isAccessible = true }.newInstance(context, details)
    }

    @get:Rule val rules: RuleChain = RuleChain.outerRule(installApps).around(compose)

    fun shot(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    fun wait(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    fun hexagon(name: String) = compose.onNodeWithContentDescription(name)
    fun started() = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
    fun tap(name: String) {
        hexagon(name).performTouchInput { click() }
        compose.waitForIdle()
    }
    fun hold(name: String) {
        hexagon(name).performTouchInput { longClick() }
        compose.waitForIdle()
    }
    fun press(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }
    fun pickApp(name: String) {
        compose.waitUntil(10_000) { model().apps != null && compose.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(name))
        press(name)
    }
    fun fill() = listOf("Phone", "Camera", "Messages", "Music", "Maps").forEachIndexed { i, name ->
        hold("Empty hexagon ${i + 1}")
        pickApp(name)
    }
    fun model() = ViewModelProvider(compose.activity)[LauncherViewModel::class.java]
    fun tab() = (model().panel as Panel.Grid).id
    fun grid() = model().grid(tab())
    fun openApps() {
        compose.runOnUiThread { model().nameWorkspace(null, "Grid") }
        compose.waitForIdle()
    }
    /** Where a grid hexagon's center is on screen, given in its radius from the middle one. */
    fun at(cell: Cell, off: Offset = Offset.Zero): Offset {
        val bounds = compose.onNodeWithTag("grid").fetchSemanticsNode().boundsInRoot
        val unit = 40 * compose.density.density * model().view(tab()).zoom
        return bounds.center + (cell.center + off) * unit + model().view(tab()).pan
    }
    fun touch(block: TouchInjectionScope.() -> Unit) {
        compose.onRoot().performTouchInput(block)
        compose.waitForIdle()
    }
    fun addToGrid(cell: Cell, name: String) {
        touch { longClick(at(cell)) }
        pickApp(name)
    }

    fun near(message: String, wanted: Int, seen: Int, by: Float = 6f) { for (part in listOf(Color::red, Color::green, Color::blue)) assertEquals(message, part(wanted).toFloat(), part(seen).toFloat(), by) }

    fun manyApps(count: Int): List<AppEntry> {
        val names = listOf("Bank", "Books", "Browser", "Calculator", "Camera", "Chat", "Chess", "Clock", "Drive", "Email", "Files", "Gallery", "Maps", "Music", "News", "Notes", "Phone", "Podcasts", "Racing", "Shop", "Solitaire", "Taxi", "Translate", "Video", "Wallet", "Weather")
        return List(count) { i ->
            val name = names[i * names.size / count]
            val color = if (i % 4 == 0) Color.rgb(200 + i % 50, 200 + i % 50, 205 + i % 50) else if (i % 9 == 0) Color.rgb(20, 20, 24) else Color.HSVToColor(floatArrayOf(i * 47f % 360, .7f, .85f))
            AppEntry("many.$i/.Main", "$name ${i + 1}", hexIcon(AdaptiveIconDrawable(ColorDrawable(color), LetterLayer(name.take(1))), 200), Genre.entries[i * 7 % 13])
        }
    }

    /** Opens the list named [label] and picks from it. */
    fun choose(label: String, option: String) {
        val list = compose.onNode(hasText(label) and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.DropdownList))
        runCatching { list.performScrollTo() }
        list.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText(option).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        compose.waitForIdle()
    }

    /** Opens or closes the color choice called [title]. */
    fun unfold(title: String) {
        compose.onNode(hasText(title) and androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    fun flip(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** A round logo with three clear lines through it, as Spotify's is. */
    fun lined() = adaptive(Color.BLACK) { canvas, paint ->
        canvas.saveLayer(0f, 0f, 108f, 108f, null)
        canvas.drawCircle(54f, 54f, 32f, paint.apply { color = Color.rgb(30, 215, 96) })
        val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR); strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }
        for (y in listOf(43f, 54f, 65f)) canvas.drawLine(38f, y, 70f, y, clear)
        canvas.restore()
    }

    fun background(vararg colors: Int) {
        val picture = android.graphics.Bitmap.createBitmap(700, 1400, android.graphics.Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 700f, 1400f, colors, null, android.graphics.Shader.TileMode.CLAMP) }
        Canvas(picture).drawRect(0f, 0f, 700f, 1400f, paint)
        compose.runOnUiThread { model().useWallpaper(picture) }
        compose.waitUntil(5_000) { model().wallpaper != null && model().tone != null }
        compose.waitForIdle()
    }

    /** Puts a widget over an area whose left end is [cell]: a bar, or three rows when [tall]. */
    fun widget(cell: Cell, kind: WidgetKind, width: Int = kind.width, tall: Boolean = kind.tall, color: Int = SLATE, vararg data: Pair<String, String>) {
        compose.runOnUiThread {
            model().putWidget(Spot.Grid(tab(), cell), FieldItem.Widget(kind, color = color.takeIf { it != SLATE }?.let { Blend(it) }, data = mapOf(*data)), true, null)
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            model().select(footprint(width, tall).map { cell + it }.toSet())
            model().place()
        }
        compose.waitForIdle()
        assertEquals("$kind at $cell", kind, (grid().items[grid().owner(cell)] as? FieldItem.Widget)?.kind)
    }

    /** An icon drawn by a phone maker: a finished picture on a plain background. */
    fun adaptive(back: Int, draw: (Canvas, Paint) -> Unit) = AdaptiveIconDrawable(ColorDrawable(back), object : Drawable() {
        // From 0 to 108, of which a phone shows the middle 72.
        override fun draw(canvas: Canvas) { canvas.save(); canvas.scale(bounds.width() / 108f, bounds.height() / 108f); draw(canvas, Paint(Paint.ANTI_ALIAS_FLAG)); canvas.restore() }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    })
}

fun MainActivity.setContentForTest(content: @androidx.compose.runtime.Composable () -> Unit) =
    setContent { LauncherTheme { androidx.compose.material3.Surface(color = androidx.compose.ui.graphics.Color.Black, content = content) } }
