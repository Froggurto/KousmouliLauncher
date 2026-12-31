using SkiaSharp;

namespace WorkspaceHub;

/// <summary>Colors for the menus and grid, taken from the background picture.</summary>
public sealed record Look(SKColor Surface, SKColor Raised, SKColor Ink, SKColor Quiet, SKColor Accent, SKColor GridInk, bool Picture)
{
    public static readonly Look Black = new(
        new(0x0E, 0x10, 0x12), new(0x22, 0x26, 0x2B), new(0xE9, 0xEC, 0xEF), new(0x98, 0xA1, 0xAB), new(0xE9, 0xEC, 0xEF), SKColors.White, false);

    const int Across = 48, Down = 27;
    SKColor[] _places = [];

    /// <summary>A line color that belongs to one spot of the background picture: the same hue, clearly lighter or darker.</summary>
    public SKColor Outline(float x, float y, float width, float height)
    {
        if (_places.Length == 0) return GridInk;
        return _places[Math.Clamp((int)(y / height * Down), 0, Down - 1) * Across + Math.Clamp((int)(x / width * Across), 0, Across - 1)];
    }

    /// <summary>Works out the outline colors for a picture that fills a screen of these proportions.</summary>
    public Look On(SKImage picture, double dim, double shape)
    {
        // The same crop as when it is drawn.
        double w = Math.Min(picture.Width, picture.Height * shape), h = w / shape;
        using var small = new SKBitmap(new SKImageInfo(Across, Down));
        using (var canvas = new SKCanvas(small))
        using (var paint = new SKPaint { FilterQuality = SKFilterQuality.Medium })
            canvas.DrawImage(picture, SKRect.Create((float)(picture.Width - w) / 2, (float)(picture.Height - h) / 2, (float)w, (float)h), SKRect.Create(Across, Down), paint);
        return this with { _places = [.. small.Pixels.Select(p =>
        {
            Mix(p, SKColors.Black, (float)dim).ToHsl(out var hue, out var s, out var l);
            return SKColor.FromHsl(hue, Math.Min(s * 1.1f, 90), l > 62 ? l - 34 : l + 30);
        })] };
    }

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
