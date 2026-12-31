using SkiaSharp;

namespace WorkspaceHub;

/// <summary>Colors for the menus and grid, taken from the background picture.</summary>
public sealed record Look(SKColor Surface, SKColor Raised, SKColor Ink, SKColor Quiet, SKColor Accent, SKColor GridInk, bool Picture)
{
    public static readonly Look Black = new(
        new(0x0E, 0x10, 0x12), new(0x22, 0x26, 0x2B), new(0xE9, 0xEC, 0xEF), new(0x98, 0xA1, 0xAB), new(0xE9, 0xEC, 0xEF), SKColors.White, false);

    public static Look From(SKBitmap picture, double dim)
    {
        using var small = picture.Resize(new SKImageInfo(32, 32, SKColorType.Bgra8888), SKFilterQuality.Medium);
        // Colorful pixels vote for their hue. The strongest twelfth of the color circle wins.
        Span<float> votes = stackalloc float[12], sums = stackalloc float[12];
        float bright = 0, all = 0;
        foreach (var pixel in small.Pixels)
        {
            pixel.ToHsl(out var hue, out var s, out var l);
            var weight = s / 100 * (1 - Math.Abs(2 * l / 100 - 1));
            var slot = Math.Clamp((int)(hue / 30), 0, 11);
            votes[slot] += weight;
            sums[slot] += weight * hue;
            all += weight;
            bright += Light(pixel);
        }
        var best = 0;
        for (var i = 1; i < 12; i++) if (votes[i] > votes[best]) best = i;
        var h = votes[best] > 0 ? sums[best] / votes[best] : 0;
        var vivid = Math.Min(all / 1024 * 2.5f, 1);
        var light = bright / 1024 * MathF.Pow(1 - (float)dim, 2.2f) > .34f;
        return new(SKColor.FromHsl(h, 30 * vivid, 8), SKColor.FromHsl(h, 28 * vivid, 18), SKColor.FromHsl(h, 30 * vivid, 94),
            SKColor.FromHsl(h, 18 * vivid, 70), SKColor.FromHsl(h, 80 * vivid, 78), light ? SKColor.FromHsl(h, 40 * vivid, 8) : SKColors.White, true);
    }

    /// <summary>How bright a color looks, from 0 to 1.</summary>
    public static float Light(SKColor c)
    {
        static float Linear(byte v) => MathF.Pow(v / 255f, 2.2f);
        return .2126f * Linear(c.Red) + .7152f * Linear(c.Green) + .0722f * Linear(c.Blue);
    }

    public static SKColor Mix(SKColor a, SKColor b, float t)
    {
        t = Math.Clamp(t, 0, 1);
        byte M(byte x, byte y) => (byte)(x + (y - x) * t);
        return new(M(a.Red, b.Red), M(a.Green, b.Green), M(a.Blue, b.Blue), M(a.Alpha, b.Alpha));
    }

    public static readonly (string Name, uint Color)[] Paints =
    [
        ("White", 0xFFF2F4F6), ("Gray", 0xFF7C8792), ("Red", 0xFFE5574B), ("Orange", 0xFFF08A3C), ("Yellow", 0xFFF2C84B),
        ("Green", 0xFF3DBB6C), ("Teal", 0xFF35B5B0), ("Blue", 0xFF3E8EF0), ("Purple", 0xFF8B5CF0), ("Pink", 0xFFEA6BAE),
    ];
}

/// <summary>A picture for the top of a block, drawn on a square around the hexagon, and the color of its sides.</summary>
public sealed record Art(SKImage Image, SKColor Side)
{
    public const int Size = 256;

    public static Art Letter(string name, SKColor color)
    {
        using var surface = SKSurface.Create(new SKImageInfo(Size, Size));
        surface.Canvas.Clear(color);
        var letter = name.EnumerateRunes().FirstOrDefault(r => System.Text.Rune.IsLetterOrDigit(r), new('?')).ToString().ToUpperInvariant();
        using var face = SKTypeface.FromFamilyName("Segoe UI", SKFontStyle.Bold);
        using var paint = new SKPaint { IsAntialias = true, Typeface = face, TextSize = Size * .42f, Color = Look.Light(color) > .5f ? SKColors.Black : SKColors.White, TextAlign = SKTextAlign.Center };
        SKRect box = default;
        paint.MeasureText(letter, ref box);
        surface.Canvas.DrawText(letter, Size / 2f, Size / 2f - box.MidY, paint);
        return new(surface.Snapshot(), color);
    }

    /// <summary>
    /// Fits an icon to the hexagon. Icons that can cover it are enlarged until they do, with no border.
    /// Free shapes would lose too much that way, so they sit on a plate in their own color.
    /// </summary>
    public static Art FromIcon(SKBitmap icon)
    {
        var solid = Bounds(icon);
        if (solid.IsEmpty) return Letter("?", new(0x30, 0x35, 0x3B));
        float cx = solid.MidX, cy = solid.MidY, half = Math.Max(solid.Width, solid.Height) / 2f;
        var color = Average(icon);

        // reach: how many icon pixels the hexagon's radius spans. Smaller means more enlarged.
        float? covers = null;
        for (var reach = half * 1.02f; reach >= half * .8f; reach -= half * .02f)
            if (Covered(icon, cx, cy, reach)) { covers = reach; break; }

        using var surface = SKSurface.Create(new SKImageInfo(Size, Size));
        var canvas = surface.Canvas;
        using var paint = new SKPaint { IsAntialias = true, FilterQuality = SKFilterQuality.High };
        if (covers == null)
        {
            // Light glyphs need a dark plate and dark glyphs a light one, or they would vanish.
            color.ToHsl(out var h, out var s, out var l);
            var plate = l > 72 ? SKColor.FromHsl(h, Math.Min(s, 45), 26) : l < 22 ? SKColor.FromHsl(h, Math.Min(s, 30), 80) : SKColor.FromHsl(h, Math.Min(s, 55), l > 45 ? 20 : 86);
            canvas.Clear(plate);
            color = plate;
        }
        else canvas.Clear(color);
        var scale = Size / 2f / (covers ?? half * 1.62f);
        canvas.Translate(Size / 2f, Size / 2f);
        canvas.Scale(scale);
        canvas.DrawBitmap(icon, -cx, -cy, paint);
        return new(surface.Snapshot(), color);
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

    static SKRectI Bounds(SKBitmap icon)
    {
        int left = icon.Width, top = icon.Height, right = 0, bottom = 0;
        var pixels = icon.Pixels;
        for (var y = 0; y < icon.Height; y++)
            for (var x = 0; x < icon.Width; x++)
                if (pixels[y * icon.Width + x].Alpha > 40)
                    (left, top, right, bottom) = (Math.Min(left, x), Math.Min(top, y), Math.Max(right, x + 1), Math.Max(bottom, y + 1));
        return right > left ? new(left, top, right, bottom) : SKRectI.Empty;
    }

    static bool Covered(SKBitmap icon, float cx, float cy, float reach)
    {
        int seen = 0, full = 0;
        for (var y = -.98f; y <= 1; y += .07f)
            for (var x = -.85f; x <= .85f; x += .07f)
            {
                if (!Hex.Contains(new(x, y), .98f)) continue;
                seen++;
                int px = (int)(cx + x * reach), py = (int)(cy + y * reach);
                if (px >= 0 && py >= 0 && px < icon.Width && py < icon.Height && icon.GetPixel(px, py).Alpha > 200) full++;
            }
        return full >= seen * .97f;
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
