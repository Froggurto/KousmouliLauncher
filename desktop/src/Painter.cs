using SkiaSharp;

namespace WorkspaceHub;

/// <summary>One hexagon as it stands right now. Crest is how much of a passing wave it is on.</summary>
public readonly record struct Spot(Cell Cell, float X, float Y, float Ground, float Lift, float Crest);

/// <summary>Everything needed to draw one frame.</summary>
public sealed record Scene(
    Terrain Terrain, List<Spot> Spots, Field Field, IReadOnlyDictionary<string, Logo> Logos, Look Look, SKImage? Backdrop, float Dim,
    Cell? Hover, bool Editing, Cell? Dragged, SKPoint DragAt, bool Names, List<Slab> Slabs, IReadOnlySet<Cell>? Shape = null)
{
    public bool Shine { get; init; } = true;
    /// <summary>How far everything raised has grown in, 0 to 1. The middle of the screen goes first.</summary>
    public float Entry { get; init; } = 1;
    /// <summary>It is on its way out, again from the middle outward, so what comes next can follow.</summary>
    public bool Leaving { get; init; }
    /// <summary>How far it stands to the right of its place, in pixels.</summary>
    public float Slide { get; init; }
    /// <summary>The screen this one is replacing, and how much of this one's floor shows by now.</summary>
    public Scene? Gone { get; init; }
    public float Mix { get; init; } = 1;
}

/// <summary>One widget as it stands right now, with X and Y the middle of the hexagon it is kept at.</summary>
public readonly record struct Slab(Face Face, float X, float Y, float Ground, float Lift, bool Held);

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

        if (s.Gone is { } gone)
        {
            // On black the new floor covers the old one. Over a picture both are only lines, so those trade places.
            Ground(canvas, gone, s.Look.Picture ? 1 - s.Mix : 1, brush, path);
            Ground(canvas, s, s.Mix, brush, path);
            Raised(canvas, gone, brush, path);
        }
        else Ground(canvas, s, 1, brush, path);
        Raised(canvas, s, brush, path);
        canvas.Restore();
    }

    static void Ground(SKCanvas canvas, Scene s, float show, SKPaint brush, SKPath path)
    {
        if (show <= 0) return;
        var t = s.Terrain;
        canvas.Save();
        canvas.Translate(s.Slide, 0);
        if (show < 1) { using var faint = new SKPaint { Color = SKColors.White.WithAlpha((byte)(show * 255)) }; canvas.SaveLayer(faint); }
        if (!s.Names) foreach (var spot in s.Spots) Floor(canvas, s, spot, brush, path);
        if (s.Shape is { } shape)
            foreach (var spot in s.Spots)
            {
                if (!shape.Contains(spot.Cell)) continue;
                Trace(path, t, spot, spot.Ground, Hex.Outline, t.Radius);
                brush.Color = s.Look.Accent.WithAlpha(150);
                canvas.DrawPath(path, brush);
            }
        if (show < 1) canvas.Restore();
        canvas.Restore();
    }

    /// <summary>Draws one raised thing at the size it has grown to, around its own middle.</summary>
    static void Grown(SKCanvas canvas, Scene s, SKPoint middle, Action draw)
    {
        if (s.Entry >= 1) { draw(); return; }
        var far = middle.Length * 2 / MathF.Sqrt(s.Terrain.Width * s.Terrain.Width + s.Terrain.Height * s.Terrain.Height);
        far = Math.Min(far, 1);
        var at = Math.Clamp(s.Entry * 1.7f - (s.Leaving ? 1 - far : far) * .7f, 0, 1) - 1;
        var size = 1 + 2.4f * at * at * at + 1.4f * at * at; // Goes a little too far, then settles.
        if (size < .02f) return;
        canvas.Save();
        canvas.Scale(size, size, middle.X, middle.Y);
        draw();
        canvas.Restore();
    }

    static void Raised(SKCanvas canvas, Scene s, SKPaint brush, SKPath path)
    {
        var t = s.Terrain;
        SKPoint Spot(Spot spot) => t.Project(spot.X, spot.Y, spot.Ground);
        SKPoint Middle(Slab slab) { var b = slab.Face.Bounds; return t.Project(slab.X + b.MidX * t.Unit, slab.Y + b.MidY * t.Unit, slab.Ground); }
        canvas.Save();
        canvas.Translate(s.Slide, 0);
        // Shadows fall on the floor in front, so they come after all of it and before any block.
        foreach (var spot in s.Spots)
            if (spot.Cell != s.Dragged && s.Field.Tile(spot.Cell) is { } tile) Grown(canvas, s, Spot(spot), () => Cast(canvas, s, spot, ArtOf(s, tile), brush));
        foreach (var slab in s.Slabs) if (!slab.Held) Grown(canvas, s, Middle(slab), () => Widget(canvas, s, slab, brush, path));
        foreach (var spot in s.Spots)
            if (spot.Cell != s.Dragged && s.Field.Tile(spot.Cell) is { } tile) Grown(canvas, s, Spot(spot), () => Block(canvas, s, spot, tile, brush, path));
        // Names last, or the next row would cover them.
        if (s.Names)
            foreach (var spot in s.Spots) if (spot.Cell != s.Hover && s.Field.Tile(spot.Cell) is { } tile) Grown(canvas, s, Spot(spot), () => Label(canvas, s, spot, tile.Name, false, brush));

        if (s.Dragged is { } held && s.Field.Tile(held) is { } moving)
        {
            var spot = new Spot(held, s.DragAt.X, s.DragAt.Y + t.Radius * .3f, t.Ground(held, s.DragAt.X, s.DragAt.Y), 2.4f, 0);
            Cast(canvas, s, spot, ArtOf(s, moving), brush);
            Block(canvas, s, spot, moving, brush, path);
        }
        foreach (var slab in s.Slabs) if (slab.Held) Widget(canvas, s, slab, brush, path);
        if (s.Hover is { } over && s.Dragged == null && s.Field.Tile(over) is { } named)
            foreach (var spot in s.Spots) if (spot.Cell == over) Label(canvas, s, spot, named.Name, true, brush);
        canvas.Restore();
    }

    static Art ArtOf(Scene s, Tile tile) => (s.Logos.TryGetValue(tile.LogoKey, out var logo) ? logo : Letters.Get(tile)).At(tile.Size, tile.Fill);

    /// <summary>Blocks are a little smaller than their hexagon, so the floor or paint under them shows around the edge.</summary>
    static float BlockSize(Scene s) => s.Terrain.Radius * (s.Names ? 1 : .89f);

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

    /// <summary>A bare or painted hexagon: a low dark tile on black, only a faint line over a picture.</summary>
    static void Floor(SKCanvas canvas, Scene s, Spot spot, SKPaint brush, SKPath path)
    {
        var t = s.Terrain;
        var r = t.Radius;
        var up = t.Up(spot.Y);
        var paint = s.Field.Paint(spot.Cell);
        var hovered = spot.Cell == s.Hover;
        var crest = Math.Clamp(spot.Crest, -1, 1);
        var glow = Math.Clamp(spot.Lift, 0, 1.2f);
        var z = spot.Ground;
        var line = s.Look.Picture ? s.Look.Outline(spot.X + t.Width / 2, spot.Y + t.Height / 2, t.Width, t.Height) : SKColors.White;

        if (!s.Look.Picture || paint != null)
        {
            var face = paint is { } c ? new SKColor(c) : Look.Mix(new(11, 12, 15), new(74, 84, 104), .07f + up * .18f * t.Climb + glow * .28f + Math.Max(crest, 0) * .8f + spot.Cell.Noise(3) * .05f);
            if (paint != null) face = crest > 0 ? Look.Mix(face, SKColors.White, crest * .22f) : Look.Mix(face, SKColors.Black, -crest * .18f);
            // The two sides facing you. The one on the left catches a little more light.
            var foot = z - r * (.16f + (paint == null ? .2f * t.Climb : 0));
            for (var side = 2; side <= 3; side++)
            {
                SKPoint a = Hex.Corners[side], b = Hex.Corners[side + 1];
                path.Rewind();
                path.MoveTo(t.Project(spot.X + a.X * r, spot.Y + a.Y * r, z));
                path.LineTo(t.Project(spot.X + b.X * r, spot.Y + b.Y * r, z));
                path.LineTo(t.Project(spot.X + b.X * r, spot.Y + b.Y * r, foot));
                path.LineTo(t.Project(spot.X + a.X * r, spot.Y + a.Y * r, foot));
                path.Close();
                brush.Color = paint != null ? Look.Mix(SKColors.Black, face, side == 3 ? .62f : .4f) : Look.Mix(face, side == 3 ? new(70, 78, 90) : SKColors.Black, side == 3 ? .2f : .45f);
                canvas.DrawPath(path, brush);
            }
            Trace(path, t, spot, z, Hex.Outline, r);
            brush.Color = face;
            canvas.DrawPath(path, brush);
        }
        else Trace(path, t, spot, z, Hex.Outline, r);

        if (s.Look.Picture && paint == null && (hovered || s.Editing || crest > .05f))
        {
            brush.Color = line.WithAlpha((byte)((hovered ? 60 : s.Editing ? 34 : 0) + Math.Max(crest, 0) * 150));
            canvas.DrawPath(path, brush);
        }

        // Only some hexagons show their edge, always the same ones, like a worn pattern.
        var shown = s.Editing || spot.Cell.Ring <= 1 || spot.Cell.Noise(1) > .15f;
        var strength = s.Look.Picture ? shown ? .62f : 0 : shown ? .075f : .03f;
        if (s.Editing) strength = s.Look.Picture ? .95f : .3f;
        strength = Math.Clamp(strength + glow * (hovered ? .4f : .1f) + Math.Max(crest, 0) * 1.1f, 0, 1);
        if (strength <= 0) return;
        brush.Style = SKPaintStyle.Stroke;
        brush.StrokeWidth = (s.Look.Picture ? 1.6f : 1.2f) + Math.Max(crest, 0) * 1.2f;
        brush.Color = line.WithAlpha((byte)(strength * 255));
        canvas.DrawPath(path, brush);
        brush.Style = SKPaintStyle.Fill;
    }

    static float Top(in Terrain t, in Spot spot) => spot.Ground + t.Block * (1 + .9f * spot.Lift);

    /// <summary>What a block throws on the floor: a tight dark line where it touches, a soft shadow down and to the right, and a hint of its color.</summary>
    static void Cast(SKCanvas canvas, Scene s, Spot spot, Art art, SKPaint brush)
    {
        var t = s.Terrain;
        var r = BlockSize(s);
        var tall = Top(t, spot) - spot.Ground;
        brush.FilterQuality = SKFilterQuality.Low;
        void Pool(float right, float down, float wide, SKColor color)
        {
            var at = t.Project(spot.X + right, spot.Y + down, spot.Ground);
            var reach = r * 64 / 38 * wide;
            brush.ColorFilter = SKColorFilter.CreateBlendMode(color, SKBlendMode.SrcIn);
            canvas.DrawImage(Shadow, SKRect.Create(at.X - reach, at.Y - reach, reach * 2, reach * 2), brush);
        }
        var side = art.Edge[Hex.Outline.Length / 2]; // The color at the bottom, where the light would come through.
        if (s.Shine) Pool(0, r * .3f + tall * .5f, 1.12f + tall / r * .2f, Look.Mix(side, art.Side, .5f).WithAlpha((byte)((s.Look.Picture ? 60 : 78) + 40 * Math.Clamp(spot.Lift, 0, 1))));
        Pool(tall * .55f + r * .05f, tall * .8f + r * .1f, 1 + tall / r * .16f, SKColors.Black.WithAlpha(s.Look.Picture ? (byte)150 : (byte)190));
        Pool(0, r * .05f, .97f, SKColors.Black.WithAlpha(120));
        brush.ColorFilter = null;
    }

    static void Block(SKCanvas canvas, Scene s, Spot spot, Tile tile, SKPaint brush, SKPath path)
    {
        var t = s.Terrain;
        var r = BlockSize(s);
        var art = ArtOf(s, tile);
        var top = Top(t, spot);
        var shape = Hex.Outline;
        var count = shape.Length;
        SKPoint[] rim = new SKPoint[count], foot = new SKPoint[count];
        for (var i = 0; i < count; i++)
        {
            rim[i] = t.Project(spot.X + shape[i].X * r, spot.Y + shape[i].Y * r, top);
            foot[i] = t.Project(spot.X + shape[i].X * r, spot.Y + shape[i].Y * r, spot.Ground);
        }
        Sides(canvas, art.Edge, art.Side, i => shape[i], rim, foot, true, brush, path);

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

        if (!s.Shine) return;
        // Light catching the upper edge.
        brush.Style = SKPaintStyle.Stroke;
        brush.StrokeWidth = 1.2f;
        using (var shine = SKShader.CreateLinearGradient(new(0, o.Y - r), new(0, o.Y + r), [SKColors.White.WithAlpha(150), SKColors.White.WithAlpha(35), SKColors.White.WithAlpha(90)], [0, .55f, 1], SKShaderTileMode.Clamp))
        {
            brush.Shader = shine;
            canvas.DrawPath(path, brush);
            brush.Shader = null;
        }
        brush.Style = SKPaintStyle.Fill;
    }

    /// <summary>A widget: joined hexagons as one block, with its picture on top.</summary>
    static void Widget(SKCanvas canvas, Scene s, Slab slab, SKPaint brush, SKPath path)
    {
        var t = s.Terrain;
        var u = t.Unit;
        var outline = slab.Face.Outline;
        var top = slab.Ground + t.Block * (1 + .9f * slab.Lift);
        var tall = top - slab.Ground;
        SKPoint At(SKPoint p, float z, float right = 0, float down = 0) => t.Project(slab.X + p.X * u + right, slab.Y + p.Y * u + down, z);
        SKPoint[] rim = [.. outline.Select(p => At(p, top))], foot = [.. outline.Select(p => At(p, slab.Ground))];
        foreach (var (right, down, soft, color) in new[]
        {
            (0f, u * .22f + tall * .5f, u * .24f, slab.Face.Side.WithAlpha(s.Look.Picture ? (byte)60 : (byte)80)),
            (tall * .55f + u * .05f, tall * .8f + u * .08f, u * .1f, SKColors.Black.WithAlpha(s.Look.Picture ? (byte)150 : (byte)190)),
        })
        {
            if (!s.Shine && color.Red + color.Green + color.Blue > 0) continue;
            path.Rewind();
            path.AddPoly([.. outline.Select(p => At(p, slab.Ground, right, down))]);
            using var blur = SKMaskFilter.CreateBlur(SKBlurStyle.Normal, Math.Max(soft, .5f));
            (brush.MaskFilter, brush.Color) = (blur, color);
            canvas.DrawPath(path, brush);
            brush.MaskFilter = null;
        }
        var count = outline.Length;
        SKPoint Facing(int i)
        {
            var along = outline[(i + 1) % count] - outline[(i + count - 1) % count];
            return along.Length < .0001f ? default : new(along.Y / along.Length, -along.X / along.Length);
        }
        Sides(canvas, slab.Face.Edge, slab.Face.Side, Facing, rim, foot, false, brush, path);

        path.Rewind();
        path.AddPoly(rim);
        brush.Color = slab.Face.Side;
        canvas.DrawPath(path, brush);
        // The picture, mapped onto the tilted top around its own middle, where the tilt shows least.
        var box = slab.Face.Bounds;
        var middle = new SKPoint(box.MidX, box.MidY);
        var o = At(middle, top);
        SKPoint x = At(middle + new SKPoint(1, 0), top) - o, y = At(middle + new SKPoint(0, 1), top) - o;
        canvas.Save();
        canvas.ClipPath(path, SKClipOperation.Intersect, true);
        var map = new SKMatrix(x.X, y.X, o.X, x.Y, y.Y, o.Y, 0, 0, 1);
        canvas.Concat(ref map);
        (brush.FilterQuality, brush.Color) = (SKFilterQuality.Medium, SKColors.White);
        canvas.DrawImage(slab.Face.Image, SKRect.Create(-box.Width / 2, -box.Height / 2, box.Width, box.Height), brush);
        canvas.Restore();

        if (!s.Shine) return;
        (brush.Style, brush.StrokeWidth) = (SKPaintStyle.Stroke, 1.2f);
        using (var shine = SKShader.CreateLinearGradient(new(0, o.Y - box.Height / 2 * u), new(0, o.Y + box.Height / 2 * u), [SKColors.White.WithAlpha(150), SKColors.White.WithAlpha(35), SKColors.White.WithAlpha(90)], [0, .55f, 1], SKShaderTileMode.Clamp))
        {
            brush.Shader = shine;
            canvas.DrawPath(path, brush);
            brush.Shader = null;
        }
        brush.Style = SKPaintStyle.Fill;
    }

    /// <summary>
    /// The sides of a block, as one smooth band. The icon's colors run down over the edge, turn brighter where the
    /// side faces the light on the left, and fall into shadow toward the floor.
    /// </summary>
    static void Sides(SKCanvas canvas, SKColor[] edgeColors, SKColor side, Func<int, SKPoint> facing, SKPoint[] rim, SKPoint[] foot, bool plain, SKPaint brush, SKPath path)
    {
        var count = rim.Length;
        var points = new List<SKPoint>(count * 9);
        var colors = new List<SKColor>(count * 9);
        // Very dark icons get lighter sides, or their height would vanish against the black.
        SKColor At(int i, float low)
        {
            var c = edgeColors[i];
            if (c.Red + c.Green + c.Blue < 150) c = Look.Mix(c, new(0x9A, 0xA3, 0xAD), .28f);
            var n = facing(i);
            var light = Math.Clamp(.66f - n.X * .3f - n.Y * .08f, .25f, 1);
            return Look.Mix(SKColors.Black, c, light * (1.08f - low * .62f));
        }
        for (var i = 0; i < count; i++)
        {
            var next = (i + 1) % count;
            var edge = rim[next] - rim[i];
            var drop = foot[i] - rim[i];
            if (edge.X * drop.Y - edge.Y * drop.X >= 0) continue; // Faces away.
            // Two steps down, so the shadow gathers near the floor rather than evenly.
            SKPoint Down(int k, float by) => new(rim[k].X + (foot[k].X - rim[k].X) * by, rim[k].Y + (foot[k].Y - rim[k].Y) * by);
            foreach (var (from, to, a, b) in new[] { (0f, .55f, 0f, .35f), (.55f, 1f, .35f, 1f) })
            {
                points.AddRange([Down(i, from), Down(next, from), Down(next, to), Down(i, from), Down(next, to), Down(i, to)]);
                colors.AddRange([At(i, a), At(next, a), At(next, b), At(i, a), At(next, b), At(i, b)]);
            }
        }
        if (points.Count == 0) return;
        // Colored triangles have rough edges, so they are drawn through a smooth outline of the whole block.
        path.Rewind();
        path.AddPoly(plain ? Around([.. rim, .. foot]) : foot);
        canvas.Save();
        // Joined hexagons have notches, so for those the edge is smoothed with a line along the foot instead.
        if (plain) canvas.ClipPath(path, SKClipOperation.Intersect, true); else (brush.Style, brush.StrokeWidth) = (SKPaintStyle.StrokeAndFill, 1.4f);
        brush.Color = Look.Mix(SKColors.Black, side, .35f);
        canvas.DrawPath(path, brush);
        brush.Style = SKPaintStyle.Fill;
        brush.Color = SKColors.White;
        using var band = SKVertices.CreateCopy(SKVertexMode.Triangles, [.. points], [.. colors]);
        canvas.DrawVertices(band, SKBlendMode.Modulate, brush);
        canvas.Restore();
    }

    /// <summary>The tightest outline around some points.</summary>
    public static SKPoint[] Around(SKPoint[] points)
    {
        Array.Sort(points, (a, b) => a.X != b.X ? a.X.CompareTo(b.X) : a.Y.CompareTo(b.Y));
        var made = new List<SKPoint>();
        void Half(IEnumerable<SKPoint> run)
        {
            var start = made.Count;
            foreach (var p in run)
            {
                while (made.Count >= start + 2 && (made[^1].X - made[^2].X) * (p.Y - made[^2].Y) - (made[^1].Y - made[^2].Y) * (p.X - made[^2].X) <= 0) made.RemoveAt(made.Count - 1);
                made.Add(p);
            }
            made.RemoveAt(made.Count - 1);
        }
        Half(points);
        Half(points.Reverse());
        return [.. made];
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
        var at = whole ? t.Project(spot.X, spot.Y + r * .98f, Top(t, spot)) + new SKPoint(0, 17) : t.Project(spot.X, spot.Y + r * .74f, Top(t, spot));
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
