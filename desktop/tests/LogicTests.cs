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
}
