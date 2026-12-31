using System.Collections.Immutable;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace WorkspaceHub;

public enum TileKind { App, Website, Path }

/// <summary>Something a hexagon opens. Workspace names the screen to switch to when it opens, if any.</summary>
public record Tile(TileKind Kind, string Name, string Target, uint Color = 0xFF30353B, string? Workspace = null)
{
    [JsonIgnore] public string Key => $"{Kind}:{Target}";
}

/// <summary>What is on one hexagon: a tile, or paint.</summary>
public record Item(Tile? Tile = null, uint? Paint = null);

/// <summary>Everything on one screen. Never changes in place, so undo is just keeping the old one.</summary>
public sealed class Field(ImmutableDictionary<Cell, Item>? items = null)
{
    public ImmutableDictionary<Cell, Item> Items { get; } = items ?? ImmutableDictionary<Cell, Item>.Empty;

    public Tile? Tile(Cell cell) => Items.GetValueOrDefault(cell)?.Tile;
    public uint? Paint(Cell cell) => Items.GetValueOrDefault(cell)?.Paint;

    public Field Put(Cell cell, Tile tile) => new(Items.SetItem(cell, new(tile)));
    public Field Remove(Cell cell) => new(Items.Remove(cell));

    /// <summary>Paints a bare hexagon, or rubs it out. Tiles are left alone.</summary>
    public Field Brush(Cell cell, uint? color) =>
        Tile(cell) != null || Paint(cell) == color ? this : color == null ? Remove(cell) : new(Items.SetItem(cell, new(Paint: color)));

    /// <summary>Moves a tile. If another is there, they trade places.</summary>
    public Field Move(Cell from, Cell to)
    {
        if (from == to || !Items.TryGetValue(from, out var moving)) return this;
        var left = Items.Remove(from);
        if (Items.TryGetValue(to, out var other) && other.Tile != null) left = left.SetItem(from, other);
        return new(left.SetItem(to, moving));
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
    public double Slope { get; init; } = 2.3;
    public bool ActAsDesktop { get; init; } = true;
    public bool PauseWhenCovered { get; init; } = true;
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

    record SavedItem(int Q, int R, Tile? Tile, uint? Paint);
    record Saved(int Version, Settings? Settings, List<Workspace>? Workspaces, Dictionary<string, List<SavedItem>>? Fields);

    static readonly JsonSerializerOptions Options = new()
    {
        WriteIndented = true, PropertyNameCaseInsensitive = true, Converters = { new JsonStringEnumConverter() },
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };

    public string ToJson() => JsonSerializer.Serialize(new Saved(1, Settings, Workspaces, Fields.ToDictionary(
        f => f.Key, f => f.Value.Items.Select(i => new SavedItem(i.Key.Q, i.Key.R, i.Value.Tile, i.Value.Paint)).ToList())), Options);

    public static Hub FromJson(string text)
    {
        var saved = JsonSerializer.Deserialize<Saved>(text, Options) ?? throw new JsonException("Empty file");
        var hub = new Hub { Settings = saved.Settings ?? new() };
        hub.Workspaces.AddRange(saved.Workspaces ?? []);
        foreach (var (id, items) in saved.Fields ?? [])
            hub.Fields[id] = new(items.GroupBy(i => new Cell(i.Q, i.R)).ToImmutableDictionary(g => g.Key, g => new Item(g.Last().Tile, g.Last().Paint)));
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
