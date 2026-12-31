using System.Collections.Immutable;
using System.Globalization;
using System.Text.Json;
using System.Text.Json.Serialization;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>Names are saved with the grid, so renaming one here loses the widgets of that kind.</summary>
public enum WidgetKind { Search, Clock, Analog, Date, Month, Weather, Note, Todo, Countdown, Photo, Music, Battery, Storage }

/// <summary>What a kind of widget is called, the area a new one starts with, and its artwork's color.</summary>
public sealed record WidgetInfo(WidgetKind Kind, string Title, string About, int Width, bool Tall, uint Hue)
{
    public static readonly WidgetInfo[] All =
    [
        new(WidgetKind.Search, "Search bar", "Search the web in your browser", 5, false, 0xFF4B5BD6),
        new(WidgetKind.Clock, "Clock", "The time, under a sky that follows the hour", 3, true, 0xFF2F7FD0),
        new(WidgetKind.Analog, "Clock with hands", "A clock face in a hexagon", 3, true, 0xFF2F7FD0),
        new(WidgetKind.Date, "Date", "Today, over a landscape for the season", 3, true, 0xFF3C8D7A),
        new(WidgetKind.Month, "Month", "This month at a glance", 4, true, 0xFF3C8D7A),
        new(WidgetKind.Weather, "Weather", "Now, and today's high and low", 3, true, 0xFF2F7FD0),
        new(WidgetKind.Note, "Note", "A few words to keep in sight", 3, true, 0xFFF2CF63),
        new(WidgetKind.Todo, "To-do list", "Tick things off", 4, true, 0xFF1F8A78),
        new(WidgetKind.Countdown, "Countdown", "A ring that closes as the day comes", 3, true, 0xFFC2417C),
        new(WidgetKind.Photo, "Photo", "A picture from your PC", 3, true, 0xFF56616E),
        new(WidgetKind.Music, "Music buttons", "Play, pause and skip", 3, false, 0xFF9A3FD0),
        new(WidgetKind.Battery, "Battery", "Fills up hexagon by hexagon", 2, false, 0xFF2FA866),
        new(WidgetKind.Storage, "Storage", "Free space on a drive", 2, false, 0xFF3A86D8),
    ];

    public static WidgetInfo Of(WidgetKind kind) => All.First(i => i.Kind == kind);

    /// <summary>A plain bar, or with Tall a shorter row above and below it too, around the middle.</summary>
    public ImmutableArray<Cell> Footprint()
    {
        var row = Enumerable.Range(-(Width / 2), Width).ToList();
        IEnumerable<Cell> cells = row.Select(q => new Cell(q, 0));
        if (Tall) cells = [.. row.Skip(1).Select(q => new Cell(q, -1)), .. cells, .. row.SkipLast(1).Select(q => new Cell(q, 1))];
        return [.. cells];
    }
}

/// <summary>A widget and the hexagons it covers, counted from the one it is kept at. Color null means its own colors.</summary>
public sealed record Widget(WidgetKind Kind, ImmutableArray<Cell> Shape, uint? Color, ImmutableDictionary<string, string> Data)
{
    public Widget(WidgetKind kind) : this(kind, WidgetInfo.Of(kind).Footprint(), null, ImmutableDictionary<string, string>.Empty) { }
    [JsonIgnore] public WidgetInfo Info => WidgetInfo.Of(Kind);
    public string? this[string key] => Data.GetValueOrDefault(key);
    public Widget With(string key, string? value) => this with { Data = value == null ? Data.Remove(key) : Data.SetItem(key, value) };
}

/// <summary>Areas of hexagons.</summary>
public static class Area
{
    static readonly Cell[] Sides = [new(1, -1), new(1, 0), new(0, 1), new(-1, 1), new(-1, 0), new(0, -1)];
    /// <summary>The hexagon on a side, where side 0 runs from the top corner clockwise.</summary>
    public static Cell Next(this Cell cell, int side) => new(cell.Q + Sides[side].Q, cell.R + Sides[side].R);
    public static Cell Plus(this Cell a, Cell b) => new(a.Q + b.Q, a.R + b.R);
    public static Cell Minus(this Cell a, Cell b) => new(a.Q - b.Q, a.R - b.R);

    /// <summary>Everything that can be reached from one hexagon without leaving the area.</summary>
    public static ImmutableHashSet<Cell> Around(Cell start, IReadOnlySet<Cell> cells)
    {
        if (!cells.Contains(start)) return [];
        var reached = new HashSet<Cell> { start };
        var queue = new Queue<Cell>(reached);
        while (queue.TryDequeue(out var cell))
            for (var side = 0; side < 6; side++)
                if (cells.Contains(cell.Next(side)) && reached.Add(cell.Next(side))) queue.Enqueue(cell.Next(side));
        return [.. reached];
    }

    public static bool Joined(IReadOnlySet<Cell> cells) => cells.Count > 0 && Around(cells.First(), cells).Count == cells.Count;

    /// <summary>The hexagons closed in by an area on all sides.</summary>
    public static ImmutableHashSet<Cell> Holes(IReadOnlySet<Cell> cells)
    {
        if (cells.Count == 0) return [];
        int q0 = cells.Min(c => c.Q) - 1, q1 = cells.Max(c => c.Q) + 1, r0 = cells.Min(c => c.R) - 1, r1 = cells.Max(c => c.R) + 1;
        var open = new HashSet<Cell>();
        for (var q = q0; q <= q1; q++) for (var r = r0; r <= r1; r++) if (!cells.Contains(new(q, r))) open.Add(new(q, r));
        return [.. open.Except(Around(new(q0, r0), open))];
    }

    /// <summary>The outline of joined hexagons as one rounded shape, clockwise, pulled in by a gap, in grid units.</summary>
    public static SKPoint[] Outline(ImmutableArray<Cell> shape, float gap)
    {
        var set = shape.ToHashSet();
        var sides = new List<(SKPoint From, SKPoint To)>();
        foreach (var cell in shape)
            for (var i = 0; i < 6; i++)
                if (!set.Contains(cell.Next(i))) sides.Add((cell.Center + Hex.Corners[i], cell.Center + Hex.Corners[(i + 1) % 6]));
        static float Far(SKPoint a, SKPoint b) => (a - b).LengthSquared;
        // Follow the outer sides end to end, starting from one at the very top, until they meet again.
        var loop = new List<(SKPoint From, SKPoint To)> { sides.MinBy(s => s.From.Y) };
        sides.Remove(loop[0]);
        while (Far(loop[^1].To, loop[0].From) > .01f && sides.Count > 0)
        {
            var next = sides.MinBy(s => Far(s.From, loop[^1].To));
            sides.Remove(next);
            loop.Add(next);
        }
        var points = loop.Select(s => s.From).ToArray();
        SKPoint Outward(SKPoint a, SKPoint b) { var d = b - a; return new(d.Y / d.Length, -d.X / d.Length); }
        var inner = points.Select((p, i) =>
        {
            SKPoint before = Outward(points[(i + points.Length - 1) % points.Length], p), after = Outward(p, points[(i + 1) % points.Length]);
            var by = gap / (1 + before.X * after.X + before.Y * after.Y);
            return new SKPoint(p.X - (before.X + after.X) * by, p.Y - (before.Y + after.Y) * by);
        }).ToArray();
        return Hex.Round(inner, .2f, 4);
    }

    /// <summary>The largest box for words that fits inside a shape, in grid units.</summary>
    public static SKRect Box(ImmutableArray<Cell> shape)
    {
        const float step = .2f;
        var cells = shape.ToHashSet();
        float left = shape.Min(c => c.Center.X) - 1, top = shape.Min(c => c.Center.Y) - 1;
        int across = (int)((shape.Max(c => c.Center.X) + 1 - left) / step) + 1, down = (int)((shape.Max(c => c.Center.Y) + 1 - top) / step) + 1;
        var (best, most, heights) = (SKRect.Empty, 0f, new int[across]);
        for (var y = 0; y < down; y++)
        {
            for (var x = 0; x < across; x++) heights[x] = cells.Contains(Cell.Nearest(new(left + x * step, top + y * step))) ? heights[x] + 1 : 0;
            for (var x = 0; x < across; x++)
            {
                var high = heights[x];
                for (var end = x; end < across && heights[end] > 0; end++)
                {
                    high = Math.Min(high, heights[end]);
                    float w = (end - x) * step, h = (high - 1) * step;
                    // Long thin strips hold less than their area suggests.
                    var worth = Math.Min(w, h * 5) * Math.Min(h, w * 1.6f) + w * h * .1f;
                    if (worth > most + .001f) (most, best) = (worth, new(left + x * step, top + (y - high + 1) * step, left + end * step, top + y * step));
                }
            }
        }
        return best;
    }
}

public record Job(string Text, bool Done)
{
    public static List<Job> Read(string? saved) => [.. (saved ?? "").Split('\n').Where(l => l.Length > 2).Select(l => new Job(l[2..], l.StartsWith('x')))];
    public static string Write(IEnumerable<Job> jobs) => string.Join('\n', jobs.Select(j => (j.Done ? "x " : "- ") + j.Text.ReplaceLineEndings(" ")));
}

/// <summary>Temperatures are in Celsius. Code is the weather as the World Meteorological Organization numbers it.</summary>
public record Weather(string Place, double Now, double High, double Low, int Code)
{
    [JsonIgnore] public string Words => Code switch
    {
        0 => "Clear", 1 or 2 => "Partly cloudy", 3 => "Cloudy", 45 or 48 => "Fog", >= 51 and <= 57 => "Drizzle", >= 61 and <= 67 => "Rain", >= 71 and <= 77 => "Snow",
        >= 80 and <= 82 => "Showers", 85 or 86 => "Snow showers", >= 95 and <= 99 => "Thunderstorm", _ => "Unknown",
    };

    public static string Degrees(double celsius, bool fahrenheit) => $"{Math.Round(fahrenheit ? celsius * 9 / 5 + 32 : celsius):0}°";

    public static Weather Read(string place, string json)
    {
        using var all = JsonDocument.Parse(json);
        JsonElement now = all.RootElement.GetProperty("current"), day = all.RootElement.GetProperty("daily");
        return new(place, now.GetProperty("temperature_2m").GetDouble(), day.GetProperty("temperature_2m_max")[0].GetDouble(), day.GetProperty("temperature_2m_min")[0].GetDouble(), now.GetProperty("weather_code").GetInt32());
    }

    static readonly HttpClient Web = new() { Timeout = TimeSpan.FromSeconds(15) };

    /// <summary>Looks a city up by name and gets its weather from Open-Meteo. Null if no such city is known.</summary>
    public static async Task<Weather?> Fetch(string city)
    {
        using var found = JsonDocument.Parse(await Web.GetStringAsync("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + Uri.EscapeDataString(city.Trim())));
        if (!found.RootElement.TryGetProperty("results", out var places) || places.GetArrayLength() == 0) return null;
        var place = places[0];
        var spot = FormattableString.Invariant($"latitude={place.GetProperty("latitude").GetDouble()}&longitude={place.GetProperty("longitude").GetDouble()}");
        return Read(place.GetProperty("name").GetString() ?? city, await Web.GetStringAsync($"https://api.open-meteo.com/v1/forecast?{spot}&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"));
    }
}

/// <summary>What is known about a place's weather. Neither a report nor Missing means it could not be reached.</summary>
public record WeatherReport(Weather? Weather, bool Missing, DateTime At);

/// <summary>Everything widgets show that changes by itself.</summary>
public sealed record Live(DateTime Now)
{
    /// <summary>Charge from 0 to 100 and whether it is plugged in. Null without a battery.</summary>
    public (int Percent, bool Charging)? Battery { get; init; }
    public ImmutableDictionary<string, WeatherReport> Weather { get; init; } = ImmutableDictionary<string, WeatherReport>.Empty;
    /// <summary>Free and total bytes for each drive.</summary>
    public ImmutableDictionary<string, (long Free, long All)> Drives { get; init; } = ImmutableDictionary<string, (long, long)>.Empty;
    public ImmutableDictionary<string, SKImage> Photos { get; init; } = ImmutableDictionary<string, SKImage>.Empty;

    /// <summary>Changes whenever a widget has something new to show.</summary>
    public object Stamp(Widget w) => w.Kind switch
    {
        WidgetKind.Clock or WidgetKind.Analog => Now.Ticks / TimeSpan.TicksPerMinute,
        WidgetKind.Date or WidgetKind.Month or WidgetKind.Countdown => Now.Date,
        WidgetKind.Weather => (Now.Hour, Weather.GetValueOrDefault(w["city"] ?? "")),
        WidgetKind.Battery => Battery ?? (-1, false),
        WidgetKind.Storage => Drives.GetValueOrDefault(w["drive"] ?? Drive).Free >> 26,
        WidgetKind.Photo => Photos.ContainsKey(w["picture"] ?? ""),
        _ => 0,
    };

    public static string Drive => Path.GetPathRoot(Environment.SystemDirectory) is { Length: > 0 } root ? root : "/";
}

public static class WidgetLogic
{
    public static readonly (string Name, string Address)[] Engines =
    [
        ("Google", "https://www.google.com/search?q="), ("DuckDuckGo", "https://duckduckgo.com/?q="), ("Bing", "https://www.bing.com/search?q="),
        ("Brave", "https://search.brave.com/search?q="), ("Startpage", "https://www.startpage.com/do/search?q="),
    ];

    /// <summary>A web address is opened as it is; anything else is searched for.</summary>
    public static string SearchAddress(string? engine, string text)
    {
        text = text.Trim();
        if (!text.Contains(' ') && (text.Contains("://") || text.IndexOf('.') is > 0 and var dot && dot < text.Length - 1)
            && Uri.TryCreate(text.Contains("://") ? text : "https://" + text, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https" && uri.Host.Contains('.') && char.IsLetter(uri.Host[^1])) return uri.AbsoluteUri;
        return (Engines.FirstOrDefault(e => e.Name == engine).Address ?? Engines[0].Address) + Uri.EscapeDataString(text);
    }

    static DateTime? Day(string? text) => DateTime.TryParseExact(text, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var day) ? day : null;

    /// <summary>For example "12 days" or "Today", or null if no date is set.</summary>
    public static string? Countdown(string? date, DateTime today) => Day(date) is not { } day ? null : (day - today.Date).Days switch
    {
        0 => "Today", 1 => "1 day", > 0 and var n => $"{n} days", -1 => "1 day ago", var n => $"{-n} days ago",
    };

    /// <summary>How much of the wait is over. Without a start, the last hundred days count.</summary>
    public static float CountdownShare(string? from, string? date, DateTime today)
    {
        if (Day(date) is not { } end) return 0;
        var start = Day(from) is { } s && s < end ? s : end.AddDays(-100);
        return (float)Math.Clamp((today.Date - start).TotalDays / (end - start).TotalDays, 0, 1);
    }

    /// <summary>The days of a month in rows of seven, with 0 before the first and after the last.</summary>
    public static int[][] Month(DateTime day, DayOfWeek first)
    {
        var before = ((int)new DateTime(day.Year, day.Month, 1).DayOfWeek - (int)first + 7) % 7;
        var length = DateTime.DaysInMonth(day.Year, day.Month);
        return [.. Enumerable.Range(0, (before + length + 6) / 7).Select(row => Enumerable.Range(0, 7).Select(i => row * 7 + i - before + 1 is var d && d >= 1 && d <= length ? d : 0).ToArray())];
    }

    /// <summary>The cities Windows names for its time zones.</summary>
    public static readonly Lazy<(string City, string Zone)[]> Cities = new(() => [.. TimeZoneInfo.GetSystemTimeZones().SelectMany(zone =>
    {
        var names = zone.DisplayName[(zone.DisplayName.IndexOf(") ") is >= 0 and var i ? i + 2 : 0)..].Split(',', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries).AsEnumerable();
        if (zone.Id.Contains('/')) names = [zone.Id[(zone.Id.LastIndexOf('/') + 1)..].Replace('_', ' ')];
        return names.Select(n => (n, zone.Id));
    }).DistinctBy(c => c.n).OrderBy(c => c.n)]);

    public static DateTime TimeIn(string? zone, DateTime now)
    {
        if (zone == null) return now;
        try { return TimeZoneInfo.ConvertTime(now, TimeZoneInfo.Local, TimeZoneInfo.FindSystemTimeZoneById(zone)); }
        catch (Exception e) when (e is TimeZoneNotFoundException or InvalidTimeZoneException or ArgumentException) { return now; }
    }

    public static string Size(long bytes) => bytes >= 1L << 40 ? $"{bytes / (double)(1L << 40):0.0} TB" : bytes >= 1L << 30 ? $"{bytes / (double)(1L << 30):0} GB" : $"{bytes / (double)(1L << 20):0} MB";
}
