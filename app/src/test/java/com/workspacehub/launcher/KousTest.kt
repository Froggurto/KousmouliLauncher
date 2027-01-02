package com.workspacehub.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Base64
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import androidx.compose.ui.graphics.Color as Shade

/** The Kousmouli theme, the launcher's own logo, and projects that find their icons. */
class KousTest : PhoneTest() {
    private fun png(side: Int, draw: (Canvas, Paint) -> Unit): ByteArray = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).let { picture ->
        draw(Canvas(picture), Paint(Paint.ANTI_ALIAS_FLAG))
        ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun plain(color: Int) = png(192) { canvas, _ -> canvas.drawColor(color) }

    /** A pretend GitHub: repositories by name, each with its files. */
    private inner class Hub(var repos: Map<String, Map<String, ByteArray>>) {
        val asked: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        var pushed = "2026-07-01T10:00:00Z"
        fun github() = GitHub { path ->
            asked += path
            val repo = repos.keys.find { path.startsWith("repos/$it/") }
            when {
                path.startsWith("user/repos") -> repos.keys.joinToString(",", "[", "]") { """{"full_name":"$it","pushed_at":"$pushed"}""" }
                "git/trees" in path -> repos[repo]!!.entries.joinToString(",", """{"tree":[""", "]}") { (file, bytes) -> """{"path":"$file","type":"blob","sha":"${bytes.contentHashCode().toUInt()}","size":${bytes.size}}""" }
                "git/blobs" in path -> repos[repo]!!.values.first { it.contentHashCode().toUInt().toString() == path.substringAfterLast('/') }.let { """{"content":"${Base64.encodeToString(it, Base64.DEFAULT).replace("\n", "\\n")}"}""" }
                else -> throw HttpError(404)
            }
        }
    }

    private val manifest = """<manifest><application android:icon="@mipmap/my_icon" /></manifest>""".toByteArray()
    private val adaptiveApp = mapOf(
        "app/src/main/AndroidManifest.xml" to manifest,
        "app/src/main/res/mipmap-anydpi-v26/my_icon.xml" to """<?xml version="1.0"?><adaptive-icon xmlns:android="a"><background android:drawable="@color/back"/><foreground android:drawable="@drawable/front"/></adaptive-icon>""".toByteArray(),
        "app/src/main/res/values/colors.xml" to """<resources><color name="navy">#102040</color><color name="back">@color/navy</color></resources>""".toByteArray(),
        "app/src/main/res/drawable/front.xml" to """<vector xmlns:android="a" android:viewportWidth="108" android:viewportHeight="108"><group android:translateX="54" android:translateY="54"><path android:fillColor="#FF8800" android:pathData="M-15,-15h30v30h-30z"/></group></vector>""".toByteArray(),
        "app/src/main/res/mipmap-xxxhdpi/my_icon.png" to plain(Color.MAGENTA),
        "README.md" to "![logo](docs/logo.png)".toByteArray(),
    )

    private fun find(files: Map<String, ByteArray>, most: Int = 1) = IconFinder(Hub(mapOf("sam/app" to files)).github(), "sam/app").find(most)

    @Test fun `the icon of a repository is its Android icon, then a website's, then a logo in the README`() {
        // Newer Android icons are drawn from their two layers, with colors looked up. A phone shows the middle two thirds.
        find(adaptiveApp).single().bitmap.let {
            assertEquals(Color.rgb(16, 32, 64), it.getPixel(10, 10))
            assertEquals(Color.rgb(255, 136, 0), it.getPixel(it.width / 2, it.height / 2))
            // 30 of 72 wide.
            assertEquals(Color.rgb(255, 136, 0), it.getPixel(it.width / 2 + it.width * 14 / 72, it.height / 2))
            assertEquals(Color.rgb(16, 32, 64), it.getPixel(it.width / 2 + it.width * 16 / 72, it.height / 2))
        }
        // Older ones are pictures, the sharpest of which counts.
        val old = mapOf("app/src/main/AndroidManifest.xml" to manifest, "app/src/main/res/mipmap-mdpi/my_icon.png" to plain(Color.RED), "app/src/main/res/mipmap-xxxhdpi/my_icon.png" to plain(Color.GREEN), "web/favicon.png" to plain(Color.BLUE))
        assertEquals(Color.GREEN, find(old).single().bitmap.getPixel(50, 50))
        val site = mapOf("public/favicon.png" to plain(Color.BLUE), "README.md" to "![logo](docs/logo.png)".toByteArray(), "docs/logo.png" to plain(Color.YELLOW), "node_modules/x/icon.png" to plain(Color.RED))
        assertEquals(Color.BLUE, find(site).single().bitmap.getPixel(50, 50))
        assertEquals(Color.YELLOW, find(site - "public/favicon.png").single().bitmap.getPixel(50, 50))
        // A screenshot is only offered, never taken by itself.
        val shots = mapOf("README.md" to "![It](docs/screen.png)".toByteArray(), "docs/screen.png" to plain(Color.CYAN), "src/main.kt" to ByteArray(3))
        assertEquals(0, find(shots).size)
        assertEquals(1, find(shots, 8).size)
        // A choice has all of them, each once.
        assertTrue(find(old + site, 8).size >= 3)
        // Broken files are passed over.
        assertEquals(Color.GREEN, find(old + ("app/src/main/res/mipmap-anydpi-v26/my_icon.xml" to "<oops".toByteArray())).single().bitmap.getPixel(50, 50))
        assertEquals(0, find(mapOf("icon.png" to ByteArray(40), "README.md" to ByteArray(0))).size)
        // Its own icon can be drawn too, gradients and all.
        fun own(path: String) = java.io.File("src/main/res/$path").readBytes()
        val kousmouli = find(mapOf("app/src/main/AndroidManifest.xml" to java.io.File("src/main/AndroidManifest.xml").readBytes()) + listOf("mipmap-anydpi-v26/ic_launcher.xml", "drawable/ic_launcher_fg.xml", "values/colors.xml").associate { "app/src/main/res/$it" to own(it) }).single().bitmap
        java.io.File("build/outputs/roborazzi").mkdirs()
        java.io.File("build/outputs/roborazzi/k-own.png").outputStream().use { kousmouli.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(0xFF111317.toInt(), kousmouli.getPixel(5, 5))
        assertTrue((0 until kousmouli.width).any { Duo.colorful(Shade(kousmouli.getPixel(it, kousmouli.height / 2))) })
    }

    @Test fun `README pictures are only those in the repository`() {
        val text = """![a](./img/a%20b.png) ![b](https://img.shields.io/badge/x.png) <img width="4" src="../logo.webp"> ![c](https://raw.githubusercontent.com/sam/app/main/c.png "t")
            ![d](https://github.com/sam/app/blob/main/x/d.png?raw=true) ![e](https://raw.githubusercontent.com/eve/app/main/e.png)"""
        assertEquals(listOf("docs/img/a b.png", "logo.webp", "c.png", "x/d.png"), readmePictures(text, "docs", "sam/app"))
    }

    private fun connect(hub: Hub) {
        model().projects.connect = { hub.github() }
        compose.runOnUiThread { model().projects.signIn("x"); model().show(Panel.Projects) }
        compose.waitUntil(10_000) { model().projects.repos.isNotEmpty() }
        found(hub)
    }
    private fun found(hub: Hub) {
        compose.waitUntil(10_000) { model().projects.let { it.unseen().isEmpty() && !it.finding } }
        compose.waitForIdle()
    }
    private fun of(name: String) = model().projects.of(name)
    private fun picture(name: String) = model().icons["file:${of(name).logo}"]!!.bitmap
    private val hub by lazy { Hub(mapOf("sam/hexmate" to adaptiveApp, "sam/site" to mapOf("favicon.png" to plain(Color.GREEN)), "sam/tool" to mapOf("main.py" to ByteArray(4)))) }

    @Test fun `projects find their icons, and one you choose stays`() {
        connect(hub)
        assertNotNull(of("sam/hexmate").logo)
        assertNull(of("sam/tool").logo)
        assertEquals(Color.GREEN, picture("sam/site").let { it.getPixel(it.width / 2, it.height / 2) })
        shot("k-projects")
        // Nothing is asked again until a repository changes.
        val before = hub.asked.size
        compose.runOnUiThread { model().findLogos() }
        compose.waitForIdle()
        assertEquals(before, hub.asked.size)
        // A new icon on GitHub shows after the next push.
        hub.repos = hub.repos + ("sam/site" to mapOf("favicon.png" to plain(Color.RED)))
        hub.pushed = "2026-08-01T10:00:00Z"
        press("Refresh")
        compose.waitUntil(10_000) { model().projects.repos.first().pushed == hub.pushed }
        found(hub)
        assertEquals(Color.RED, picture("sam/site").let { it.getPixel(it.width / 2, it.height / 2) })
        // Choosing one of those in the repository.
        hold("hexmate")
        press("Change its icon")
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Icon 2, my_icon.png").fetchSemanticsNodes().isNotEmpty() }
        hexagon("Icon 2, my_icon.png").performScrollTo().performClick()
        compose.waitForIdle()
        shot("k-form")
        compose.onNodeWithText("Crop it").assertExists()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitUntil(10_000) { of("sam/hexmate").own }
        compose.waitForIdle()
        assertEquals(Color.MAGENTA, picture("sam/hexmate").let { it.getPixel(it.width / 2, it.height / 2) })
        hub.pushed = "2026-09-01T10:00:00Z"
        compose.runOnUiThread { model().show(Panel.Projects); model().projects.refresh() }
        compose.waitUntil(10_000) { model().projects.repos.first().pushed == hub.pushed }
        found(hub)
        assertEquals(Color.MAGENTA, picture("sam/hexmate").let { it.getPixel(it.width / 2, it.height / 2) })
        // And back to the one that is found.
        hexagon("hexmate").performClick()
        compose.waitForIdle()
        press("Set logo and chats")
        compose.onNodeWithText("Find again").performScrollTo().performClick()
        compose.waitUntil(10_000) { !of("sam/hexmate").own && of("sam/hexmate").found != null }
        compose.waitForIdle()
        assertEquals(Color.rgb(16, 32, 64), picture("sam/hexmate").let { it.getPixel(it.width / 2, it.height / 6) })
        // Saving chats doesn't count as choosing an icon.
        press("Set logo and chats")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitForIdle()
        assertFalse(of("sam/hexmate").own)
    }

    @Test fun `a letter instead of a found icon stays, and logos from before count as chosen`() {
        connect(hub)
        compose.runOnUiThread { model().show(Panel.Repository(model().projects.repo("sam/site"), editing = true)) }
        compose.waitForIdle()
        press("Use a letter instead")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(of("sam/site").own)
        assertNull(of("sam/site").logo)
        compose.runOnUiThread { model().findLogos() }
        compose.waitForIdle()
        assertNull(of("sam/site").logo)
        assertTrue(Project.fromJson(org.json.JSONObject("""{"logo":"x.png","chats":[]}""")).own)
        assertFalse(Project.fromJson(org.json.JSONObject("""{"chats":[]}""")).own)
    }

    @Test fun `hexagons in Projects follow the rules of the others`() {
        connect(hub)
        compose.onNodeWithTag("disk").assertExists()
        compose.runOnUiThread { model().change(model().own.copy(feel = Feel(corner = 0f, height = .5f, gap = 1.2f))) }
        compose.waitForIdle()
        shot("k-sharp")
        fun wide(name: String) = hexagon(name).fetchSemanticsNode().boundsInRoot.width
        val large = wide("site")
        compose.runOnUiThread { model().change(model().own.copy(projectSize = .6f, projectCorner = .4f)) }
        compose.waitForIdle()
        shot("k-small")
        assertTrue("${wide("site")} of $large", wide("site") < large * .8f)
        compose.runOnUiThread { model().change(model().own.copy(disk = model().own.disk.copy(view = AppsView.Honeycomb))) }
        compose.waitForIdle()
        compose.onNodeWithTag("honeycomb").assertExists()
        hexagon("site").performClick()
        compose.waitForIdle()
        assertTrue(model().panel is Panel.Repository)
    }

    private fun lion() = adaptive(Color.WHITE) { canvas, paint ->
        canvas.drawPath(Path().apply { moveTo(34f, 30f); lineTo(74f, 30f); lineTo(78f, 52f); lineTo(54f, 82f); lineTo(30f, 52f); close() }, paint.apply { color = Color.rgb(251, 84, 43) })
        paint.color = Color.WHITE
        canvas.drawRect(40f, 40f, 50f, 46f, paint); canvas.drawRect(58f, 40f, 68f, 46f, paint)
        canvas.drawPath(Path().apply { moveTo(46f, 54f); lineTo(62f, 54f); lineTo(54f, 68f); close() }, paint)
    }
    private fun cat() = adaptive(Color.WHITE) { canvas, paint -> canvas.drawCircle(54f, 54f, 24f, paint.apply { color = Color.rgb(24, 23, 23) }); canvas.drawCircle(54f, 56f, 11f, paint.apply { color = Color.WHITE }) }
    private fun spark() = adaptive(Color.rgb(217, 119, 87)) { canvas, paint -> paint.color = Color.WHITE; paint.strokeWidth = 6f; for (i in 0 until 6) { canvas.save(); canvas.rotate(i * 30f, 54f, 54f); canvas.drawLine(54f, 30f, 54f, 78f, paint); canvas.restore() } }
    private fun wheel() = adaptive(Color.WHITE) { canvas, paint -> listOf(Color.rgb(234, 67, 53), Color.rgb(251, 188, 4), Color.rgb(52, 168, 83), Color.rgb(66, 133, 244)).forEachIndexed { i, c -> canvas.drawArc(RectF(30f, 30f, 78f, 78f), i * 90f, 90f, true, paint.apply { color = c }) } }
    private fun dot() = adaptive(Color.BLACK) { canvas, paint -> canvas.drawCircle(54f, 54f, 24f, paint.apply { color = Color.WHITE }); canvas.drawCircle(64f, 44f, 6f, paint.apply { color = Color.RED }) }
    private fun photo() = adaptive(Color.WHITE) { canvas, paint -> paint.shader = android.graphics.LinearGradient(0f, 0f, 108f, 108f, intArrayOf(Color.BLUE, Color.YELLOW, Color.RED), null, android.graphics.Shader.TileMode.CLAMP); canvas.drawRect(0f, 0f, 108f, 108f, paint) }

    @Test fun `logos in the Kousmouli style keep their parts apart`() {
        val duo = IconStyle(duo = true)
        assertEquals(duo, IconStyle.read(duo.toString()))
        assertFalse(IconStyle.read("-5 1.5").duo)
        fun at(logo: Logo) = logo.at(duo, 400)
        fun HexIcon.near(x: Float, y: Float) = Shade(bitmap.getPixel((200 + 200 * x).toInt(), (200 + 200 * y).toInt()))
        val drawn = listOf(lion(), cat(), spark(), wheel(), dot(), lined(), photo()).map { at(Logo.of(it, 400)) }
        val sheet = Bitmap.createBitmap(drawn.size * 250, 250, Bitmap.Config.ARGB_8888)
        Canvas(sheet).run { drawColor(Color.rgb(160, 140, 125)); drawn.forEachIndexed { i, icon -> drawBitmap(icon.bitmap, null, RectF(i * 250f + 5, 5f, i * 250f + 245, 245f), Paint(Paint.FILTER_BITMAP_FLAG)) } }
        java.io.File("build/outputs/roborazzi").mkdirs()
        java.io.File("build/outputs/roborazzi/k-duo.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // All plates are the same black.
        for (icon in drawn) assertEquals(Duo.PLATE.toArgb(), icon.bitmap.getPixel(200, 6))
        val (brave, github, claude) = drawn
        // The face is still there, in another shade than the head, and the head is still orange.
        var shades = emptySet<Int>()
        for (y in 120..280 step 4) for (x in 120..280 step 4) shades = shades + (Shade(brave.bitmap.getPixel(x, y)).luminance() * 10).toInt()
        assertTrue("$shades", shades.size >= 2 && shades.max() - shades.min() >= 2)
        assertTrue(Duo.turn(brave.color, Shade(0xFFFB542B)) < 40)
        assertFalse(brave.bland)
        // Black and white ones get a color, and one on a colored plate gets that.
        assertTrue(github.bland && Duo.colorful(github.color))
        assertTrue(!claude.bland && Duo.turn(claude.color, Shade(0xFFD97757)) < 40)
        // Four colors stay four.
        val quarters = listOf(.3f to .3f, -.3f to .3f, -.3f to -.3f, .3f to -.3f).map { (x, y) -> Duo.hue(drawn[3].near(x, y)) }
        assertEquals("$quarters", 4, quarters.map { (it / 30).toInt() }.distinct().size)
    }

    private fun icon(name: String) = model().icons[key(name)]!!
    private fun key(name: String) = model().apps!!.first { it.label == name }.key
    private fun style() { compose.runOnUiThread { model().change(model().own.copy(duo = true)) }; compose.waitForIdle() }
    private fun settle(ready: () -> Boolean) { compose.waitUntil(15_000, ready); compose.waitForIdle() }

    @Test fun `the style takes over every icon but locked ones, and gives all back`() {
        fill()
        compose.runOnUiThread { model().setStyle(key("Maps"), IconStyle(Color.RED)); model().setStyle(key("Music"), IconStyle(Color.YELLOW)) }
        settle { icon("Maps").edge == Shade.Red && icon("Music").edge == Shade.Yellow }
        val before = icon("Maps").bitmap
        compose.runOnUiThread { model().lockIcons(setOf(key("Music"))) }
        background(0xFFA09080.toInt(), 0xFF8A3010.toInt(), 0xFF180818.toInt())
        style()
        settle { icon("Maps").duo && icon("Phone").duo && model().apps!!.filter { it.label != "Music" }.all { it.icon?.duo == true } }
        assertFalse(icon("Music").duo)
        shot("k-home")
        // An icon that is changed while the style is on is left alone from then on.
        compose.runOnUiThread { model().setStyle(key("Phone"), IconStyle(Color.GREEN)) }
        settle { !icon("Phone").duo }
        assertTrue(key("Phone") in model().iconLocks)
        // Locks made from its menu keep the look it has now.
        hold("Maps")
        press("Lock its icon")
        compose.runOnUiThread { model().change(model().own.copy(duo = false)) }
        settle { !icon("Camera").duo }
        assertTrue(icon("Maps").duo)
        hold("Maps")
        press("Unlock its icon")
        compose.runOnUiThread { model().setStyle(key("Maps"), IconStyle(Color.RED)) }
        settle { icon("Maps").edge == Shade.Red }
        assertTrue(before.sameAs(icon("Maps").bitmap))
    }

    @Test fun `shuffling changes picked colors, and the middle one has the logo's`() {
        fill()
        style()
        settle { model().apps!!.all { it.icon?.duo == true } }
        val colors = { listOf("Phone", "Camera", "Messages", "Music", "Maps").map { icon(it).color } }
        val first = colors()
        val bland = listOf("Phone", "Camera", "Messages", "Music", "Maps").count { icon(it).bland }
        compose.runOnUiThread { model().shuffle() }
        compose.waitForIdle()
        if (bland > 0) settle { colors() != first } else assertEquals(first, colors())
        compose.runOnUiThread { model().put(Spot.Home(CENTER_SLOT), Tile.App(key("Notes"))) }
        settle { model().icons[key("Notes")]?.color == Duo.OWN.middle }
        compose.runOnUiThread { model().put(Spot.Home(CENTER_SLOT), Tile.App(key("Mail"))) }
        settle { model().icons[key("Mail")]?.color == Duo.OWN.middle }
        assertEquals(1, Look.read(model().own.copy(duo = true, projectSize = .7f, projectCorner = .3f, logoMenu = false).toMap()).let { if (it.duo && it.projectSize == .7f && it.projectCorner == .3f && !it.logoMenu) 1 else 0 })
    }

    @Test fun `the Kousmouli look is a theme, and the logo is in the menu`() {
        fill()
        compose.runOnUiThread { model().show(Panel.Settings) }
        compose.waitForIdle()
        press("Themes")
        shot("t-themes")
        flip("Kousmouli")
        settle { model().own.duo && model().trying == "Kousmouli" }
        press("Keep")
        assertEquals("Kousmouli" to Duo.OWN, model().own.run { themeName to theme })
        compose.runOnUiThread { model().show(Panel.Part(SettingsPart.Icons)) }
        compose.waitForIdle()
        shot("k-settings")
        compose.onNodeWithText("Kousmouli style", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Shuffle colors").assertExists()
        // Another look for all icons takes over from it.
        choose("Look of app icons", IconMix.Mono.title)
        assertFalse(model().own.duo)
        compose.runOnUiThread { model().show(Panel.Home) }
        compose.waitForIdle()
        hexagon("Menu").performClick()
        compose.waitForIdle()
        shot("k-menu")
        wait("Kousmouli")
        compose.runOnUiThread { model().change(model().own.copy(logoMenu = false)) }
        compose.waitForIdle()
        hexagon("Menu").assertExists()
    }
}
