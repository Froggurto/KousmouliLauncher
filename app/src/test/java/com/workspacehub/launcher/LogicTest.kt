package com.workspacehub.launcher

import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class LogicTest {
    private fun find(query: String, vararg names: String) = searchApps(names.map { AppEntry(it, it) }, query).map { it.label }

    @Test fun `best matches come first`() =
        assertEquals(listOf("Maps", "Google Maps", "Bitmaps"), find("map", "Bitmaps", "Google Maps", "Camera", "Maps"))

    @Test fun `search ignores case and accents, Greek included`() {
        assertEquals(listOf("Café"), find("CAFE", "Café", "Notes"))
        assertEquals(listOf("Χάρτες"), find("χαρτεσ", "Χάρτες", "Notes"))
    }

    @Test fun `blank search shows everything and no match shows nothing`() {
        assertEquals(listOf("B", "A"), find("  ", "B", "A"))
        assertEquals(emptyList<String>(), find("zzz", "B", "A"))
    }

    @Test fun `tiles fill and swap`() {
        val a = Tile.App("a")
        val b = Tile.App("b")
        val tiles = HomeTiles().put(0, a).put(2, b)
        assertEquals(listOf(b, null, a), tiles.swap(0, 2).slots.take(3))
        assertEquals(listOf(null, a), tiles.swap(0, 1).slots.take(2))
    }

    @Test fun `saved tiles survive a round trip and damage gives an empty home`() {
        val tiles = HomeTiles().put(0, Tile.App("com.a/.B")).put(5, Tile.Link("Σχέδιο \"1\"", "https://claude.ai/artifact/x", 7, "x.png"))
        assertEquals(tiles, HomeTiles.fromJson(tiles.toJson()))
        for (bad in listOf(null, "", "{broken", "[{}]")) assertEquals(HomeTiles(), HomeTiles.fromJson(bad))
    }

    @Test fun `artifacts saved by version 0_1 still load`() =
        assertEquals(Tile.Link("Budget", "https://claude.ai/artifact/x"), HomeTiles.fromJson("""[{"name":"Budget","url":"https://claude.ai/artifact/x"}]""").slots[0])

    @Test fun `links are checked`() {
        assertEquals("https://claude.ai/artifact/abc", claudeLink(" claude.ai/artifact/abc "))
        val bad = listOf("", "https://claude.ai.evil.com/x", "http://claude.ai/x", "https://example.com/claude.ai/", "javascript://claude.ai/x")
        for (link in bad) assertNull(link, claudeLink(link))
        assertEquals("https://wikipedia.org", webLink("wikipedia.org"))
        assertEquals("http://a.co.uk:8080/x?y=1#z", webLink("http://a.co.uk:8080/x?y=1#z"))
        for (link in listOf("", "hello", "two words.com", "javascript:alert(1)", "file:///etc/x.txt", "intent://x.com", "https://user@evil.com")) assertNull(link, webLink(link))
    }

    @Test fun `the big hexagon has ten per side and finds the cell under any point`() {
        assertEquals(271, Cell.all().size)
        assertEquals(FIELD_SIDE, Cell.all().count { it.r == -(FIELD_SIDE - 1) })
        for (cell in Cell.all()) for (corner in corners) assertEquals(cell, Cell.at(cell.center + corner * .95f))
        assertNull(Cell.at(Offset(40f, 0f)))
    }

    @Test fun `painting leaves apps alone and can be rubbed out`() {
        val here = Cell(0, 0)
        val app = Field().put(here, Tile.App("a"))
        assertEquals(app, app.paint(here, Blend(5)))
        assertEquals(Field(), Field().paint(here, null))
        val painted = Field().paint(here, Blend(5))
        assertEquals(FieldItem.Painted(Blend(5)), painted.items[here])
        assertEquals(Field(), painted.paint(here, null))
        val moved = painted.put(Cell(1, 0), Tile.App("a")).swap(here, Cell(1, 0))
        assertEquals(Tile.App("a"), moved.tile(here))
        assertEquals(painted.items[here], moved.items[Cell(1, 0)])
    }

    @Test fun `grids from before 0_5 keep their widgets, and triangles become whole hexagons`() {
        val old = """[{"q":0,"r":0,"triangles":[7,7,9,0,0,0]},{"q":1,"r":0,"triangles":[0,0,0,0,0,0]},{"q":-3,"r":2,"widget":"Search","width":4,"tall":false,"color":3,"data":{"engine":"Bing"}},{"q":2,"r":3,"app":"a"}]"""
        assertTrue(Field.hasTriangles(old))
        val field = Field.fromJson(old)
        assertEquals(FieldItem.Painted(Blend(7)), field.items[Cell(0, 0)])
        assertNull(field.items[Cell(1, 0)])
        assertEquals(FieldItem.Widget(WidgetKind.Search, footprint(4, false), Blend(3), mapOf("engine" to "Bing")), field.items[Cell(-3, 2)])
        assertEquals(Tile.App("a"), field.tile(Cell(2, 3)))
        assertFalse(Field.hasTriangles(field.toJson()))
    }

    @Test fun `a saved grid survives a round trip and one bad entry doesn't lose the rest`() {
        val field = Field().put(Cell(-9, 0), Tile.App("a")).put(Cell(0, 9), Tile.Link("n", "https://a.com", 1, "i.png")).paint(Cell(2, 2), Blend(Paints[2].second))
        assertEquals(field, Field.fromJson(field.toJson()))
        assertEquals(Field(), Field.fromJson("nope"))
        assertEquals(setOf(Cell(1, 1)), Field.fromJson("""[{"q":0},{"q":99,"r":0,"app":"a"},{"q":1,"r":1,"app":"a"}]""").items.keys)
    }

    @Test fun `site icons are found, biggest first`() {
        val html = """<link rel="stylesheet" href="x.css"><link rel="icon" href="/small.png" sizes="32x32"><LINK REL='shortcut icon' HREF='//cdn.x.com/i.ico'>
            <link rel="icon" type="image/svg+xml" href="logo.svg"><link rel="apple-touch-icon" href="touch.png?a=1&amp;b=2"><link rel=mask-icon href=mask.png>"""
        assertEquals(
            listOf("https://a.com/p/touch.png?a=1&b=2", "https://a.com/small.png", "https://cdn.x.com/i.ico", "https://a.com/apple-touch-icon.png", "https://a.com/favicon.ico"),
            iconAddresses(html, "https://a.com/p/page"),
        )
    }

    @Test fun `a point drawn on the leaning plate is found again`() {
        val plate = HexPlate(110f, Offset(.3f, -.2f), 6000f)
        for (p in listOf(Offset.Zero, Offset(600f, 1000f), Offset(-600f, -1000f))) {
            val back = plate.unproject(plate.project(p.x, p.y, 110f * BLOCK_HEIGHT))
            assertTrue("$p came back as $back", (back - p).getDistance() < 1f)
        }
    }

    @Test fun `each hexagon is found where it is drawn, leaning or not`() {
        for (lean in listOf(Offset.Zero, Offset(1f, 0f), Offset(-.7f, -.7f), Offset(0f, 1f))) {
            val plate = HexPlate(100f, lean)
            for (slot in 0 until HOME_SLOTS) {
                val c = plate.center(slot)
                assertEquals(slot, plate.slotAt(plate.project(c.x, c.y, 34f), 34f))
            }
            assertNull(plate.slotAt(plate.project(0f, 0f, 17f), 34f))
        }
        assertNull(HexPlate(100f).slotAt(Offset(400f, 0f), 34f))
    }

    @Test fun `height shows at the bottom at rest and the tops lean toward the finger`() {
        val rest = HexPlate(100f)
        assertTrue(rest.project(0f, 0f, 42f).y < rest.project(0f, 0f, 0f).y)
        val right = HexPlate(100f, Offset(1f, 0f))
        assertTrue(right.project(0f, 0f, 42f).x > right.project(0f, 0f, 0f).x)
    }

    @Test fun `every side of a block can be seen`() {
        /** How far the foot sticks out past the top face, seen with the finger that way. */
        fun foot(lean: Offset, wide: Boolean = false) = HexPlate(100f, if (wide) lean * .3f else lean, 900f, lean).let { it.project(0f, 0f, 0f) - it.project(0f, 0f, 100 * BLOCK_HEIGHT) }
        for (wide in listOf(false, true)) {
            assertTrue("top", foot(Offset(0f, 1f), wide).y < -10)
            assertTrue("bottom", foot(Offset(0f, -1f), wide).y > 20)
            assertTrue("left", foot(Offset(1f, 0f), wide).x < -12)
            assertTrue("right", foot(Offset(-1f, 0f), wide).x > 12)
        }
        // With the tops leaning down, lower blocks are drawn first so the ones above cover their sides.
        val down = HexPlate(100f, Offset(0f, 1f))
        assertTrue(down.depth(Offset(0f, 50f)) < down.depth(Offset.Zero))
        assertTrue(HexPlate(100f).depth(Offset(0f, 50f)) > HexPlate(100f).depth(Offset.Zero))
    }

    @Test fun `a workspace has its own size, never too small for what is on it`() {
        val small = Field().resized(2)
        assertEquals(2, small.side)
        assertEquals(7, Cell.all(2).size)
        assertEquals(small, Field.fromJson(small.toJson()))
        val large = Field().resized(99).put(Cell(13, 0), Tile.App("a")).paint(Cell(0, 2), Blend(5))
        assertEquals(FIELD_SIDES.last, large.side)
        assertEquals(large, Field.fromJson(large.toJson()))
        assertEquals(14, large.resized(3).side)
        assertEquals(large.items, large.resized(3).items)
        val bar = FieldItem.Widget(WidgetKind.Search)
        assertNull(small.placeWidget(setOf(Cell(1, 0), Cell(2, 0)), bar))
        assertEquals(4, Field().placeWidget(setOf(Cell(1, 0), Cell(2, 0), Cell(3, 0)), bar)!!.resized(2).side)
        assertNull(small.gapFor(footprint(4, false), Cell(0, 0)))
    }

    @Test fun `a chosen theme color is used as it is when it can be read`() {
        val pink = androidx.compose.ui.graphics.Color(0xFFFFB0D8)
        val made = Tone(200f, .5f, .1f).with(pink).scheme(false, true).primary
        assertEquals(pink.red, made.red, .03f)
        assertEquals(pink.green, made.green, .03f)
        assertEquals(pink.blue, made.blue, .03f)
    }

    @Test fun `an icon's own look survives being saved`() {
        for (style in listOf(IconStyle(), IconStyle(0xFF102030.toInt(), 1.35f), IconStyle(null, .5f))) assertEquals(style, IconStyle.read(style.toString()))
        for (bad in listOf(null, "", "x", "1 2 3 x")) IconStyle.read(bad)
        assertEquals(IconStyle(), IconStyle.read("what"))
    }

    @Test fun `a widget covers exactly its hexagons, in any solid shape`() {
        val bar = FieldItem.Widget(WidgetKind.Search)
        val field = Field().put(Cell(0, 0), Tile.App("a")).paint(Cell(3, 0), Blend(5))
        val bend = setOf(Cell(1, 0), Cell(2, 0), Cell(3, 0), Cell(3, -1), Cell(3, -2))
        val placed = field.placeWidget(bend, bar)!!
        val (at, widget) = placed.widgets.single()
        assertEquals(bend, widget.cells(at).toSet())
        for (cell in bend) assertEquals(at, placed.owner(cell))
        assertEquals(placed, placed.paint(Cell(2, 0), Blend(5)))
        assertEquals(placed, Field.fromJson(placed.toJson()))
        // Moving keeps the shape.
        assertEquals(widget.shape, placed.swap(Cell(2, 0), Cell(-3, 5)).widgets.single().second.shape)
        assertTrue(placed.put(Cell(3, -2), Tile.App("b")).widgets.isEmpty())
        assertNull(field.placeWidget(setOf(Cell(0, 0), Cell(1, 0)), bar))
        assertNull(field.placeWidget(setOf(Cell(4, 0), Cell(6, 0)), bar))
        assertNull(field.placeWidget(emptySet(), bar))
        // A ring is filled in, unless something is inside it.
        fun ring(around: Cell) = (0 until 6).map(around::neighbor).toSet()
        assertEquals(7, field.placeWidget(ring(Cell(-4, 0)), bar)!!.widgets.single().second.shape.size)
        assertNull(field.placeWidget(ring(Cell(0, 0)), bar))
    }

    @Test fun `words fit inside every shape`() {
        for (shape in listOf(listOf(Cell(0, 0)), footprint(2, false), footprint(10, false), footprint(3, true), footprint(9, true), listOf(Cell(0, 0), Cell(0, 1), Cell(0, 2), Cell(1, 2)))) {
            val box = contentBox(shape)
            assertTrue("$shape: $box", box.width > .9f && box.height > .7f)
            for (x in 0..10) for (y in 0..10) assertTrue("$shape", Cell.nearest(Offset(box.left + .01f + (box.width - .02f) * x / 10, box.top + .01f + (box.height - .02f) * y / 10)) in shape)
            assertTrue(joinedOutline(shape, Cell(0, 0)).size >= 42)
        }
    }

    @Test fun `both home rings are found where they are drawn, without overlapping`() {
        val plate = HexPlate(60f, Offset(.4f, -.3f), 900f)
        for (slot in 0 until ALL_SLOTS) {
            val c = plate.center(slot)
            assertEquals(slot, plate.slotAt(plate.project(c.x, c.y, 25f), 25f, ALL_SLOTS))
            for (other in 0 until slot) assertTrue((plate.center(other) - c).getDistance() > 60 * 1.73f)
        }
    }

    @Test fun `searches and addresses are told apart`() {
        assertEquals("https://wikipedia.org", searchAddress("Google", "wikipedia.org"))
        val search = searchAddress("Google", "cats & dogs")
        assertTrue(search, search.startsWith("https://www.google.com/search?q=cats") && "%26" in search)
        assertTrue(searchAddress(null, "x y").startsWith("https://"))
    }

    @Test fun `to-do lists, countdowns and months`() {
        val tasks = listOf(Task("a", true), Task("- b", false))
        assertEquals(tasks, readTasks(writeTasks(tasks)))
        assertEquals(emptyList<Task>(), readTasks(null))
        val today = java.time.LocalDate.of(2026, 12, 31)
        assertNull(countdown("nope", today))
        assertEquals(.5f, countdownShare("2026-12-21", "2027-01-10", today), .001f)
        assertEquals(1f, countdownShare(null, "2026-12-01", today), 0f)
        assertEquals(0f, countdownShare(null, null, today), 0f)
        println(listOf("2026-12-31", "2027-01-01", "2027-01-10", "2026-12-30").map { countdown(it, today) })
        val rows = monthRows(java.time.YearMonth.of(2027, 2), java.time.DayOfWeek.MONDAY)
        assertEquals((1..28).toList(), rows.flatten().filterNotNull())
        assertEquals(1, rows[0][0])
    }

    @Test fun `a forecast is read`() {
        val weather = readForecast("Nicosia", """{"current":{"temperature_2m":10.4,"weather_code":3},"daily":{"temperature_2m_max":[15.0],"temperature_2m_min":[5.5]}}""")
        assertEquals(Weather("Nicosia", 10.4, 15.0, 5.5, 3), weather)
        assertEquals("10°", degrees(10.4, false))
        assertEquals("50°", degrees(10.0, true))
    }

    @Test fun `repositories and builds are read, missing parts and all`() {
        val repos = readRepos("""[{"full_name":"a/b","description":null,"private":true,"language":null,"pushed_at":null}]""")
        assertEquals(listOf(Repo("a/b", "", true, "", "")), repos)
        assertEquals(repos, readRepos(writeRepos(repos)))
        assertEquals(listOf(Entry("CI is running", "main", "", "p")), readRuns("""{"workflow_runs":[{"name":"CI","head_branch":"main","status":"in_progress","conclusion":null,"html_url":"p"}]}"""))
        assertEquals(
            listOf(Entry("v2", "Test version", "2026-12-30T10:00:00Z", "r", "https://g/a.apk"), Entry("First", "", "", "r1")),
            readReleases("""[{"name":null,"tag_name":"v2","prerelease":true,"published_at":"2026-12-30T10:00:00Z","html_url":"r","assets":[{"name":"notes.txt"},{"name":"A.APK","browser_download_url":"https://g/a.apk"}]},
                {"name":"First","tag_name":"v1","html_url":"r1","assets":[]}]"""),
        )
        assertEquals(listOf(Entry("Fix jump", "Sam", "t", "c")), readCommits("""[{"html_url":"c","commit":{"message":"Fix jump\n\nLong story","author":{"name":"Sam","date":"t"}}}]"""))
        val issues = """[{"number":4,"title":"Crash","user":{"login":"sam"},"created_at":"t","html_url":"i"},{"number":5,"title":"New level","draft":true,"user":null,"created_at":"t","html_url":"p","pull_request":{}}]"""
        assertEquals(listOf(Entry("#4 Crash", "sam", "t", "i")), readIssues(issues, pulls = false))
        assertEquals(2, readIssues(issues, pulls = true).size)
        fun failing(code: Int) = GitHub { path: String -> path.length; throw HttpError(code) }
        assertNull(failing(403).issues("a/b"))
        assertEquals(emptyList<Entry>(), failing(409).commits("a/b"))
        assertThrows(HttpError::class.java) { failing(401).commits("a/b") }
        assertEquals("claude://code/abc", chatLink(" claude://code/abc"))
        assertNull(chatLink("https://example.com"))
    }

    @Test fun `apps always fit, never overlap, and get smaller as there are more`() {
        var last = Float.MAX_VALUE
        for (count in listOf(1, 3, 20, 80, 150, 400)) for (parts in listOf(1, 5, 13)) {
            val keys = List(count) { "$it" }
            val groups = if (parts == 1) listOf(null to keys) else keys.groupBy { it.toInt() % parts }.map { "Group ${it.key}" to it.value }
            for ((w, h) in listOf(1100f to 1900f, 1900f to 700f)) {
                val made = layoutApps(groups, w, h, 140f, 60f)
                assertEquals(count, made.places.size)
                assertTrue("$count in $parts: ${made.radius}", made.radius > 10)
                val r = made.radius
                for (p in made.places.values) assertTrue("$count in $parts: $p, $r", kotlin.math.abs(p.x) + r * .86f <= w / 2 + 1 && kotlin.math.abs(p.y) + r <= h / 2 + 1)
                val all = made.places.values.toList()
                for (i in all.indices) for (j in 0 until i) assertTrue((all[i] - all[j]).getDistance() > r * 1.73f)
                if (parts == 1 && w < h) { assertTrue(r <= last); last = r }
            }
        }
    }

    @Test fun `colors fall in the group you'd expect`() {
        val expected = mapOf(
            0xFFFFFF to Shade.White, 0xDADCE0 to Shade.White, 0x808488 to Shade.Gray, 0x101114 to Shade.Black, 0xE53935 to Shade.Red, 0xFB8C00 to Shade.Orange,
            0xFDD835 to Shade.Yellow, 0x25D366 to Shade.Green, 0x00ACC1 to Shade.Teal, 0x1877F2 to Shade.Blue, 0x7E57C2 to Shade.Purple, 0xE91E9C to Shade.Pink,
        )
        for ((color, shade) in expected) assertEquals(color.toString(16), shade, shadeOf(color))
    }

    @Test fun `genres come from the app, then from its name`() {
        fun genre(name: String, category: Int = -1, system: Boolean = false) = genreOf(category, false, system, name)
        assertEquals(Genre.Games, genre("com.bank.of.fun", android.content.pm.ApplicationInfo.CATEGORY_GAME))
        val named = mapOf(
            "com.whatsapp" to Genre.Social, "com.google.android.youtube" to Genre.Video, "com.google.android.apps.maps" to Genre.Travel, "com.google.android.gm" to Genre.Work,
            "com.revolut.revolut" to Genre.Money, "com.android.vending" to Genre.Shopping, "com.google.android.apps.photos" to Genre.Photos, "com.spotify.music" to Genre.Music,
            "com.android.chrome" to Genre.Tools, "com.adobe.photoshop" to Genre.Photos, "com.example.thing" to Genre.Other,
        )
        for ((name, genre) in named) assertEquals(name, genre, genre(name))
        assertEquals(Genre.Tools, genre("com.example.thing", system = true))
    }

    @Test fun `controls stay readable over every background color`() {
        fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Float {
            val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
            return (high + .05f) / (low + .05f)
        }
        // The background's own colors, and then colors someone picked: dark, medium and light.
        for (hue in 0 until 360 step 15) for (vivid in listOf(0f, .5f, 1f)) for ((light, black) in listOf(true to false, false to false, false to true)) for (own in listOf(null, .1f, .5f, .95f)) {
            val tone = Tone(hue.toFloat(), vivid, .5f)
            val colors = (if (own == null) tone else tone.with(androidx.compose.ui.graphics.Color.hsl(hue.toFloat(), vivid, own))).scheme(light, black)
            // The bars let some of the picture through, at worst pure black or white.
            val bars = listOf(androidx.compose.ui.graphics.Color.Black, androidx.compose.ui.graphics.Color.White).map { colors.bar(true).compositeOver(it) }
            val pairs = with(colors) {
                listOf(
                    onPrimary to primary, onPrimary to tertiary, onTertiary to tertiary, primary to surfaceContainerHighest, tertiary to surface, onPrimaryContainer to primaryContainer, onSecondaryContainer to secondaryContainer, onSurface to surface,
                    onSurface to surfaceContainerHighest, onSurfaceVariant to surfaceContainerHighest, onSurfaceVariant to surfaceContainerLow, primary to surfaceContainerLow,
                ) + bars.flatMap { listOf(onSurface to it, primary to it) }
            }
            for ((ink, paper) in pairs) assertTrue("hue $hue, vivid $vivid, light $light: ${contrast(ink, paper)}", contrast(ink, paper) >= 4.5f)
        }
    }

    @Test fun `projects keep their chats, and the one from before`() {
        val project = Project(listOf(Chat("Art", "https://claude.ai/chat/1"), Chat("Code", "claude://code/2")), Blend(5), "l.png", true, "- Fix", "Idea")
        assertEquals(project, Project.fromJson(org.json.JSONObject(project.toJson().toString())))
        assertEquals(Project(listOf(Chat("Claude chat", "https://claude.ai/chat/1")), Blend(5)), Project.fromJson(org.json.JSONObject("""{"chat":"https://claude.ai/chat/1","color":5}""")))
    }

    @Test fun `each app finds a person its own way`() {
        fun link(app: ChatApp, to: String) = app.address(to) { "+357$it" }
        val number = "+357 99 123-456"
        assertEquals("https://wa.me/35799123456", link(ChatApp.WhatsApp, number))
        assertEquals("https://wa.me/35799123456", link(ChatApp.WhatsApp, "99123456"))
        assertEquals("https://wa.me/35799123456", link(ChatApp.WhatsApp, "0035799123456"))
        assertNull(link(ChatApp.WhatsApp, "sam"))
        assertNull(ChatApp.WhatsApp.address("99123456") { null })
        assertEquals("viber://chat?number=%2B35799123456", link(ChatApp.Viber, number))
        assertEquals("https://signal.me/#p/+35799123456", link(ChatApp.Signal, number))
        assertEquals("https://t.me/+35799123456", link(ChatApp.Telegram, number))
        for (name in listOf("@sam_b", "sam_b", "https://t.me/sam_b")) assertEquals("https://t.me/sam_b", link(ChatApp.Telegram, name))
        for (name in listOf("sam.b", "facebook.com/sam.b", "https://www.facebook.com/sam.b/", "https://m.me/sam.b")) assertEquals("https://m.me/sam.b", link(ChatApp.Messenger, name))
        assertEquals("https://m.me/1000123", link(ChatApp.Messenger, "https://www.facebook.com/profile.php?id=1000123"))
        assertEquals("https://ig.me/m/sam.b", link(ChatApp.Instagram, "https://www.instagram.com/sam.b/?igsh=abc"))
        assertNull(link(ChatApp.Instagram, "https://example.com/sam"))
        assertNull(link(ChatApp.Messenger, "https://www.facebook.com/share/1AbC/"))
        assertEquals("https://www.snapchat.com/add/samb", link(ChatApp.Snapchat, "https://www.snapchat.com/add/samb"))
        assertEquals("https://discord.com/users/123456789012345678", link(ChatApp.Discord, "123456789012345678"))
        assertNull(link(ChatApp.Discord, "sam"))
        assertEquals("mailto:sam@site.com", link(ChatApp.Mail, " sam@site.com "))
        assertNull(link(ChatApp.Mail, "sam@site"))
        assertEquals("https://teams.microsoft.com/l/chat/0/0?users=sam%40site.com", link(ChatApp.Teams, "sam@site.com"))
        assertEquals("tel:99123456", link(ChatApp.Call, "99 123 456"))
        assertEquals("smsto:+35799123456", link(ChatApp.Text, number))
        assertEquals("weixin://dl/chat?sam", link(ChatApp.Other, "weixin://dl/chat?sam"))
        assertNull(link(ChatApp.Other, "file:///data/x"))
        val tile = Tile.Link("Sam", "https://wa.me/35799123456", 7, null, "WhatsApp", number)
        assertEquals(tile, Tile.fromJson(tile.toJson()))
    }

    @Test fun `a picture gives its two main colors`() {
        fun tone(vararg stripes: Int) = Tone.of(android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).apply { for (y in 0 until 64) for (x in 0 until 64) setPixel(x, y, stripes[y * stripes.size / 64]) })
        val two = tone(0xFF2060E0.toInt(), 0xFF2060E0.toInt(), 0xFFF08030.toInt())
        assertEquals(220f, two.hue, 5f)
        assertEquals(25f, two.second, 5f)
        val one = tone(0xFF20A050.toInt())
        assertEquals((one.hue + 40) % 360, one.second, 1f)
        assertEquals(0f, tone(0xFF808080.toInt()).vivid, .01f)
    }

    @Test fun `colors, gradients and where they go are saved, and words on them can be read`() {
        for (blend in listOf(Blend(-1), Blend(0xFF102030.toInt(), -5, 90))) assertEquals(blend, Blend.read(blend.toString()))
        for (fill in listOf(Fill(), Fill(From.Theme, strength = .25f), Fill(From.Own, Blend(-1, -2, 45), .5f))) assertEquals(fill, Fill.read(fill.toString()))
        assertEquals(Fill(), Fill.read("what"))
        val (black, white) = androidx.compose.ui.graphics.Color.Black to androidx.compose.ui.graphics.Color.White
        assertEquals(white, Blend(0xFF7C3AED.toInt(), 0xFFEC4899.toInt()).ink)
        assertEquals(Blend.Ink, Blend(0xFFFFE066.toInt()).ink)
        for (ground in listOf(0xFF7C3AED, 0xFFFFE066, 0xFF000000, 0xFFFFFFFF, 0xFF808080).map { Blend(it.toInt()) }) {
            val scheme = BlackScheme.over(ground)
            for (words in listOf(scheme.onSurface, scheme.primary)) assertTrue("$ground $words", contrast(words, ground.middle) >= 4.4f)
        }
        assertTrue(contrast(readable(black, black), black) >= 4.5f)
    }

    @Test fun `fonts on the phone are grouped by family, without other alphabets`() {
        val files = listOf("Roboto-Regular.ttf", "Roboto-BoldItalic.ttf", "NotoSansArabic-Regular.ttf", "NotoColorEmoji.ttf", "DancingScript-Bold.ttf", "DancingScript-Regular.ttf", "SlateForOnePlus-Medium.ttf", "AndroidClock.ttf", "fonts.xml").map { java.io.File("/system/fonts/$it") }
        assertEquals(listOf("Dancing Script" to "file:/system/fonts/DancingScript-Regular.ttf", "Roboto" to "file:/system/fonts/Roboto-Regular.ttf", "Slate For One Plus" to "file:/system/fonts/SlateForOnePlus-Medium.ttf"), Fonts.choices(files).map { it.title to it.key })
    }

    @Test fun `every part of an icon's look is saved, and older ones still load`() {
        for (style in listOf(IconStyle(-1, 1.2f, 0xFF102030.toInt(), 315, true, false, Symbol.Clock.name), IconStyle(symbol = IconStyle.ORIGINAL, carry = true))) assertEquals(style, IconStyle.read(style.toString()))
        IconStyle(-1, shape = -2, inner = -3, joined = true).let { assertEquals(it, IconStyle.read(it.toString())) }
        assertEquals(IconStyle(-5, 1.5f), IconStyle.read("-5 1.5"))
        assertEquals(IconStyle(-5, 1.5f, angle = 90, carry = true), IconStyle.read("-5 1.5 none 90 false true auto"))
        assertEquals(IconStyle(), IconStyle.read("auto 1.0"))
    }

    @Test fun `basic apps are recognized, and brands are left alone`() {
        fun of(name: String) = Symbol.of("$name/.Main")
        for ((name, symbol) in mapOf(
            "com.oneplus.calculator" to Symbol.Calculator, "com.oplus.camera" to Symbol.Camera, "com.google.android.GoogleCamera" to Symbol.Camera, "com.coloros.gallery3d" to Symbol.Gallery,
            "com.google.android.deskclock" to Symbol.Clock, "com.sec.android.app.clockpackage" to Symbol.Clock, "com.android.settings" to Symbol.Settings, "com.oneplus.filemanager" to Symbol.Files,
            "com.google.android.dialer" to Symbol.Phone, "com.google.android.apps.messaging" to Symbol.Messages, "com.google.android.contacts" to Symbol.Contacts, "com.google.android.calendar" to Symbol.Calendar,
            "com.oneplus.note" to Symbol.Notes, "com.coloros.soundrecorder" to Symbol.Recorder, "net.oneplus.weather" to Symbol.Weather,
        )) assertEquals(name, symbol, of(name))
        for (name in listOf("com.instagram.android", "com.spotify.music", "com.discord", "com.github.android", "com.anthropic.claude", "com.brave.browser", "com.revolut.revolut", "com.accuweather.android")) assertNull(name, of(name))
        assertNull(Symbol.of("file:camera.png"))
    }

    @Test fun `a freeze is noticed, but only in front and only after a while`() {
        val pulse = Pulse()
        assertNull(pulse.stuck(1_000_000))
        pulse.begin(1_000)
        assertNull(pulse.stuck(6_900))
        assertEquals("The launcher stopped responding", pulse.stuck(7_100))
        pulse.main = 20_000
        assertEquals("The screen stopped updating", pulse.stuck(20_100))
        pulse.frame = 20_000
        assertEquals("Animations stopped", pulse.stuck(20_100))
        pulse.page = 20_000
        assertNull(pulse.stuck(20_100))
        pulse.end()
        assertNull(pulse.stuck(99_000))
    }

    @Test fun `the crash log keeps the latest troubles until cleared`() {
        val folder = java.nio.file.Files.createTempDirectory("log").toFile()
        val log = CrashLog(java.io.File(folder, "new"))
        assertTrue(log.all().isEmpty())
        for (i in 1..35) log.add("Trouble $i", "line one\nline two", i.toLong())
        assertEquals(30, log.all().size)
        assertEquals(Trouble(35, "Trouble 35", "line one\nline two"), log.all().first())
        log.clear()
        assertTrue(log.all().isEmpty())
        folder.deleteRecursively()
    }

    @Test fun `see-through colors and gradients are kept, and plain ones stay readable for older versions`() {
        val glass = Blend(0xFF3366CC.toInt(), 0xFFCC3366.toInt(), 90).clear(.4f)
        assertEquals(glass, Blend.read(glass.toString()))
        assertEquals(.4f, glass.alpha, .01f)
        assertEquals(Blend(0xFF3366CC.toInt(), 0xFFCC3366.toInt(), 90), glass.solid)
        // Changing its colors, as vibrancy does, keeps it see-through.
        assertEquals(.4f, glass.vivid(1.4f).alpha, .01f)
        val folder = Tile.Folder("F", listOf(Tile.App("a")), glass)
        val field = Field().put(Cell(0, 0), folder).put(Cell(1, 0), Tile.Link("n", "https://a.com", glass)).paint(Cell(0, 2), glass).paint(Cell(0, 3), Blend(5))
            .placeWidget(setOf(Cell(-3, 0)), FieldItem.Widget(WidgetKind.Clock, listOf(Cell(0, 0)), glass, mapOf("plain" to "true")))!!.placeWidget(setOf(Cell(-3, 2)), FieldItem.Widget(WidgetKind.Clock, listOf(Cell(0, 0))))!!
        assertEquals(field, Field.fromJson(field.toJson()))
        assertEquals(5, Tile.Link("n", "https://a.com", 5).toJson().getInt("color"))
        assertEquals(Tile.Folder("F", emptyList(), Blend(7), "x"), Tile.fromJson(org.json.JSONObject("""{"folder":"F","tiles":[],"color":7,"id":"x"}""")))
    }

    @Test fun `palettes can be sent as text and found in lists and links`() {
        val own = Palette.of("My own", listOf(Blend(0xFF112233.toInt()), Blend(0xFF3366CC.toInt(), 0xFFCC3366.toInt(), 90), Blend(0xFFFFFFFF.toInt()).clear(.2f)))
        assertEquals(own, Palette.fromText("Look at this! " + own.toText()))
        for (palette in Palette.all) assertEquals(palette.name, palette.colors.map { it.second.toString() }, Palette.fromText(palette.toText())!!.colors.map { it.second.toString() })
        assertEquals(listOf(0xFF264653, 0xFF2A9D8F, 0xFFE9C46A).map { it.toInt() }, Palette.fromText("https://coolors.co/264653-2a9d8f-e9c46a")!!.colors.map { it.second.first })
        assertEquals(listOf(0xFF1A2B3C, 0xFFFFEE00).map { it.toInt() }, Palette.fromText("#1A2B3C, #ffee00")!!.colors.map { it.second.first })
        val gimp = Palette.fromText("GIMP Palette\nName: Dusk\nColumns: 2\n#\n 10  20 30\tDeep\n200 100  0\tRust\n")!!
        assertEquals("Dusk" to listOf(0xFF0A141E.toInt(), 0xFFC86400.toInt()), gimp.name to gimp.colors.map { it.second.first })
        for (none in listOf("", "hello there", "decade 1234567")) assertNull(none, Palette.fromText(none))
    }

    @Test fun `a folder is as many rings as it needs`() {
        assertEquals(listOf(1, 1, 2, 2, 3), listOf(0, 6, 7, 18, 19).map(::ringsFor))
        assertEquals(6, around(1).size)
        assertEquals(18, around(2).size)
        assertTrue(around(1).first().center.let { it.x > 0 && it.y < 0 })
    }
}
