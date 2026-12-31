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
    public void Ground_rises_up_the_screen_with_small_differences_along_each_row()
    {
        var t = new Terrain(1920, 1080, 62, default);
        float Height(int q, int r) { var c = new Cell(q, r); return t.Ground(c, c.Center.X * 62, c.Center.Y * 62) / t.Radius; }
        var rows = Enumerable.Range(-5, 11).Select(r => Enumerable.Range(-6, 13).Select(i => Height(i - r / 2, r)).ToArray()).ToArray();
        for (var i = 1; i < rows.Length; i++) Assert.True(rows[i - 1].Average() > rows[i].Average());
        Assert.All(rows, row => Assert.InRange(row.Max() - row.Min(), .05f, .5f));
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
    public void Paint_never_covers_a_tile()
    {
        var field = new Field().Put(new(1, 0), Word);
        Assert.Same(field, field.Brush(new(1, 0), 0xFFFF0000));
        Assert.Equal(0xFFFF0000, field.Brush(new(0, 1), 0xFFFF0000).Paint(new(0, 1)));
        Assert.Empty(new Field().Brush(new(0, 1), 1).Brush(new(0, 1), null).Items);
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

    [Fact]
    public void A_full_icon_covers_its_hexagon_and_a_thin_one_gets_a_plate()
    {
        SKBitmap Icon(Action<SKCanvas, SKPaint> draw)
        {
            var icon = new SKBitmap(256, 256);
            using var canvas = new SKCanvas(icon);
            canvas.Clear(SKColors.Transparent);
            using var paint = new SKPaint { Color = new(0, 90, 220), IsAntialias = true };
            draw(canvas, paint);
            return icon;
        }
        SKColor At(Art art, int x, int y) { using var b = SKBitmap.FromImage(art.Image); return b.GetPixel(x, y); }
        var square = Art.FromIcon(Icon((c, p) => c.DrawRoundRect(20, 20, 216, 216, 30, 30, p)));
        Assert.Equal(new SKColor(0, 90, 220), At(square, 128, 8)); // The very tip of the hexagon.
        var bar = Art.FromIcon(Icon((c, p) => c.DrawRect(110, 20, 36, 216, p)));
        Assert.NotEqual(At(bar, 128, 128), At(bar, 40, 128));
        Assert.Equal(255, At(bar, 40, 128).Alpha);
    }

    [Fact]
    public void A_small_icon_in_a_big_frame_is_noticed()
    {
        SKBitmap Icon(int size)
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
        Assert.True(Art.IsPadded(Icon(32)));
        Assert.True(Art.IsPadded(Icon(48)));
        Assert.False(Art.IsPadded(Icon(200)));
    }
}
