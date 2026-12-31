using System.Collections.Concurrent;
using System.Diagnostics;
using System.Runtime.InteropServices;
using Microsoft.Win32;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>The real thing: finds, draws and opens what is installed on this PC. Only reads, never changes, except the start-up switch.</summary>
public sealed class WindowsPlatform : IPlatform
{
    readonly BlockingCollection<Action> _work = [];

    public WindowsPlatform()
    {
        // Windows' shell wants to be asked from one steady thread of this kind.
        var thread = new Thread(() => { foreach (var job in _work.GetConsumingEnumerable()) job(); }) { IsBackground = true, Name = "Shell" };
        thread.SetApartmentState(ApartmentState.STA);
        thread.Start();
    }

    Task<T> OnShell<T>(Func<T> job)
    {
        var done = new TaskCompletionSource<T>(TaskCreationOptions.RunContinuationsAsynchronously);
        _work.Add(() => { try { done.SetResult(job()); } catch (Exception e) { done.SetException(e); } });
        return done.Task;
    }

    public Task<IReadOnlyList<Tile>> FindApps() => OnShell<IReadOnlyList<Tile>>(() =>
    {
        List<Tile> found = [];
        try { found = AppsFolder(); } catch (Exception e) { Log.Write("The apps folder could not be read", e); }
        // Older or cut-down systems have no apps folder. The Start menu's shortcuts are the next best list.
        if (found.Count == 0) found = Shortcuts();
        return AppList.Clean(found);
    });

    static List<Tile> AppsFolder()
    {
        var item = ShellItem("shell:AppsFolder");
        var made = new List<Tile>();
        Guid enumItems = new("94f60519-2850-4924-aa5a-d15e84868039"), iid = typeof(IEnumShellItems).GUID;
        item.BindToHandler(IntPtr.Zero, ref enumItems, ref iid, out var opened);
        var list = (IEnumShellItems)opened;
        while (list.Next(1, out var app, out var got) == 0 && got == 1)
        {
            try { made.Add(new(TileKind.App, NameOf(app, 0), NameOf(app, 0x80018001))); }
            catch (COMException) { } // One unreadable entry should not hide the rest.
            finally { Marshal.ReleaseComObject(app); }
        }
        return made;
    }

    static List<Tile> Shortcuts()
    {
        var options = new EnumerationOptions { RecurseSubdirectories = true, IgnoreInaccessible = true };
        return [.. new[] { Environment.SpecialFolder.CommonPrograms, Environment.SpecialFolder.Programs }
            .Select(Environment.GetFolderPath).Where(Directory.Exists)
            .SelectMany(folder => Directory.EnumerateFiles(folder, "*.lnk", options))
            .Select(file => new Tile(TileKind.Path, Path.GetFileNameWithoutExtension(file), file))];
    }

    public Task<SKBitmap?> Icon(Tile tile) => tile.Kind == TileKind.Website ? Task.FromResult<SKBitmap?>(null) : OnShell(() =>
    {
        try
        {
            var item = (IShellItemImageFactory)ShellItem(tile.Kind == TileKind.App ? @"shell:AppsFolder\" + tile.Target : tile.Target);
            var large = Draw(item, 256);
            if (large == null || !Logo.IsPadded(large)) return large;
            // Old programs only have a small icon, which Windows centers in a big empty frame. Ask for it at its own size.
            using (large) return Draw(item, 48);
        }
        catch (Exception e) when (e is COMException or FileNotFoundException or DirectoryNotFoundException or InvalidCastException or ArgumentException) { return null; }
    });

    static SKBitmap? Draw(IShellItemImageFactory item, int size)
    {
        var handle = IntPtr.Zero;
        try { return item.GetImage(new SIZE { X = size, Y = size }, 0x4 /* icon, not preview */, out handle) == 0 ? Read(handle) : null; }
        finally { if (handle != IntPtr.Zero) DeleteObject(handle); }
    }

    static SKBitmap? Read(IntPtr handle)
    {
        if (GetObject(handle, Marshal.SizeOf<BITMAP>(), out var info) == 0) return null;
        int width = info.Width, height = Math.Abs(info.Height);
        var header = new BITMAPINFOHEADER { Size = Marshal.SizeOf<BITMAPINFOHEADER>(), Width = width, Height = -height, Planes = 1, Bits = 32 };
        var pixels = new byte[width * height * 4];
        var dc = GetDC(IntPtr.Zero);
        try { if (GetDIBits(dc, handle, 0, (uint)height, pixels, ref header, 0) == 0) return null; }
        finally { ReleaseDC(IntPtr.Zero, dc); }
        // Old icons can come back with no transparency at all. Those are solid.
        var clear = true;
        for (var i = 3; i < pixels.Length && clear; i += 4) clear = pixels[i] == 0;
        if (clear) for (var i = 3; i < pixels.Length; i += 4) pixels[i] = 255;
        var made = new SKBitmap(new SKImageInfo(width, height, SKColorType.Bgra8888, SKAlphaType.Premul));
        Marshal.Copy(pixels, 0, made.GetPixels(), pixels.Length);
        return made;
    }

    public void Open(Tile tile)
    {
        switch (tile.Kind)
        {
            case TileKind.App:
                // This address opens classic programs and Store apps alike.
                Process.Start(new ProcessStartInfo("explorer.exe") { ArgumentList = { @"shell:AppsFolder\" + tile.Target } })?.Dispose();
                break;
            case TileKind.Website when Uri.TryCreate(tile.Target, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https":
            case TileKind.Path when File.Exists(tile.Target) || Directory.Exists(tile.Target):
                Process.Start(new ProcessStartInfo(tile.Target) { UseShellExecute = true })?.Dispose();
                break;
            default:
                throw new FileNotFoundException($"{tile.Target} is not there any more.");
        }
    }

    public (int Percent, bool Charging)? Battery() =>
        GetSystemPowerStatus(out var power) && (power.Flag & 128) == 0 && power.Percent <= 100 ? (power.Percent, power.OnMains == 1) : null;

    public void Music(int way)
    {
        // The keys that media keyboards have. Whatever is playing listens to them.
        byte key = way < 0 ? (byte)0xB1 : way > 0 ? (byte)0xB0 : (byte)0xB3;
        keybd_event(key, 0, 1, IntPtr.Zero);
        keybd_event(key, 0, 1 | 2, IntPtr.Zero);
    }

    public string? Wallpaper()
    {
        var path = new char[520];
        if (SystemParametersInfo(0x73, (uint)path.Length, path, 0))
        {
            var file = new string(path).Split('\0')[0];
            if (File.Exists(file)) return file;
        }
        var copy = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), @"Microsoft\Windows\Themes\TranscodedWallpaper");
        return File.Exists(copy) ? copy : null;
    }

    public string? ReasonToPause(Settings settings, IntPtr window)
    {
        if (settings.PauseOnBattery && GetSystemPowerStatus(out var power) && power.OnMains == 0) return "On battery";
        if (!settings.PauseWhenCovered) return null;
        var front = GetForegroundWindow();
        if (front == IntPtr.Zero || front == window) return null;
        var kind = new char[64];
        var name = new string(kind, 0, GetClassName(front, kind, kind.Length));
        if (name is "Progman" or "WorkerW" or "Shell_TrayWnd") return null;
        if (MonitorFromWindow(front, 2) is var screen && screen != MonitorFromWindow(window, 2)) return null;
        var info = new MONITORINFO { Size = Marshal.SizeOf<MONITORINFO>() };
        if (!GetMonitorInfo(screen, ref info) || !GetWindowRect(front, out var box)) return null;
        var full = box.Left <= info.Screen.Left && box.Top <= info.Screen.Top && box.Right >= info.Screen.Right && box.Bottom >= info.Screen.Bottom;
        return full || IsZoomed(front) ? "Covered by an app" : null;
    }

    const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";

    public bool StartsWithWindows
    {
        get { using var key = Registry.CurrentUser.OpenSubKey(RunKey); return key?.GetValue("WorkspaceHub") != null; }
        set
        {
            using var key = Registry.CurrentUser.CreateSubKey(RunKey);
            if (value) key.SetValue("WorkspaceHub", $"\"{Environment.ProcessPath}\""); else key.DeleteValue("WorkspaceHub", false);
        }
    }

    // --- Windows' own functions ---

    static IShellItem ShellItem(string name)
    {
        var iid = typeof(IShellItem).GUID;
        SHCreateItemFromParsingName(name, IntPtr.Zero, ref iid, out var item);
        return item;
    }

    static string NameOf(IShellItem item, uint kind)
    {
        item.GetDisplayName(kind, out var text);
        try { return Marshal.PtrToStringUni(text) ?? ""; } finally { Marshal.FreeCoTaskMem(text); }
    }

    [ComImport, Guid("43826d1e-e718-42ee-bc55-a1e261c37bfe"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IShellItem
    {
        void BindToHandler(IntPtr context, ref Guid handler, ref Guid iid, [MarshalAs(UnmanagedType.IUnknown)] out object made);
        void GetParent(out IShellItem parent);
        void GetDisplayName(uint kind, out IntPtr name);
        void GetAttributes(uint mask, out uint attributes);
        void Compare(IShellItem other, uint hint, out int order);
    }

    [ComImport, Guid("70629033-e363-4a28-a567-0db78006e6d7"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IEnumShellItems
    {
        [PreserveSig] int Next(uint count, out IShellItem item, out uint got);
        void Skip(uint count);
        void Reset();
        void Clone(out IEnumShellItems copy);
    }

    [ComImport, Guid("bcc18b79-ba16-442f-80c4-8a59c30c463b"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IShellItemImageFactory { [PreserveSig] int GetImage(SIZE size, int flags, out IntPtr bitmap); }

    struct SIZE { public int X, Y; }
    struct BITMAP { public int Type, Width, Height, Stride; public ushort Planes, Bits; public IntPtr Data; }
    struct BITMAPINFOHEADER { public int Size, Width, Height; public short Planes, Bits; public int Compression, ImageSize, XPels, YPels, Used, Important; }
    struct RECT { public int Left, Top, Right, Bottom; }
    struct MONITORINFO { public int Size; public RECT Screen, Work; public uint Flags; }
    struct POWER { public byte OnMains, Flag, Percent, Saver; public int Left, Full; }

    [DllImport("shell32.dll", CharSet = CharSet.Unicode, PreserveSig = false)] static extern void SHCreateItemFromParsingName(string name, IntPtr context, ref Guid iid, out IShellItem item);
    [DllImport("gdi32.dll", EntryPoint = "GetObjectW")] static extern int GetObject(IntPtr handle, int size, out BITMAP info);
    [DllImport("gdi32.dll")] static extern bool DeleteObject(IntPtr handle);
    [DllImport("gdi32.dll")] static extern int GetDIBits(IntPtr dc, IntPtr bitmap, uint start, uint lines, byte[] bits, ref BITMAPINFOHEADER info, uint usage);
    [DllImport("user32.dll")] static extern IntPtr GetDC(IntPtr window);
    [DllImport("user32.dll")] static extern int ReleaseDC(IntPtr window, IntPtr dc);
    [DllImport("user32.dll", EntryPoint = "SystemParametersInfoW", CharSet = CharSet.Unicode)] static extern bool SystemParametersInfo(uint action, uint size, [Out] char[] text, uint flags);
    [DllImport("kernel32.dll")] static extern bool GetSystemPowerStatus(out POWER power);
    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern void keybd_event(byte key, byte scan, uint flags, IntPtr extra);
    [DllImport("user32.dll", EntryPoint = "GetClassNameW", CharSet = CharSet.Unicode)] static extern int GetClassName(IntPtr window, [Out] char[] name, int size);
    [DllImport("user32.dll")] static extern IntPtr MonitorFromWindow(IntPtr window, uint otherwise);
    [DllImport("user32.dll", EntryPoint = "GetMonitorInfoW")] static extern bool GetMonitorInfo(IntPtr monitor, ref MONITORINFO info);
    [DllImport("user32.dll")] static extern bool GetWindowRect(IntPtr window, out RECT box);
    [DllImport("user32.dll")] static extern bool IsZoomed(IntPtr window);
}

public static partial class AppList
{
    // Folders that Windows writes as a code at the start of an app's address.
    static readonly Dictionary<string, Environment.SpecialFolder> Known = new(StringComparer.OrdinalIgnoreCase)
    {
        ["{6D809377-6AF0-444B-8957-A3773F02200E}"] = Environment.SpecialFolder.ProgramFiles, ["{7C5A40EF-A0FB-4BFC-874A-C0F2E0B9FA8E}"] = Environment.SpecialFolder.ProgramFilesX86,
        ["{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}"] = Environment.SpecialFolder.System, ["{D65231B0-B2F1-4857-A4CE-A8E7C6EA7D27}"] = Environment.SpecialFolder.SystemX86,
        ["{F38BF404-1D43-42F2-9305-67DE0B28FC23}"] = Environment.SpecialFolder.Windows,
    };

    /// <summary>
    /// Whether something in the Start menu is a console, a developer or system tool, or a document rather than an
    /// everyday app. These start out hidden and can be brought back.
    /// </summary>
    public static bool IsTool(Tile app)
    {
        if (ToolNames().IsMatch(app.Name)) return true;
        var (target, file) = (app.Target, app.Target);
        foreach (var (code, folder) in Known)
        {
            if (!target.StartsWith(code, StringComparison.OrdinalIgnoreCase)) continue;
            // Only a few programs in Windows' own folders are for everyday use.
            if (folder is Environment.SpecialFolder.System or Environment.SpecialFolder.SystemX86 or Environment.SpecialFolder.Windows)
                return !(Path.GetFileNameWithoutExtension(target[(target.LastIndexOf('\\') + 1)..]).ToLowerInvariant() is "calc" or "win32calc" or "notepad" or "mspaint" or "snippingtool" or "explorer");
            file = Environment.GetFolderPath(folder) + target[code.Length..];
        }
        return file.EndsWith(".msc", StringComparison.OrdinalIgnoreCase) || file.EndsWith(".bat", StringComparison.OrdinalIgnoreCase) || file.EndsWith(".cmd", StringComparison.OrdinalIgnoreCase) || IsConsole(file);
    }

    /// <summary>Programs say in their file whether they run in a text window.</summary>
    static bool IsConsole(string file)
    {
        if (!file.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) || !File.Exists(file)) return false;
        try
        {
            using var stream = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete);
            using var reader = new BinaryReader(stream);
            stream.Position = 0x3C;
            stream.Position = reader.ReadInt32();
            if (reader.ReadUInt32() != 0x4550) return false;
            stream.Position += 20 + 68;
            return reader.ReadUInt16() == 3;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or ArgumentException) { return false; }
    }

    [System.Text.RegularExpressions.GeneratedRegex(
        @"\bprompt$|\bprompt \(|\bbash$|^cmake\b|windows performance|command prompt|command line|powershell|\bcmd\b|\bnode\.?js\b|^terminal$|windows terminal|^IDLE \(python|^python\b|\bperl\b|\bCPAN\b|^R(gui| i386| x64)?( \d[\d.]*)?$|^git (bash|cmd|gui|faq|release)|^WSL\b|\bubuntu\b.*\d\d\.\d\d|" +
        @"\b(sql|native tools|developer|tool) (shell|command|prompt)|\bshell$|install additional tools|application verifier|global flags|windbg|gpuview|\bdebug|\bODBC\b|\biSCSI\b|reload configuration|inno setup (compiler|documentation|example)|create inno setup|win64 openssl|" +
        @"windows app cert|windows software development kit|\bsample(s| desktop| uwp)?\b.*(app|kit)|\bkit\b.*\bsdk\b|\bSDK\b|" +
        @"documentation|\bmanuals?\b|\bmodule docs\b|\breadme\b|read me|release notes|what'?s new|\blicen[cs]e|\bFAQs?\b|\bhelp$|^get help$|^get started$|^tips$|feedback hub|web ?site$|homepage|\bon the web\b|\bsupport center\b|" +
        @"^(un)?install\b|\buninstall|^(modify|repair|remove)\b|\bupdater?$|check for updates|crash report|safe mode|private browsing|" +
        @"component services|computer management|^control panel$|defragment|disk cleanup|event viewer|local security|performance monitor|print management|recovery drive|registry editor|remote desktop connection|resource monitor|^run$|server manager|^services$|steps recorder|" +
        @"system (configuration|information)|task scheduler|windows (tools|administrative|memory|fax|media player legacy|server|backup)|administrative tools|character map|xps viewer|quick assist|math input|azure arc|" +
        @"^(live captions|magnifier|narrator|on-screen keyboard|speech recognition|voice access)$",
        System.Text.RegularExpressions.RegexOptions.IgnoreCase)]
    private static partial System.Text.RegularExpressions.Regex ToolNames();

    /// <summary>The Start menu also holds uninstallers, web links and help files. Those are not apps.</summary>
    public static IReadOnlyList<Tile> Clean(IEnumerable<Tile> found) =>
    [
        .. found.Where(t => t.Name.Trim() != "" && t.Target != ""
                && !t.Target.StartsWith("http:", StringComparison.OrdinalIgnoreCase) && !t.Target.StartsWith("https:", StringComparison.OrdinalIgnoreCase)
                && !(Path.GetExtension(t.Target).ToLowerInvariant() is ".url" or ".chm" or ".hlp" or ".txt" or ".rtf" or ".pdf" or ".htm" or ".html")
                && !t.Name.Contains("uninstall", StringComparison.OrdinalIgnoreCase))
            .DistinctBy(t => t.Key).OrderBy(t => t.Name, StringComparer.CurrentCultureIgnoreCase),
    ];

    /// <summary>Closest names first: the start of the name, then of any word, then initials ("vsc"), then anywhere.</summary>
    public static IReadOnlyList<Tile> Search(IReadOnlyList<Tile> apps, string text)
    {
        var query = Plain(text.Trim());
        if (query == "") return apps;
        int Score(string name)
        {
            var n = Plain(name);
            var words = n.Split([' ', '-', '_', '.', '(', ')', ':'], StringSplitOptions.RemoveEmptyEntries);
            if (n == query) return 5;
            if (n.StartsWith(query)) return 4;
            if (query.Split(' ', StringSplitOptions.RemoveEmptyEntries).All(part => words.Any(w => w.StartsWith(part)))) return 3;
            if (query.Length > 1 && string.Concat(words.Select(w => w[0])).StartsWith(query)) return 2;
            return query.Length > 1 && n.Contains(query) ? 1 : 0;
        }
        return [.. apps.Select(app => (app, score: Score(app.Name))).Where(a => a.score > 0).OrderByDescending(a => a.score).ThenBy(a => a.app.Name.Length).Select(a => a.app)];
    }

    static string Plain(string text) => string.Concat(text.Normalize(System.Text.NormalizationForm.FormD)
        .Where(c => char.GetUnicodeCategory(c) != System.Globalization.UnicodeCategory.NonSpacingMark)).ToLowerInvariant();

    /// <summary>A block of hexagons in reading order that fits the space, and the hexagon size that makes it fit.</summary>
    public static (Field Field, double HexSize) Honeycomb(IReadOnlyList<Tile> tiles, double width, double height, double most)
    {
        var (best, columns) = (0d, 1);
        for (var c = 1; c <= Math.Max(1, tiles.Count); c++)
        {
            var rows = (tiles.Count + c - 1) / c;
            // Two extra radii of height leave room for the slope and the blocks' sides.
            var size = Math.Min(Math.Min(width / (Hex.Root3 * (c + .5)), height / (1.5 * (rows - 1) + 4)), most);
            if (size > best) (best, columns) = (size, c);
        }
        var field = System.Collections.Immutable.ImmutableDictionary.CreateBuilder<Cell, Item>();
        var lines = (tiles.Count + columns - 1) / columns;
        for (var i = 0; i < tiles.Count; i++)
        {
            int r = i / columns - lines / 2, column = i % columns - columns / 2;
            field[new(column - (r - (r & 1)) / 2, r)] = new(tiles[i]);
        }
        return (new(field.ToImmutable()), best);
    }
}

public static class Log
{
    public static string File { get; set; } = "";
    public static void Write(string what, Exception? e = null)
    {
        try { if (File != "") System.IO.File.AppendAllText(File, $"{DateTime.Now:yyyy-MM-dd HH:mm:ss} {what}{(e == null ? "" : ": " + e)}\n"); } catch (IOException) { }
    }
}
