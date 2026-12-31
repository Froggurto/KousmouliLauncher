using System.Collections.Concurrent;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>The finished top of a block, on a square around the hexagon, its main color, and the color along its edge.</summary>
public sealed record Art(SKImage Image, SKColor Side, SKColor[] Edge);

/// <summary>An icon, letter or drawing for a hexagon, which can be shown at any size on a plate that suits it.</summary>
public sealed class Logo
{
    const int Size = 256;
    readonly SKImage _picture;
    readonly SKPoint _middle;
    /// <summary>How many of the picture's pixels span the hexagon's radius at size 1.</summary>
    readonly float _reach;
    readonly SKColor _plate;
    readonly ConcurrentDictionary<(int, uint?), Art> _made = [];

    Logo(SKImage picture, SKPoint middle, float reach, SKColor plate) => (_picture, _middle, _reach, _plate) = (picture, middle, reach, plate);

    /// <summary>The color that fills the space around it when nobody chose another.</summary>
    public SKColor Plate => _plate;

    /// <summary>The logo at a size, where 1 fits whole and more zooms in, with its own fill color or a chosen one.</summary>
    public Art At(double size, uint? fill = null)
    {
        var step = (int)Math.Round(size * 50);
        if (_made.Count > 12) _made.Clear(); // Left over from trying sizes and colors.
        return _made.GetOrAdd((step, fill), _ => Make(step / 50f, fill is { } own ? new(own) : _plate));
    }

    /// <summary>The colors it is made of, the most common first, for choosing a fill.</summary>
    public List<SKColor> Colors()
    {
        using var bitmap = SKBitmap.FromImage(At(1).Image);
        return [.. Groups(bitmap).Take(6).Select(g => g.Color)];
    }

    /// <summary>Its pixels sorted into groups of nearly the same color, the largest first, each with its share.</summary>
    static List<(SKColor Color, float Share)> Groups(SKBitmap icon)
    {
        var bins = new Dictionary<int, (int R, int G, int B, int Count)>();
        var all = 0;
        foreach (var p in icon.Pixels)
        {
            if (p.Alpha < 200) continue;
            var key = p.Red >> 4 << 8 | p.Green >> 4 << 4 | p.Blue >> 4;
            var bin = bins.GetValueOrDefault(key);
            bins[key] = (bin.R + p.Red, bin.G + p.Green, bin.B + p.Blue, bin.Count + 1);
            all++;
        }
        var groups = new List<(SKColor Color, int Count)>();
        foreach (var b in bins.Values.OrderByDescending(b => b.Count))
        {
            var c = new SKColor((byte)(b.R / b.Count), (byte)(b.G / b.Count), (byte)(b.B / b.Count));
            var near = groups.FindIndex(g => Math.Abs(g.Color.Red - c.Red) + Math.Abs(g.Color.Green - c.Green) + Math.Abs(g.Color.Blue - c.Blue) < 80);
            if (near >= 0) groups[near] = (groups[near].Color, groups[near].Count + b.Count); else groups.Add((c, b.Count));
        }
        return [.. groups.OrderByDescending(g => g.Count).Select(g => (g.Color, g.Count / (float)Math.Max(all, 1)))];
    }

    /// <summary>
    /// What fills the space around a logo. One that is mostly one color carries on in that color. Others get a darker
    /// shade of their main color, and so do plain shapes, which would vanish in their own.
    /// </summary>
    static SKColor Around(SKBitmap icon)
    {
        var groups = Groups(icon);
        if (groups.Count == 0) return Average(icon);
        var (most, share) = groups[0];
        if (share is >= .5f and < .93f) return most;
        // The main color is the most common one that is a color at all, rather than white, gray or black.
        static float Vivid(SKColor c) => (Math.Max(c.Red, Math.Max(c.Green, c.Blue)) - Math.Min(c.Red, Math.Min(c.Green, c.Blue))) / 255f;
        var main = share >= .93f ? most : groups.MaxBy(g => g.Share * (.08f + Vivid(g.Color))).Color;
        // Nothing is darker than black, so a black shape needs a light place to stand.
        if (share >= .93f && Math.Max(main.Red, Math.Max(main.Green, main.Blue)) < 100) return Look.Mix(main, SKColors.White, .82f);
        var dark = Look.Mix(main, SKColors.Black, .55f);
        while (Look.Light(dark) > .3f) dark = Look.Mix(dark, SKColors.Black, .12f);
        return dark;
    }

    Art Make(float size, SKColor plate)
    {
        using var bitmap = new SKBitmap(new SKImageInfo(Size, Size));
        using (var canvas = new SKCanvas(bitmap))
        using (var paint = new SKPaint { IsAntialias = true, FilterQuality = SKFilterQuality.High })
        {
            canvas.Clear(plate);
            canvas.Translate(Size / 2f, Size / 2f);
            canvas.Scale(Size / 2f / _reach * size);
            canvas.DrawImage(_picture, -_middle.X, -_middle.Y, paint);
        }
        // What the sides should look like: the color just inside the edge, blended a little along it.
        var near = Hex.Outline.Select(p => bitmap.GetPixel((int)(Size / 2 * (1 + p.X * .9f)), (int)(Size / 2 * (1 + p.Y * .9f)))).ToArray();
        var edge = near.Select((_, i) =>
        {
            int r = 0, g = 0, b = 0;
            for (var j = -2; j <= 2; j++) { var c = near[(i + j + near.Length) % near.Length]; (r, g, b) = (r + c.Red, g + c.Green, b + c.Blue); }
            return new SKColor((byte)(r / 5), (byte)(g / 5), (byte)(b / 5));
        }).ToArray();
        return new(SKImage.FromBitmap(bitmap), Average(bitmap), edge);
    }

    /// <summary>An app's or website's own icon, whole, on a plate that suits it.</summary>
    public static Logo? FromIcon(SKBitmap icon)
    {
        var pixels = icon.Pixels;
        int left = icon.Width, top = icon.Height, right = 0, bottom = 0, count = 0;
        for (var y = 0; y < icon.Height; y++)
            for (var x = 0; x < icon.Width; x++)
                if (pixels[y * icon.Width + x].Alpha > 40)
                    (left, top, right, bottom, count) = (Math.Min(left, x), Math.Min(top, y), Math.Max(right, x + 1), Math.Max(bottom, y + 1), count + 1);
        if (count == 0) return null;
        float cx = (left + right) / 2f, cy = (top + bottom) / 2f, reach = 1;
        for (var y = top; y < bottom; y++)
            for (var x = left; x < right; x++)
            {
                if (pixels[y * icon.Width + x].Alpha <= 40) continue;
                float dx = Math.Abs(x + .5f - cx), dy = Math.Abs(y + .5f - cy);
                // The smallest hexagon that still holds this point.
                reach = Math.Max(reach, Math.Max(dx * 2 / Hex.Root3, dy + dx / Hex.Root3));
            }
        SKColor plate;
        if (count > (right - left) * (bottom - top) * .87f)
        {
            // The icon brings its own background, so carry that on to the edges.
            var rim = new List<SKColor>();
            int inset = Math.Max(1, (right - left) / 24), from = left + (right - left) / 4, to = right - (right - left) / 4;
            for (var x = from; x < to; x++) { rim.Add(pixels[(top + inset) * icon.Width + x]); rim.Add(pixels[(bottom - 1 - inset) * icon.Width + x]); }
            for (var y = top + (bottom - top) / 4; y < bottom - (bottom - top) / 4; y++) { rim.Add(pixels[y * icon.Width + left + inset]); rim.Add(pixels[y * icon.Width + right - 1 - inset]); }
            byte Middle(Func<SKColor, byte> part) => rim.Select(part).Order().ElementAt(rim.Count / 2);
            plate = new(Middle(c => c.Red), Middle(c => c.Green), Middle(c => c.Blue));
        }
        else plate = Around(icon);
        return new(SKImage.FromBitmap(icon), new(cx, cy), reach * 1.12f, plate);
    }

    /// <summary>A photo or drawing that fills the hexagon.</summary>
    public static Logo Filling(SKBitmap picture)
    {
        // Covers the hexagon, which is a little narrower than it is tall.
        var reach = Math.Min(picture.Width / Hex.Root3, picture.Height / 2f);
        return new(SKImage.FromBitmap(picture), new(picture.Width / 2f, picture.Height / 2f), reach, Average(picture));
    }

    /// <summary>A picture someone chose: logos with clear corners fit whole, photos fill the hexagon.</summary>
    public static Logo? FromPicture(SKBitmap picture)
    {
        var clear = new[] { picture.GetPixel(1, 1), picture.GetPixel(picture.Width - 2, 1), picture.GetPixel(1, picture.Height - 2), picture.GetPixel(picture.Width - 2, picture.Height - 2) }.Count(c => c.Alpha < 200);
        return clear >= 2 ? FromIcon(picture) : Filling(picture);
    }

    static Logo Drawn(SKColor plate, Action<SKCanvas, SKPaint> draw)
    {
        using var surface = SKSurface.Create(new SKImageInfo(Size, Size));
        surface.Canvas.Clear(SKColors.Transparent);
        surface.Canvas.Translate(Size / 2f, Size / 2f);
        surface.Canvas.Scale(Size / 2f);
        using var paint = new SKPaint { IsAntialias = true };
        draw(surface.Canvas, paint);
        return new(surface.Snapshot(), new(Size / 2f, Size / 2f), Size / 2f, plate);
    }

    static void Text(SKCanvas canvas, SKPaint paint, string text, float size, float x, float y, SKColor color, float most = 1.3f)
    {
        using var face = SKTypeface.FromFamilyName("Segoe UI", SKFontStyle.Bold);
        // Letters are measured large and scaled down, since tiny sizes round badly.
        (paint.Typeface, paint.TextSize, paint.Color, paint.TextAlign) = (face, 100, color, SKTextAlign.Center);
        SKRect box = default;
        var width = paint.MeasureText(text, ref box);
        var scale = Math.Min(size / 100, most / Math.Max(width, 1));
        canvas.Save();
        canvas.Translate(x, y);
        canvas.Scale(scale);
        canvas.DrawText(text, 0, -box.MidY, paint);
        canvas.Restore();
    }

    public static Logo Letter(string name, SKColor color)
    {
        var letter = name.EnumerateRunes().FirstOrDefault(System.Text.Rune.IsLetterOrDigit, new('?')).ToString().ToUpperInvariant();
        return Drawn(color, (canvas, paint) => Text(canvas, paint, letter, .84f, 0, 0, Look.Light(color) > .5f ? SKColors.Black : SKColors.White));
    }

    /// <summary>A hexagon that is itself a folder: a tab behind, paper sticking out, and a front flap.</summary>
    public static Logo Folder(SKColor color)
    {
        color.ToHsl(out var h, out var s, out var l);
        SKColor back = SKColor.FromHsl(h, s, l * .62f), front = color, bright = SKColor.FromHsl(h, s, Math.Min(l * 1.18f, 92));
        return Drawn(back, (canvas, paint) =>
        {
            // The tab, along the upper left.
            paint.Color = SKColor.FromHsl(h, s, l * .8f);
            using var tab = SKPath.ParseSvgPathData("M-1,-.42 L-.28,-.42 Q-.16,-.42 -.1,-.3 L-.04,-.18 L1,-.18 L1,1 L-1,1 Z");
            canvas.DrawPath(tab, paint);
            paint.Color = new(0xF7, 0xF8, 0xFA);
            canvas.DrawRoundRect(SKRect.Create(-.6f, -.28f, 1.2f, .8f), .05f, .05f, paint);
            paint.Color = new(0xD5, 0xDA, 0xE0);
            canvas.DrawRoundRect(SKRect.Create(-.45f, -.17f, .9f, .05f), .02f, .02f, paint);
            // The flap in front, lit from above.
            paint.Color = SKColors.White;
            paint.Shader = SKShader.CreateLinearGradient(new(0, 0), new(0, 1), [bright, front], SKShaderTileMode.Clamp);
            canvas.DrawRect(-1, 0, 2, 1, paint);
            paint.Shader = null;
            paint.Color = SKColors.White.WithAlpha(110);
            canvas.DrawRect(-1, 0, 2, .022f, paint);
        });
    }

    static readonly (string[] Ends, uint Color)[] Kinds =
    [
        ([".pdf"], 0xFFD9443A), ([".doc", ".docx", ".odt", ".rtf"], 0xFF2F6FD6), ([".xls", ".xlsx", ".csv", ".ods"], 0xFF239A5B), ([".ppt", ".pptx", ".odp"], 0xFFDD6B2F),
        ([".mp3", ".wav", ".flac", ".ogg", ".m4a"], 0xFFC2479B), ([".mp4", ".mkv", ".mov", ".avi", ".webm"], 0xFF7A4FD8), ([".zip", ".rar", ".7z", ".gz"], 0xFFB88A1E),
        ([".cs", ".js", ".ts", ".py", ".cpp", ".java", ".html", ".css", ".json", ".xml", ".kt", ".rs"], 0xFF1E8FA0),
    ];

    /// <summary>A hexagon that is itself a sheet of paper, with a folded corner and a band naming its type.</summary>
    public static Logo File(string path, uint? band = null)
    {
        var end = Path.GetExtension(path).ToLowerInvariant();
        SKColor color = new(band ?? (Kinds.FirstOrDefault(k => k.Ends.Contains(end)).Color is var c and not 0 ? c : 0xFF66717D));
        return Drawn(new(0xF3, 0xF5, 0xF8), (canvas, paint) =>
        {
            paint.Color = new(0xC9, 0xD0, 0xD8);
            for (var i = 0; i < 4; i++) canvas.DrawRoundRect(SKRect.Create(-.5f, -.46f + i * .15f, i == 0 ? .5f : i == 3 ? .7f : 1f, .06f), .03f, .03f, paint);
            // The upper right side folded over.
            paint.Color = new(0xDD, 0xE2, 0xE8);
            using var fold = SKPath.ParseSvgPathData("M.14,-1 L.14,-.62 Q.14,-.5 .27,-.5 L1,-.5 L1,-1 Z");
            canvas.DrawPath(fold, paint);
            paint.Color = color;
            using var behind = SKPath.ParseSvgPathData("M.14,-1 L.87,-.5 L1,-.5 L1,-1 Z");
            canvas.DrawPath(behind, paint);
            canvas.DrawRect(-1, .2f, 2, .42f, paint);
            Text(canvas, paint, end.Length > 1 ? end[1..].ToUpperInvariant() : "FILE", .36f, 0, .41f, SKColors.White, .95f);
        });
    }

    static readonly string[] Photos = [".png", ".jpg", ".jpeg", ".webp", ".bmp", ".gif"];

    /// <summary>Artwork for a file or folder, or null if it is a program or shortcut with an icon of its own.</summary>
    public static Logo? ForPath(Tile tile)
    {
        if (Directory.Exists(tile.Target)) return Folder(new(tile.Fill ?? (tile.Color is 0xFF30353B ? 0xFFF2C84B : tile.Color)));
        var end = Path.GetExtension(tile.Target).ToLowerInvariant();
        if (end is ".exe" or ".lnk" or ".url" or ".appref-ms" or ".bat" or ".cmd" or ".msi") return null;
        if (Photos.Contains(end) && Read(tile.Target) is { } photo) using (photo) return Filling(photo);
        return File(tile.Target, tile.Fill);
    }

    /// <summary>Reads a picture at a size that suits a hexagon, or null.</summary>
    public static SKBitmap? Read(string file)
    {
        try { using var data = SKData.Create(file); return data == null ? null : Read(data); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or ArgumentException) { return null; }
    }

    public static SKBitmap? Read(SKData data)
    {
        using var codec = SKCodec.Create(data);
        // A tiny file can claim to be enormous.
        if (codec == null || (long)codec.Info.Width * codec.Info.Height > 100_000_000 || codec.Info.Width < 8 || codec.Info.Height < 8) return null;
        var full = SKBitmap.Decode(codec, new SKImageInfo(codec.Info.Width, codec.Info.Height, SKColorType.Bgra8888, SKAlphaType.Premul));
        if (full == null || Math.Max(full.Width, full.Height) <= 512) return full;
        var scale = 512f / Math.Max(full.Width, full.Height);
        using (full) return full.Resize(new SKImageInfo(Math.Max(8, (int)(full.Width * scale)), Math.Max(8, (int)(full.Height * scale))), SKFilterQuality.High);
    }

    /// <summary>Whether a large picture is really a small icon in the middle of an empty frame.</summary>
    public static bool IsPadded(SKBitmap icon)
    {
        if (icon.Width < 200) return false;
        int around = 0, all = 0, middle = 0, half = icon.Width / 2, small = icon.Width / 8 + 2;
        var pixels = icon.Pixels;
        for (var y = 0; y < icon.Height; y++)
            for (var x = 0; x < icon.Width; x++)
            {
                var full = pixels[y * icon.Width + x].Alpha > 40;
                if (Math.Abs(x - half) <= small && Math.Abs(y - half) <= small) middle += full ? 1 : 0;
                else { all++; around += full ? 1 : 0; }
            }
        return middle > 60 && around < all * .05;
    }

    static SKColor Average(SKBitmap icon)
    {
        double r = 0, g = 0, b = 0, sum = .001;
        foreach (var p in icon.Pixels)
        {
            if (p.Alpha < 128) continue;
            p.ToHsl(out _, out var s, out _);
            var weight = .15 + s / 100; // Colorful pixels say more about an icon than white ones.
            (r, g, b, sum) = (r + p.Red * weight, g + p.Green * weight, b + p.Blue * weight, sum + weight);
        }
        return new((byte)(r / sum), (byte)(g / sum), (byte)(b / sum));
    }
}

/// <summary>Letter logos for tiles without a picture, made once each.</summary>
public static class Letters
{
    // Drawing happens on its own thread, so this has to be safe to share.
    static readonly ConcurrentDictionary<(string, uint), Logo> Made = [];
    public static Logo Get(Tile tile) => Made.GetOrAdd((tile.Name, tile.Color), key => Logo.Letter(key.Item1, new(key.Item2)));
}
