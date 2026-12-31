using System.Collections.Concurrent;
using System.Collections.Immutable;
using System.Globalization;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>A widget's finished top: its picture, where that lies in grid units, its outline, and the color along its edge.</summary>
public sealed record Face(SKImage Image, SKRect Bounds, SKPoint[] Outline, SKColor Side, SKColor[] Edge);

/// <summary>Draws widgets. The same scenes as on Android, with the words painted straight onto them.</summary>
public sealed class WidgetArt
{
    /// <summary>As far in as an app's block, so both leave the same rim.</summary>
    const float Gap = (1 - .89f / Hex.Gap) * Hex.Root3 / 2;

    static readonly ConcurrentDictionary<Cell[], (SKPoint[], SKPoint[], SKRect)> Shapes = new(new SameCells());
    sealed class SameCells : IEqualityComparer<Cell[]>
    {
        public bool Equals(Cell[]? a, Cell[]? b) => a!.AsSpan().SequenceEqual(b);
        public int GetHashCode(Cell[] cells) => cells.Aggregate(17, (h, c) => HashCode.Combine(h, c));
    }

    readonly Widget _w;
    readonly Live _live;
    readonly SKCanvas _c;
    readonly SKPaint _p = new() { IsAntialias = true, FilterQuality = SKFilterQuality.High };
    readonly float _u, W, H, Short;
    readonly SKPoint[] _edge;
    readonly SKRect _text;
    readonly bool _own;
    readonly SKColor _hue;
    readonly Random _dice;
    /// <summary>How many of these pixels make one on a normal screen, so words keep a readable size.</summary>
    readonly float _dp;

    /// <param name="unit">How many pixels make one hexagon's radius.</param>
    /// <param name="scale">How many pixels make one on a normal screen.</param>
    public static Face Paint(Widget widget, Live live, float unit, float scale = 1)
    {
        var (outline, inner, box) = Shapes.GetOrAdd([.. widget.Shape], cells => (Area.Outline([.. cells], Gap), Area.Outline([.. cells], Gap + .09f), Area.Box([.. cells])));
        float left = outline.Min(p => p.X), top = outline.Min(p => p.Y), right = outline.Max(p => p.X), bottom = outline.Max(p => p.Y);
        // Even the largest widget stays a sensible size in memory.
        var u = Math.Min(unit, 2400 / Math.Max(right - left, bottom - top));
        using var bitmap = new SKBitmap(new SKImageInfo(Math.Max(1, (int)((right - left) * u)), Math.Max(1, (int)((bottom - top) * u))));
        using (var canvas = new SKCanvas(bitmap))
        {
            var from = new SKPoint(left, top);
            new WidgetArt(widget, live, canvas, u, scale * u / unit, bitmap.Width, bitmap.Height, [.. outline.Select(p => Times(p - from, u))],
                SKRect.Create((box.Left - left) * u, (box.Top - top) * u, box.Width * u, box.Height * u)).Draw();
        }
        var edge = inner.Select(p => bitmap.GetPixel(Math.Clamp((int)((p.X - left) * u), 0, bitmap.Width - 1), Math.Clamp((int)((p.Y - top) * u), 0, bitmap.Height - 1)).WithAlpha(255)).ToArray();
        var side = new SKColor((byte)edge.Average(c => c.Red), (byte)edge.Average(c => c.Green), (byte)edge.Average(c => c.Blue));
        return new(SKImage.FromBitmap(bitmap), new(left, top, right, bottom), outline, side, edge);
    }

    WidgetArt(Widget widget, Live live, SKCanvas canvas, float u, float dp, float w, float h, SKPoint[] edge, SKRect text)
    {
        (_w, _live, _c, _u, _dp, W, H, _edge, _text) = (widget, live, canvas, u, dp, w, h, edge, text);
        Short = Math.Min(W, H);
        _own = widget.Color == null;
        // Dark enough for white text.
        _hue = new(widget.Color ?? widget.Info.Hue);
        while (Look.Light(_hue) > .55f) _hue = Look.Mix(_hue, SKColors.Black, .1f);
        _dice = new((int)widget.Kind * 31 + widget.Shape.Length);
    }

    void Draw()
    {
        var now = _live.Now;
        switch (_w.Kind)
        {
            case WidgetKind.Clock: Sky(Hour(WidgetLogic.TimeIn(_w["zone"], now)), true); break;
            case WidgetKind.Analog: Sky(Hour(now), true); break;
            case WidgetKind.Weather: WeatherScene(_live.Weather.GetValueOrDefault(_w["city"] ?? "")?.Weather?.Code ?? 1); break;
            case WidgetKind.Date or WidgetKind.Month: Season(now.Month); break;
            case WidgetKind.Search: Constellation(); break;
            case WidgetKind.Note: Paper(); break;
            case WidgetKind.Todo: Progress(); break;
            case WidgetKind.Countdown: Ring(WidgetLogic.CountdownShare(_w["from"], _w["date"], now)); break;
            case WidgetKind.Music: Record(); break;
            case WidgetKind.Battery: Honeycomb((_live.Battery?.Percent ?? 100) / 100f); break;
            case WidgetKind.Storage: Cubes(); break;
            case WidgetKind.Photo: Photo(); break;
        }
        // A soft shadow behind the words, so they read over any part of the picture.
        if (_w.Kind is not (WidgetKind.Note or WidgetKind.Photo))
        {
            _c.Save();
            _c.Translate(_text.MidX, _text.MidY);
            _c.Scale(1, Math.Clamp(_text.Height / _text.Width, .3f, 2));
            Glow(default, _text.Width * .62f, SKColors.Black.WithAlpha(87));
            _c.Restore();
        }
        Words();
        _p.Dispose();
    }

    static float Hour(DateTime at) => at.Hour + at.Minute / 60f;
    static SKPoint Times(SKPoint p, float by) => new(p.X * by, p.Y * by);
    static SKColor C(uint rgb) => new(0xFF000000 | rgb);
    static SKColor White(float alpha) => SKColors.White.WithAlpha((byte)(Math.Clamp(alpha, 0, 1) * 255));
    float Roll() => _dice.NextSingle();
    SKColor Tinted(SKColor c) => _own ? c : Look.Mix(c, _hue, .6f);
    int Many(float each) => (int)(W * H / (_u * _u) * each);

    static SKColor Along(float at, params (float At, SKColor Color)[] stops)
    {
        var next = Array.FindIndex(stops, s => s.At >= at);
        if (next < 0) return stops[^1].Color;
        if (next == 0) return stops[0].Color;
        return Look.Mix(stops[next - 1].Color, stops[next].Color, (at - stops[next - 1].At) / (stops[next].At - stops[next - 1].At));
    }

    void Fill(SKColor color) { _p.Color = color; _c.DrawRect(0, 0, W, H, _p); }

    void Wash(SKPoint from, SKPoint to, params SKColor[] colors)
    {
        _p.Color = SKColors.White;
        using var shader = SKShader.CreateLinearGradient(from, to, colors, null, SKShaderTileMode.Clamp);
        _p.Shader = shader;
        _c.DrawRect(0, 0, W, H, _p);
        _p.Shader = null;
    }

    void Wash(SKColor top, SKColor bottom) => Wash(default, new(0, H), top, bottom);
    void Dot(SKPoint at, float radius, SKColor color) { _p.Color = color; _c.DrawCircle(at, radius, _p); }

    void Glow(SKPoint at, float radius, SKColor color)
    {
        _p.Color = SKColors.White;
        using var shader = SKShader.CreateRadialGradient(at, Math.Max(radius, .1f), [color, color.WithAlpha(0)], null, SKShaderTileMode.Clamp);
        _p.Shader = shader;
        _c.DrawCircle(at, radius, _p);
        _p.Shader = null;
    }

    void Line(SKPoint a, SKPoint b, float width, SKColor color, bool round = true)
    {
        (_p.Style, _p.StrokeWidth, _p.StrokeCap, _p.Color) = (SKPaintStyle.Stroke, width, round ? SKStrokeCap.Round : SKStrokeCap.Butt, color);
        _c.DrawLine(a, b, _p);
        _p.Style = SKPaintStyle.Fill;
    }

    void Shape(IEnumerable<SKPoint> points, SKColor color, float stroke = 0)
    {
        using var path = new SKPath();
        path.AddPoly([.. points]);
        _p.Color = color;
        if (stroke > 0) (_p.Style, _p.StrokeWidth) = (SKPaintStyle.Stroke, stroke);
        _c.DrawPath(path, _p);
        _p.Style = SKPaintStyle.Fill;
    }

    static IEnumerable<SKPoint> Hexagon(SKPoint at, float r) => Hex.Corners.Select(p => at + Times(p, r));

    /// <summary>One line of hills, a share of the height up from the bottom.</summary>
    void Ridge(float height, float bumps, SKColor color, bool sharp = false)
    {
        var phase = Roll() * 6;
        var line = Enumerable.Range(0, 61).Select(i =>
        {
            float x = i / 60f, a = x * bumps * W / H;
            var wave = sharp ? 1 - Math.Abs((a + phase) % 2 - 1) * 2 : MathF.Sin(a * 2.4f + phase) * .6f + MathF.Sin(a * 5.3f + phase * 2) * .3f;
            return new SKPoint(x * W, H - H * (height + wave * height * .32f));
        });
        Shape([new(0, H), .. line, new(W, H)], color);
    }

    void Stars(int count, float below = .7f)
    {
        for (var i = 0; i < count; i++) { var alpha = .3f + Roll() * .7f; var r = _u * (.015f + Roll() * .025f); Dot(new(Roll() * W, Roll() * H * below), r, White(alpha)); }
    }

    /// <summary>A sky for the hour, with its sun or moon crossing from left to right.</summary>
    void Sky(float hour, bool clear)
    {
        var top = Along(hour, (0, C(0x070B22)), (5, C(0x141A45)), (6.5f, C(0x3B3F82)), (9, C(0x2470BE)), (15, C(0x2470BE)), (18, C(0x384C9A)), (19.5f, C(0x2A1F55)), (21, C(0x0B0F2C)), (24, C(0x070B22)));
        var bottom = Along(hour, (0, C(0x202A5C)), (5, C(0x3B3569)), (6.5f, C(0xE8846A)), (9, C(0x74B8E6)), (15, C(0x74B8E6)), (18, C(0xF0A25E)), (19.5f, C(0xC2517A)), (21, C(0x2A2F66)), (24, C(0x202A5C)));
        Wash(Tinted(top), Tinted(bottom));
        var day = hour is >= 6 and <= 19;
        if (hour is < 5.8f or > 19.6f) Stars(Many(2.2f));
        if (clear)
        {
            var along = day ? (hour - 6) / 13 : (hour + 24 - 19) % 24 / 11;
            var at = new SKPoint(W * (.1f + .8f * along), H * (.62f - .42f * MathF.Sin(along * MathF.PI)));
            // The weather has its words in the middle, so there it stays in a corner.
            if (_w.Kind == WidgetKind.Weather) at = new(W * (along < .5f ? .27f : .73f), H * .14f);
            var size = Short * (_w.Kind == WidgetKind.Weather ? .1f : .13f);
            if (day)
            {
                Glow(at, size * 4, new(0x88FFE3A0));
                Dot(at, size, Along(hour, (6, C(0xFFB37A)), (9, C(0xFFF0B8)), (16, C(0xFFF0B8)), (19, C(0xFF9A62))));
            }
            else
            {
                Glow(at, size * 3, new(0x55BFD0FF));
                Dot(at, size * .8f, C(0xE9EDFA));
                foreach (var (x, y, r) in new[] { (-.3f, -.2f, .2f), (.25f, .15f, .26f), (-.1f, .4f, .13f) }) Dot(at + Times(new(x, y), size * .8f), size * .8f * r, new(0x33556080));
            }
        }
        var dark = Look.Mix(Tinted(bottom), C(0x0C1830), day ? .55f : .8f);
        Ridge(.34f, .9f, Look.Mix(Tinted(bottom), dark, .45f));
        Ridge(.22f, 1.5f, Look.Mix(Tinted(bottom), dark, .75f));
        Ridge(.12f, 2.1f, dark);
    }

    void Cloud(SKPoint at, float size, SKColor color)
    {
        using var path = new SKPath();
        foreach (var (x, y, r) in new[] { (-.8f, .1f, .5f), (-.25f, -.25f, .68f), (.4f, -.08f, .58f), (.95f, .15f, .4f) }) path.AddCircle(at.X + x * size, at.Y + y * size, size * r);
        path.AddRoundRect(SKRect.Create(at.X - 1.3f * size, at.Y + .06f * size, 2.65f * size, .54f * size), size * .27f, size * .27f);
        _p.Color = color;
        _c.DrawPath(path, _p);
    }

    void WeatherScene(int code)
    {
        bool wet = code is >= 51 and <= 67 or >= 80 and <= 82 or >= 95, snow = code is >= 71 and <= 77 or 85 or 86, fog = code is >= 45 and <= 48, gray = code == 3 || fog || wet || snow;
        Sky(Hour(_live.Now), !gray);
        if (gray) Fill(C(snow ? 0x8FA6BFu : code >= 95 ? 0x1D2036u : 0x4A5A70u).WithAlpha(158));
        if (code != 0)
            for (var i = 0; i < (gray ? 4 : 2); i++)
                Cloud(new(W * (.3f + .5f * ((i * .37f + .1f) % 1)), H * (.17f + .1f * (i % 3))), Short * (.13f + .035f * (i % 2)), (gray ? Look.Mix(C(0xB9C6D6), C(0x5C6B80), i / 4f) : SKColors.White).WithAlpha((byte)(gray ? 150 : 95)));
        if (wet) for (var i = Many(4); i > 0; i--) { var at = new SKPoint(Roll() * W * 1.1f, H * (.25f + Roll() * .75f)); Line(at, at + Times(new(-.07f, .24f), _u), _u * .03f, new(0xAAC4E0FF)); }
        if (snow) for (var i = Many(4); i > 0; i--) { var alpha = .5f + Roll() * .5f; var r = _u * (.03f + Roll() * .05f); Dot(new(Roll() * W, Roll() * H), r, White(alpha)); }
        if (fog) for (var i = 0; i < 6; i++) Line(new(W * (i % 2) * .15f, H * (.3f + i * .12f)), new(W * (.8f + i % 2 * .2f), H * (.3f + i * .12f)), H * .06f, White(.22f));
        if (code >= 95)
        {
            var at = new SKPoint(W * .7f, H * .2f);
            Glow(at + new SKPoint(0, H * .2f), Short * .7f, new(0x66FFF2B0));
            Shape(new SKPoint[] { new(0, 0), new(-.16f, .3f), new(-.02f, .3f), new(-.14f, .62f), new(.16f, .22f), new(.02f, .22f), new(.12f, 0) }.Select(p => at + Times(p, Short)), C(0xFFE27A));
        }
    }

    /// <summary>Mountains in winter, blossom in spring, sea in summer and falling leaves in autumn.</summary>
    void Season(int month)
    {
        SKColor T(uint rgb) => Tinted(C(rgb));
        switch (month)
        {
            case 12 or 1 or 2:
                Wash(T(0x274B7A), T(0x9FC1DC));
                Ridge(.62f, .8f, T(0x5C7FA6), true);
                Ridge(.4f, 1.3f, T(0x3F6189), true);
                Ridge(.17f, 1.2f, T(0x86A3C2));
                for (var i = Many(2.5f); i > 0; i--) { var alpha = .35f + Roll() * .6f; var r = _u * (.02f + Roll() * .045f); Dot(new(Roll() * W, Roll() * H), r, White(alpha)); }
                break;
            case >= 3 and <= 5:
                Wash(T(0x5A86C0), T(0xF3C3CF));
                Ridge(.4f, .9f, T(0x7FB58B));
                Ridge(.2f, 1.6f, T(0x3E8560));
                Petals(0xFFD3E0, 0xF79DB8, 0xFFFFFF);
                break;
            case >= 6 and <= 8:
                Wash(T(0x1E7FC2), T(0xFFD08A));
                var sun = new SKPoint(W * .74f, H * .4f);
                Glow(sun, Short * .75f, new(0xAAFFE9A8));
                Dot(sun, Short * .16f, C(0xFFF0BE));
                Ridge(.38f, 1.4f, T(0x1C88A8));
                Ridge(.26f, 2.2f, T(0x13708F));
                Ridge(.13f, 1.7f, T(0x0D5672));
                break;
            default:
                Wash(T(0x6B3557), T(0xEE9A52));
                Ridge(.5f, .8f, T(0xA84E3C), true);
                Ridge(.3f, 1.4f, T(0x7A3436));
                Ridge(.14f, 1.9f, T(0x4C2430));
                Petals(0xFFB347, 0xE8632B, 0xFFD873);
                break;
        }
    }

    void Petals(params uint[] colors)
    {
        for (var i = Many(1.6f); i > 0; i--)
        {
            _c.Save();
            _c.Translate(Roll() * W, Roll() * H);
            _c.RotateDegrees(Roll() * 360);
            _p.Color = C(colors[i % colors.Length]).WithAlpha(217);
            _c.DrawOval(0, 0, _u * .085f, _u * .045f, _p);
            _c.Restore();
        }
    }

    /// <summary>Night violet with a web of hexagons and stars.</summary>
    void Constellation()
    {
        Wash(default, new(W, 0), Look.Mix(_hue, SKColors.Black, .45f), _hue, Look.Mix(_hue, C(0x1FB6C9), .45f));
        Glow(new(W * .82f, H * .2f), W * .4f, new(0x5570F0E0));
        Glow(new(W * .15f, H * .9f), W * .35f, new(0x55E070FF));
        for (var i = (int)(W / _u * 1.3f); i >= 0; i--) { var at = new SKPoint(Roll() * W, Roll() * H); var r = _u * (.2f + Roll() * .65f); Shape(Hexagon(at, r), White(.07f + Roll() * .15f), _u * .025f); }
        Stars(Many(1.6f), 1);
    }

    void Paper()
    {
        var sheet = _own ? new SKColor(_w.Info.Hue) : Look.Mix(new(_w.Color!.Value), SKColors.White, .45f);
        Wash(Look.Mix(sheet, SKColors.White, .3f), sheet);
        for (var y = _u * .35f; y < H; y += _u * .46f) Line(new(0, y), new(W, y), _u * .02f, new(0x1F3A2A10));
        Line(new(_text.Left - _u * .12f, 0), new(_text.Left - _u * .12f, H), _u * .025f, new(0x44D0453A));
        // Tape at the top and a brush stroke along the bottom.
        _c.Save();
        _c.RotateDegrees(-7, W / 2, 0);
        _p.Color = new(0x66FFFFFF);
        _c.DrawRect(W / 2 - _u * .6f, -_u * .1f, _u * 1.2f, _u * .42f, _p);
        _c.Restore();
        Ridge(.09f, 1.8f, Look.Mix(sheet, C(0xB5651D), .3f));
    }

    /// <summary>Fills from the left as tasks are done, and throws confetti when all are.</summary>
    void Progress()
    {
        var jobs = Job.Read(_w["tasks"]);
        var level = jobs.Count == 0 ? 0 : jobs.Count(j => j.Done) / (float)jobs.Count;
        Wash(Look.Mix(_hue, SKColors.Black, .35f), Look.Mix(_hue, SKColors.Black, .6f));
        if (level > 0)
        {
            using var shader = SKShader.CreateLinearGradient(default, new(0, H), [Look.Mix(_hue, C(0x7CF0C8), .35f), _hue], null, SKShaderTileMode.Clamp);
            _p.Shader = shader;
            Shape([new(0, 0), .. Enumerable.Range(0, 31).Select(i => new SKPoint(W * level + (level < 1 ? MathF.Sin(i / 30f * 7) * _u * .16f : 0), i / 30f * H)), new(0, H)], SKColors.White);
            _p.Shader = null;
        }
        for (var row = 0; row * .45f * _u < H + _u; row++)
            for (var column = 0; column * .52f * _u < W + _u; column++)
                Shape(Hexagon(Times(new((column + row % 2 * .5f) * .52f, row * .45f), _u), _u * .27f), White(.05f), _u * .015f);
        if (level >= 1) Petals(0xFFD166, 0xEF476F, 0x6FD6FF, 0xFFFFFF);
    }

    /// <summary>The widget's own edge, lit as far as the time that has passed.</summary>
    void Ring(float level)
    {
        var middle = new SKPoint(W / 2, H / 2);
        Wash(Look.Mix(_hue, C(0x4A2A9A), .4f), Look.Mix(_hue, SKColors.Black, .5f));
        Glow(middle, Short * .7f, Look.Mix(_hue, SKColors.White, .3f).WithAlpha(128));
        var inset = _u * .22f;
        // Shrunk toward the middle rather than properly offset, which is close enough for a ribbon.
        using var path = new SKPath();
        path.AddPoly([.. _edge.Select(p => new SKPoint(W / 2 + (p.X - W / 2) * (1 - 2 * inset / W), H / 2 + (p.Y - H / 2) * (1 - 2 * inset / H)))]);
        (_p.Style, _p.StrokeWidth, _p.StrokeCap, _p.Color) = (SKPaintStyle.Stroke, _u * .13f, SKStrokeCap.Round, White(.2f));
        _c.DrawPath(path, _p);
        using var measure = new SKPathMeasure(path, false);
        using var lit = new SKPath();
        if (level > 0 && measure.GetSegment(0, measure.Length * level, lit, true))
        {
            using var shader = SKShader.CreateLinearGradient(default, new(W, H), [C(0xFFD98A), C(0xFF8FB8)], null, SKShaderTileMode.Clamp);
            (_p.Shader, _p.Color) = (shader, SKColors.White);
            _c.DrawPath(lit, _p);
            _p.Shader = null;
            _p.Style = SKPaintStyle.Fill;
            if (measure.GetPosition(measure.Length * level, out var end)) Glow(end, _u * .45f, new(0xCCFFFFFF));
        }
        _p.Style = SKPaintStyle.Fill;
    }

    void Record()
    {
        Wash(default, new(W, 0), Look.Mix(_hue, C(0xFF4F8B), .45f), _hue, Look.Mix(_hue, C(0x2A3FD0), .5f));
        (_p.Style, _p.StrokeWidth) = (SKPaintStyle.Stroke, _u * .03f);
        for (var i = 1; i <= 14; i++) { _p.Color = White(i % 3 == 0 ? .16f : .07f); _c.DrawCircle(W / 2, H / 2, i * _u * .28f, _p); }
        _p.Style = SKPaintStyle.Fill;
        var bars = (int)(W / (_u * .2f));
        for (var i = 0; i < bars; i++)
        {
            var tall = H * (.08f + .3f * (MathF.Sin(i * .9f) * .5f + .5f) * (.4f + Roll() * .6f));
            Line(new((i + .5f) * W / bars, H), new((i + .5f) * W / bars, H - tall), _u * .1f, White(.2f));
        }
    }

    /// <summary>Small cells over the whole face, in rows, each with its place from left to right, 0 to 1.</summary>
    IEnumerable<(SKPoint At, float Place)> Cells(float radius)
    {
        var across = Hex.Root3 * radius;
        for (var row = 0; row <= (int)(H / (1.5f * radius)) + 1; row++)
            for (var column = 0; column <= (int)(W / across) + 1; column++)
            {
                var at = new SKPoint((column + row % 2 * .5f) * across, row * 1.5f * radius);
                yield return (at, Math.Clamp(at.X / W, 0, 1));
            }
    }

    void Honeycomb(float full)
    {
        var lit = !_own ? Look.Mix(_hue, SKColors.White, .15f) : Along(full, (0, C(0xD9382F)), (.2f, C(0xE0632B)), (.4f, C(0xC99A22)), (.6f, C(0x2FA866)));
        Fill(Look.Mix(lit, SKColors.Black, .82f));
        foreach (var (at, place) in Cells(_u * .25f)) Shape(Hexagon(at, _u * .22f), place <= full ? Look.Mix(lit, SKColors.White, Roll() * .28f) : White(.07f));
        Glow(new(W * full, H / 2), H * .8f, lit.WithAlpha(140));
    }

    /// <summary>Stacked blocks: a hexagon in three shades reads as a cube.</summary>
    void Cubes()
    {
        var (free, all) = _live.Drives.GetValueOrDefault(_w["drive"] ?? Live.Drive);
        var level = all > 0 ? 1 - free / (float)all : 0;
        Fill(Look.Mix(_hue, SKColors.Black, .75f));
        var r = _u * .3f;
        foreach (var (at, place) in Cells(r))
        {
            var used = place <= level;
            var body = used ? Look.Mix(_hue, C(0x7BE0F0), place * .45f) : Look.Mix(_hue, SKColors.Black, .68f);
            foreach (var (tone, a, b, c) in new[] { (Look.Mix(body, SKColors.White, used ? .32f : .06f), 5, 0, 1), (body, 5, 4, 3), (Look.Mix(body, SKColors.Black, .32f), 1, 2, 3) })
                Shape(new[] { default, Hex.Corners[a], Hex.Corners[b], Hex.Corners[c] }.Select(p => at + Times(p, r * .98f)), tone);
        }
    }

    void Photo()
    {
        Wash(Look.Mix(_hue, SKColors.White, .1f), _hue);
        if (_live.Photos.GetValueOrDefault(_w["picture"] ?? "") is not { } photo) return;
        var fit = Math.Max(W / photo.Width, H / photo.Height);
        _p.Color = SKColors.White;
        _c.DrawImage(photo, SKRect.Create((photo.Width - W / fit) / 2, (photo.Height - H / fit) / 2, W / fit, H / fit), SKRect.Create(W, H), _p);
    }

    // --- Words ---

    static readonly SKTypeface Thin = SKTypeface.FromFamilyName("Segoe UI", SKFontStyleWeight.Light, SKFontStyleWidth.Normal, SKFontStyleSlant.Upright),
        Plain = SKTypeface.FromFamilyName("Segoe UI"), Strong = SKTypeface.FromFamilyName("Segoe UI", SKFontStyleWeight.SemiBold, SKFontStyleWidth.Normal, SKFontStyleSlant.Upright),
        Hand = SKTypeface.FromFamilyName("Segoe Print");

    sealed record Say(string Text, float Size, SKTypeface? Face = null, float Alpha = 1);

    /// <summary>One line of words. Size is in normal-screen pixels, and the line is shortened if it is too long.</summary>
    void Put(Say say, float x, float middle, float most, SKTextAlign align = SKTextAlign.Center, SKColor? color = null, bool shadow = true, bool struck = false)
    {
        (_p.Typeface, _p.TextSize, _p.TextAlign) = (say.Face ?? Plain, say.Size * _dp, align);
        var text = say.Text;
        if (_p.MeasureText(text) > most)
        {
            while (text.Length > 1 && _p.MeasureText(text + "…") > most) text = text[..^1];
            text = text.TrimEnd() + "…";
        }
        var y = middle + _p.TextSize * .35f;
        if (shadow)
        {
            using var blur = SKMaskFilter.CreateBlur(SKBlurStyle.Normal, 2.5f * _dp);
            (_p.MaskFilter, _p.Color) = (blur, SKColors.Black.WithAlpha(140));
            _c.DrawText(text, x, y + _dp, _p);
            _p.MaskFilter = null;
        }
        _p.Color = (color ?? SKColors.White).WithAlpha((byte)(say.Alpha * 255));
        _c.DrawText(text, x, y, _p);
        if (struck) { var wide = _p.MeasureText(text); Line(new(x, middle), new(x + wide, middle), 1.3f * _dp, _p.Color); }
    }

    /// <summary>Lines under each other in the middle, made smaller together if they don't fit.</summary>
    void Stack(params Say[] lines)
    {
        lines = [.. lines.Where(l => l.Text != "")];
        var tall = lines.Sum(l => l.Size * 1.2f) * _dp;
        var fit = Math.Min(1, _text.Height * 1.06f / tall);
        var y = _text.MidY - tall * fit / 2;
        foreach (var line in lines)
        {
            var high = line.Size * 1.2f * fit * _dp;
            Put(line with { Size = line.Size * fit }, _text.MidX, y + high / 2, _text.Width);
            y += high;
        }
    }

    void Words()
    {
        // The room for words, in normal-screen pixels.
        float wide = _text.Width / _dp, high = _text.Height / _dp;
        var tall = high > 78;
        float Big(int letters, float share, float most = 110) => Math.Max(9, Math.Min(Math.Min(high * share, wide / letters / .6f), most));
        var now = _live.Now;
        var culture = CultureInfo.CurrentCulture;
        string As(DateTime at, string pattern) => at.ToString(pattern, culture);
        switch (_w.Kind)
        {
            case WidgetKind.Search:
            {
                var size = Math.Min(18, high * .5f) * _dp;
                var at = new SKPoint(wide < 100 ? _text.MidX : _text.Left + size * 1.5f, _text.MidY);
                (_p.Style, _p.StrokeWidth, _p.Color) = (SKPaintStyle.Stroke, size * .14f, SKColors.White);
                _c.DrawCircle(at.X - size * .1f, at.Y - size * .1f, size * .42f, _p);
                _p.Style = SKPaintStyle.Fill;
                Line(at + Times(new(.22f, .22f), size), at + Times(new(.55f, .55f), size), size * .16f, SKColors.White);
                if (wide >= 100) Put(new(wide > 180 ? $"Search {_w["engine"] ?? WidgetLogic.Engines[0].Name}" : "Search", 17, Alpha: .9f), at.X + size * 1.1f, _text.MidY, _text.Right - at.X - size * 1.2f, SKTextAlign.Left);
                break;
            }
            case WidgetKind.Clock:
            {
                var there = WidgetLogic.TimeIn(_w["zone"], now);
                Say time = new(As(there, culture.DateTimeFormat.ShortTimePattern.Contains('H') ? "HH:mm" : "h:mm"), Big(5, tall ? .56f : .72f), Thin);
                if (tall) Stack(time, new(_w["place"] ?? As(there, "ddd, d MMM"), 15)); else Stack(time);
                break;
            }
            case WidgetKind.Analog: Dial(now); break;
            case WidgetKind.Date when tall:
                Stack(new(As(now, "dddd"), 17, Strong), new($"{now.Day}", Big(2, .52f), Thin), new(As(now, "MMMM"), 15));
                break;
            case WidgetKind.Date: Stack(new Say(As(now, wide > 220 ? "dddd, d MMMM" : wide > 130 ? "ddd, d MMM" : "d MMM"), 19, Strong)); break;
            case WidgetKind.Month: MonthFace(now, wide, high); break;
            case WidgetKind.Weather: WeatherFace(tall, wide, Big); break;
            case WidgetKind.Note: Note(_w["text"]?.Trim() is { Length: > 0 } text ? text : "Click to write", high); break;
            case WidgetKind.Todo: Jobs(high); break;
            case WidgetKind.Countdown:
            {
                var words = WidgetLogic.Countdown(_w["date"], now) ?? "Pick a date";
                var parts = words.Split(' ', 2);
                var title = _w["title"] ?? "";
                if (tall && int.TryParse(parts[0], out _)) Stack(new(parts[0], Big(Math.Max(2, parts[0].Length), .5f, 96), Thin), new(parts[1], 14), new(title, 14, Alpha: .85f));
                else Stack(new(words, Big(words.Length, .42f, 24), Strong), new(title, 12, Alpha: .85f));
                break;
            }
            case WidgetKind.Photo when !_live.Photos.ContainsKey(_w["picture"] ?? ""): Stack(new Say("Pick a photo", 14)); break;
            case WidgetKind.Music:
            {
                var r = Math.Clamp(Math.Min(high * .3f, wide / 9), 7, 26) * _dp;
                for (var i = 0; i < 3; i++)
                {
                    var x = _text.Left + _text.Width * (i + .5f) / 3;
                    SKPoint P(float a, float b) => new(x + a * r, _text.MidY + b * r);
                    void Triangle(float from, float way) => Shape([P(from, -.75f), P(from + way, 0), P(from, .75f)], SKColors.White);
                    if (i == 0) { Triangle(.65f, -1.1f); Line(P(-.7f, -.65f), P(-.7f, .65f), r * .22f, SKColors.White); }
                    if (i == 2) { Triangle(-.65f, 1.1f); Line(P(.7f, -.65f), P(.7f, .65f), r * .22f, SKColors.White); }
                    // One button does both, since Windows doesn't say whether something is playing.
                    if (i == 1) { Triangle(-1.05f, 1.15f); Line(P(.45f, -.65f), P(.45f, .65f), r * .26f, SKColors.White); Line(P(.95f, -.65f), P(.95f, .65f), r * .26f, SKColors.White); }
                }
                break;
            }
            case WidgetKind.Battery when _live.Battery is { } charge:
                Stack(new(charge.Percent + "%", Big(4, .56f, 64), Strong), new(charge.Charging && high > 44 ? "Plugged in" : "", 12, Alpha: .9f));
                break;
            case WidgetKind.Battery: Stack(new Say("No battery", 14, Strong)); break;
            case WidgetKind.Storage:
                Stack(new(WidgetLogic.Size(_live.Drives.GetValueOrDefault(_w["drive"] ?? Live.Drive).Free), Big(6, .5f, 40), Strong), new($"free on {(_w["drive"] ?? Live.Drive).TrimEnd('\\')}", 12, Alpha: .9f));
                break;
        }
    }

    void Dial(DateTime now)
    {
        var middle = new SKPoint(_text.MidX, _text.MidY);
        var reach = Math.Min(_text.Width, _text.Height * 1.12f) / 2;
        void Hand(float turn, float from, float to, float width, SKColor color)
        {
            var (x, y) = MathF.SinCos(turn * 2 * MathF.PI);
            Line(middle + Times(new(x, -y), reach * from), middle + Times(new(x, -y), reach * to), width * reach, color);
        }
        // A dim hexagonal dial, with its corners at the even hours.
        Shape(Hexagon(middle, reach), SKColors.Black.WithAlpha(77));
        Shape(Hexagon(middle, reach), White(.5f), .025f * reach);
        for (var i = 0; i < 12; i++) Hand(i / 12f, i % 2 == 0 ? .78f : .74f, i % 2 == 0 ? .88f : .78f, i % 2 == 0 ? .05f : .025f, White(.8f));
        Hand((now.Hour % 12 + now.Minute / 60f) / 12, 0, .42f, .085f, SKColors.White);
        Hand(now.Minute / 60f, 0, .68f, .055f, SKColors.White);
        Dot(middle, .075f * reach, C(0xFFC25C));
    }

    void MonthFace(DateTime now, float wide, float high)
    {
        var rows = WidgetLogic.Month(now, CultureInfo.CurrentCulture.DateTimeFormat.FirstDayOfWeek);
        float row = Math.Clamp((high - 20) / rows.Length, 10, 34), column = Math.Clamp(wide / 7, 12, 44), letters = Math.Min(row * .62f, column * .5f);
        var y = _text.MidY - (row * rows.Length + 20) / 2 * _dp;
        Put(new(now.ToString("MMMM", CultureInfo.CurrentCulture), 15, Strong), _text.MidX, y + 10 * _dp, _text.Width);
        for (var r = 0; r < rows.Length; r++)
            for (var i = 0; i < 7; i++)
            {
                if (rows[r][i] is 0) continue;
                var at = new SKPoint(_text.MidX + (i - 3) * column * _dp, y + (20 + (r + .5f) * row) * _dp);
                var today = rows[r][i] == now.Day;
                if (today) Shape(Hexagon(at, Math.Min(row * .6f, column * .55f) * _dp), SKColors.White);
                Put(new($"{rows[r][i]}", letters, today ? Strong : null), at.X, at.Y, column * 2 * _dp, color: today ? SKColors.Black : null, shadow: !today);
            }
    }

    void WeatherFace(bool tall, float wide, Func<int, float, float, float> big)
    {
        var city = _w["city"] ?? "";
        var known = _live.Weather.GetValueOrDefault(city);
        if (known?.Weather is not { } w) { Stack(new Say(known == null ? "Weather" : known.Missing ? $"Can't find {city}" : "Weather is offline", 14)); return; }
        var f = _w["units"] == "F";
        string range = $"{Weather.Degrees(w.High, f)} / {Weather.Degrees(w.Low, f)}", now = Weather.Degrees(w.Now, f);
        if (tall) Stack(new(w.Place, 15, Strong), new(now, big(3, .5f, 110), Thin), new(wide > 170 ? $"{w.Words}, {range}" : w.Words, 14), new(wide > 170 ? "" : range, 13, Alpha: .9f));
        else Stack(new Say(wide > 170 ? $"{now}  {w.Words}" : now, 24, Strong));
    }

    void Note(string text, float high)
    {
        var size = high > 78 ? 19f : 15f;
        (_p.Typeface, _p.TextSize) = (Hand, size * _dp);
        var lines = new List<string>();
        foreach (var part in text.ReplaceLineEndings("\n").Split('\n'))
        {
            var line = "";
            foreach (var word in part.Split(' '))
            {
                if (line != "" && _p.MeasureText(line + " " + word) > _text.Width) { lines.Add(line); line = word; }
                else line = line == "" ? word : line + " " + word;
            }
            lines.Add(line);
        }
        var fits = Math.Max(1, (int)(high / (size * 1.3f)));
        if (lines.Count > fits) lines = [.. lines.Take(fits - 1), lines[fits - 1] + "…"];
        var step = size * 1.3f * _dp;
        for (var i = 0; i < lines.Count; i++) Put(new(lines[i], size, Hand), _text.MidX, _text.MidY + (i - (lines.Count - 1) / 2f) * step, _text.Width, color: C(0x33260F), shadow: false);
    }

    void Jobs(float high)
    {
        var jobs = Job.Read(_w["tasks"]).OrderBy(j => j.Done).ToList();
        if (jobs.Count == 0) { Stack(new Say("Click to add a task", 15)); return; }
        var fits = Math.Max(1, (int)(high / 22));
        var more = jobs.Count > fits && fits > 1;
        var shown = jobs.Take(more ? fits - 1 : fits).ToList();
        var lines = shown.Count + (more ? 1 : 0);
        for (var i = 0; i < lines; i++)
        {
            float y = _text.MidY + (i - (lines - 1) / 2f) * 22 * _dp, x = _text.Left + 24 * _dp;
            if (i == shown.Count) { Put(new($"{jobs.Count - shown.Count} more", 12, Alpha: .85f), x, y, _text.Right - x, SKTextAlign.Left); continue; }
            var job = shown[i];
            if (job.Done) Shape(Hexagon(new(_text.Left + 9 * _dp, y), 7 * _dp), White(.7f)); else Shape(Hexagon(new(_text.Left + 9 * _dp, y), 6.5f * _dp), SKColors.White, 1.5f * _dp);
            Put(new(job.Text, 15, Alpha: job.Done ? .75f : 1), x, y, _text.Right - x, SKTextAlign.Left, struck: job.Done);
        }
    }
}
