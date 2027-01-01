using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Avalonia.VisualTree;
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

    public ScreenTests() => MainWindow.AllowAnimation = false;

    static readonly (string Name, int Q, int R)[] Home =
    [
        ("Calculator", 0, 0), ("Google Chrome", 0, -1), ("Spotify", 1, -1), ("Discord", -1, 0), ("Unity Hub", 1, 0), ("Visual Studio Code", 0, 1),
        ("Steam", 5, -3), ("OBS Studio", 6, -3), ("Blender", 5, -2), ("Word", -3, -3), ("Excel", -4, -2), ("Outlook", -3, -2), ("Photos", -6, 3), ("Paint", -5, 3), ("Terminal", 2, 3), ("Notepad", 3, 3), ("Zoom", 3, 2),
    ];

    static Hub Filled()
    {
        var hub = new Hub();
        foreach (var (name, q, r) in Home) hub.Fields[Hub.Home] = hub.Fields[Hub.Home].Put(new(q, r), SamplePlatform.App(name));
        hub.Fields[Hub.Home] = hub.Fields[Hub.Home].Put(new(-1, 1), new(TileKind.Path, "Desktop files", Path.GetTempPath(), 0xFF3E8EF0));
        foreach (var (name, q, r) in new[] { ("Budget.xlsx", -7, 1), ("Notes.txt", -8, 2), ("Manual.pdf", -7, 2), ("Songs.zip", 5, 1) }) hub.Fields[Hub.Home] = hub.Fields[Hub.Home].Put(new(q, r), new(TileKind.Path, name, Path.Combine(Path.GetTempPath(), name)));
        hub.Fields[Hub.Home] = hub.Fields[Hub.Home].Put(new(5, 2), new(TileKind.Path, "Projects", Path.GetTempPath(), 0xFFF2C84B));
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

    /// <summary>The landscape alone, exactly as it stands in the middle of a movement.</summary>
    static void Draw(MainWindow window, string name)
    {
        using var surface = SkiaSharp.SKSurface.Create(new SkiaSharp.SKImageInfo((int)window.View.Bounds.Width, (int)window.View.Bounds.Height));
        window.View.DrawTo(surface.Canvas);
        using var image = surface.Snapshot();
        using var data = image.Encode();
        using var file = File.Create(Path.Combine(Directory.CreateDirectory(Pictures).FullName, name + ".png"));
        data.SaveTo(file);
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
    public void Clicking_sends_out_a_wave_that_ends_and_pausing_stops_it()
    {
        var window = Start(Filled());
        for (var i = 0; i < 6; i++) { window.MouseMove(new(300 + i * 100, 860)); }
        var middle = window.View.PointOf(default);
        window.MouseMove(middle);
        window.MouseDown(middle, MouseButton.Left);
        window.MouseUp(middle, MouseButton.Left);
        Assert.Equal("Calculator", Assert.Single(_platform.OpenedTiles).Name);
        // Each click above already played its whole wave, so these are started by hand to be seen halfway.
        window.View.RaiseWave(default, click: true);
        window.View.RaiseWave(new(6, 0), click: false);
        for (var i = 0; i < 20; i++) window.View.Step(1 / 60f);
        Draw(window, "wave");
        Settle(window, 600);
        Assert.Equal(0, window.View.Waves);
        Assert.False(window.View.Moving);
        window.View.RaiseWave(default, click: true);
        Assert.True(window.View.Waves > 0);
        window.TogglePause();
        Assert.Equal(0, window.View.Waves);
        window.MouseMove(new(300, 300));
        Assert.Equal(0, window.View.Waves);
    }

    [AvaloniaFact]
    public void Waves_stay_near_where_they_began()
    {
        var window = Start(new Hub());
        var view = window.View;
        float Most(int ring, Action start)
        {
            start();
            var most = 0f;
            for (var i = 0; i < 200 && view.Waves > 0; i++) { most = Math.Max(most, Math.Abs(view.CrestOn(new(ring, 0)))); view.Step(1 / 60f); }
            Assert.Equal(0, view.Waves);
            return most;
        }
        void Press() => view.RaiseWave(default, click: true);
        void Pass() => view.RaiseWave(default, click: false);
        Assert.True(Most(0, Press) > .5f && Most(2, Press) > .25f && Most(3, Press) > .1f, $"{Most(0, Press)} {Most(2, Press)} {Most(3, Press)}");
        Assert.Equal(0, Most(4, Press));
        Assert.True(Most(1, Pass) > .25f && Most(2, Pass) > .05f, $"{Most(1, Pass)} {Most(2, Pass)}");
        Assert.Equal(0, Most(3, Pass));
    }

    [AvaloniaFact]
    public void Shine_can_be_turned_off_and_stays_off()
    {
        var hub = WithWidgets();
        hub.Settings = hub.Settings with { Shine = false };
        hub.Save(_file);
        var loaded = Hub.Load(_file)!;
        Assert.False(loaded.Settings.Shine);
        var window = Start(loaded);
        Assert.False(window.View.Shine);
        Snap(window, "no-shine-widgets");
        var plain = Filled();
        plain.Settings = plain.Settings with { Shine = false };
        Snap(Start(plain), "no-shine");
    }

    [AvaloniaFact]
    public void Going_to_a_workspace_turns_one_screen_into_the_other()
    {
        MainWindow.AllowAnimation = true;
        try
        {
            var hub = Filled();
            if (hub.Workspaces.All(w => w.Id != "games")) hub.Workspaces.Add(new("games", "Games"));
            hub.Fields["games"] = new Field().Put(new(0, 0), SamplePlatform.App("Steam")).Put(new(1, 0), SamplePlatform.App("Blender")).Put(new(-1, 1), SamplePlatform.App("Spotify"));
            var window = Start(hub);
            window.View.Step(5);
            window.GoTo("games");
            for (var i = 1; i <= 5; i++)
            {
                window.View.Step(.1f);
                Draw(window, $"turn-{i}");
            }
            Assert.True(window.View.Moving);
            for (var i = 0; i < 300; i++) window.View.Step(1 / 60f);
            Assert.False(window.View.Moving);
            window.TogglePause();
            window.GoTo(Hub.Home);
            Assert.False(window.View.Moving);
        }
        finally { MainWindow.AllowAnimation = false; }
    }

    [AvaloniaFact]
    public void Painting_goes_under_apps()
    {
        var window = Start(Filled());
        window.View.Painting = true;
        window.View.BrushColor = 0xFFE5484D;
        foreach (var cell in new Cell[] { new(0, 0), new(1, 0), new(5, -3), new(6, -3), new(5, -2), new(6, -2), new(4, -2) }) Click(window, window.View.PointOf(cell));
        window.View.Painting = false;
        Assert.Equal(("Steam", 0xFFE5484Du), (window.View.Field.Tile(new(5, -3))!.Name, window.View.Field.Paint(new(5, -3))!.Value));
        Settle(window, 200);
        Snap(window, "painted-under");
    }

    [AvaloniaFact]
    public void Changing_one_logo_leaves_the_others()
    {
        var window = Start(Filled());
        window.SizeLogo(new(1, -1));
        window.KeyPressQwerty(PhysicalKey.ArrowRight, RawInputModifiers.None);
        Snap(window, "logo-size");
        Assert.True(window.View.Field.Tile(new(1, -1))!.Size > 1);
        Assert.All(window.View.Field.Items.Where(i => i.Key != new Cell(1, -1)), i => Assert.Equal(1, i.Value.Tile!.Size));
        window.KeyPressQwerty(PhysicalKey.Escape, RawInputModifiers.None);
        window.KeyPressQwerty(PhysicalKey.Z, RawInputModifiers.Control);
        Assert.Equal(1, window.View.Field.Tile(new(1, -1))!.Size);
    }

    static Button Named(MainWindow window, string text) => window.GetVisualDescendants().OfType<Button>().First(b => b.Content as string == text);

    static void Press(MainWindow window, string text)
    {
        var button = Named(window, text);
        Click(window, button.TranslatePoint(new(button.Bounds.Width / 2, button.Bounds.Height / 2), window)!.Value);
    }

    [AvaloniaFact]
    public void Tools_are_hidden_until_asked_for()
    {
        var window = Start(new Hub());
        Settle(window);
        Click(window, window.View.PointOf(default), MouseButton.Right);
        string[] Shown() => [.. window.GalleryView!.Field.Items.Values.Select(i => i.Tile!.Name)];
        for (var i = 0; i < 50 && Shown().Contains("Terminal"); i++) { Thread.Sleep(20); Settle(window); }
        Assert.DoesNotContain("Node.js command prompt", Shown());
        Assert.Contains("Steam", Shown());
        Press(window, "Show hidden");
        Assert.Equal(["Node.js command prompt", "Terminal"], Shown().Order());
        Snap(window, "hidden-apps");
    }

    [AvaloniaFact]
    public async Task A_website_can_get_its_own_icon()
    {
        _platform.Site = new(180, 180);
        using (var canvas = new SKCanvas(_platform.Site)) { canvas.Clear(new(255, 92, 0)); canvas.DrawCircle(90, 90, 50, new() { Color = SKColors.White, IsAntialias = true }); }
        var window = Start(new Hub());
        Click(window, window.View.PointOf(default), MouseButton.Right);
        Press(window, "Website");
        var boxes = window.GetVisualDescendants().OfType<TextBox>().ToArray();
        (boxes[0].Text, boxes[1].Text) = ("example.com", "Example");
        Press(window, "Find the site's icon");
        for (var i = 0; i < 100 && !Named(window, "Find the site's icon").IsEnabled; i++) { await Task.Delay(20); Settle(window); }
        Snap(window, "website");
        Press(window, "Add");
        var tile = window.View.Field.Tile(default)!;
        Assert.Equal(("Example", "https://example.com/"), (tile.Name, tile.Target));
        Assert.True(File.Exists(tile.Picture));
        for (var i = 0; i < 100 && !window.View.Logos.ContainsKey(tile.LogoKey); i++) { await Task.Delay(20); Settle(window); }
        Assert.True(window.View.Logos.ContainsKey(tile.LogoKey));
        Snap(window, "website-added");
    }

    [AvaloniaFact]
    public async Task The_bar_hides_and_comes_back_at_the_top()
    {
        var window = Start(Filled());
        async Task Until(bool shown) { for (var i = 0; i < 100 && window.BarShown != shown; i++) { await Task.Delay(50); Settle(window); } Assert.Equal(shown, window.BarShown); }
        window.MouseMove(new(900, 600));
        await Until(false);
        Snap(window, "bar-hidden");
        window.MouseMove(new(900, 1));
        await Until(true);
        window.MouseMove(new(900, 30)); // Still on the bar.
        await Task.Delay(900);
        Settle(window);
        Assert.True(window.BarShown);
        window.OpenMenu();
        window.MouseMove(new(900, 600));
        await Task.Delay(900);
        Settle(window);
        Assert.True(window.BarShown); // The menu belongs to it.
        window.KeyPressQwerty(PhysicalKey.Escape, RawInputModifiers.None);
        await Until(false);
    }

    [AvaloniaFact]
    public async Task Menus_move_in_and_out_unless_paused()
    {
        MainWindow.AllowAnimation = true;
        try
        {
            var window = Start(Filled());
            window.OpenMenu();
            var panel = window.GetVisualDescendants().OfType<Border>().First(b => b.Width == 320);
            Assert.True(panel.RenderTransform!.Value.M31 < -300);
            for (var i = 0; i < 60 && panel.RenderTransform.Value.M31 != 0; i++) { await Task.Delay(20); Settle(window); }
            Assert.Equal(0, panel.RenderTransform.Value.M31);
            window.CloseLayer();
            Assert.NotNull(panel.GetVisualRoot()); // On its way out.
            for (var i = 0; i < 60 && panel.GetVisualRoot() != null; i++) { await Task.Delay(20); Settle(window); }
            Assert.Null(panel.GetVisualRoot());
            window.TogglePause();
            window.OpenMenu();
            Assert.Equal(0, window.GetVisualDescendants().OfType<Border>().First(b => b.Width == 320).RenderTransform?.Value.M31 ?? 0);
        }
        finally { MainWindow.AllowAnimation = false; }
    }

    [AvaloniaFact]
    public void A_fill_color_can_be_taken_from_the_logo_typed_and_undone()
    {
        var window = Start(Filled());
        var steam = new Cell(5, -3);
        window.PickFill(steam);
        Settle(window);
        var code = window.GetVisualDescendants().OfType<TextBox>().First();
        code.Text = "#8E4EC6";
        Settle(window);
        Assert.Equal(0xFF8E4EC6, window.View.Field.Tile(steam)!.Fill);
        Snap(window, "fill-color");
        var picture = window.GetVisualDescendants().OfType<Image>().First();
        Click(window, picture.TranslatePoint(new(90, 20), window)!.Value);
        Assert.Equal(SamplePlatform.App("Steam").Color, window.View.Field.Tile(steam)!.Fill);
        Press(window, "Automatic");
        Assert.Null(window.View.Field.Tile(steam)!.Fill);
        Press(window, "Done");
    }

    static Hub WithWidgets()
    {
        var hub = Filled();
        var field = new Field();
        Widget W(WidgetKind kind) => new(kind);
        foreach (var (q, r, widget) in new (int, int, Widget)[]
        {
            (0, -4, W(WidgetKind.Search) with { Shape = [.. Enumerable.Range(-3, 7).Select(i => new Cell(i, 0))] }),
            (-4, -2, W(WidgetKind.Clock)), (0, -2, W(WidgetKind.Weather).With("city", "Lisbon")), (5, -2, W(WidgetKind.Month)),
            (-6, 1, W(WidgetKind.Analog)), (-3, 1, W(WidgetKind.Note).With("text", "Boss fight needs a second phase")), (1, 1, W(WidgetKind.Todo).With("tasks", "x Buy milk\n- Fix level 3\n- Call Sam")),
            (5, 1, W(WidgetKind.Countdown).With("date", DateTime.Today.AddDays(12).ToString("yyyy-MM-dd")).With("title", "Launch")),
            (-7, 4, W(WidgetKind.Battery)), (-4, 4, W(WidgetKind.Music)), (0, 4, W(WidgetKind.Storage)), (3, 4, W(WidgetKind.Date) with { Shape = [new(-1, 0), new(0, 0), new(1, 0)] }),
        }) { var next = field.Place(new(q, r), widget); Assert.NotSame(field, next); field = next; }
        hub.Fields[Hub.Home] = field;
        return hub;
    }

    [AvaloniaFact]
    public void Widgets_draw_and_answer_clicks()
    {
        var window = Start(WithWidgets());
        window.Watch();
        Settle(window, 5);
        Snap(window, "widgets");
        window.TogglePause(); // Or each move plays a whole wave here, and the press turns into a long one.
        Point At(int q, int r) => window.View.PointOf(new(q, r));
        Click(window, At(-5, 4)); Click(window, At(-4, 4)); Click(window, At(-3, 4));
        Assert.Equal([-1, 0, 1], _platform.MusicKeys);
        Click(window, At(0, -4));
        Settle(window);
        window.KeyTextInput("hexagon tiles");
        Snap(window, "searching");
        window.KeyPressQwerty(PhysicalKey.Enter, RawInputModifiers.None);
        Assert.Equal("https://www.google.com/search?q=hexagon%20tiles", Assert.Single(_platform.OpenedTiles).Target);
        Click(window, At(1, 1));
        var tick = window.GetVisualDescendants().OfType<CheckBox>().Skip(1).First();
        Click(window, tick.TranslatePoint(new(10, tick.Bounds.Height / 2), window)!.Value);
        Assert.Equal(2, Job.Read(Hub.Load(_file)!.Fields[Hub.Home].Widgets[new(1, 1)]["tasks"]).Count(j => j.Done));
        Snap(window, "to-do");
        window.KeyPressQwerty(PhysicalKey.Escape, RawInputModifiers.None);
        Settle(window);
        // Dragging it by any of its hexagons moves all of it.
        Point from = At(4, 4), to = At(5, 4);
        window.MouseMove(from);
        window.MouseDown(from, MouseButton.Left);
        for (var i = 1; i <= 5; i++) window.MouseMove(from + (to - from) * i / 5);
        window.MouseUp(to, MouseButton.Left);
        Assert.Equal(new Cell(4, 4), window.View.Field.WidgetAt(new(5, 4)));
    }

    [AvaloniaFact]
    public void A_widget_covers_the_area_you_drag_over()
    {
        var window = Start(new Hub());
        window.ShowWidgets(default);
        Settle(window);
        Snap(window, "choose-widget");
        var card = window.GetVisualDescendants().OfType<Button>().First(b => Avalonia.Automation.AutomationProperties.GetName(b) == "Search bar");
        Click(window, card.TranslatePoint(new(100, 60), window)!.Value);
        Press(window, "DuckDuckGo");
        Press(window, "Choose its area");
        Assert.Equal(5, window.View.Shape!.Count);
        Point from = window.View.PointOf(new(3, 0)), to = window.View.PointOf(new(5, 0));
        window.MouseMove(from);
        window.MouseDown(from, MouseButton.Left);
        window.MouseMove(to);
        window.MouseUp(to, MouseButton.Left);
        Snap(window, "choosing-area");
        Press(window, "Place it");
        var (at, bar) = Assert.Single(window.View.Field.Widgets);
        Assert.Equal((8, "DuckDuckGo", new Cell(-2, 0)), (bar.Shape.Length, bar["engine"], at));
        window.KeyPressQwerty(PhysicalKey.Z, RawInputModifiers.Control);
        Assert.Empty(window.View.Field.Widgets);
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
            Assert.InRange(at.Y, 20, 600);
            Assert.InRange(at.X, 0, 1000);
        }
    }

    [AvaloniaTheory]
    [InlineData(1280, 720)]
    [InlineData(3440, 1392)]
    public void Other_screen_sizes_draw(int width, int height) => Snap(Start(Filled(), width, height), $"home-{width}");
}
