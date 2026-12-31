using SkiaSharp;
using WorkspaceHub;
using Xunit;

public class LogicTests
{
    static readonly Tile Word = SamplePlatform.App("Word"), Steam = SamplePlatform.App("Steam");

    [Fact]
    public void Every_point_finds_the_hexagon_it_is_in()
    {
        for (var q = -6; q <= 6; q++) for (var r = -6; r <= 6; r++)
            foreach (var corner in Hex.Corners)
            {
                var cell = new Cell(q, r);
                Assert.Equal(cell, Cell.Nearest(new(cell.Center.X + corner.X * .8f, cell.Center.Y + corner.Y * .8f)));
            }
    }

    [Fact]
    public void Ground_is_flat_until_you_raise_it()
    {
        var cells = Enumerable.Range(-5, 11).SelectMany(r => Enumerable.Range(-6, 13).Select(q => new Cell(q, r))).ToList();
        float[] Heights(float climb) { var t = new Terrain(1920, 1080, 62, default, climb); return [.. cells.Select(c => t.Ground(c, c.Center.X * 62, c.Center.Y * 62) / t.Radius)]; }
        Assert.Single(Heights(0).Distinct());
        var raised = Heights(1);
        Assert.True(raised.Take(13).Average() > raised.TakeLast(13).Average());
        Assert.Equal(0, new Settings().Rise);
    }

    [Fact]
    public void Moving_onto_a_tile_trades_places_and_undo_is_possible()
    {
        var field = new Field().Put(new(1, 0), Word).Put(new(2, 0), Steam);
        var after = field.Move(new(1, 0), new(2, 0));
        Assert.Equal(Steam, after.Tile(new(1, 0)));
        Assert.Equal(Word, after.Tile(new(2, 0)));
        Assert.Equal(Word, field.Tile(new(1, 0)));
        Assert.Same(field, field.Move(new(5, 5), new(1, 0)));
    }

    [Fact]
    public void Paint_lies_under_a_tile_and_stays_when_the_tile_goes()
    {
        Cell here = new(1, 0), there = new(3, 0);
        var field = new Field().Put(here, Word).Brush(here, 0xFFFF0000);
        Assert.Equal((Word, 0xFFFF0000u), (field.Tile(here)!, field.Paint(here)!.Value));
        Assert.Equal((Steam, 0xFFFF0000u), (field.Put(here, Steam).Tile(here)!, field.Put(here, Steam).Paint(here)!.Value));
        var moved = field.Move(here, there);
        Assert.Equal((null, 0xFFFF0000u), (moved.Tile(here), moved.Paint(here)!.Value));
        Assert.Equal((Word, null), (moved.Tile(there), moved.Paint(there)));
        Assert.Equal(Word, field.Brush(here, null).Tile(here));
        Assert.Empty(field.Remove(here).Brush(here, null).Items);
        Assert.Same(field, field.Brush(here, 0xFFFF0000));
    }

    [Fact]
    public void What_version_0_1_saved_still_loads_and_becomes_flat()
    {
        var hub = Hub.FromJson("""{"Version":1,"Settings":{"Background":"Black","Dim":0.35,"HexSize":70,"Slope":2.3,"ActAsDesktop":true},"Workspaces":[{"Id":"w","Name":"Games"}],"Fields":{"home":[{"Q":1,"R":0,"Tile":{"Kind":"App","Name":"Steam","Target":"steam","Color":4281349435}},{"Q":2,"R":0,"Paint":4294901760}],"w":[]}}""");
        Assert.Equal((70, 0), (hub.Settings.HexSize, hub.Settings.Rise));
        Assert.Equal(("Steam", 1.0, null), (hub.Fields["home"].Tile(new(1, 0))!.Name, hub.Fields["home"].Tile(new(1, 0))!.Size, hub.Fields["home"].Tile(new(1, 0))!.Picture));
        Assert.Equal(4294901760, hub.Fields["home"].Paint(new(2, 0)));
    }

    [Theory]
    [InlineData("Command Prompt")] [InlineData("Node.js")] [InlineData("Node.js command prompt")] [InlineData("Install Additional Tools for Node.js")]
    [InlineData("Windows PowerShell ISE")] [InlineData("Git Bash")] [InlineData("IDLE (Python 3.12 64-bit)")] [InlineData("Python 3.12 Module Docs (64-bit)")]
    [InlineData("Anaconda Prompt")] [InlineData("Registry Editor")] [InlineData("7-Zip Help")] [InlineData("Event Viewer")] [InlineData("Developer PowerShell for VS 2022")] [InlineData("ODBC Data Sources (64-bit)")]
    public void Consoles_and_system_tools_are_hidden(string name) => Assert.True(AppList.IsTool(new(TileKind.App, name, "some.id")));

    [Theory]
    [InlineData("Steam")] [InlineData("Discord")] [InlineData("NVIDIA Control Panel")] [InlineData("Idle Champions")] [InlineData("Visual Studio Code")] [InlineData("Unity Hub")]
    [InlineData("Calculator")] [InlineData("Settings")] [InlineData("File Explorer")] [InlineData("Helldivers 2")] [InlineData("Shell Shockers")] [InlineData("Rust")] [InlineData("Task Manager")]
    [InlineData("Hell Let Loose")] [InlineData("Portal 2")] [InlineData("Google Chrome")] [InlineData("Photos")] [InlineData("R.E.P.O.")]
    public void Everyday_apps_and_games_are_kept(string name) => Assert.False(AppList.IsTool(new(TileKind.App, name, "steam://rungameid/1")));

    [Fact]
    public void A_page_names_its_icons_and_the_largest_comes_first()
    {
        var links = SiteIcon.Links("""
            <link rel="stylesheet" href="a.css"><link rel="icon" href="/small.png" sizes="32x32"><link rel='mask-icon' href='/m.png'>
            <LINK REL="icon" type="image/svg+xml" href="/v.svg"><link href="big.png?a=1&amp;b=2" rel="shortcut icon" sizes=192x192><link rel="apple-touch-icon" href="//cdn.example.com/t.png">
            """, new("https://example.com/shop/"));
        Assert.Equal(["https://example.com/shop/big.png?a=1&b=2", "https://cdn.example.com/t.png", "https://example.com/small.png"], links.Select(l => l.ToString()));
    }

    [Fact]
    public void Everything_is_remembered()
    {
        var file = Path.Combine(Directory.CreateTempSubdirectory().FullName, "new", "hub.json");
        Assert.Null(Hub.Load(file));
        var hub = new Hub { Settings = new() { Background = Background.Picture, Picture = "a.png", HexSize = 80 } };
        hub.Workspaces.Add(new("w", "Games"));
        hub.Fields["w"] = new Field().Put(new(-2, 3), Steam with { Workspace = "w" }).Brush(new(4, 4), 0xFF00FF00);
        hub.Save(file);
        var back = Hub.Load(file)!;
        Assert.Equal(hub.Settings, back.Settings);
        Assert.Equal(hub.Workspaces, back.Workspaces);
        Assert.Equal(hub.Fields["w"].Items.OrderBy(i => i.Key.Q), back.Fields["w"].Items.OrderBy(i => i.Key.Q));
    }

    [Fact]
    public void A_damaged_file_is_set_aside()
    {
        var folder = Directory.CreateTempSubdirectory().FullName;
        File.WriteAllText(Path.Combine(folder, "hub.json"), "{oops");
        Assert.Null(Hub.Load(Path.Combine(folder, "hub.json")));
        Assert.Equal("{oops", File.ReadAllText(Assert.Single(Directory.GetFiles(folder))));
    }

    [Fact]
    public void The_app_list_leaves_out_what_is_not_an_app()
    {
        Tile T(string name, string target) => new(TileKind.App, name, target);
        var apps = AppList.Clean([T("word", "b"), T("Excel", "a"), T("Excel", "a"), T("Uninstall Foo", "u"), T("Foo site", "https://foo.com"), T("Help", @"{X}\help.chm"), T("", "n")]);
        Assert.Equal(["Excel", "word"], apps.Select(a => a.Name));
    }

    [Theory]
    [InlineData("word", "Word,WordPad,Keyword Tool")]
    [InlineData("vsc", "Visual Studio Code")]
    [InlineData("code vis", "Visual Studio Code")]
    [InlineData("cafe", "Café")]
    [InlineData("zzz", "")]
    public void Search_puts_the_closest_name_first(string query, string expected)
    {
        var apps = new[] { "Visual Studio Code", "Word", "WordPad", "Keyword Tool", "Café" }.Select(SamplePlatform.App).ToList();
        Assert.Equal(expected, string.Join(",", AppList.Search(apps, query).Select(a => a.Name)));
    }

    [Theory]
    [InlineData(1)] [InlineData(7)] [InlineData(30)] [InlineData(160)]
    public void Every_app_gets_its_own_hexagon_inside_the_space(int count)
    {
        var (field, size) = AppList.Honeycomb([.. Enumerable.Range(0, count).Select(i => SamplePlatform.App("App " + i))], 1200, 600, 88);
        Assert.Equal(count, field.Items.Count);
        Assert.All(field.Items.Keys, c => Assert.True(Math.Abs(c.Center.X * size) <= 660 && Math.Abs(c.Center.Y * size) <= 300, $"{c}"));
    }

    static SKBitmap Icon(Action<SKCanvas, SKPaint> draw)
    {
        var icon = new SKBitmap(256, 256);
        using var canvas = new SKCanvas(icon);
        canvas.Clear(SKColors.Transparent);
        using var paint = new SKPaint { Color = new(0, 90, 220), IsAntialias = true };
        draw(canvas, paint);
        return icon;
    }

    [Fact]
    public void No_icon_is_cut_off_by_the_hexagon()
    {
        var red = new SKColor(230, 30, 30);
        // The marks sit in the corners and ends of the icon, where a hexagon would cut first.
        SKRect[] square = [new(20, 20, 40, 40), new(216, 216, 236, 236), new(216, 20, 236, 40), new(20, 216, 40, 236)], wide = [new(8, 118, 28, 138), new(228, 118, 248, 138)], tall = [new(118, 4, 138, 24), new(118, 232, 138, 252)];
        foreach (var marks in new[] { square, wide, tall })
        {
            using var icon = Icon((c, p) => { var all = marks.Aggregate(SKRect.Union); c.DrawRect(all, p); p.Color = red; p.IsAntialias = false; foreach (var m in marks) c.DrawRect(m, p); });
            using var made = SKBitmap.FromImage(Logo.FromIcon(icon)!.At(1).Image);
            int seen = 0, cut = 0;
            for (var y = 0; y < 256; y++) for (var x = 0; x < 256; x++)
            {
                var c = made.GetPixel(x, y);
                if (c.Red < 180 || c.Blue > 80) continue;
                seen++;
                if (!Hex.Contains(new((x - 127.5f) / 128, (y - 127.5f) / 128), 1)) cut++;
            }
            Assert.True(seen > 100);
            Assert.Equal(0, cut);
        }
    }

    [Fact]
    public void Each_logo_has_its_own_size_and_sides_take_the_color_beside_them()
    {
        using var icon = Icon((c, p) => { c.DrawRect(0, 0, 128, 256, p); p.Color = new(240, 200, 0); c.DrawRect(128, 0, 128, 256, p); });
        var logo = Logo.FromIcon(icon)!;
        int Blue(double size) { using var b = SKBitmap.FromImage(logo.At(size).Image); return b.Pixels.Count(c => c.Blue > 200 && c.Red < 20); }
        Assert.True(Blue(.6) < Blue(1) && Blue(1) < Blue(1.4));
        var edge = logo.At(1.6).Edge;
        var left = Enumerable.Range(0, edge.Length).MinBy(i => Hex.Outline[i].X);
        var right = Enumerable.Range(0, edge.Length).MaxBy(i => Hex.Outline[i].X);
        Assert.True(edge[left].Blue > edge[left].Red);
        Assert.True(edge[right].Red > edge[right].Blue);
    }

    [Fact]
    public void Outlines_follow_the_picture_behind_them()
    {
        using var picture = new SKBitmap(1600, 900);
        using (var canvas = new SKCanvas(picture)) { canvas.Clear(new(120, 20, 20)); canvas.DrawRect(800, 0, 800, 900, new() { Color = new(150, 190, 255) }); }
        using var image = SKImage.FromBitmap(picture);
        var look = Look.From(picture, 0).On(image, 0, 16 / 9.0);
        SKColor left = look.Outline(100, 400, 1600, 900), right = look.Outline(1500, 400, 1600, 900);
        Assert.True(left.Red > left.Blue && Look.Light(left) > Look.Light(new(120, 20, 20))); // Lighter red on dark red.
        Assert.True(right.Blue > right.Red && Look.Light(right) < Look.Light(new(150, 190, 255))); // Darker blue on light blue.
    }

    [Fact]
    public void A_small_icon_in_a_big_frame_is_noticed()
    {
        SKBitmap Framed(int size)
        {
            var icon = new SKBitmap(256, 256);
            using var canvas = new SKCanvas(icon);
            canvas.Clear(SKColors.Transparent);
            using var frame = new SKPaint { Color = SKColors.Gray, Style = SKPaintStyle.Stroke };
            canvas.DrawRect(1, 1, 253, 253, frame);
            using var fill = new SKPaint { Color = SKColors.Red };
            canvas.DrawRect(128 - size / 2, 128 - size / 2, size, size, fill);
            return icon;
        }
        Assert.True(Logo.IsPadded(Framed(32)));
        Assert.True(Logo.IsPadded(Framed(48)));
        Assert.False(Logo.IsPadded(Framed(200)));
    }

    /// <summary>Asks real websites, so it only runs where ONLINE is set.</summary>
    [Fact]
    public async Task Real_sites_give_their_icon()
    {
        if (Environment.GetEnvironmentVariable("ONLINE") == null) return;
        var found = new List<string>();
        foreach (var site in new[] { "https://github.com/", "https://www.youtube.com/", "https://www.wikipedia.org/", "https://store.steampowered.com/", "https://claude.ai/" })
        {
            using var icon = await SiteIcon.Find(site);
            found.Add($"{site} {(icon == null ? "none" : $"{icon.Width}x{icon.Height}")}");
            if (icon != null && Environment.GetEnvironmentVariable("PICTURES") is { } folder)
                using (var file = File.Create(Path.Combine(Directory.CreateDirectory(folder).FullName, new Uri(site).Host + ".png")))
                using (var data = Logo.FromPicture(icon)!.At(1).Image.Encode(SKEncodedImageFormat.Png, 100)) data.SaveTo(file);
        }
        if (Environment.GetEnvironmentVariable("PICTURES") is { } kept) File.WriteAllText(Path.Combine(Directory.CreateDirectory(kept).FullName, "sites.txt"), "SITES " + string.Join(", ", found));
        Assert.True(found.Count(f => f.EndsWith("none")) <= 1, string.Join(", ", found));
    }

    static SKColor Side(Logo logo) { using var b = SKBitmap.FromImage(logo.At(1).Image); return b.GetPixel(36, 90); }
    static SKColor Tip(Logo logo) { using var b = SKBitmap.FromImage(logo.At(1).Image); return b.GetPixel(128, 6); }

    [Fact]
    public void Space_around_a_logo_gets_the_logos_own_color()
    {
        SKColor green = new(30, 215, 96), blue = new(0, 90, 220);
        // A round logo that is mostly one color with something inside it carries on in that color.
        using var round = Icon((c, p) => { p.Color = green; c.DrawCircle(128, 128, 120, p); p.Color = SKColors.Black; c.DrawRect(70, 100, 116, 48, p); });
        var same = Tip(Logo.FromIcon(round)!);
        Assert.True(Math.Abs(same.Red - green.Red) + Math.Abs(same.Green - green.Green) + Math.Abs(same.Blue - green.Blue) < 6, $"{same}");
        // Several colors: a darker shade of the main one.
        using var mixed = Icon((c, p) => { p.Color = new(219, 68, 55); c.DrawCircle(128, 90, 70, p); p.Color = new(244, 180, 0); c.DrawCircle(80, 170, 60, p); p.Color = new(15, 157, 88); c.DrawCircle(176, 170, 60, p); });
        var around = Tip(Logo.FromIcon(mixed)!);
        Assert.True(Look.Light(around) < .3f && Math.Max(around.Red, Math.Max(around.Green, around.Blue)) > 40, $"{around}");
        // A plain shape would vanish in its own color, so it gets a darker shade, and a black one a light place.
        using var cross = Icon((c, p) => { c.DrawRect(110, 40, 36, 176, p); c.DrawRect(70, 110, 116, 36, p); });
        var dark = Side(Logo.FromIcon(cross)!);
        Assert.True(dark.Blue > dark.Red && Look.Light(dark) < Look.Light(blue) - .1f, $"{dark}");
        using var black = Icon((c, p) => { p.Color = SKColors.Black; c.DrawRect(110, 40, 36, 176, p); c.DrawRect(70, 110, 116, 36, p); });
        Assert.True(Look.Light(Side(Logo.FromIcon(black)!)) > .6f);
    }

    [Fact]
    public void A_chosen_fill_replaces_the_automatic_one()
    {
        using var icon = Icon((c, p) => c.DrawCircle(128, 128, 100, p));
        var logo = Logo.FromIcon(icon)!;
        using var b = SKBitmap.FromImage(logo.At(1, 0xFFFF00FF).Image);
        Assert.Equal(new SKColor(255, 0, 255), b.GetPixel(128, 6));
        Assert.Equal(new SKColor(0, 90, 220), b.GetPixel(128, 128));
        Assert.Contains(logo.Colors(), c => c.Red < 6 && Math.Abs(c.Green - 90) < 6 && Math.Abs(c.Blue - 220) < 6);
    }

    [Fact]
    public void Widgets_keep_their_place_and_nothing_else_gets_in()
    {
        var clock = new Widget(WidgetKind.Clock);
        var field = new Field().Put(new(4, 0), Word).Place(new(0, 0), clock);
        Assert.Equal(new Cell(0, 0), field.WidgetAt(new(1, 0)));
        Assert.Same(field, field.Put(new(1, 0), Steam));
        Assert.Same(field, field.Place(new(3, 0), clock));
        Assert.Same(field, field.Move(new(4, 0), new(1, 0)));
        Assert.Same(field, field.Move(new(0, 0), new(3, 0)));
        var moved = field.Move(new(1, 0), new(0, 3));
        Assert.Equal(new Cell(-1, 3), moved.WidgetAt(new(0, 3)));
        Assert.Null(moved.WidgetAt(new(1, 0)));
        Assert.Empty(moved.Remove(new(0, 3)).Widgets);
        Assert.Equal(0xFF00FF00, field.Brush(new(1, 0), 0xFF00FF00).Remove(new(1, 0)).Paint(new(1, 0)));
    }

    [Fact]
    public void Widgets_and_fills_are_remembered()
    {
        var hub = new Hub();
        hub.Fields[Hub.Home] = new Field().Put(new(5, 0), Word with { Fill = 0xFF123456 }).Place(new(-1, 2), new Widget(WidgetKind.Note).With("text", "Milk") with { Color = 0xFFE5484D });
        var back = Hub.FromJson(hub.ToJson()).Fields[Hub.Home];
        Assert.Equal(0xFF123456, back.Tile(new(5, 0))!.Fill);
        var note = back.Widgets[new(-1, 2)];
        Assert.Equal((WidgetKind.Note, "Milk", 0xFFE5484Du), (note.Kind, note["text"], note.Color!.Value));
        Assert.Equal(new Widget(WidgetKind.Note).Shape.ToArray(), note.Shape.ToArray());
    }

    [Fact]
    public void Areas_know_what_touches_and_what_is_closed_in()
    {
        var ring = Enumerable.Range(0, 6).Select(i => default(Cell).Next(i)).ToHashSet();
        Assert.True(Area.Joined(ring));
        Assert.Equal([default(Cell)], Area.Holes(ring));
        Assert.False(Area.Joined(new HashSet<Cell> { new(0, 0), new(2, 0) }));
        // One hexagon has the six rounded corners of any other, and a joined pair is one shape around both.
        Assert.Equal(Hex.Outline.Length, Area.Outline([default], .1f).Length);
        var pair = Area.Outline([default, new(1, 0)], .1f);
        Assert.InRange(pair.Max(p => p.X) - pair.Min(p => p.X), 2 * Hex.Root3 - .25f, 2 * Hex.Root3 - .15f);
    }

    [Theory]
    [InlineData("hexagon wallpapers", "https://duckduckgo.com/?q=hexagon%20wallpapers")] [InlineData("github.com/new", "https://github.com/new")]
    [InlineData("https://example.com/a", "https://example.com/a")] [InlineData("3.5", "https://duckduckgo.com/?q=3.5")] [InlineData("what is c#", "https://duckduckgo.com/?q=what%20is%20c%23")] [InlineData("javascript:alert(1)", "https://duckduckgo.com/?q=javascript%3Aalert%281%29")]
    public void The_search_bar_opens_addresses_and_searches_the_rest(string text, string address) => Assert.Equal(address, WidgetLogic.SearchAddress("DuckDuckGo", text));

    [Fact]
    public void Widget_words_are_right()
    {
        DateTime today = new(2027, 1, 1, 15, 0, 0);
        Assert.Equal(["Today", "1 day", "31 days", "1 day ago", null], new[] { "2027-01-01", "2027-01-02", "2027-02-01", "2026-12-31", "x" }.Select(d => WidgetLogic.Countdown(d, today)));
        Assert.Equal(.5f, WidgetLogic.CountdownShare("2026-12-31", "2027-01-02", today));
        var january = WidgetLogic.Month(today, DayOfWeek.Monday);
        Assert.Equal([0, 0, 0, 0, 1, 2, 3], january[0]);
        Assert.Equal(31, january.Max(r => r.Max()));
        Assert.Equal([new("Milk", true), new("Call Sam", false)], Job.Read(Job.Write([new("Milk", true), new("Call Sam", false)])));
        var w = Weather.Read("Oslo", """{"current":{"temperature_2m":-3.6,"weather_code":73},"daily":{"temperature_2m_max":[0.4],"temperature_2m_min":[-8.1]}}""");
        Assert.Equal(("Snow", "-4°", "26°"), (w.Words, Weather.Degrees(w.Now, false), Weather.Degrees(w.Now, true)));
    }

    [Fact]
    public async Task Real_weather_arrives()
    {
        if (Environment.GetEnvironmentVariable("ONLINE") == null) return;
        Assert.InRange((await Weather.Fetch("Paris"))!.Now, -40, 50);
        Assert.Null(await Weather.Fetch("zzqqxxyy"));
    }
}
