using System.Collections.Immutable;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Controls.Shapes;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Platform.Storage;
using Avalonia.Threading;
using SkiaSharp;
using Path = System.IO.Path;

namespace WorkspaceHub;

/// <summary>The whole launcher: the landscape, the bar across the top, and the panels that open over it.</summary>
public sealed partial class MainWindow : Window
{
    const double BarHeight = 52;

    readonly IPlatform _platform;
    readonly string _file;
    readonly Hub _hub;
    readonly HexView _view = new() { Home = true };
    readonly Panel _bar = new(), _layer = new(), _toasts = new() { IsHitTestVisible = true };
    readonly Dictionary<string, (Point Pan, double Zoom)> _views = [];
    readonly Stack<(string Screen, Field Field)> _undo = [];
    readonly DispatcherTimer _watch = new() { Interval = TimeSpan.FromSeconds(1) };
    IReadOnlyList<Tile> _apps = [];
    readonly HashSet<string> _asked = [];
    ImmutableDictionary<string, Logo> _logos = ImmutableDictionary<string, Logo>.Empty;
    HashSet<string> _tools = [];
    string _screen = Hub.Home;
    bool _held;
    Look _look = Look.Black;
    HexView? _gallery;
    TextBox? _search;
    /// <summary>Lists the apps again while they are on screen.</summary>
    Action? _refill;

    public event Action? ExitAsked;
    public bool IsDesktop { get; }
    /// <summary>Closed only to come back as a different kind of window.</summary>
    public bool Reopen { get; private set; }
    public Hub Hub => _hub;
    public HexView View => _view;
    public HexView? GalleryView => _gallery;
    public Control Bar => _bar;

    public MainWindow(IPlatform platform, string file, bool plainWindow = false)
    {
        (_platform, _file) = (platform, file);
        _hub = LoadOrStart();
        IsDesktop = OperatingSystem.IsWindows() && _hub.Settings.ActAsDesktop && !plainWindow;
        Title = "WorkspaceHub";
        Background = Brushes.Black;
        FontFamily = new("Segoe UI Variable Text, Segoe UI, Inter, sans-serif");
        FontSize = 15;
        Width = 1280;
        Height = 760;
        MinWidth = 520;
        MinHeight = 400;
        _layer.IsVisible = false;
        Content = new Panel { Children = { _view, _bar, _layer, _leaving, _toasts } };
        _bar.VerticalAlignment = VerticalAlignment.Top;
        _toasts.VerticalAlignment = VerticalAlignment.Bottom;
        _toasts.HorizontalAlignment = HorizontalAlignment.Center;

        _view.Opened += Open;
        _view.AddAsked += AddTo;
        _view.Picked += cell => { StopChoosing(); if (_view.Field.Taken(cell)) Options(cell); else AddTo(cell); };
        _view.WidgetUsed += UseWidget;
        _view.OptionsAsked += Options;
        _view.EmptyClicked += () => Toast("Hold or right-click a hexagon to add something");
        _view.Changed += after => Store(after, remember: true);

        // The outlines take their color from what is behind them, which depends on how the picture is cropped.
        _view.SizeChanged += (_, e) =>
        {
            if (_view.Backdrop is { } behind && e.NewSize is { Width: > 0, Height: > 0 }) _view.Look = _look = _look.On(behind, _hub.Settings.Dim, e.NewSize.Width / e.NewSize.Height);
        };

        if (IsDesktop) BecomeDesktop();
        SetUpBar();
        RefreshLive();
        Paint();
        GoTo(Hub.Home);

        _watch.Tick += (_, _) => Watch();
        Opened += async (_, _) => { _watch.Start(); if (Animated) _view.Enter(); await FindApps(); };
        Closed += (_, _) => _watch.Stop();
    }

    Hub LoadOrStart()
    {
        if (Hub.Load(_file) is { } saved) return saved;
        var hub = new Hub();
        // While this is the desktop, the files kept there are one click away.
        var desktop = Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory);
        if (desktop != "") hub.Fields[Hub.Home] = new Field().Put(new(0, 1), new(TileKind.Path, "Desktop files", desktop, 0xFF3E8EF0));
        return hub;
    }

    void Save()
    {
        try { _hub.Save(_file); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { Log.Write("Could not save", e); Toast("Your changes could not be saved"); }
    }

    void BecomeDesktop()
    {
        SystemDecorations = SystemDecorations.None;
        ShowInTaskbar = false;
        CanResize = false;
        ShowActivated = false;
        WindowStartupLocation = WindowStartupLocation.Manual;
        Opened += (_, _) => { DesktopLayer.Attach(this); Cover(); };
        Screens.Changed += (_, _) => Cover();
        Closing += (_, e) => { if (e.CloseReason == WindowCloseReason.WindowClosing && !Reopen) e.Cancel = !e.IsProgrammatic; };
    }

    /// <summary>Fills the main screen, keeping hexagons clear of the taskbar.</summary>
    void Cover()
    {
        if (Screens.Primary is not { } screen) return;
        Position = screen.Bounds.Position;
        Width = screen.Bounds.Width / screen.Scaling;
        Height = screen.Bounds.Height / screen.Scaling;
        PixelRect all = screen.Bounds, free = screen.WorkingArea;
        double At(int pixels) => pixels / screen.Scaling;
        var inset = new Thickness(At(free.X - all.X), At(free.Y - all.Y), At(all.Right - free.Right), At(all.Bottom - free.Bottom));
        _bar.Margin = new(inset.Left, inset.Top, inset.Right, 0);
        _layer.Margin = inset;
        _toasts.Margin = new(0, 0, 0, inset.Bottom);
        _leaving.Margin = inset;
        _screenInset = inset;
        Inset();
    }

    // --- Apps ---

    async Task FindApps()
    {
        try { _apps = await _platform.FindApps(); }
        catch (Exception e) { Log.Write("Could not list apps", e); Toast("Your apps could not be listed"); }
        _tools = await Task.Run(() => _apps.Where(_platform.IsTool).Select(a => a.Key).ToHashSet());
        Log.Write($"Hidden from the list: {string.Join(", ", _apps.Where(IsHidden).Select(a => a.Name))}");
        _refill?.Invoke();
        foreach (var tile in _hub.Fields.Values.SelectMany(f => f.Items.Values).Select(i => i.Tile).OfType<Tile>().Concat(_apps).ToList()) await LoadIcon(tile);
        Log.Write($"Found {_apps.Count} apps and {_logos.Count} icons");
    }

    bool IsHidden(Tile app) => _hub.Hidden.TryGetValue(app.Key, out var hidden) ? hidden : _tools.Contains(app.Key);

    async Task LoadIcon(Tile tile)
    {
        if (!_asked.Add(tile.LogoKey)) return;
        try
        {
            var logo = tile.Picture is { } own
                ? await Task.Run(() => { using var picture = Logo.Read(own); return picture == null ? null : Logo.FromPicture(picture); })
                : tile.Kind == TileKind.Path ? await Task.Run(() => Logo.ForPath(tile)) : null;
            if (logo == null && tile.Picture == null && tile.Kind != TileKind.Website)
            {
                using var icon = await _platform.Icon(tile);
                if (icon != null) logo = await Task.Run(() => Logo.FromIcon(icon));
            }
            if (logo == null) return;
            _logos = _logos.SetItem(tile.LogoKey, logo);
            _view.Logos = _logos;
            if (_gallery != null) _gallery.Logos = _logos;
        }
        catch (Exception e) { Log.Write($"No icon for {tile.Name}", e); }
    }

    /// <summary>Keeps a copy of a picture beside the saved settings, so it stays if the original goes.</summary>
    string Keep(SKBitmap picture)
    {
        var folder = Path.Combine(Path.GetDirectoryName(_file)!, "pictures");
        Directory.CreateDirectory(folder);
        var file = Path.Combine(folder, Guid.NewGuid().ToString("N") + ".png");
        using var data = picture.Encode(SKEncodedImageFormat.Png, 100);
        using var stream = File.Create(file);
        data.SaveTo(stream);
        return file;
    }

    /// <summary>Asks for a picture and keeps a copy. Null if none was chosen or it can't be read.</summary>
    async Task<string?> PickPicture(int? large = null)
    {
        var files = await StorageProvider.OpenFilePickerAsync(new() { Title = "Choose a picture", FileTypeFilter = [new("Pictures") { Patterns = ["*.png", "*.jpg", "*.jpeg", "*.webp", "*.bmp", "*.gif", "*.ico"] }] });
        if (files.FirstOrDefault()?.TryGetLocalPath() is not { } file) return null;
        try
        {
            using var picture = await Task.Run(() => large is { } most ? Decode(file, most) : Logo.Read(file));
            if (picture != null) return Keep(picture);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { Log.Write("Could not keep the picture", e); }
        Toast("That picture could not be read");
        return null;
    }

    /// <summary>Looks on a website for its icon and keeps it. Null if there is none.</summary>
    async Task<string?> FindSiteIcon(string address)
    {
        try
        {
            using var icon = await Task.Run(() => _platform.SiteIcon(address));
            return icon == null ? null : Keep(icon);
        }
        catch (Exception e) { Log.Write("Could not find the site's icon", e); return null; }
    }

    /// <summary>Changes a tile where it is, unless something else has taken its place meanwhile.</summary>
    void Replace(string screen, Cell cell, Tile old, Tile now)
    {
        if (!_hub.Fields.TryGetValue(screen, out var field) || field.Tile(cell) != old) return;
        _undo.Push((screen, field));
        _hub.Fields[screen] = field.Put(cell, now);
        if (screen == _screen) _view.Field = _hub.Fields[screen];
        Save();
        _ = LoadIcon(now);
    }

    void Open(Tile tile)
    {
        try { _platform.Open(tile); }
        catch (Exception e)
        {
            Log.Write($"Could not open {tile.Name}", e);
            Toast($"{tile.Name} could not be opened. It may have been moved or removed.");
            return;
        }
        // An app with a workspace opens over it, so it is there when you come back.
        if (tile.Workspace is { } id && _hub.Workspaces.Any(w => w.Id == id)) GoTo(id); else Toast($"Opening {tile.Name}");
    }

    // --- Screens and changes ---

    public void GoTo(string screen)
    {
        // Workspaces stand in a row to the right of the home screen, in the order of the menu.
        int Place(string id) => _hub.Workspaces.FindIndex(w => w.Id == id);
        if (screen != _screen && Animated) _view.Turn(Place(screen) >= Place(_screen) ? 1 : -1);
        _views[_screen] = (_view.Pan, _view.Zoom);
        _screen = screen;
        _view.Home = screen == Hub.Home;
        _view.HexSize = _hub.Settings.HexSize;
        _view.Painting = _view.Choosing = false;
        (_view.Shape, _placing) = (null, null);
        _view.Field = _hub.Fields[screen];
        var (pan, zoom) = _views.GetValueOrDefault(screen, (default, 1));
        _view.Show(pan, zoom);
        CloseLayer();
        BuildBar();
    }

    void Store(Field after, bool remember)
    {
        if (remember) _undo.Push((_screen, _hub.Fields[_screen]));
        _hub.Fields[_screen] = after;
        _view.Field = after;
        Save();
        if (_view.Painting) BuildBar();
    }

    void Undo()
    {
        while (_undo.TryPop(out var last))
        {
            if (!_hub.Fields.ContainsKey(last.Screen)) continue; // That workspace has been deleted since.
            if (last.Screen != _screen) GoTo(last.Screen);
            Store(last.Field, remember: false);
            return;
        }
    }

    void Put(Cell cell, Tile tile)
    {
        CloseLayer();
        if (_hub.Fields[_screen].WidgetAt(cell) != null) return;
        Store(_hub.Fields[_screen].Put(cell, tile), remember: true);
        _ = LoadIcon(tile);
    }

    void NewWorkspace(string name, Action<Workspace>? then = null)
    {
        var made = new Workspace(Guid.NewGuid().ToString("N"), name);
        _hub.Workspaces.Add(made);
        _hub.Fields[made.Id] = new();
        then?.Invoke(made);
        Save();
        if (then == null) GoTo(made.Id);
    }

    void DeleteWorkspace(Workspace workspace)
    {
        var at = _hub.Workspaces.IndexOf(workspace);
        var field = _hub.Fields[workspace.Id];
        _hub.Workspaces.RemoveAt(at);
        _hub.Fields.Remove(workspace.Id);
        Save();
        GoTo(Hub.Home);
        Toast($"Deleted {workspace.Name}", "Undo", () =>
        {
            _hub.Workspaces.Insert(Math.Min(at, _hub.Workspaces.Count), workspace);
            _hub.Fields[workspace.Id] = field;
            Save();
            GoTo(workspace.Id);
        });
    }

    // --- Pausing ---

    public void Watch()
    {
        var reason = _platform.ReasonToPause(_hub.Settings, TryGetPlatformHandle()?.Handle ?? IntPtr.Zero);
        SetPaused(_held || reason != null);
        RefreshLive();
        if (reason == _reason) return;
        _reason = reason;
        BuildBar();
        if (reason == "On battery" && !_held)
            Toast("Waves and movement are paused while on battery", "Keep moving", () => Change(_hub.Settings with { PauseOnBattery = false }));
    }

    void SetPaused(bool still)
    {
        _view.Paused = still;
        if (_gallery != null) _gallery.Paused = still;
    }

    public void TogglePause()
    {
        _held = !_held;
        Watch();
        BuildBar();
        Toast(_held ? "Paused. Hexagons still open when you click them." : "Moving again");
    }

    // --- Look ---

    void Paint()
    {
        var s = _hub.Settings;
        var file = s.Background switch { WorkspaceHub.Background.Picture => s.Picture, WorkspaceHub.Background.Windows => _platform.Wallpaper(), _ => null };
        _look = Look.Black;
        _view.Backdrop = null;
        if (file != null)
        {
            using var picture = Decode(file);
            if (picture != null)
            {
                _look = Look.From(picture, s.Dim);
                _view.Backdrop = SKImage.FromBitmap(picture);
                if (_view.Bounds is { Width: > 0, Height: > 0 } area) _look = _look.On(_view.Backdrop, s.Dim, area.Width / area.Height);
            }
            else Toast("That picture could not be read");
        }
        _view.Look = _look;
        _view.Dim = (float)s.Dim;
        (_view.HexSize, _view.Rise, _view.Ripples, _view.Shine) = (s.HexSize, s.Rise, s.Ripples, s.Shine);
        BuildBar();
    }

    /// <summary>Reads a picture, no larger than a big screen needs.</summary>
    static SKBitmap? Decode(string file, int most = 3840)
    {
        try
        {
            var full = SKBitmap.Decode(file);
            if (full == null || Math.Max(full.Width, full.Height) <= most) return full;
            var scale = (float)most / Math.Max(full.Width, full.Height);
            using (full) return full.Resize(new SKImageInfo((int)(full.Width * scale), (int)(full.Height * scale)), SKFilterQuality.High);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or ArgumentException) { Log.Write("Could not read the picture", e); return null; }
    }

    static Color C(SKColor c, byte? alpha = null) => new(alpha ?? c.Alpha, c.Red, c.Green, c.Blue);
    static IBrush B(SKColor c, byte? alpha = null) => new SolidColorBrush(C(c, alpha));

    TextBlock Words(string text, double size = 15, bool quiet = false, FontWeight weight = FontWeight.Normal) =>
        new() { Text = text, FontSize = size, Foreground = B(quiet ? _look.Quiet : _look.Ink), FontWeight = weight, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center };

    Button Push(object content, Action click, bool strong = false, bool bare = false)
    {
        var button = new Button
        {
            Content = content, Background = strong ? B(_look.Accent) : bare ? Brushes.Transparent : B(_look.Raised), Foreground = strong ? B(_look.Surface) : B(_look.Ink),
            MinHeight = 40, Padding = new(16, 8), CornerRadius = new(8), FontWeight = strong ? FontWeight.SemiBold : FontWeight.Normal,
            VerticalContentAlignment = VerticalAlignment.Center,
        };
        button.Click += (_, _) => click();
        if (content is string) Lively(button, "scale(1.05)", "scale(.94)");
        return button;
    }

    static readonly Geometry HexShape = Geometry.Parse(
        "M" + string.Join(" L", Hex.Outline.Select(p => FormattableString.Invariant($"{20 + p.X * 20:0.##},{20 + p.Y * 20:0.##}"))) + " Z");

    /// <summary>A hexagon button for the bar, holding a simple line drawing.</summary>
    Button HexButton(string name, string drawing, Action click, bool strong = false)
    {
        var button = new Button
        {
            Padding = default, Background = Brushes.Transparent, BorderThickness = default, Width = 44, Height = 44, HorizontalContentAlignment = HorizontalAlignment.Center,
            Content = new Panel
            {
                Width = 40, Height = 40, Children =
                {
                    new Avalonia.Controls.Shapes.Path { Data = HexShape, Fill = strong ? B(_look.Accent) : B(_look.Raised) },
                    new Avalonia.Controls.Shapes.Path { Data = Geometry.Parse(drawing), Stroke = strong ? B(_look.Surface) : B(_look.Ink), StrokeThickness = 2, StrokeLineCap = PenLineCap.Round, StrokeJoin = PenLineJoin.Round },
                },
            },
        };
        Avalonia.Automation.AutomationProperties.SetName(button, name);
        ToolTip.SetTip(button, name);
        button.Click += (_, _) => click();
        Lively(button, "scale(1.14)", "scale(.88)");
        // The drawing turns on its own: a plus or a cross looks the same again after a quarter turn.
        if (name is "Add something" or "Close" or "Paint hexagons") Lively(button, name == "Paint hexagons" ? "rotate(-16deg)" : "rotate(90deg)", "rotate(0deg)", ((Panel)button.Content!).Children[1]);
        return button;
    }

    // --- The bar ---

    void BuildBar()
    {
        var left = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, HorizontalAlignment = HorizontalAlignment.Left, Margin = new(10, 0) };
        var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, HorizontalAlignment = HorizontalAlignment.Right, Margin = new(10, 0) };
        left.Children.Add(HexButton("Menu", "M13,14 H27 M13,20 H27 M13,26 H27", OpenMenu, strong: true));
        if (_view.Painting)
        {
            foreach (var (name, color) in Look.Paints)
            {
                var chosen = _view.BrushColor == color;
                var swatch = new Button
                {
                    Padding = default, Background = Brushes.Transparent, Width = 36, Height = 40, HorizontalContentAlignment = HorizontalAlignment.Center,
                    Content = new Viewbox { Width = 28, Height = 28, Child = new Avalonia.Controls.Shapes.Path { Data = HexShape, Fill = B(new(color)), Stroke = chosen ? B(_look.Ink) : null, StrokeThickness = 5 } },
                };
                Avalonia.Automation.AutomationProperties.SetName(swatch, name);
                swatch.Click += (_, _) => { _view.BrushColor = color; BuildBar(); };
                left.Children.Add(swatch);
            }
            left.Children.Add(Push("Erase", () => { _view.BrushColor = null; BuildBar(); }, strong: _view.BrushColor == null));
            var undo = Push("Undo", Undo, bare: true);
            undo.IsEnabled = _undo.Count > 0;
            right.Children.Add(undo);
            right.Children.Add(Push("Done", () => { _view.Painting = false; BuildBar(); }, strong: true));
        }
        else if (_placing is { } placing)
        {
            left.Children.Add(Words($"Drag over the hexagons the {placing.Widget.Info.Title.ToLowerInvariant()} should cover", 16));
            right.Children.Add(Push("Cancel", StopPlacing, bare: true));
            right.Children.Add(Push("Place it", PlaceIt, strong: true));
        }
        else if (_view.Choosing)
        {
            left.Children.Add(Words("Click the hexagon it should go on", 16));
            right.Children.Add(Push("Cancel", StopChoosing));
        }
        else
        {
            left.Children.Add(Words(_screen == Hub.Home ? "Home" : _hub.Workspaces.First(w => w.Id == _screen).Name, 17, weight: FontWeight.SemiBold));
            if (_reason != null && !_held) right.Children.Add(Words(_reason == "On battery" ? "Paused on battery" : "Paused", 13, quiet: true));
            right.Children.Add(_held
                ? HexButton("Resume movement", "M16,12.5 L27.5,20 L16,27.5 Z", TogglePause, strong: true)
                : HexButton("Pause movement", "M16,14 V26 M24,14 V26", TogglePause));
            right.Children.Add(HexButton("Paint hexagons", "M27,12 L19,21 M17,21 C13,21 15,26 11.5,27.5 C16,29 20,27 19.5,23.5 Z", () => { _view.Painting = true; BuildBar(); }));
            right.Children.Add(HexButton("Add something", "M20,12 V28 M12,20 H28", () => { _view.Choosing = true; BuildBar(); }));
        }
        // Something else in the bar moves in. The same again, with only a color changed, just stays.
        var now = (_screen, _view.Painting, _view.Choosing, _placing != null);
        _barParts = [.. left.Children, .. right.Children.Reverse()];
        if (now != _barHeld && BarShown) Arrive(_barParts, now._screen != _barHeld._screen ? "translateX(18px)" : "translateY(-16px)");
        _barHeld = now;
        _bar.Children.Clear();
        _bar.Children.Add(new Border
        {
            Height = BarHeight, Background = B(_look.Surface, _look.Picture ? (byte)225 : (byte)255), BorderBrush = B(_look.Ink, 28), BorderThickness = new(0, 0, 0, 1),
            Child = new Panel { Children = { left, right } },
        });
        ShowBar();
    }

    void StopChoosing() { _view.Choosing = false; BuildBar(); }

    // --- Panels over the landscape ---

    /// <summary>Shows something over the landscape. From is where it moves in from.</summary>
    void ShowLayer(Control content, bool dim = true, string from = "translateY(14px) scale(.96)")
    {
        _inSettings = false;
        // One side panel after another only swaps what is in it.
        var swap = _layer.IsVisible && _from == from && from.StartsWith("translateX");
        if (!swap && _layer.IsVisible) Leave();
        _layer.Children.Clear();
        var behind = new Border { Background = new SolidColorBrush(Colors.Black, dim ? .45 : 0) };
        behind.PointerPressed += (_, _) => CloseLayer();
        _layer.Children.Add(behind);
        _layer.Children.Add(content);
        _layer.IsVisible = true;
        _from = from;
        ShowBar();
        if (!Animated || swap) return;
        (behind.Opacity, content.Opacity, content.RenderTransform) = (0, from.StartsWith("translateX") ? 1 : 0, Move(from));
        // The starting place has to be drawn once before there is something to move from.
        Dispatcher.UIThread.Post(() =>
        {
            (behind.Transitions, content.Transitions) = (Smooth(.22), Smooth(.22));
            (behind.Opacity, content.Opacity, content.RenderTransform) = (1, 1, Move("none"));
        }, DispatcherPriority.Loaded);
    }

    public void CloseLayer()
    {
        (_gallery, _search, _refill, _inSettings) = (null, null, null, false);
        if (_layer.IsVisible) Leave();
        _layer.Children.Clear();
        _layer.IsVisible = false;
        _view.Focus();
        HideBarSoon();
    }

    /// <summary>Lets what was open move out again, where it can no longer be clicked.</summary>
    void Leave()
    {
        var parts = _layer.Children.ToList();
        _layer.Children.Clear();
        _leaving.Children.Clear();
        if (!Animated) return;
        foreach (var part in parts)
        {
            part.Transitions = Smooth(.16);
            _leaving.Children.Add(part);
        }
        var from = _from;
        Dispatcher.UIThread.Post(() =>
        {
            foreach (var part in parts)
            {
                if (part == parts[^1]) part.RenderTransform = Move(from);
                if (part != parts[^1] || !from.StartsWith("translateX")) part.Opacity = 0;
            }
        }, DispatcherPriority.Loaded);
        DispatcherTimer.RunOnce(() => { foreach (var part in parts) _leaving.Children.Remove(part); }, TimeSpan.FromMilliseconds(190));
    }

    Border Side(Control content) => new()
    {
        Width = 320, HorizontalAlignment = HorizontalAlignment.Left, Background = B(_look.Surface), Padding = new(12, 14),
        Child = new ScrollViewer { Content = content, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled },
    };

    Button Row(string text, Action click, bool here = false)
    {
        var row = Push(new TextBlock { Text = text, TextTrimming = TextTrimming.CharacterEllipsis }, click, bare: !here);
        row.HorizontalAlignment = HorizontalAlignment.Stretch;
        row.HorizontalContentAlignment = HorizontalAlignment.Left;
        Lively(row, "translateX(7px)", "translateX(3px)", (Control)row.Content!);
        return row;
    }

    public void OpenMenu()
    {
        var list = new StackPanel { Spacing = 2 };
        list.Children.Add(Row("Home", () => GoTo(Hub.Home), _screen == Hub.Home));
        list.Children.Add(Row("All apps", () => ShowApps("")));
        var title = Words("Workspaces", 13, quiet: true);
        title.Margin = new(16, 18, 0, 4);
        list.Children.Add(title);
        foreach (var workspace in _hub.Workspaces)
        {
            var row = Row(workspace.Name, () => GoTo(workspace.Id), _screen == workspace.Id);
            row.ContextMenu = Menu(("Rename", () => Rename(workspace)), ("Delete", () => DeleteWorkspace(workspace)));
            list.Children.Add(row);
        }
        list.Children.Add(Row("New workspace", () => Ask("New workspace", "Create", [("Name", "")], v => NewWorkspace(v[0]))));
        if (_screen != Hub.Home)
        {
            var here = _hub.Workspaces.First(w => w.Id == _screen);
            var about = Words($"{here.Name}", 13, quiet: true);
            about.Margin = new(16, 18, 0, 4);
            list.Children.Add(about);
            list.Children.Add(Row("Rename this workspace", () => Rename(here)));
            list.Children.Add(Row("Delete this workspace", () => DeleteWorkspace(here)));
        }
        list.Children.Add(new Border { Height = 1, Background = B(_look.Ink, 28), Margin = new(4, 14) });
        list.Children.Add(Row("Settings", OpenSettings));
        list.Children.Add(Row("Close WorkspaceHub", () => ExitAsked?.Invoke()));
        ShowLayer(Side(list), from: "translateX(-320px)");
        Arrive(list.Children, "translateX(-36px)");
    }

    void Rename(Workspace workspace) => Ask("Rename workspace", "Rename", [("Name", workspace.Name)], v =>
    {
        _hub.Workspaces[_hub.Workspaces.IndexOf(workspace)] = workspace with { Name = v[0] };
        Save();
        CloseLayer();
        BuildBar();
    });

    void Change(Settings to)
    {
        _hub.Settings = to;
        Save();
        Paint();
        Watch();
    }

    public void OpenSettings()
    {
        var s = _hub.Settings;
        var list = new StackPanel { Spacing = 10, Margin = new(8, 0) };
        TextBlock Title(string text) { var t = Words(text, 13, quiet: true); t.Margin = new(0, 12, 0, 0); return t; }
        CheckBox Switch(string text, bool on, Action<bool> set)
        {
            var box = new CheckBox { Content = Words(text), IsChecked = on, MinHeight = 36 };
            box.IsCheckedChanged += (_, _) => set(box.IsChecked == true);
            return box;
        }
        Slider Slide(double from, double to, double at, Action<double> set, string name)
        {
            var slider = new Slider { Minimum = from, Maximum = to, Value = at, SmallChange = (to - from) / 20, LargeChange = (to - from) / 5 };
            Avalonia.Automation.AutomationProperties.SetName(slider, name);
            // Reading a large picture again for each small step would stutter, so wait for the slider to rest.
            var wait = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(150) };
            wait.Tick += (_, _) => { wait.Stop(); set(slider.Value); };
            slider.ValueChanged += (_, _) => { wait.Stop(); wait.Start(); };
            return slider;
        }
        var fresh = !_inSettings;
        list.Children.Add(Push("Back", OpenMenu));
        list.Children.Add(Words("Settings", 24, weight: FontWeight.SemiBold));

        list.Children.Add(Title("Background"));
        void Choose(string text, Background kind, Action pick) => list.Children.Add(Row(text, pick, s.Background == kind));
        Choose("Black", WorkspaceHub.Background.Black, () => { Change(s with { Background = WorkspaceHub.Background.Black }); OpenSettings(); });
        Choose("My Windows wallpaper", WorkspaceHub.Background.Windows, () =>
        {
            if (_platform.Wallpaper() == null) { Toast("Windows has no wallpaper picture set"); return; }
            Change(s with { Background = WorkspaceHub.Background.Windows });
            OpenSettings();
        });
        Choose("Choose a picture", WorkspaceHub.Background.Picture, async () =>
        {
            var files = await StorageProvider.OpenFilePickerAsync(new() { Title = "Choose a background", FileTypeFilter = [FilePickerFileTypes.ImageAll] });
            if (files.FirstOrDefault()?.TryGetLocalPath() is not { } file) return;
            Change(s with { Background = WorkspaceHub.Background.Picture, Picture = file });
            OpenSettings();
        });
        if (s.Background != WorkspaceHub.Background.Black)
        {
            list.Children.Add(Title("Darken the picture"));
            list.Children.Add(Slide(0, .8, s.Dim, v => Change(_hub.Settings with { Dim = v }), "Darken the picture"));
        }
        list.Children.Add(Title("Waves from the mouse"));
        list.Children.Add(Slide(0, 1.6, s.Ripples, v => Change(_hub.Settings with { Ripples = v }), "Waves from the mouse"));
        list.Children.Add(Title("Top bar"));
        list.Children.Add(Switch("Hide it until the mouse reaches the top", s.HideBar, on => { Change(_hub.Settings with { HideBar = on }); Inset(); }));
        list.Children.Add(Title("Hexagons"));
        list.Children.Add(Switch("Shine: light edges and glow", s.Shine, on => Change(_hub.Settings with { Shine = on })));
        list.Children.Add(Title("Hexagon size"));
        list.Children.Add(Slide(40, 100, s.HexSize, v => Change(_hub.Settings with { HexSize = v }), "Hexagon size"));

        list.Children.Add(Title("Height toward the top"));
        list.Children.Add(Slide(0, 2.5, s.Rise, v => Change(_hub.Settings with { Rise = v }), "Height toward the top"));

        list.Children.Add(Title("Pause movement by itself"));
        list.Children.Add(Switch("When an app fills the screen", s.PauseWhenCovered, on => Change(_hub.Settings with { PauseWhenCovered = on })));
        list.Children.Add(Switch("On battery", s.PauseOnBattery, on => Change(_hub.Settings with { PauseOnBattery = on })));

        list.Children.Add(Title("Windows"));
        list.Children.Add(Switch("Use as my desktop", s.ActAsDesktop, on =>
        {
            Change(_hub.Settings with { ActAsDesktop = on });
            if (!OperatingSystem.IsWindows() || on == IsDesktop) return;
            Reopen = true;
            Close();
        }));
        list.Children.Add(Switch("Start with Windows", _platform.StartsWithWindows, on =>
        {
            try { _platform.StartsWithWindows = on; } catch (Exception e) { Log.Write("Could not change start-up", e); Toast("Windows did not allow that change"); }
        }));
        ShowLayer(Side(list), dim: false, from: "translateX(-320px)");
        if (fresh) Arrive(list.Children, "translateX(-36px)");
        _inSettings = true;
    }

    /// <summary>A small form with one or more lines to fill in.</summary>
    void Ask(string title, string button, (string Label, string Value)[] lines, Action<string[]> done, Func<TextBox[], Control>? more = null)
    {
        var list = new StackPanel { Spacing = 10 };
        list.Children.Add(Words(title, 20, weight: FontWeight.SemiBold));
        var boxes = lines.Select(l => new TextBox { Text = l.Value, MaxLength = 400, MinHeight = 40, VerticalContentAlignment = VerticalAlignment.Center }).ToArray();
        for (var i = 0; i < lines.Length; i++)
        {
            list.Children.Add(Words(lines[i].Label, 13, quiet: true));
            Avalonia.Automation.AutomationProperties.SetName(boxes[i], lines[i].Label);
            list.Children.Add(boxes[i]);
        }
        if (more != null) list.Children.Add(more(boxes));
        void Finish()
        {
            var values = boxes.Select(b => (b.Text ?? "").Trim()).ToArray();
            if (Array.IndexOf(values, "") is var empty and >= 0) { boxes[empty].Focus(); return; }
            done(values);
        }
        foreach (var box in boxes) box.KeyDown += (_, e) => { if (e.Key == Key.Enter) { e.Handled = true; Finish(); } };
        list.Children.Add(new StackPanel
        {
            Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right, Margin = new(0, 8, 0, 0),
            Children = { Push("Cancel", CloseLayer, bare: true), Push(button, Finish, strong: true) },
        });
        ShowLayer(new Border
        {
            Width = 400, Padding = new(22), CornerRadius = new(14), Background = B(_look.Surface), Child = list,
            HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
        });
        Dispatcher.UIThread.Post(() => { boxes[0].Focus(); boxes[0].SelectAll(); }, DispatcherPriority.Input);
    }

    ContextMenu Menu(params (string Text, Action Run)[] items)
    {
        var menu = new ContextMenu();
        foreach (var (text, run) in items)
        {
            var item = new MenuItem { Header = text };
            item.Click += (_, _) => run();
            menu.Items.Add(item);
        }
        if (Animated)
        {
            (menu.Opacity, menu.RenderTransform, menu.RenderTransformOrigin) = (0, Move("translateY(-10px) scale(.94)"), RelativePoint.TopLeft);
            menu.Opened += (_, _) => Dispatcher.UIThread.Post(() => { menu.Transitions = Smooth(.16); (menu.Opacity, menu.RenderTransform) = (1, Move("none")); }, DispatcherPriority.Loaded);
        }
        return menu;
    }

    void Options(Cell cell)
    {
        var field = _hub.Fields[_screen];
        var items = new List<(string, Action)>();
        if (field.WidgetAt(cell) is { } kept)
        {
            var widget = field.Widgets[kept];
            items.Add(("Change it", () => EditWidget(widget, kept, kept)));
            items.Add(("Change its area", () => ChooseArea(widget, kept, kept)));
            items.Add(("Remove", () => { Store(_hub.Fields[_screen].Remove(cell), true); Toast($"Removed the {widget.Info.Title.ToLowerInvariant()}", "Undo", Undo); }));
            if (field.Paint(cell) != null) items.Add(("Rub out the paint under it", () => Store(_hub.Fields[_screen].Brush(cell, null), true)));
        }
        else if (field.Tile(cell) is { } tile)
        {
            items.Add(("Open", () => Open(tile)));
            items.Add(("Rename", () => Ask("Rename", "Rename", [("Name", tile.Name)], v => { CloseLayer(); Store(_hub.Fields[_screen].Put(cell, tile with { Name = v[0] }), true); })));
            items.Add(("Logo size", () => SizeLogo(cell)));
            items.Add(("Fill color", () => PickFill(cell)));
            var screen = _screen;
            if (tile.Kind == TileKind.Website)
            {
                items.Add(("Change address or icon", () => AskWebsite(now => { CloseLayer(); Replace(screen, cell, tile, now); }, tile)));
                items.Add(("Find the site's icon", async () =>
                {
                    Toast($"Looking for the icon of {tile.Name}");
                    if (await FindSiteIcon(tile.Target) is { } found) { Replace(screen, cell, tile, tile with { Picture = found }); Toast("Found it", "Undo", Undo); }
                    else Toast("No icon could be found there. You can choose a picture instead.");
                }));
            }
            items.Add(("Choose a picture", async () => { if (await PickPicture() is { } own) Replace(screen, cell, tile, tile with { Picture = own }); }));
            if (tile.Picture != null) items.Add((tile.Kind == TileKind.Website ? "Use a letter instead" : "Use its own icon", () => Replace(screen, cell, tile, tile with { Picture = null })));
            if (tile.Workspace is { } id && _hub.Workspaces.Find(w => w.Id == id) is { } linked)
            {
                items.Add(($"Go to {linked.Name}", () => GoTo(id)));
                items.Add(("Open without its workspace", () => Store(_hub.Fields[_screen].Put(cell, tile with { Workspace = null }), true)));
            }
            else items.Add(("Give it a workspace", () => NewWorkspace(tile.Name, w =>
            {
                Store(_hub.Fields[_screen].Put(cell, tile with { Workspace = w.Id }), true);
                Toast($"{tile.Name} now opens over its own workspace", "Go there", () => GoTo(w.Id));
            })));
            items.Add(("Remove", () => { Store(_hub.Fields[_screen].Remove(cell), true); Toast($"Removed {tile.Name}", "Undo", Undo); }));
            if (field.Paint(cell) != null) items.Add(("Rub out the paint under it", () => Store(_hub.Fields[_screen].Brush(cell, null), true)));
        }
        else
        {
            items.Add(("Add something here", () => AddTo(cell)));
            items.Add(("Rub out the paint", () => Store(_hub.Fields[_screen].Brush(cell, null), true)));
        }
        var menu = Menu([.. items]);
        menu.Placement = PlacementMode.AnchorAndGravity;
        menu.PlacementRect = new Rect(_view.PointOf(cell), new Size(1, 1));
        menu.Open(_view);
    }

    /// <summary>A slider that changes one hexagon's logo while you watch.</summary>
    public void SizeLogo(Cell cell)
    {
        if (_hub.Fields[_screen].Tile(cell) is not { } tile) return;
        _undo.Push((_screen, _hub.Fields[_screen]));
        var slider = new Slider { Minimum = .5, Maximum = 2, Value = tile.Size, SmallChange = .05, LargeChange = .2, Width = 300, VerticalAlignment = VerticalAlignment.Center };
        Avalonia.Automation.AutomationProperties.SetName(slider, $"Logo size of {tile.Name}");
        slider.ValueChanged += (_, _) =>
        {
            if (_hub.Fields[_screen].Tile(cell) is { } now) Store(_hub.Fields[_screen].Put(cell, now with { Size = Math.Round(slider.Value, 2) }), remember: false);
        };
        ShowLayer(new Border
        {
            Background = B(_look.Surface), CornerRadius = new(14), Padding = new(20, 12), Margin = new(24), HorizontalAlignment = HorizontalAlignment.Center,
            // Out of the way of the hexagon it changes.
            VerticalAlignment = _view.PointOf(cell).Y > _view.Bounds.Height * .6 ? VerticalAlignment.Top : VerticalAlignment.Bottom,
            Child = new StackPanel
            {
                Orientation = Orientation.Horizontal, Spacing = 14,
                Children = { new TextBlock { Text = $"Logo size of {tile.Name}", MaxWidth = 260, TextTrimming = TextTrimming.CharacterEllipsis, Foreground = B(_look.Ink), VerticalAlignment = VerticalAlignment.Center }, slider, Push("Reset", () => slider.Value = 1), Push("Done", CloseLayer, strong: true) },
            },
        }, dim: false);
        slider.Focus();
    }

    // --- All apps, for opening one or placing one ---

    public void ChooseApp(Action<Tile> pick) => ShowApps("", pick);

    void AddTo(Cell cell) => ShowApps("", tile => Put(cell, tile), cell);

    void ShowApps(string text, Action<Tile>? pick = null, Cell? place = null)
    {
        var gallery = new HexView { Gallery = true, Look = _look with { Picture = false }, Logos = _logos, Paused = _view.Paused, Shine = _view.Shine };
        var search = new TextBox
        {
            Text = text, Watermark = pick == null ? "Search your apps" : "Search for an app to add", MinHeight = 46, FontSize = 18, MaxWidth = 520, CornerRadius = new(10),
            VerticalContentAlignment = VerticalAlignment.Center, Padding = new(16, 6), HorizontalAlignment = HorizontalAlignment.Stretch,
        };
        var none = Words("", 17, quiet: true);
        none.HorizontalAlignment = HorizontalAlignment.Center;
        none.IsHitTestVisible = false;
        bool byColor = false, hidden = false;
        IReadOnlyList<Tile> shown = [];
        void Use(Tile tile) { CloseLayer(); if (pick != null) pick(tile); else Open(tile); }

        void Fill()
        {
            var query = search.Text ?? "";
            shown = AppList.Search([.. _apps.Where(a => IsHidden(a) == hidden)], query);
            if (byColor && query.Trim() == "") shown = [.. shown.OrderBy(t => ColorPlace(_logos.TryGetValue(t.LogoKey, out var logo) ? logo.At(1).Side : new(t.Color)))];
            none.Text = shown.Count > 0 ? "" : _apps.Count == 0 ? "Looking for your apps" : query.Trim() == "" ? "Nothing is hidden" : !hidden && AppList.Search(_apps, query).Count > 0 ? "Only hidden apps match. Press Show hidden to see them." : $"No app matches “{query.Trim()}”";
            if (gallery.Bounds.Width <= 0) return;
            (gallery.Field, gallery.HexSize) = AppList.Honeycomb(shown, gallery.Bounds.Width - 60, gallery.Bounds.Height - 20, 88);
            // The last row is often short, so center what is really there.
            var middles = gallery.Field.Items.Keys.Select(c => c.Center).ToList();
            gallery.Show(middles.Count == 0 ? default : new(-(middles.Min(c => c.X) + middles.Max(c => c.X)) / 2 * gallery.HexSize, -(middles.Min(c => c.Y) + middles.Max(c => c.Y)) / 2 * gallery.HexSize));
        }
        search.TextChanged += (_, _) => Fill();
        gallery.SizeChanged += (_, _) => Fill();
        gallery.Opened += Use;
        gallery.OptionsAsked += cell =>
        {
            if (gallery.Field.Tile(cell) is not { } app) return;
            var menu = Menu((pick == null ? "Open" : "Add", () => Use(app)), (hidden ? "Bring back to the list" : "Hide from the list", () =>
            {
                _hub.Hidden[app.Key] = !hidden;
                Save();
                Fill();
            }));
            menu.Placement = PlacementMode.AnchorAndGravity;
            menu.PlacementRect = new Rect(gallery.PointOf(cell), new Size(1, 1));
            menu.Open(gallery);
        };
        search.KeyDown += (_, e) =>
        {
            if (e.Key == Key.Enter && shown.Count > 0) { e.Handled = true; Use(shown[0]); }
            if (e.Key == Key.Down) { e.Handled = true; gallery.Focus(); }
        };

        var tools = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Center, Margin = new(0, 12, 0, 0) };
        void Tools()
        {
            tools.Children.Clear();
            tools.Children.Add(Push("A to Z", () => { byColor = false; Tools(); Fill(); }, strong: !byColor));
            tools.Children.Add(Push("Color", () => { byColor = true; Tools(); Fill(); }, strong: byColor));
            tools.Children.Add(Push(hidden ? "Back to my apps" : "Show hidden", () => { hidden = !hidden; Tools(); Fill(); }, strong: hidden));
            if (pick == null) return;
            tools.Children.Add(new Border { Width = 1, Background = B(_look.Ink, 50), Margin = new(8, 6) });
            if (place is { } spot) tools.Children.Add(Push("Widget", () => ShowWidgets(spot)));
            tools.Children.Add(Push("Website", () => AskWebsite(pick)));
            tools.Children.Add(Push("File", async () =>
            {
                var files = await StorageProvider.OpenFilePickerAsync(new() { Title = "Choose a file" });
                if (files.FirstOrDefault()?.TryGetLocalPath() is { } file) Use(new(TileKind.Path, Path.GetFileNameWithoutExtension(file), file));
            }));
            tools.Children.Add(Push("Folder", async () =>
            {
                var folders = await StorageProvider.OpenFolderPickerAsync(new() { Title = "Choose a folder" });
                if (folders.FirstOrDefault()?.TryGetLocalPath() is { } folder) Use(new(TileKind.Path, new DirectoryInfo(folder).Name, folder, 0xFFF2C84B));
            }));
        }
        Tools();

        var close = HexButton("Close", "M14.5,14.5 L25.5,25.5 M25.5,14.5 L14.5,25.5", CloseLayer);
        close.HorizontalAlignment = HorizontalAlignment.Right;
        close.VerticalAlignment = VerticalAlignment.Top;
        var top = new Panel { Margin = new(64, 20, 64, 8), Children = { new StackPanel { Children = { search, tools } } } };
        var page = new Grid { RowDefinitions = new("Auto,*"), Background = Brushes.Black, Children = { top, gallery, none, close } };
        close.Margin = new(12);
        Grid.SetRow(gallery, 1);
        Grid.SetRow(none, 1);
        ShowLayer(page, from: "scale(.97)");
        if (Animated) gallery.Enter();
        (_gallery, _search, _refill) = (gallery, search, Fill);
        Dispatcher.UIThread.Post(() => { search.Focus(); search.CaretIndex = search.Text?.Length ?? 0; }, DispatcherPriority.Input);
    }

    /// <summary>White and gray first, then black, then the rainbow.</summary>
    static float ColorPlace(SKColor c)
    {
        c.ToHsl(out var h, out var s, out var l);
        return s < 14 || l < 8 || l > 94 ? -l : 1 + (h + 15) % 360;
    }

    static string? Address(string text) =>
        Uri.TryCreate(text.Contains("://") ? text : "https://" + text, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https" && uri.Host != "" ? uri.AbsoluteUri : null;

    /// <summary>Asks for a website's address, name and icon, for a new tile or to change one.</summary>
    void AskWebsite(Action<Tile> done, Tile? old = null)
    {
        var picture = old?.Picture;
        uint ColorOf(string name) => old?.Color ?? Look.Paints[1 + (int)((uint)name.Aggregate(7, (a, c) => a * 31 + c) % 9)].Color;
        Ask(old == null ? "Add a website" : "Change website", old == null ? "Add" : "Save", [("Address", old?.Target ?? "https://"), ("Name", old?.Name ?? "")], v =>
        {
            if (Address(v[0]) is not { } address) { Toast("That address doesn't look right"); return; }
            done((old ?? new(TileKind.Website, "", "")) with { Name = v[1], Target = address, Color = ColorOf(v[1]), Picture = picture });
        }, boxes =>
        {
            var preview = new Avalonia.Controls.Shapes.Path { Data = HexShape, Width = 80, Height = 80, Stretch = Stretch.Uniform };
            var note = Words("", 13, quiet: true);
            void Show()
            {
                var name = boxes[1].Text ?? "";
                Logo? logo = null;
                if (picture != null) using (var own = Logo.Read(picture)) logo = own == null ? null : Logo.FromPicture(own);
                using var data = (logo ?? Logo.Letter(name, new(ColorOf(name)))).At(old?.Size ?? 1, old?.Fill).Image.Encode(SKEncodedImageFormat.Png, 100);
                // The picture is a square around the hexagon, which is narrower than it is tall.
                preview.Fill = new ImageBrush(new Avalonia.Media.Imaging.Bitmap(data.AsStream())) { Stretch = Stretch.UniformToFill };
            }
            boxes[1].TextChanged += (_, _) => { if (picture == null) Show(); };
            Button find = null!;
            find = Push("Find the site's icon", async () =>
            {
                if (Address((boxes[0].Text ?? "").Trim()) is not { } address) { note.Text = "Type the address first"; return; }
                (find.IsEnabled, note.Text) = (false, "Looking");
                var found = await FindSiteIcon(address);
                (find.IsEnabled, note.Text) = (true, found == null ? "No icon could be found there" : "");
                if (found != null) { picture = found; Show(); }
            });
            var choose = Push("Choose a picture", async () => { if (await PickPicture() is { } own) { picture = own; note.Text = ""; Show(); } });
            find.HorizontalAlignment = choose.HorizontalAlignment = HorizontalAlignment.Stretch;
            Show();
            return new StackPanel
            {
                Orientation = Orientation.Horizontal, Spacing = 18, Margin = new(0, 6, 0, 0),
                Children = { preview, new StackPanel { Spacing = 6, VerticalAlignment = VerticalAlignment.Center, Children = { find, choose, note } } },
            };
        });
    }

    // --- Short messages and keys ---

    int _toast;

    void Toast(string text, string? action = null, Action? run = null)
    {
        var mine = ++_toast;
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12, Children = { Words(text) } };
        if (action != null) row.Children.Add(Push(action, () => { _toasts.Children.Clear(); run!(); }, strong: true));
        _toasts.Children.Clear();
        _toasts.Children.Add(new Border { Background = B(_look.Raised), CornerRadius = new(12), Padding = new(18, 8), MinHeight = 44, Margin = new(20), Child = row });
        DispatcherTimer.RunOnce(() => { if (mine == _toast) _toasts.Children.Clear(); }, TimeSpan.FromSeconds(action == null ? 3 : 7));
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (e.Key == Key.Escape)
        {
            if (_layer.IsVisible) CloseLayer();
            else if (_placing != null) StopPlacing();
            else if (_view.Choosing || _view.Painting) { _view.Choosing = _view.Painting = false; BuildBar(); }
            else if (_screen != Hub.Home) GoTo(Hub.Home);
            e.Handled = true;
        }
        else if (e.Key == Key.Z && e.KeyModifiers == KeyModifiers.Control && !_layer.IsVisible) { Undo(); e.Handled = true; }
        base.OnKeyDown(e);
    }

    /// <summary>Typing on the desktop starts a search, like the Start menu.</summary>
    protected override void OnTextInput(TextInputEventArgs e)
    {
        if (!_layer.IsVisible && !_view.Painting && !_view.Choosing && _placing == null && !string.IsNullOrWhiteSpace(e.Text) && !char.IsControl(e.Text[0])) { ShowApps(e.Text); e.Handled = true; }
        else if (_gallery is { IsFocused: true } && _search != null && !string.IsNullOrWhiteSpace(e.Text)) { _search.Text += e.Text; _search.Focus(); _search.CaretIndex = _search.Text.Length; e.Handled = true; }
        base.OnTextInput(e);
    }
}
