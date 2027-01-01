using System.Collections.Immutable;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace WorkspaceHub;

public enum TileKind { App, Website, Path }

/// <summary>
/// Something a hexagon opens. Workspace names the screen to switch to when it opens, if any. Picture is an
/// image chosen instead of its own icon, and Size how large the logo is drawn, where 1 just fits. Fill is
/// the color around the logo, or null for one that suits it.
/// </summary>
public record Tile(TileKind Kind, string Name, string Target, uint Color = 0xFF30353B, string? Workspace = null, string? Picture = null, double Size = 1, uint? Fill = null)
{
    [JsonIgnore] public string Key => $"{Kind}:{Target}";
    /// <summary>What its picture is kept under.</summary>
    [JsonIgnore] public string LogoKey => Picture != null ? "Picture:" + Picture : Kind == TileKind.Path && Fill is { } own ? $"{Key}#{own:X8}" : Key;
}

/// <summary>What is on one hexagon: a tile, paint, or a tile standing on paint.</summary>
public record Item(Tile? Tile = null, uint? Paint = null);

/// <summary>Everything on one screen. Never changes in place, so undo is just keeping the old one.</summary>
public sealed class Field(ImmutableDictionary<Cell, Item>? items = null, ImmutableDictionary<Cell, Widget>? widgets = null)
{
    public ImmutableDictionary<Cell, Item> Items { get; } = items ?? ImmutableDictionary<Cell, Item>.Empty;
    /// <summary>Widgets, each under the hexagon its area is counted from.</summary>
    public ImmutableDictionary<Cell, Widget> Widgets { get; } = widgets ?? ImmutableDictionary<Cell, Widget>.Empty;
    /// <summary>Which widget covers a hexagon.</summary>
    readonly Dictionary<Cell, Cell> _covered = (widgets ?? ImmutableDictionary<Cell, Widget>.Empty)
        .SelectMany(w => w.Value.Shape.Select(c => (Cell: w.Key.Plus(c), w.Key))).DistinctBy(c => c.Cell).ToDictionary(c => c.Cell, c => c.Key);

    public Tile? Tile(Cell cell) => Items.GetValueOrDefault(cell)?.Tile;
    public uint? Paint(Cell cell) => Items.GetValueOrDefault(cell)?.Paint;
    /// <summary>Where the widget over a hexagon is kept, or null.</summary>
    public Cell? WidgetAt(Cell cell) => _covered.TryGetValue(cell, out var at) ? at : null;
    /// <summary>Whether a tile or widget stands here.</summary>
    public bool Taken(Cell cell) => Tile(cell) != null || _covered.ContainsKey(cell);
    public IEnumerable<Cell> TakenCells => Items.Where(i => i.Value.Tile != null).Select(i => i.Key).Concat(_covered.Keys);

    Field With(Cell cell, Tile? tile, uint? paint) => new(tile == null && paint == null ? Items.Remove(cell) : Items.SetItem(cell, new(tile, paint)), Widgets);

    public Field Put(Cell cell, Tile tile) => _covered.ContainsKey(cell) ? this : With(cell, tile, Paint(cell));
    /// <summary>Takes a tile or widget away. The paint under it stays.</summary>
    public Field Remove(Cell cell) => WidgetAt(cell) is { } at ? new(Items, Widgets.Remove(at)) : With(cell, null, Paint(cell));
    /// <summary>Paints a hexagon, also under a tile. Null rubs the paint out.</summary>
    public Field Brush(Cell cell, uint? color) => Paint(cell) == color ? this : With(cell, Tile(cell), color);

    /// <summary>Puts a widget down, or changes the one kept there. Returns the same field if something is in the way.</summary>
    public Field Place(Cell at, Widget widget) =>
        widget.Shape.Any(c => Tile(at.Plus(c)) != null || WidgetAt(at.Plus(c)) is { } other && other != at) ? this : new(Items, Widgets.SetItem(at, widget));

    /// <summary>Moves a tile or widget, not the paint under it. Two tiles trade places.</summary>
    public Field Move(Cell from, Cell to)
    {
        if (from == to) return this;
        if (WidgetAt(from) is { } at)
        {
            var lifted = new Field(Items, Widgets.Remove(at));
            var after = lifted.Place(at.Plus(to.Minus(from)), Widgets[at]);
            return ReferenceEquals(after, lifted) ? this : after;
        }
        return Tile(from) is not { } moving || _covered.ContainsKey(to) ? this : With(from, Tile(to), Paint(from)).With(to, moving, Paint(to));
    }
}

public enum Background { Black, Windows, Picture }

public record Settings
{
    public Background Background { get; init; } = Background.Black;
    public string? Picture { get; init; }
    public double Dim { get; init; } = .25;
    public double HexSize { get; init; } = 62;
    /// <summary>How much higher the top of the screen stands than the bottom, in hexagon radii.</summary>
    public double Rise { get; init; }
    public bool ActAsDesktop { get; init; } = true;
    public bool PauseWhenCovered { get; init; } = true;
    /// <summary>How strong the waves from the mouse are. 0 turns them off.</summary>
    public double Ripples { get; init; } = 1;
    public bool HideBar { get; init; } = true;
    /// <summary>The light line around raised hexagons and the glow of their color on the floor.</summary>
    public bool Shine { get; init; } = true;
    public bool PauseOnBattery { get; init; } = true;
}

public record Workspace(string Id, string Name);

/// <summary>Everything the launcher remembers.</summary>
public sealed class Hub
{
    public const string Home = "home";
    public Settings Settings { get; set; } = new();
    public List<Workspace> Workspaces { get; } = [];
    public Dictionary<string, Field> Fields { get; } = new() { [Home] = new() };

    /// <summary>Apps you hid from the list or brought back, whatever the launcher would have done by itself.</summary>
    public Dictionary<string, bool> Hidden { get; } = [];

    record SavedItem(int Q, int R, Tile? Tile, uint? Paint);
    record Saved(int Version, Settings? Settings, List<Workspace>? Workspaces, Dictionary<string, List<SavedItem>>? Fields, Dictionary<string, bool>? Hidden = null, Dictionary<string, List<SavedWidget>>? Widgets = null);
    /// <summary>Shape lists the hexagons a widget covers as Q and R after each other.</summary>
    record SavedWidget(int Q, int R, WidgetKind Kind, int[] Shape, uint? Color, Dictionary<string, string>? Data);

    static readonly JsonSerializerOptions Options = new()
    {
        WriteIndented = true, PropertyNameCaseInsensitive = true, Converters = { new JsonStringEnumConverter() },
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };

    public string ToJson() => JsonSerializer.Serialize(new Saved(1, Settings, Workspaces, Fields.ToDictionary(
        f => f.Key, f => f.Value.Items.Select(i => new SavedItem(i.Key.Q, i.Key.R, i.Value.Tile, i.Value.Paint)).ToList()), Hidden, Fields.ToDictionary(
        f => f.Key, f => f.Value.Widgets.Select(w => new SavedWidget(w.Key.Q, w.Key.R, w.Value.Kind, [.. w.Value.Shape.SelectMany(c => new[] { c.Q, c.R })], w.Value.Color, w.Value.Data.ToDictionary())).ToList())), Options);

    public static Hub FromJson(string text)
    {
        var saved = JsonSerializer.Deserialize<Saved>(text, Options) ?? throw new JsonException("Empty file");
        var hub = new Hub { Settings = saved.Settings ?? new() };
        hub.Workspaces.AddRange(saved.Workspaces ?? []);
        foreach (var (id, items) in saved.Fields ?? [])
            hub.Fields[id] = new(items.GroupBy(i => new Cell(i.Q, i.R)).ToImmutableDictionary(g => g.Key, g => new Item(g.Last().Tile, g.Last().Paint)),
                saved.Widgets?.GetValueOrDefault(id)?.Where(w => w.Shape.Length > 1).DistinctBy(w => (w.Q, w.R)).ToImmutableDictionary(
                    w => new Cell(w.Q, w.R), w => new Widget(w.Kind, [.. w.Shape.Chunk(2).Where(c => c.Length == 2).Select(c => new Cell(c[0], c[1]))], w.Color, (w.Data ?? []).ToImmutableDictionary())));
        foreach (var (key, hidden) in saved.Hidden ?? []) hub.Hidden[key] = hidden;
        foreach (var workspace in hub.Workspaces) hub.Fields.TryAdd(workspace.Id, new());
        return hub;
    }

    /// <summary>Loads the saved file. Returns null if there is none yet. A damaged file is set aside, never overwritten.</summary>
    public static Hub? Load(string file)
    {
        if (!File.Exists(file)) return null;
        var text = File.ReadAllText(file);
        try { return FromJson(text); }
        catch (JsonException)
        {
            File.Move(file, $"{file}.damaged-{DateTime.Now:yyyyMMdd-HHmmss}", true);
            return null;
        }
    }

    public void Save(string file)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(file)!);
        File.WriteAllText(file + ".new", ToJson());
        File.Move(file + ".new", file, true);
    }
}
