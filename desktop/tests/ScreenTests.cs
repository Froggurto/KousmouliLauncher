using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using SkiaSharp;
using WorkspaceHub;
using Xunit;

[assembly: AvaloniaTestApplication(typeof(Setup))]

public static class Setup
{
    public static AppBuilder BuildAvaloniaApp() => AppBuilder.Configure<App>().UseSkia().UseHeadless(new() { UseHeadlessDrawing = false });
}

public class ScreenTests
{
    static readonly string Pictures = Environment.GetEnvironmentVariable("PICTURES") ?? Path.Combine(Path.GetTempPath(), "workspacehub-pictures");
    readonly SamplePlatform _platform = new();
    readonly string _file = Path.Combine(Directory.CreateTempSubdirectory().FullName, "hub.json");

    static readonly (string Name, int Q, int R)[] Home =
    [
        ("Google Chrome", 0, -1), ("Spotify", 1, -1), ("Discord", -1, 0), ("Unity Hub", 1, 0), ("Visual Studio Code", 0, 1),
        ("Steam", 5, -3), ("OBS Studio", 6, -3), ("Blender", 5, -2), ("Word", -3, -3), ("Excel", -4, -2), ("Outlook", -3, -2), ("Photos", -6, 3), ("Paint", -5, 3), ("Terminal", 2, 3), ("Notepad", 3, 3), ("Zoom", 3, 2),
    ];

    static Hub Filled()
    {
        var hub = new Hub();
        foreach (var (name, q, r) in Home) hub.Fields[Hub.Home] = hub.Fields[Hub.Home].Put(new(q, r), SamplePlatform.App(name));
        hub.Fields[Hub.Home] = hub.Fields[Hub.Home].Put(new(-1, 1), new(TileKind.Path, "Desktop files", "/tmp", 0xFF3E8EF0));
        hub.Workspaces.Add(new("games", "Games"));
        hub.Fields["games"] = new();
        return hub;
    }

    MainWindow Start(Hub? hub = null, int width = 1920, int height = 1032)
    {
        hub?.Save(_file);
        var window = new MainWindow(_platform, _file, plainWindow: true) { Width = width, Height = height };
        window.Show();
        Settle(window);
        return window;
    }

    static void Settle(MainWindow window, int frames = 0)
    {
        for (var i = 0; i < frames; i++) window.View.Step(1 / 60f);
        Dispatcher.UIThread.RunJobs();
        AvaloniaHeadlessPlatform.ForceRenderTimerTick();
        Dispatcher.UIThread.RunJobs();
    }

    static void Snap(MainWindow window, string name)
    {
        Settle(window);
        Directory.CreateDirectory(Pictures);
        window.CaptureRenderedFrame()!.Save(Path.Combine(Pictures, name + ".png"));
    }

    static void Click(MainWindow window, Point at, MouseButton button = MouseButton.Left)
    {
        window.MouseMove(at);
        window.MouseDown(at, button);
        window.MouseUp(at, button);
        Settle(window);
    }

    [AvaloniaFact]
    public void Home_opens_what_you_click()
    {
        var window = Start(Filled());
        Snap(window, "home");
        Click(window, window.View.PointOf(new(1, -1)));
        Assert.Equal("Spotify", Assert.Single(_platform.OpenedTiles).Name);
        window.MouseMove(window.View.PointOf(new(5, -3)));
        Settle(window, 60);
        Snap(window, "home-pointing");
    }

    [AvaloniaFact]
    public void Every_visible_tile_can_be_hit_where_it_is_drawn_even_while_leaning()
    {
        var window = Start(Filled());
        window.MouseMove(new(1800, 150));
        Settle(window, 40);
        foreach (var (cell, _) in window.View.Field.Items) Assert.Equal(cell, window.View.CellAt(window.View.PointOf(cell)));
    }

    [AvaloniaFact]
    public void It_leans_toward_the_mouse_then_comes_to_rest()
    {
        var window = Start(Filled());
        var still = window.View.PointOf(new(1, 0));
        window.MouseMove(new(1700, 200));
        window.View.Step(.1f);
        Assert.True(window.View.Moving);
        Assert.NotEqual(still, window.View.PointOf(new(1, 0)));
        for (var i = 0; i < 600; i++) window.View.Step(1 / 60f);
        Assert.False(window.View.Moving); // Nothing left to draw, so it costs nothing.
    }

    [AvaloniaFact]
    public void Paused_means_no_movement_but_clicks_still_work()
    {
        var window = Start(Filled());
        var still = window.View.PointOf(new(1, 0));
        window.TogglePause();
        window.MouseMove(new(1700, 200));
        Settle(window, 10);
        Assert.False(window.View.Moving);
        Assert.Equal(still, window.View.PointOf(new(1, 0)));
        Click(window, still);
        Assert.Equal("Unity Hub", Assert.Single(_platform.OpenedTiles).Name);
        window.TogglePause();
        Assert.False(window.View.Paused);
    }

    [AvaloniaFact]
    public void It_pauses_by_itself_and_resumes_unless_you_paused_it()
    {
        var window = Start(Filled());
        _platform.Reason = "Covered by an app";
        window.Watch();
        Assert.True(window.View.Paused);
        _platform.Reason = null;
        window.Watch();
        Assert.False(window.View.Paused);
        window.TogglePause();
        window.Watch();
        Assert.True(window.View.Paused);
    }

    [AvaloniaFact]
    public void Right_click_an_empty_hexagon_search_and_enter_adds_the_app()
    {
        var window = Start(new Hub());
        Snap(window, "home-empty");
        Click(window, window.View.PointOf(new(1, 0)), MouseButton.Right);
        Assert.NotNull(window.GalleryView);
        Settle(window);
        Snap(window, "all-apps");
        window.KeyTextInput("vsc");
        Settle(window);
        Assert.Single(window.GalleryView!.Field.Items);
        window.KeyPressQwerty(PhysicalKey.Enter, RawInputModifiers.None);
        Settle(window);
        Assert.Equal("Visual Studio Code", window.View.Field.Tile(new(1, 0))?.Name);
        Assert.Equal("Visual Studio Code", Hub.Load(_file)!.Fields[Hub.Home].Tile(new(1, 0))?.Name);
        window.KeyPressQwerty(PhysicalKey.Z, RawInputModifiers.Control);
        Assert.Empty(window.View.Field.Items);
    }

    [AvaloniaFact]
    public void Clicking_an_app_in_the_gallery_adds_it()
    {
        var window = Start(new Hub());
        Click(window, window.View.PointOf(new(0, 1)), MouseButton.Right);
        Settle(window);
        var gallery = window.GalleryView!;
        foreach (var each in gallery.Field.Items.Keys) Assert.InRange(gallery.PointOf(each).X, 60, 1860);
        var (cell, item) = gallery.Field.Items.First(i => i.Value.Tile!.Name == "Steam");
        Click(window, gallery.TranslatePoint(gallery.PointOf(cell), window)!.Value);
        Assert.Equal(item.Tile, window.View.Field.Tile(new(0, 1)));
    }

    [AvaloniaFact]
    public void Dragging_moves_a_tile()
    {
        var window = Start(Filled());
        Point from = window.View.PointOf(new(2, 3)), to = window.View.PointOf(new(0, 3));
        window.MouseMove(from);
        window.MouseDown(from, MouseButton.Left);
        for (var i = 1; i <= 10; i++) window.MouseMove(from + (to - from) * i / 10);
        Snap(window, "dragging");
        window.MouseUp(to, MouseButton.Left);
        Settle(window);
        Assert.Equal("Terminal", window.View.Field.Tile(new(0, 3))?.Name);
        Assert.Null(window.View.Field.Tile(new(2, 3)));
        Assert.Empty(_platform.OpenedTiles);
    }

    [AvaloniaFact]
    public void Painting_a_stroke_leaves_no_gaps_and_undoes_in_one_step()
    {
        var window = Start(new Hub());
        window.View.Painting = true;
        Point from = window.View.PointOf(new(-3, 2)), to = window.View.PointOf(new(3, 2));
        window.MouseMove(from);
        window.MouseDown(from, MouseButton.Left);
        window.MouseMove(to);
        window.MouseUp(to, MouseButton.Left);
        Settle(window);
        for (var q = -3; q <= 3; q++) Assert.NotNull(window.View.Field.Paint(new(q, 2)));
        Snap(window, "painting");
        window.KeyPressQwerty(PhysicalKey.Z, RawInputModifiers.Control);
        Assert.Empty(window.View.Field.Items);
    }

    [AvaloniaFact]
    public void An_app_with_a_workspace_opens_over_it()
    {
        var hub = Filled();
        hub.Fields[Hub.Home] = hub.Fields[Hub.Home].Put(new(1, 0), SamplePlatform.App("Steam") with { Workspace = "games" });
        hub.Fields["games"] = new Field().Put(new(0, 0), SamplePlatform.App("Discord"));
        var window = Start(hub);
        Click(window, window.View.PointOf(new(1, 0)));
        Assert.Equal("Steam", Assert.Single(_platform.OpenedTiles).Name);
        Assert.Equal("Discord", window.View.Field.Tile(default)?.Name);
        Assert.False(window.View.Home);
        window.KeyPressQwerty(PhysicalKey.Escape, RawInputModifiers.None);
        Assert.True(window.View.Home);
    }

    [AvaloniaFact]
    public void Typing_on_the_desktop_searches_and_enter_opens()
    {
        var window = Start(Filled());
        window.View.Focus();
        window.KeyTextInput("b");
        Settle(window);
        window.KeyTextInput("lend");
        Settle(window);
        window.KeyPressQwerty(PhysicalKey.Enter, RawInputModifiers.None);
        Assert.Equal("Blender", Assert.Single(_platform.OpenedTiles).Name);
        Assert.Null(window.GalleryView);
    }

    [AvaloniaFact]
    public void Menu_settings_and_a_picture_background_draw()
    {
        var picture = Path.Combine(Path.GetDirectoryName(_file)!, "dusk.png");
        using (var surface = SKSurface.Create(new SKImageInfo(1920, 1080)))
        {
            using var paint = new SKPaint { IsAntialias = true, Shader = SKShader.CreateLinearGradient(new(0, 0), new(0, 1080), [new(28, 44, 92), new(150, 84, 130), new(244, 150, 96)], [0, .55f, 1], SKShaderTileMode.Clamp) };
            surface.Canvas.DrawRect(0, 0, 1920, 1080, paint);
            paint.Shader = null;
            foreach (var (y, color) in new[] { (700f, new SKColor(88, 58, 104)), (820f, new SKColor(52, 38, 76)), (940f, new SKColor(26, 22, 46)) })
            {
                using var hills = new SKPath();
                hills.MoveTo(0, 1080);
                for (var x = 0; x <= 1920; x += 20) hills.LineTo(x, y + MathF.Sin(x / 210f + y) * 60 + MathF.Sin(x / 83f + y) * 18);
                hills.LineTo(1920, 1080);
                paint.Color = color;
                surface.Canvas.DrawPath(hills, paint);
            }
            using var file = File.Create(picture);
            surface.Snapshot().Encode(SKEncodedImageFormat.Png, 100).SaveTo(file);
        }
        var hub = Filled();
        hub.Settings = hub.Settings with { Background = Background.Picture, Picture = picture, Dim = .1 };
        var window = Start(hub);
        window.MouseMove(window.View.PointOf(new(1, 0)));
        Settle(window, 60);
        Snap(window, "picture");
        window.OpenMenu();
        Snap(window, "menu");
        window.OpenSettings();
        Snap(window, "settings");
    }

    [AvaloniaFact]
    public void Home_tiles_stay_clear_of_the_bar_on_a_small_screen()
    {
        var window = Start(Filled(), 1000, 600);
        foreach (var (cell, _) in window.View.Field.Items)
        {
            var at = window.View.PointOf(cell);
            Assert.InRange(at.Y, 52 + 20, 600);
            Assert.InRange(at.X, 0, 1000);
        }
        Assert.Null(window.View.CellAt(new(500, 40)));
    }

    [AvaloniaTheory]
    [InlineData(1280, 720)]
    [InlineData(3440, 1392)]
    public void Other_screen_sizes_draw(int width, int height) => Snap(Start(Filled(), width, height), $"home-{width}");
}
