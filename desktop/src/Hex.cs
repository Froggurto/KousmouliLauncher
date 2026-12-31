using SkiaSharp;

namespace WorkspaceHub;

/// <summary>One hexagon's place in the grid: R counts rows down from the middle, Q slants along them.</summary>
public readonly record struct Cell(int Q, int R)
{
    /// <summary>Its center, in units of the hexagon's radius.</summary>
    public SKPoint Center => new(Hex.Root3 * (Q + R / 2f), 1.5f * R);

    public int Ring => Math.Max(Math.Max(Math.Abs(Q), Math.Abs(R)), Math.Abs(Q + R));

    /// <summary>A number from -1 to 1 that always belongs to this hexagon, for small natural differences.</summary>
    public float Noise(int salt = 0)
    {
        unchecked
        {
            var h = (uint)(Q * 73_856_093) ^ (uint)(R * 19_349_663) ^ (uint)(salt * 83_492_791);
            h = (h ^ (h >> 15)) * 2_246_822_519;
            h = (h ^ (h >> 13)) * 3_266_489_917;
            return ((h ^ (h >> 16)) % 2001) / 1000f - 1;
        }
    }

    public static Cell Nearest(SKPoint p)
    {
        var r = p.Y / 1.5f;
        var q = p.X / Hex.Root3 - r / 2;
        int rq = (int)MathF.Round(q), rr = (int)MathF.Round(r), rs = (int)MathF.Round(-q - r);
        float dq = Math.Abs(rq - q), dr = Math.Abs(rr - r), ds = Math.Abs(rs + q + r);
        if (dq > dr && dq > ds) rq = -rr - rs; else if (dr > ds) rr = -rq - rs;
        return new(rq, rr);
    }
}

public static class Hex
{
    public const float Root3 = 1.7320508f;
    /// <summary>Space between hexagons, as a share of their size. The same as on Android.</summary>
    public const float Gap = 1.09f;

    /// <summary>Six corners at radius 1, clockwise from the top.</summary>
    public static readonly SKPoint[] Corners =
        [.. Enumerable.Range(0, 6).Select(i => new SKPoint(MathF.Sin(i * MathF.PI / 3), -MathF.Cos(i * MathF.PI / 3)))];

    /// <summary>The same shape with rounded corners.</summary>
    public static readonly SKPoint[] Outline = Round(Corners, .17f, 4);

    static SKPoint[] Round(SKPoint[] points, float corner, int steps)
    {
        var made = new List<SKPoint>();
        for (var i = 0; i < points.Length; i++)
        {
            var p = points[i];
            SKPoint Toward(SKPoint o) => new(p.X + (o.X - p.X) * corner, p.Y + (o.Y - p.Y) * corner);
            var a = Toward(points[(i + points.Length - 1) % points.Length]);
            var b = Toward(points[(i + 1) % points.Length]);
            for (var step = 0; step <= steps; step++)
            {
                float t = step / (float)steps, u = 1 - t;
                made.Add(new(a.X * u * u + p.X * 2 * t * u + b.X * t * t, a.Y * u * u + p.Y * 2 * t * u + b.Y * t * t));
            }
        }
        return [.. made];
    }

    public static bool Contains(SKPoint d, float r)
    {
        var x = Math.Abs(d.X);
        return x <= r * Root3 / 2 && Math.Abs(d.Y) <= r - x / Root3;
    }

    public static SKPath Path(float x, float y, float r)
    {
        var path = new SKPath();
        path.AddPoly([.. Outline.Select(p => new SKPoint(x + p.X * r, y + p.Y * r))]);
        return path;
    }
}

/// <summary>
/// The tilted landscape of hexagons. Positions are relative to the middle of the screen with z pointing out
/// of it. Ground rises toward the top of the screen, a little unevenly, so each row stands above the one below.
/// </summary>
public readonly struct Terrain
{
    const float MaxLean = 17 * MathF.PI / 180;
    /// <summary>How far a point shifts up the screen for each unit of height.</summary>
    const float Rise = .8f;

    public readonly float Width, Height, Unit, Radius;
    /// <summary>How much higher the top of the screen is than the bottom, in hexagon radii.</summary>
    public readonly float Climb;
    readonly float _eye, _sinX, _cosX, _sinY, _cosY, _shiftX, _shiftY;

    /// <param name="unit">Radius of a grid hexagon in pixels. Drawn hexagons are a little smaller.</param>
    /// <param name="lean">Which way it tips, from -1 to 1 on each axis.</param>
    public Terrain(float width, float height, float unit, SKPoint lean, float climb = 2.3f)
    {
        Climb = climb;
        (Width, Height, Unit) = (width, height, unit);
        Radius = unit / Hex.Gap;
        _eye = Math.Max(width, height) * 2.2f;
        (_sinX, _cosX) = MathF.SinCos(lean.X * MaxLean);
        (_sinY, _cosY) = MathF.SinCos(lean.Y * MaxLean);
        (_shiftX, _shiftY) = (lean.X * unit * .3f, lean.Y * unit * .3f);
    }

    /// <summary>0 at the bottom of the screen, 1 at the top.</summary>
    public float Up(float y) => Math.Clamp(.5f - y / Height, 0, 1);

    /// <summary>Height of the ground under a hexagon whose middle is at x, y.</summary>
    public float Ground(Cell cell, float x, float y)
    {
        var up = Up(y);
        var wave = MathF.Sin(x / Unit * .42f + up * 2.2f) * .12f;
        return Radius * (.2f + Climb * up + wave + cell.Noise() * .11f);
    }

    /// <summary>How tall a filled hexagon stands on its ground. Slightly taller higher up.</summary>
    public float Block(float y) => Radius * (.3f + .15f * Climb * Up(y));

    public SKPoint Project(float x, float y, float z)
    {
        var y0 = y - (z - Radius * (.2f + Climb / 2)) * Rise;
        var x1 = x * _cosX + z * _sinX;
        var z1 = -x * _sinX + z * _cosX;
        var y1 = y0 * _cosY + z1 * _sinY;
        var z2 = -y0 * _sinY + z1 * _cosY;
        var scale = _eye / (_eye - z2);
        return new((x1 + _shiftX) * scale, (y1 + _shiftY) * scale);
    }
}

/// <summary>A value that swings toward its target like something on a spring.</summary>
public sealed class Spring(float damping, float stiffness)
{
    public float Value, Target;
    float _speed;

    public bool Resting => _speed == 0 && Value == Target;

    public void Step(float seconds)
    {
        if (Resting) return;
        var push = 2 * damping * MathF.Sqrt(stiffness);
        for (var left = seconds; left > 0; left -= 1 / 240f)
        {
            var dt = Math.Min(left, 1 / 240f);
            _speed += (stiffness * (Target - Value) - push * _speed) * dt;
            Value += _speed * dt;
        }
        if (Math.Abs(_speed) < .002f && Math.Abs(Target - Value) < .0005f) Snap(Target);
    }

    public void Snap(float to) => (Value, Target, _speed) = (to, to, 0);
}
