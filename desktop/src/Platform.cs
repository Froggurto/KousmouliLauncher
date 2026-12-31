using SkiaSharp;

namespace WorkspaceHub;

/// <summary>What the launcher needs from the computer. Windows has the real one.</summary>
public interface IPlatform
{
    Task<IReadOnlyList<Tile>> FindApps();
    /// <summary>The icon for an app, file or folder, or null.</summary>
    Task<SKBitmap?> Icon(Tile tile);
    void Open(Tile tile);
    /// <summary>Whether something in the list is a console or system tool rather than an everyday app.</summary>
    bool IsTool(Tile app) => AppList.IsTool(app);
    /// <summary>A website's own icon, or null.</summary>
    Task<SKBitmap?> SiteIcon(string address) => WorkspaceHub.SiteIcon.Find(address);
    /// <summary>Charge from 0 to 100 and whether it is plugged in, or null without a battery.</summary>
    (int Percent, bool Charging)? Battery() => null;
    /// <summary>Presses a music key: -1 for previous, 0 for play or pause, 1 for next.</summary>
    void Music(int way) { }
    Task<Weather?> Weather(string city) => WorkspaceHub.Weather.Fetch(city);
    string? Wallpaper();
    /// <summary>Why the launcher should hold still right now, or null.</summary>
    string? ReasonToPause(Settings settings, IntPtr window);
    bool StartsWithWindows { get; set; }
}

/// <summary>Made-up apps, for trying the launcher anywhere and for tests.</summary>
public class SamplePlatform : IPlatform
{
    static readonly string[] Names =
    [
        "Blender", "Calculator", "Calendar", "Clock", "Discord", "Excel", "File Explorer", "Firefox", "GIMP", "Google Chrome",
        "Microsoft Edge", "Microsoft Store", "Node.js command prompt", "Notepad", "OBS Studio", "Outlook", "Paint", "Photos", "PowerPoint", "Settings", "Slack",
        "Snipping Tool", "Spotify", "Steam", "Task Manager", "Terminal", "Unity Hub", "Visual Studio Code", "VLC media player", "Word", "Zoom",
    ];

    public static Tile App(string name)
    {
        var sum = name.Aggregate(7, (a, c) => (a * 31 + c) % 9973);
        return new(TileKind.App, name, "sample." + name, Look.Paints[1 + sum % 9].Color);
    }

    public List<Tile> OpenedTiles { get; } = [];
    public string? Reason { get; set; }
    public List<int> MusicKeys { get; } = [];
    public void Music(int way) => MusicKeys.Add(way);
    public (int Percent, bool Charging)? Battery() => (72, true);
    public Task<Weather?> Weather(string city) => Task.FromResult<Weather?>(new(city, 21, 24, 13, 2));
    public bool StartsWithWindows { get; set; }
    public virtual Task<IReadOnlyList<Tile>> FindApps() => Task.FromResult<IReadOnlyList<Tile>>([.. Names.Select(App)]);
    public Task<SKBitmap?> Icon(Tile tile) => Task.FromResult<SKBitmap?>(null);
    public SKBitmap? Site { get; set; }
    public Task<SKBitmap?> SiteIcon(string address) => Task.FromResult(Site);
    public void Open(Tile tile) => OpenedTiles.Add(tile);
    public string? Wallpaper() => null;
    public string? ReasonToPause(Settings settings, IntPtr window) => Reason;
}
