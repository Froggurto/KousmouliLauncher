using System.Collections.Immutable;
using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>Adding, changing and using widgets.</summary>
public partial class MainWindow
{
    (Widget Widget, Cell? Old)? _placing;
    readonly HashSet<string> _fetching = [];
    Live _live = new(DateTime.Now);
    public Live Live => _live;

    // --- What they show ---

    /// <summary>Looks at the clock, battery and drives, and asks for weather when the last report is half an hour old.</summary>
    void RefreshLive()
    {
        var now = DateTime.Now;
        var shown = _hub.Fields.Values.SelectMany(f => f.Widgets.Values).ToList();
        var next = _live;
        if (now.Minute != next.Now.Minute || now.Date != next.Now.Date || next.Drives.Count == 0)
            next = next with { Now = now, Drives = shown.Any(w => w.Kind == WidgetKind.Storage) || next.Drives.Count == 0 ? Drives() : next.Drives };
        if (shown.Any(w => w.Kind == WidgetKind.Battery) && _platform.Battery() is var battery && battery != next.Battery) next = next with { Battery = battery };
        if (!ReferenceEquals(next, _live)) SetLive(next);
        foreach (var city in shown.Where(w => w.Kind == WidgetKind.Weather).Select(w => w["city"]).OfType<string>().Distinct()) _ = LoadWeather(city);
        foreach (var file in shown.Where(w => w.Kind == WidgetKind.Photo).Select(w => w["picture"]).OfType<string>().Distinct()) _ = LoadPhoto(file);
    }

    void SetLive(Live live) => _view.Live = _live = live;

    static ImmutableDictionary<string, (long, long)> Drives()
    {
        var made = ImmutableDictionary.CreateBuilder<string, (long, long)>();
        foreach (var drive in DriveInfo.GetDrives())
        {
            try { if (drive.IsReady && drive.DriveType is DriveType.Fixed or DriveType.Removable && drive.TotalSize > 0) made[drive.Name] = (drive.AvailableFreeSpace, drive.TotalSize); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        }
        return made.ToImmutable();
    }

    async Task LoadWeather(string city)
    {
        // Try again sooner after a failure.
        if (_live.Weather.TryGetValue(city, out var last) && DateTime.Now - last.At < TimeSpan.FromMinutes(last.Weather == null && !last.Missing ? 2 : 30) || !_fetching.Add(city)) return;
        WeatherReport report;
        try { var found = await _platform.Weather(city); report = new(found, found == null, DateTime.Now); }
        catch (Exception e)
        {
            Log.Write("No weather", e);
            // An older report beats none.
            report = new(last?.Weather, false, DateTime.Now.AddMinutes(last?.Weather == null ? 0 : -28));
        }
        _fetching.Remove(city);
        SetLive(_live with { Weather = _live.Weather.SetItem(city, report) });
    }

    async Task LoadPhoto(string file)
    {
        if (_live.Photos.ContainsKey(file) || !_fetching.Add(file)) return;
        var photo = await Task.Run(() => { using var read = Decode(file, 1600); return read == null ? null : SKImage.FromBitmap(read); });
        // A missing one stays in the set, so it isn't looked for every second.
        if (photo != null) SetLive(_live with { Photos = _live.Photos.SetItem(file, photo) });
    }

    // --- Adding and changing ---

    /// <summary>Every kind of widget, as it would look.</summary>
    public void ShowWidgets(Cell place)
    {
        var sample = _live with
        {
            Battery = _live.Battery ?? _platform.Battery() ?? (80, true), Drives = _live.Drives.Count > 0 ? _live.Drives : Drives(),
            Weather = _live.Weather.SetItem("sample", new(new("Your city", 21, 24, 13, 2), false, DateTime.Now)),
        };
        var grid = new WrapPanel { HorizontalAlignment = HorizontalAlignment.Center, Margin = new(20) };
        foreach (var info in WidgetInfo.All)
        {
            var widget = new Widget(info.Kind);
            if (info.Kind == WidgetKind.Weather) widget = widget.With("city", "sample");
            if (info.Kind == WidgetKind.Note) widget = widget.With("text", "Remember this");
            if (info.Kind == WidgetKind.Todo) widget = widget.With("tasks", "x Pick a widget\n- Put it somewhere\n- Tick this off");
            if (info.Kind == WidgetKind.Countdown) widget = widget.With("date", DateTime.Today.AddDays(12).ToString("yyyy-MM-dd")).With("from", DateTime.Today.AddDays(-20).ToString("yyyy-MM-dd")).With("title", "Something good");
            var face = WidgetArt.Paint(widget, sample, 84, 1.7f);
            var scale = Math.Min(230 / face.Bounds.Width, 150 / face.Bounds.Height);
            var clip = Geometry.Parse("M" + string.Join(" L", face.Outline.Select(p => FormattableString.Invariant($"{(p.X - face.Bounds.Left) * scale:0.##},{(p.Y - face.Bounds.Top) * scale:0.##}"))) + " Z");
            var card = new Button
            {
                Background = Brushes.Transparent, Width = 270, Padding = new(12), Margin = new(4), CornerRadius = new(12), HorizontalContentAlignment = HorizontalAlignment.Center,
                Content = new StackPanel
                {
                    Spacing = 4,
                    Children =
                    {
                        new Panel { Height = 156, Children = { new Image { Source = Shown(face.Image), Width = face.Bounds.Width * scale, Height = face.Bounds.Height * scale, Stretch = Stretch.Fill, Clip = clip, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center } } },
                        new TextBlock { Text = info.Title, FontWeight = FontWeight.SemiBold, Foreground = B(_look.Ink), HorizontalAlignment = HorizontalAlignment.Center },
                        new TextBlock { Text = info.About, FontSize = 13, Foreground = B(_look.Quiet), HorizontalAlignment = HorizontalAlignment.Center, TextWrapping = TextWrapping.Wrap, TextAlignment = TextAlignment.Center },
                    },
                },
            };
            Avalonia.Automation.AutomationProperties.SetName(card, info.Title);
            card.Click += (_, _) => EditWidget(new(info.Kind), place, null);
            grid.Children.Add(card);
        }
        var close = HexButton("Close", "M14.5,14.5 L25.5,25.5 M25.5,14.5 L14.5,25.5", CloseLayer);
        (close.HorizontalAlignment, close.VerticalAlignment, close.Margin) = (HorizontalAlignment.Right, VerticalAlignment.Top, new(12));
        var title = Words("Choose a widget", 22, weight: FontWeight.SemiBold);
        (title.HorizontalAlignment, title.Margin) = (HorizontalAlignment.Center, new(0, 22, 0, 0));
        ShowLayer(new Panel { Background = Brushes.Black, Children = { new ScrollViewer { Content = new StackPanel { Children = { title, grid } } }, close } }, from: "scale(.97)");
    }

    /// <summary>A form for a widget. A new one goes on to choosing its area, unless there is nothing to fill in.</summary>
    void EditWidget(Widget start, Cell place, Cell? old)
    {
        var widget = start;
        var list = new StackPanel { Spacing = 10 };
        list.Children.Add(Words(start.Info.Title, 20, weight: FontWeight.SemiBold));
        var problem = Words("", 13);
        problem.Foreground = B(SKColor.Parse("#FF8A80"));
        void Label(string text) => list.Children.Add(Words(text, 13, quiet: true));
        TextBox Box(string label, string key, int most = 60)
        {
            Label(label);
            var box = new TextBox { Text = widget[key], MaxLength = most, MinHeight = 40, VerticalContentAlignment = VerticalAlignment.Center };
            Avalonia.Automation.AutomationProperties.SetName(box, label);
            box.TextChanged += (_, _) => widget = widget.With(key, string.IsNullOrWhiteSpace(box.Text) ? null : box.Text.Trim());
            list.Children.Add(box);
            return box;
        }
        void Choices(string label, string key, IReadOnlyList<string> options, string standard)
        {
            Label(label);
            var row = new WrapPanel();
            list.Children.Add(row);
            void Fill()
            {
                row.Children.Clear();
                foreach (var option in options)
                {
                    var button = Push(option, () => { widget = widget.With(key, option); Fill(); }, strong: option == (widget[key] ?? standard));
                    button.Margin = new(0, 0, 6, 6);
                    row.Children.Add(button);
                }
            }
            Fill();
        }
        TextBox? first = null;
        Func<string?> check = () => null;
        switch (start.Kind)
        {
            case WidgetKind.Search: Choices("Search with", "engine", [.. WidgetLogic.Engines.Select(e => e.Name)], WidgetLogic.Engines[0].Name); break;
            case WidgetKind.Storage: Choices("Drive", "drive", [.. (_live.Drives.Count > 0 ? _live.Drives : Drives()).Keys.Order().Take(8)], Live.Drive); break;
            case WidgetKind.Weather:
                first = Box("City", "city");
                Choices("Temperature", "units", ["C", "F"], "C");
                Label("Weather data by Open-Meteo.com");
                check = () => widget["city"] == null ? "Type a city" : null;
                break;
            case WidgetKind.Note:
                first = Box("Note", "text", 300);
                (first.AcceptsReturn, first.TextWrapping, first.MinHeight, first.VerticalContentAlignment) = (true, TextWrapping.Wrap, 110, VerticalAlignment.Top);
                break;
            case WidgetKind.Countdown:
                first = Box("What for", "title");
                Label("Date");
                var calendar = new CalendarDatePicker { HorizontalAlignment = HorizontalAlignment.Stretch, SelectedDate = DateTime.TryParseExact(widget["date"], "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var day) ? day : null };
                calendar.SelectedDateChanged += (_, _) => widget = widget.With("date", calendar.SelectedDate?.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture));
                list.Children.Add(calendar);
                check = () => widget["date"] == null ? "Pick a date" : null;
                break;
            case WidgetKind.Clock:
                Label("City, or empty for the time here");
                first = new TextBox { Text = widget["place"], MinHeight = 40, VerticalContentAlignment = VerticalAlignment.Center };
                Avalonia.Automation.AutomationProperties.SetName(first, "City");
                var found = new StackPanel();
                var typed = first;
                first.TextChanged += (_, _) =>
                {
                    var text = (typed.Text ?? "").Trim();
                    if (text == widget["place"]) return;
                    widget = widget.With("zone", null).With("place", null);
                    found.Children.Clear();
                    if (text == "") return;
                    foreach (var (city, zone) in WidgetLogic.Cities.Value.Where(c => c.City.Contains(text, StringComparison.CurrentCultureIgnoreCase)).Take(5))
                        found.Children.Add(Row(city, () => { widget = widget.With("zone", zone).With("place", city); found.Children.Clear(); typed.Text = city; }));
                    if (found.Children.Count == 0) found.Children.Add(Words("No match. Try the biggest city in that time zone.", 13, quiet: true));
                };
                list.Children.Add(first);
                list.Children.Add(found);
                check = () => !string.IsNullOrWhiteSpace(typed.Text) && widget["zone"] == null ? "Pick a city from the list, or leave it empty" : null;
                break;
            case WidgetKind.Photo:
                var chosen = Words(widget["picture"] == null ? "" : "A picture is chosen", 13, quiet: true);
                list.Children.Add(Push("Choose a picture", async () => { if (await PickPicture(1600) is { } own) { widget = widget.With("picture", own); chosen.Text = "A picture is chosen"; } }));
                list.Children.Add(chosen);
                check = () => widget["picture"] == null ? "Choose a picture first" : null;
                break;
        }
        if (start.Kind != WidgetKind.Photo)
        {
            Label("Color");
            var row = new WrapPanel();
            void Fill()
            {
                row.Children.Clear();
                var own = Push("Its own", () => { widget = widget with { Color = null }; Fill(); }, strong: widget.Color == null);
                own.Margin = new(0, 0, 6, 0);
                row.Children.Add(own);
                foreach (var (name, color) in Look.Paints)
                {
                    var swatch = Swatch(new(color), name, () => { widget = widget with { Color = color }; Fill(); });
                    swatch.Opacity = widget.Color == null || widget.Color == color ? 1 : .4;
                    row.Children.Add(swatch);
                }
            }
            Fill();
            list.Children.Add(row);
        }
        list.Children.Add(problem);
        void Finish()
        {
            if (check() is { } wrong) { problem.Text = wrong; return; }
            // The ring starts closing on the day you set it up.
            if (widget.Kind == WidgetKind.Countdown && widget["date"] != start["date"]) widget = widget.With("from", DateTime.Today.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture));
            if (old is not { } at) { ChooseArea(widget, place, null); return; }
            CloseLayer();
            Store(_hub.Fields[_screen].Place(at, widget), true);
            RefreshLive();
        }
        if (first is { AcceptsReturn: false }) first.KeyDown += (_, e) => { if (e.Key == Key.Enter) { e.Handled = true; Finish(); } };
        list.Children.Add(new StackPanel
        {
            Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right,
            Children = { Push("Cancel", CloseLayer, bare: true), Push(old == null ? "Choose its area" : "Save", Finish, strong: true) },
        });
        Dialog(list, 430);
        if (first != null) Dispatcher.UIThread.Post(() => first.Focus(), DispatcherPriority.Input);
    }

    void Dialog(Control content, double width) => ShowLayer(new Border
    {
        Width = width, MaxHeight = Math.Max(300, Bounds.Height - 120), Padding = new(22), CornerRadius = new(14), Background = B(_look.Surface),
        Child = new ScrollViewer { Content = content, HorizontalScrollBarVisibility = Avalonia.Controls.Primitives.ScrollBarVisibility.Disabled },
        HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
    });

    /// <summary>Lights up the area a widget will cover, which dragging makes larger or smaller.</summary>
    public void ChooseArea(Widget widget, Cell place, Cell? old)
    {
        CloseLayer();
        _placing = (widget, old);
        // Lift the old one off, so its own hexagons count as free.
        if (old is { } at) _view.Field = _hub.Fields[_screen].Remove(at);
        var free = widget.Shape.Select(c => place.Plus(c)).Where(_view.CanHold).ToHashSet();
        _view.Shape = Area.Around(place, free);
        BuildBar();
    }

    public void StopPlacing()
    {
        (_placing, _view.Shape, _view.Field) = (null, null, _hub.Fields[_screen]);
        BuildBar();
        HideBarSoon();
    }

    public void PlaceIt()
    {
        if (_placing is not { } placing || _view.Shape is not { } shape) return;
        shape = shape.Union(Area.Holes(shape));
        if (shape.Count == 0) { Toast("Drag over at least one hexagon"); return; }
        if (!Area.Joined(shape)) { Toast("The hexagons need to touch each other"); return; }
        var at = shape.OrderBy(c => c.R).ThenBy(c => c.Q).First();
        var field = _hub.Fields[_screen];
        if (placing.Old is { } old) field = field.Remove(old);
        var after = field.Place(at, placing.Widget with { Shape = [.. shape.OrderBy(c => c.R).ThenBy(c => c.Q).Select(c => c.Minus(at))] });
        if (ReferenceEquals(after, field)) { Toast("Something else is in the middle of that area"); return; }
        (_placing, _view.Shape) = (null, null);
        Store(after, remember: true);
        RefreshLive();
        BuildBar();
        HideBarSoon();
    }

    // --- Using ---

    void UseWidget(Cell at, double along)
    {
        var widget = _hub.Fields[_screen].Widgets[at];
        switch (widget.Kind)
        {
            case WidgetKind.Search: SearchFrom(at, widget); break;
            case WidgetKind.Music: _platform.Music(along < 1 / 3.0 ? -1 : along > 2 / 3.0 ? 1 : 0); break;
            case WidgetKind.Todo: OpenJobs(at); break;
            case WidgetKind.Storage: OpenQuietly(new(TileKind.Path, "This drive", widget["drive"] ?? Live.Drive)); break;
            case WidgetKind.Note or WidgetKind.Countdown or WidgetKind.Weather or WidgetKind.Photo or WidgetKind.Clock: EditWidget(widget, at, at); break;
        }
    }

    void OpenQuietly(Tile tile)
    {
        try { _platform.Open(tile); }
        catch (Exception e) { Log.Write($"Could not open {tile.Name}", e); Toast($"{tile.Name} could not be opened"); }
    }

    /// <summary>A box to type in, right where the search bar is.</summary>
    void SearchFrom(Cell at, Widget widget)
    {
        var cells = widget.Shape.Select(c => _view.PointOf(at.Plus(c))).ToList();
        double x = (cells.Min(p => p.X) + cells.Max(p => p.X)) / 2, y = (cells.Min(p => p.Y) + cells.Max(p => p.Y)) / 2, wide = Math.Clamp(cells.Max(p => p.X) - cells.Min(p => p.X) + 60, 360, 760);
        var engine = widget["engine"] ?? WidgetLogic.Engines[0].Name;
        var box = new TextBox { Watermark = $"Search {engine} or type an address", MinHeight = 50, FontSize = 18, CornerRadius = new(25), Padding = new(22, 8), VerticalContentAlignment = VerticalAlignment.Center };
        box.KeyDown += (_, e) =>
        {
            if (e.Key != Key.Enter || string.IsNullOrWhiteSpace(box.Text)) return;
            e.Handled = true;
            var text = box.Text;
            CloseLayer();
            OpenQuietly(new(TileKind.Website, engine, WidgetLogic.SearchAddress(engine, text)));
        };
        var origin = _view.TranslatePoint(default, _layer.Parent as Visual ?? this) ?? default;
        ShowLayer(new Border
        {
            Width = wide, HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Top, Background = B(_look.Surface), CornerRadius = new(27), Padding = new(2),
            Margin = new(Math.Clamp(origin.X + x - wide / 2, 8, Math.Max(8, Bounds.Width - wide - 8)) - _screenInset.Left, origin.Y + y - 27 - _screenInset.Top, 0, 0), Child = box,
        });
        Dispatcher.UIThread.Post(() => box.Focus(), DispatcherPriority.Input);
    }

    /// <summary>A to-do list to work on. Changes are kept as you make them.</summary>
    void OpenJobs(Cell at)
    {
        var screen = _screen;
        var rows = new StackPanel();
        var add = new TextBox { Watermark = "New task", MaxLength = 120, MinHeight = 40, VerticalContentAlignment = VerticalAlignment.Center };
        List<Job> Now() => _hub.Fields[screen].Widgets.TryGetValue(at, out var w) ? Job.Read(w["tasks"]) : [];
        void Keep(IEnumerable<Job> jobs)
        {
            var field = _hub.Fields[screen];
            if (screen != _screen || !field.Widgets.TryGetValue(at, out var w)) return;
            Store(field.Place(at, w.With("tasks", Job.Write(jobs))), remember: true);
            Fill();
        }
        void Fill()
        {
            rows.Children.Clear();
            var jobs = Now();
            for (var i = 0; i < jobs.Count; i++)
            {
                var (index, job) = (i, jobs[i]);
                var text = Words(job.Text, quiet: job.Done);
                if (job.Done) text.TextDecorations = TextDecorations.Strikethrough;
                var tick = new CheckBox { Content = text, IsChecked = job.Done, MinHeight = 36 };
                tick.IsCheckedChanged += (_, _) => Keep(Now().Select((j, k) => k == index ? j with { Done = !j.Done } : j));
                rows.Children.Add(tick);
            }
            if (jobs.Any(j => j.Done)) rows.Children.Add(Push("Clear finished tasks", () => Keep(Now().Where(j => !j.Done)), bare: true));
        }
        void Add()
        {
            if (string.IsNullOrWhiteSpace(add.Text)) return;
            Keep([.. Now(), new(add.Text.Trim(), false)]);
            add.Text = "";
            add.Focus();
        }
        add.KeyDown += (_, e) => { if (e.Key == Key.Enter) { e.Handled = true; Add(); } };
        Fill();
        Dialog(new StackPanel { Spacing = 12, Children = { Words("To-do list", 20, weight: FontWeight.SemiBold), add, rows, new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right, Children = { Push("Add", Add), Push("Done", CloseLayer, strong: true) } } } }, 420);
        Dispatcher.UIThread.Post(() => add.Focus(), DispatcherPriority.Input);
    }
}
