using SkiaSharp;

namespace WorkspaceHub;

/// <summary>One hexagon as it stands right now.</summary>
public readonly record struct Spot(Cell Cell, float X, float Y, float Ground, float Lift);

/// <summary>Everything needed to draw one frame.</summary>
public sealed record Scene(
    Terrain Terrain, List<Spot> Spots, Field Field, IReadOnlyDictionary<string, Art> Arts, Look Look, SKImage? Backdrop, float Dim,
    Cell? Hover, bool Editing, bool Home, Cell? Dragged, SKPoint DragAt, bool Names);

/// <summary>Draws the landscape. Farther rows first, so nearer blocks cover the sides of those behind.</summary>
public static class Painter
{
    static readonly SKImage Shadow = SoftHexagon();

    static SKImage SoftHexagon()
    {
        using var surface = SKSurface.Create(new SKImageInfo(128, 128));
        surface.Canvas.Clear(SKColors.Transparent);
        using var paint = new SKPaint { IsAntialias = true, Color = SKColors.White, MaskFilter = SKMaskFilter.CreateBlur(SKBlurStyle.Normal, 9) };
        using var path = Hex.Path(64, 64, 38);
        surface.Canvas.DrawPath(path, paint);
        return surface.Snapshot();
    }

    public static void Draw(SKCanvas canvas, Scene s)
    {
        var t = s.Terrain;
        canvas.Clear(SKColors.Black);
        if (s.Backdrop is { } picture)
        {
            var fit = Math.Max(t.Width / picture.Width, t.Height / picture.Height);
            float w = t.Width / fit, h = t.Height / fit;
            using var fill = new SKPaint { FilterQuality = SKFilterQuality.Medium };
            canvas.DrawImage(picture, SKRect.Create((picture.Width - w) / 2, (picture.Height - h) / 2, w, h), SKRect.Create(t.Width, t.Height), fill);
            fill.Color = SKColors.Black.WithAlpha((byte)(s.Dim * 255));
            canvas.DrawRect(0, 0, t.Width, t.Height, fill);
        }
        canvas.Save();
        canvas.Translate(t.Width / 2, t.Height / 2);
        using var brush = new SKPaint { IsAntialias = true };
        using var path = new SKPath();

        if (!s.Names) foreach (var spot in s.Spots) Floor(canvas, s, spot, brush, path);
        // Shadows fall on the floor in front, so they come after all of it and before any block.
        foreach (var spot in s.Spots)
            if (spot.Cell != s.Dragged && s.Field.Tile(spot.Cell) is { } tile) Cast(canvas, s, spot, ArtOf(s, tile), brush);
        foreach (var spot in s.Spots)
            if (spot.Cell != s.Dragged && s.Field.Tile(spot.Cell) is { } tile) Block(canvas, s, spot, tile, brush, path);

        if (s.Dragged is { } held && s.Field.Tile(held) is { } moving)
        {
            var spot = new Spot(held, s.DragAt.X, s.DragAt.Y + t.Radius * .3f, t.Ground(held, s.DragAt.X, s.DragAt.Y), 1.6f);
            Cast(canvas, s, spot, ArtOf(s, moving), brush);
            Block(canvas, s, spot, moving, brush, path);
        }
        if (s.Hover is { } over && s.Dragged == null && s.Field.Tile(over) is { } named)
            foreach (var spot in s.Spots) if (spot.Cell == over) Label(canvas, s, spot, named.Name, true, brush);
        canvas.Restore();
    }

    static Art ArtOf(Scene s, Tile tile) => s.Arts.TryGetValue(tile.Key, out var art) ? art : Letters.Get(tile);

    static void Trace(SKPath path, in Terrain t, in Spot spot, float z, SKPoint[] shape, float r)
    {
        path.Rewind();
        for (var i = 0; i < shape.Length; i++)
        {
            var p = t.Project(spot.X + shape[i].X * r, spot.Y + shape[i].Y * r, z);
            if (i == 0) path.MoveTo(p); else path.LineTo(p);
        }
        path.Close();
    }

    /// <summary>A bare or painted hexagon: a low dark step on black, only faint lines over a picture.</summary>
    static void Floor(SKCanvas canvas, Scene s, Spot spot, SKPaint brush, SKPath path)
    {
        var t = s.Terrain;
        var r = t.Radius;
        var up = t.Up(spot.Y);
        var paint = s.Field.Paint(spot.Cell);
        var hovered = spot.Cell == s.Hover;
        var glow = Math.Clamp(spot.Lift, 0, 1.2f);
        var z = spot.Ground + r * .16f * spot.Lift;
        var center = s.Home && spot.Cell == default;

        if (!s.Look.Picture || paint != null)
        {
            var face = paint is { } c ? new SKColor(c) : Look.Mix(new(8, 9, 11), new(38, 42, 49), .06f + up * .72f + glow * .5f + spot.Cell.Noise(3) * .07f);
            if (center && paint == null) face = new(3, 3, 4);
            // The two sides facing you. The one on the left catches a little more light.
            var foot = z - r * (paint != null ? .3f : .6f);
            for (var side = 2; side <= 3; side++)
            {
                SKPoint a = Hex.Corners[side], b = Hex.Corners[side + 1];
                path.Rewind();
                path.MoveTo(t.Project(spot.X + a.X * r, spot.Y + a.Y * r, z));
                path.LineTo(t.Project(spot.X + b.X * r, spot.Y + b.Y * r, z));
                path.LineTo(t.Project(spot.X + b.X * r, spot.Y + b.Y * r, foot));
                path.LineTo(t.Project(spot.X + a.X * r, spot.Y + a.Y * r, foot));
                path.Close();
                brush.Color = paint != null ? Look.Mix(SKColors.Black, face, side == 3 ? .62f : .4f) : Look.Mix(face, side == 3 ? new(70, 78, 90) : SKColors.Black, side == 3 ? .22f : .45f);
                canvas.DrawPath(path, brush);
            }
            Trace(path, t, spot, z, Hex.Outline, r);
            brush.Color = face;
            canvas.DrawPath(path, brush);
        }
        else Trace(path, t, spot, z, Hex.Outline, r);

        if (s.Look.Picture && paint == null && (hovered || s.Editing || center))
        {
            brush.Color = (Look.Light(s.Look.GridInk) > .5f ? SKColors.Black : SKColors.White).WithAlpha((byte)(hovered ? 95 : 55));
            canvas.DrawPath(path, brush);
        }

        // Only some hexagons show their edge, always the same ones, like a worn pattern.
        var shown = s.Editing || s.Home && spot.Cell.Ring <= 1 || spot.Cell.Noise(1) > .15f;
        var strength = (shown ? .055f + up * .05f : s.Look.Picture ? 0 : .025f) * (s.Look.Picture ? 4 : 1);
        if (s.Editing) strength = s.Look.Picture ? .7f : .3f;
        strength = Math.Min(1, strength + glow * (hovered ? .4f : .12f));
        if (strength <= 0) return;
        brush.Style = SKPaintStyle.Stroke;
        if (s.Look.Picture)
        {
            // A soft line of the opposite shade keeps it visible on any part of a picture.
            brush.StrokeWidth = 3;
            brush.Color = (Look.Light(s.Look.GridInk) > .5f ? SKColors.Black : SKColors.White).WithAlpha((byte)(strength * 80));
            canvas.DrawPath(path, brush);
        }
        brush.StrokeWidth = 1.2f;
        brush.Color = s.Look.GridInk.WithAlpha((byte)(strength * 255));
        canvas.DrawPath(path, brush);
        brush.Style = SKPaintStyle.Fill;
    }

    static float Top(in Terrain t, in Spot spot) => spot.Ground + t.Block(spot.Y) * (1 + .5f * spot.Lift);

    /// <summary>The shadow a block throws down and to the right, softer and farther the higher it stands.</summary>
    static void Cast(SKCanvas canvas, Scene s, Spot spot, Art art, SKPaint brush)
    {
        var t = s.Terrain;
        var r = t.Radius;
        var tall = Top(t, spot) - spot.Ground + r * .25f * t.Up(spot.Y);
        var at = t.Project(spot.X + tall * .45f, spot.Y + tall * .55f, spot.Ground);
        var reach = r * 64 / 38 * (1.02f + tall / r * .12f);
        brush.FilterQuality = SKFilterQuality.Low;
        brush.ColorFilter = SKColorFilter.CreateBlendMode(SKColors.Black.WithAlpha(s.Look.Picture ? (byte)165 : (byte)200), SKBlendMode.SrcIn);
        canvas.DrawImage(Shadow, SKRect.Create(at.X - reach, at.Y - reach, reach * 2, reach * 2), brush);
        if (!s.Look.Picture)
        {
            // On black, a faint pool of the block's own color as well.
            var pool = t.Project(spot.X, spot.Y + r * .5f, spot.Ground);
            reach *= 1.25f;
            brush.ColorFilter = SKColorFilter.CreateBlendMode(art.Side.WithAlpha((byte)(38 + 40 * Math.Clamp(spot.Lift, 0, 1))), SKBlendMode.SrcIn);
            canvas.DrawImage(Shadow, SKRect.Create(pool.X - reach, pool.Y - reach, reach * 2, reach * 2), brush);
        }
        brush.ColorFilter = null;
    }

    static void Block(SKCanvas canvas, Scene s, Spot spot, Tile tile, SKPaint brush, SKPath path)
    {
        var t = s.Terrain;
        var r = t.Radius;
        var art = ArtOf(s, tile);
        var top = Top(t, spot);
        var shape = Hex.Outline;
        Span<SKPoint> rim = stackalloc SKPoint[shape.Length], foot = stackalloc SKPoint[shape.Length];
        for (var i = 0; i < shape.Length; i++)
        {
            rim[i] = t.Project(spot.X + shape[i].X * r, spot.Y + shape[i].Y * r, top);
            foot[i] = t.Project(spot.X + shape[i].X * r, spot.Y + shape[i].Y * r, spot.Ground);
        }
        // Very dark icons get lighter sides, or their height would vanish against the black.
        var color = art.Side.Red + art.Side.Green + art.Side.Blue < 150 ? Look.Mix(art.Side, new(0x9A, 0xA3, 0xAD), .3f) : art.Side;
        for (var i = 0; i < rim.Length; i++)
        {
            var next = (i + 1) % rim.Length;
            var edge = rim[next] - rim[i];
            var drop = foot[i] - rim[i];
            if (edge.X * drop.Y - edge.Y * drop.X >= 0) continue; // Faces away.
            var length = MathF.Max(edge.Length, .01f);
            var spill = new SKPoint(edge.X / length * 1.2f, edge.Y / length * 1.2f); // Overlap, so no hairline shows between strips.
            path.Rewind();
            path.MoveTo(rim[i]);
            path.LineTo(rim[next] + spill);
            path.LineTo(foot[next] + spill);
            path.LineTo(foot[i]);
            path.Close();
            var along = shape[next] - shape[i];
            brush.Color = Look.Mix(SKColors.Black, color, .58f - along.Y / along.Length * .22f + along.X / along.Length * .08f);
            canvas.DrawPath(path, brush);
        }

        Trace(path, t, spot, top, shape, r);
        // The face, mapped onto the tilted top. The tilt is slight, so a plain skew is close enough.
        var o = t.Project(spot.X, spot.Y, top);
        var x = t.Project(spot.X + r, spot.Y, top) - o;
        var y = t.Project(spot.X, spot.Y + r, top) - o;
        canvas.Save();
        canvas.ClipPath(path, SKClipOperation.Intersect, true);
        var map = new SKMatrix(x.X, y.X, o.X, x.Y, y.Y, o.Y, 0, 0, 1);
        canvas.Concat(ref map);
        brush.FilterQuality = SKFilterQuality.Medium;
        brush.Color = SKColors.White;
        canvas.DrawImage(art.Image, new SKRect(-1, -1, 1, 1), brush);
        canvas.Restore();

        // Light catching the upper edge.
        brush.Style = SKPaintStyle.Stroke;
        brush.StrokeWidth = 1.3f;
        using (var shine = SKShader.CreateLinearGradient(new(0, o.Y - r), new(0, o.Y + r * .7f), [SKColors.White.WithAlpha(150), SKColors.White.WithAlpha(20)], SKShaderTileMode.Clamp))
        {
            brush.Shader = shine;
            canvas.DrawPath(path, brush);
            brush.Shader = null;
        }
        brush.Style = SKPaintStyle.Fill;
        if (s.Names && spot.Cell != s.Hover) Label(canvas, s, spot, tile.Name, false, brush);
    }

    static readonly SKTypeface Words = SKTypeface.FromFamilyName("Segoe UI", SKFontStyleWeight.SemiBold, SKFontStyleWidth.Normal, SKFontStyleSlant.Upright);

    /// <summary>A name on a small dark pill: whole when pointed at, shortened to fit the hexagon otherwise.</summary>
    static void Label(SKCanvas canvas, Scene s, Spot spot, string name, bool whole, SKPaint brush)
    {
        var t = s.Terrain;
        var r = t.Radius;
        if (!whole && r < 30) return;
        brush.Typeface = Words;
        brush.TextSize = whole ? 15 : Math.Clamp(r * .24f, 11, 14);
        var text = name;
        if (!whole && brush.MeasureText(text) > r * 1.6f)
        {
            while (text.Length > 1 && brush.MeasureText(text + "…") > r * 1.6f) text = text[..^1];
            text = text.TrimEnd() + "…";
        }
        var at = whole ? t.Project(spot.X, spot.Y + r * 1.02f, Top(t, spot)) + new SKPoint(0, 16) : t.Project(spot.X, spot.Y + r * .62f, Top(t, spot));
        float w = brush.MeasureText(text) + (whole ? 24 : 12), h = brush.TextSize + (whole ? 12 : 6);
        if (whole)
        {
            at.X = Math.Clamp(at.X, w / 2 + 8 - t.Width / 2, t.Width / 2 - w / 2 - 8);
            at.Y = Math.Min(at.Y, t.Height / 2 - h / 2 - 8);
        }
        brush.Color = s.Look.Surface.WithAlpha(whole ? (byte)240 : (byte)190);
        canvas.DrawRoundRect(SKRect.Create(at.X - w / 2, at.Y - h / 2, w, h), h / 2, h / 2, brush);
        brush.Color = s.Look.Ink;
        brush.TextAlign = SKTextAlign.Center;
        canvas.DrawText(text, at.X, at.Y + brush.TextSize * .35f, brush);
        brush.TextAlign = SKTextAlign.Left;
    }
}

/// <summary>Letter pictures for tiles without an icon, made once each.</summary>
public static class Letters
{
    // Drawing happens on its own thread, so this has to be safe to share.
    static readonly System.Collections.Concurrent.ConcurrentDictionary<(string, uint), Art> Made = [];

    public static Art Get(Tile tile) => Made.GetOrAdd((tile.Name, tile.Color), key => Art.Letter(key.Item1, new(key.Item2)));
}
