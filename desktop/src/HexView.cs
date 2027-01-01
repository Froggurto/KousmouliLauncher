using System.Collections.Immutable;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Media;
using Avalonia.Platform;
using Avalonia.Rendering.SceneGraph;
using Avalonia.Skia;
using Avalonia.Threading;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>
/// The hexagon landscape on screen. It leans and swells toward the mouse, and draws only while something moves,
/// so it costs nothing at rest.
/// </summary>
public sealed class HexView : Control
{
    public Field Field { get => field; set { field = value; InvalidateVisual(); } } = new();
    public ImmutableDictionary<string, Logo> Logos { get => field; set { field = value; InvalidateVisual(); } } = ImmutableDictionary<string, Logo>.Empty;
    public Look Look { get => field; set { field = value; InvalidateVisual(); } } = Look.Black;
    public SKImage? Backdrop { get => field; set { field = value; InvalidateVisual(); } }
    public float Dim { get => field; set { field = value; InvalidateVisual(); } }

    /// <summary>What widgets show that changes by itself.</summary>
    public Live Live { get => field; set { field = value; InvalidateVisual(); } } = new(DateTime.Now);
    /// <summary>The hexagons chosen so far for a widget. While this is set, dragging adds and takes away hexagons.</summary>
    public ImmutableHashSet<Cell>? Shape { get => field; set { field = value; InvalidateVisual(); } }
    /// <summary>How strong the waves from the mouse are, where 1 is normal.</summary>
    public double Ripples { get; set; } = 1;

    /// <summary>The light line around raised hexagons and the glow of their color on the floor.</summary>
    public bool Shine { get => field; set { field = value; InvalidateVisual(); } } = true;

    /// <summary>The home screen: fixed in place.</summary>
    public bool Home { get => field; set { field = value; InvalidateVisual(); } }
    /// <summary>Shows every name and only the hexagons that hold something. For choosing an app.</summary>
    public bool Gallery { get; set; }
    /// <summary>The size of a grid hexagon before zooming.</summary>
    public double HexSize { get => field; set { field = value; InvalidateVisual(); } } = 62;
    /// <summary>How much higher the ground stands at the top of the screen. 0 is flat.</summary>
    public double Rise { get => field; set { field = value; InvalidateVisual(); } }
    /// <summary>Space kept free at the edges, for the bar and the taskbar.</summary>
    public Thickness Inset { get => field; set { field = value; InvalidateVisual(); } }
    /// <summary>Waiting for a hexagon to be picked, so the grid brightens.</summary>
    public bool Choosing { get => field; set { field = value; InvalidateVisual(); } }
    /// <summary>Whether dragging paints instead of moving things. Color null rubs paint out.</summary>
    public bool Painting { get => field; set { field = value; InvalidateVisual(); } }
    public uint? BrushColor { get; set; } = Look.Paints[0].Color;

    /// <summary>A still picture that can still be clicked.</summary>
    public bool Paused
    {
        get => field;
        set
        {
            if (field == value) return;
            field = value;
            if (value) Still();
            InvalidateVisual();
        }
    }

    public Point Pan { get; private set; }
    public double Zoom { get; private set; } = 1;
    public Cell? Hover { get; private set; }

    public event Action<Tile>? Opened;
    /// <summary>A widget was clicked: where it is kept, and how far along it from left to right, 0 to 1.</summary>
    public event Action<Cell, double>? WidgetUsed;
    public event Action<Cell>? Picked;
    public event Action<Cell>? AddAsked;
    public event Action<Cell>? OptionsAsked;
    public event Action? EmptyClicked;
    public event Action<Field>? Changed;

    readonly Spring _leanX = new(.38f, 150), _leanY = new(.38f, 150), _swell = new(.6f, 160), _nearX = new(.8f, 260), _nearY = new(.8f, 260);
    readonly Dictionary<Cell, Spring> _lifts = [];
    readonly DispatcherTimer _hold = new() { Interval = TimeSpan.FromMilliseconds(480) };
    List<Spot> _spots = [];
    bool _running;
    TimeSpan? _last;

    enum Press { None, Waiting, Panning, Carrying, Brushing, Shaping, Done }
    Press _press;
    Point _down, _at;
    Cell? _downCell;
    Field? _before;
    bool _adding;

    public HexView()
    {
        Focusable = true;
        ClipToBounds = true;
        _hold.Tick += (_, _) =>
        {
            _hold.Stop();
            if (_press != Press.Waiting || _downCell is not { } cell || Choosing || Painting) return;
            _press = Press.Done;
            Ask(cell);
        };
    }

    // --- Waves ---

    sealed class Wave { public float X, Y, Strength, Reach, Age; public float Life => (Reach * Hex.Root3 + 1.5f) / WaveSpeed; }

    /// <summary>In hexagon radii a second.</summary>
    const float WaveSpeed = 6.5f;
    /// <summary>How many hexagons out a wave gets before it is gone.</summary>
    const float ClickReach = 3, MouseReach = 2;
    readonly List<Wave> _waves = [];
    Point _lastWave;

    public int Waves => _waves.Count;

    /// <summary>Sends a ripple out from a point, in pixels from the middle of the screen.</summary>
    void Ripple(float x, float y, float strength, float reach)
    {
        if (Paused) return;
        if (_waves.Count >= 14) _waves.Remove(_waves.MinBy(w => w.Strength * (1 - w.Age / w.Life))!);
        _waves.Add(new() { X = x, Y = y, Strength = strength, Reach = reach });
        Run();
    }

    /// <summary>How far the waves push a spot up or down right now, about -1 to 1.</summary>
    float Crest(float x, float y, float unit)
    {
        float high = 0, low = 0;
        foreach (var wave in _waves)
        {
            float dx = (x - wave.X) / unit, dy = (y - wave.Y) / unit;
            var far = MathF.Sqrt(dx * dx + dy * dy);
            // It stays near where it began: full at first, then less with every hexagon, and nothing past its reach.
            var room = Math.Clamp((wave.Reach + .5f - far / Hex.Root3) / 1.5f, 0, 1);
            if (room <= 0) continue;
            var behind = far - wave.Age * WaveSpeed;
            // One swell with a dip on each side of it.
            var push = wave.Strength * room * MathF.Pow(1 - wave.Age / wave.Life, .5f) * MathF.Cos(behind * 1.15f) * MathF.Exp(-behind * behind * .3f);
            (high, low) = (Math.Max(high, push), Math.Min(low, push));
        }
        // Waves run through each other. Added up, the dips of one would wipe out the crest of the next.
        return high > .15f ? high + low * .25f : high + low;
    }

    /// <summary>Whether anything is still moving.</summary>
    public bool Moving => _waves.Count > 0 || _turn < 1 || !(_leanX.Resting && _leanY.Resting && _swell.Resting && _nearX.Resting && _nearY.Resting && _lifts.Values.All(l => l.Resting));

    public void RaiseWave(Cell at, bool click) => Ripple(at.Center.X * Unit + Origin.X, at.Center.Y * Unit + Origin.Y, click ? 1.15f : .8f * (float)Ripples, click ? ClickReach : MouseReach);

    /// <summary>How far the waves push a hexagon up or down right now, about -1 to 1.</summary>
    public float CrestOn(Cell cell) => Crest(cell.Center.X * Unit + Origin.X, cell.Center.Y * Unit + Origin.Y, Unit);

    // --- One screen making way for another ---

    const float TurnSeconds = .6f;
    float _turn = 1;
    int _way;
    Scene? _gone;

    /// <summary>Call this just before showing something else. What is here now shrinks away while the next things grow
    /// in, from the middle outward. Way is 1 when the next screen is to the right of this one, -1 to the left.</summary>
    public void Turn(int way)
    {
        if (Paused || Bounds.Width <= 0) return;
        _gone = Capture() with { Gone = null, Entry = 1, Slide = 0, Leaving = true, Hover = null };
        (_way, _turn) = (way, 0);
        Run();
    }

    /// <summary>Lets what is here grow in, with nothing before it.</summary>
    public void Enter()
    {
        if (Paused) return;
        (_gone, _way, _turn) = (null, 0, 0);
        Run();
    }

    Scene Turning(Scene now)
    {
        if (_turn >= 1) return now;
        static float Part(float at, float from, float to) => Math.Clamp((at - from) / (to - from), 0, 1);
        if (_gone == null) return now with { Entry = _turn };
        float eased = 1 - MathF.Pow(1 - _turn, 3), slide = _way * Unit * 1.6f;
        return now with { Entry = Part(_turn, .25f, 1), Slide = slide * (1 - eased), Mix = Part(_turn, .1f, .7f), Gone = _gone with { Entry = 1 - Part(_turn, 0, .5f), Slide = -slide * eased } };
    }

    float Unit => (float)((Home ? Fitted() : HexSize) * Zoom);
    (Field, double, double, Thickness, Size) _fitFor;
    double _fit;

    /// <summary>The home screen can't be moved, so its hexagons shrink if the screen is too small to show every tile.</summary>
    double Fitted()
    {
        var now = (Field, HexSize, Rise, Inset, Bounds.Size);
        if (_fitFor == now) return _fit;
        _fitFor = now;
        for (_fit = HexSize; _fit > 24; _fit *= .97)
        {
            var t = new Terrain((float)Bounds.Width, (float)Bounds.Height, (float)_fit, default, (float)Rise);
            if (Field.TakenCells.All(c => Clear(t, c))) break;
        }
        return _fit;
    }

    /// <summary>Whether a tile here would be clear of the bar, the taskbar and the edges.</summary>
    bool Clear(in Terrain t, Cell cell)
    {
        float x = cell.Center.X * t.Unit + Origin.X, y = cell.Center.Y * t.Unit + Origin.Y, r = t.Radius;
        var p = t.Project(x, y, t.Ground(cell, x, y) + t.Block);
        return p.X - r * .8f >= Inset.Left - t.Width / 2 && p.X + r * .8f <= t.Width / 2 - Inset.Right
            && p.Y - r * .97f >= Inset.Top - t.Height / 2 && p.Y + r * 1.1f <= t.Height / 2 - Inset.Bottom;
    }

    /// <summary>Whether a widget could cover this hexagon: free, and on the home screen also fully in sight.</summary>
    public bool CanHold(Cell cell) => !Field.Taken(cell) && (!Home || Clear(new((float)Bounds.Width, (float)Bounds.Height, Unit, default, (float)Rise), cell));

    public void Show(Point pan = default, double zoom = 1)
    {
        (Pan, Zoom, Hover) = (pan, zoom, null);
        InvalidateVisual();
    }

    void Still()
    {
        foreach (var spring in new[] { _leanX, _leanY, _swell }) spring.Snap(0);
        _nearX.Snap(_nearX.Target);
        _nearY.Snap(_nearY.Target);
        _lifts.Clear();
        _waves.Clear();
        (_turn, _gone) = (1, null);
    }

    // --- Where things are ---

    SKPoint Origin => new((float)((Inset.Left - Inset.Right) / 2 + Pan.X), (float)((Inset.Top - Inset.Bottom) / 2 + Pan.Y));

    Terrain Terrain() => new((float)Bounds.Width, (float)Bounds.Height, Unit, new(_leanX.Value, _leanY.Value), (float)Rise);

    List<Spot> Layout(in Terrain t)
    {
        var made = new List<Spot>();
        var origin = Origin;
        float u = Unit, w = t.Width / 2 + u * 2, h = t.Height / 2 + u * 2.4f;
        int top = (int)MathF.Floor((-h - origin.Y) / (1.5f * u)), bottom = (int)MathF.Ceiling((h - origin.Y) / (1.5f * u));
        for (var r = top; r <= bottom; r++)
        {
            int left = (int)MathF.Floor((-w - origin.X) / (Hex.Root3 * u) - r / 2f), right = (int)MathF.Ceiling((w - origin.X) / (Hex.Root3 * u) - r / 2f);
            for (var q = left; q <= right; q++)
            {
                var cell = new Cell(q, r);
                if (Gallery && Field.Tile(cell) == null) continue;
                float x = cell.Center.X * u + origin.X, y = cell.Center.Y * u + origin.Y;
                var lift = _lifts.TryGetValue(cell, out var spring) ? spring.Value : 0;
                if (_swell.Value > .001f)
                {
                    float dx = (x - _nearX.Value) / u, dy = (y - _nearY.Value) / u;
                    lift += _swell.Value * .35f * MathF.Exp(-(dx * dx + dy * dy) / 5);
                }
                var crest = _waves.Count == 0 ? 0 : Crest(x, y, u);
                made.Add(new(cell, x, y, t.Ground(cell, x, y) + t.Radius * .3f * crest, lift, crest));
            }
        }
        return made;
    }

    readonly Dictionary<Cell, (Widget, object, int, Face)> _faces = [];

    /// <summary>A widget's picture, drawn again only when it shows something new or is seen much closer.</summary>
    Face FaceOf(Cell at, Widget widget, float unit)
    {
        var scale = (float)(TopLevel.GetTopLevel(this)?.RenderScaling ?? 1);
        // In steps, so zooming doesn't draw it again for every frame.
        var step = (int)Math.Ceiling(Math.Log(unit * scale, 1.25));
        var stamp = Live.Stamp(widget);
        if (_faces.TryGetValue(at, out var made) && ReferenceEquals(made.Item1, widget) && made.Item2.Equals(stamp) && made.Item3 == step) return made.Item4;
        var pixels = (float)Math.Pow(1.25, step);
        var face = WidgetArt.Paint(widget, Live, pixels, pixels * (float)Zoom / unit);
        _faces[at] = (widget, stamp, step, face);
        return face;
    }

    List<Slab> Slabs(in Terrain t)
    {
        foreach (var gone in _faces.Keys.Where(k => !Field.Widgets.ContainsKey(k)).ToList()) _faces.Remove(gone);
        var made = new List<Slab>();
        float u = Unit;
        foreach (var (at, widget) in Field.Widgets)
        {
            float x = at.Center.X * u + Origin.X, y = at.Center.Y * u + Origin.Y, ground = 0, crest = 0, lift = 0;
            bool seen = false, held = _press == Press.Carrying && _downCell is { } down && Field.WidgetAt(down) == at;
            foreach (var part in widget.Shape)
            {
                var cell = at.Plus(part);
                float cx = cell.Center.X * u + Origin.X, cy = cell.Center.Y * u + Origin.Y;
                seen |= Math.Abs(cx) < t.Width / 2 + u * 2 && Math.Abs(cy) < t.Height / 2 + u * 2;
                ground += t.Ground(cell, cx, cy);
                if (_waves.Count > 0) crest += Crest(cx, cy, u);
                if (_lifts.TryGetValue(cell, out var spring)) lift = Math.Max(lift, spring.Value);
            }
            if (!seen && !held) continue;
            (ground, crest) = (ground / widget.Shape.Length, crest / widget.Shape.Length);
            if (held) made.Add(new(FaceOf(at, widget, u), x + (float)(_at.X - _down.X), y + (float)(_at.Y - _down.Y), ground, 1.8f, true));
            else made.Add(new(FaceOf(at, widget, u), x, y, ground + t.Radius * .3f * crest, lift * .4f, false));
        }
        return made;
    }

    Scene Capture()
    {
        var terrain = Terrain();
        _spots = Layout(terrain);
        var tile = _downCell is { } d && Field.Tile(d) != null;
        return Turning(new(terrain, _spots, Field, Logos, Look, Backdrop, Dim, Hover, Choosing || Painting || Shape != null,
            _press == Press.Carrying && tile ? _downCell : null, new((float)(_at.X - Bounds.Width / 2), (float)(_at.Y - Bounds.Height / 2)), Gallery, Slabs(terrain), Shape) { Shine = Shine });
    }

    /// <summary>The hexagon drawn under a point. Where a raised one covers another, the nearer one wins.</summary>
    public Cell? CellAt(Point point)
    {
        if (Bounds.Width <= 0) return null;
        var t = Terrain();
        if (_spots.Count == 0) _spots = Layout(t);
        var p = new SKPoint((float)(point.X - Bounds.Width / 2), (float)(point.Y - Bounds.Height / 2));
        Cell? found = null;
        var close = float.MaxValue;
        foreach (var spot in _spots)
        {
            var top = spot.Ground + (Field.Taken(spot.Cell) ? t.Block : 0);
            var d = p - t.Project(spot.X, spot.Y, top);
            if (!Hex.Contains(d, t.Unit * 1.06f) || d.LengthSquared >= close) continue;
            (found, close) = (spot.Cell, d.LengthSquared);
        }
        if (!Home || found is not { } cell || Field.Taken(cell)) return found;
        return !Clear(new((float)Bounds.Width, (float)Bounds.Height, Unit, default, (float)Rise), cell) ? null : found;
    }

    /// <summary>The middle of a hexagon's top on screen.</summary>
    public Point PointOf(Cell cell)
    {
        var t = Terrain();
        float x = cell.Center.X * Unit + Origin.X, y = cell.Center.Y * Unit + Origin.Y;
        var p = t.Project(x, y, t.Ground(cell, x, y) + (Field.Taken(cell) ? t.Block : 0));
        return new(p.X + Bounds.Width / 2, p.Y + Bounds.Height / 2);
    }

    // --- Movement ---

    void Aim(Point point)
    {
        float x = (float)(point.X - Bounds.Width / 2), y = (float)(point.Y - Bounds.Height / 2);
        var over = CellAt(point);
        if (Paused)
        {
            if (over != Hover) { Hover = over; InvalidateVisual(); }
            return;
        }
        _leanX.Target = Math.Clamp(x / (float)Bounds.Width * 2, -1, 1) * .3f;
        _leanY.Target = Math.Clamp(y / (float)Bounds.Height * 2, -1, 1) * .3f;
        if (_swell.Value < .01f) { _nearX.Snap(x); _nearY.Snap(y); }
        (_nearX.Target, _nearY.Target, _swell.Target) = (x, y, 1);
        SetHover(over);
        // The mouse leaves ripples behind as it goes.
        if (Ripples > 0 && Point.Distance(point, _lastWave) > 70)
        {
            _lastWave = point;
            Ripple(x, y, .8f * (float)Ripples, MouseReach);
        }
        Run();
    }

    void SetHover(Cell? over)
    {
        if (over == Hover) return;
        if (Hover is { } old && _lifts.TryGetValue(old, out var down)) down.Target = 0;
        Hover = over;
        if (Paused || over is not { } cell) { InvalidateVisual(); return; }
        if (!_lifts.TryGetValue(cell, out var up)) _lifts[cell] = up = new(.4f, 320);
        up.Target = 1;
        Run();
    }

    void Rest()
    {
        SetHover(null);
        _leanX.Target = _leanY.Target = _swell.Target = 0;
        if (Paused) Still(); else Run();
    }

    void Run()
    {
        InvalidateVisual();
        if (_running || TopLevel.GetTopLevel(this) is not { } top) return;
        _running = true;
        _last = null;
        top.RequestAnimationFrame(Frame);
    }

    void Frame(TimeSpan now)
    {
        _running = false;
        Step((float)Math.Min((now - (_last ?? now)).TotalSeconds, .05));
        _last = now;
        if (!Moving || !IsEffectivelyVisible || TopLevel.GetTopLevel(this) is not { } top) return;
        _running = true;
        top.RequestAnimationFrame(Frame);
    }

    /// <summary>Moves everything on by a moment.</summary>
    public void Step(float seconds)
    {
        foreach (var spring in new[] { _leanX, _leanY, _swell, _nearX, _nearY }) spring.Step(seconds);
        foreach (var (cell, spring) in _lifts.ToList())
        {
            spring.Step(seconds);
            if (spring.Resting && spring.Value == 0) _lifts.Remove(cell);
        }
        foreach (var wave in _waves) wave.Age += seconds;
        _waves.RemoveAll(w => w.Age >= w.Life);
        if (_turn < 1 && (_turn = Math.Min(1, _turn + seconds / TurnSeconds)) >= 1) _gone = null;
        InvalidateVisual();
    }

    // --- Mouse and keyboard ---

    protected override void OnPointerEntered(PointerEventArgs e) => Aim(e.GetPosition(this));

    protected override void OnPointerExited(PointerEventArgs e) { if (_press == Press.None) Rest(); }

    protected override void OnPointerPressed(PointerPressedEventArgs e)
    {
        Focus();
        _down = _at = e.GetPosition(this);
        _downCell = CellAt(_down);
        SetHover(_downCell);
        if (e.GetCurrentPoint(this).Properties.IsRightButtonPressed)
        {
            if (_downCell is { } asked && !Choosing && !Painting && Shape == null) Ask(asked);
            return;
        }
        if (Shape is { } chosen && _downCell is { } start && e.GetCurrentPoint(this).Properties.IsLeftButtonPressed)
        {
            // The first hexagon touched decides whether this stroke adds to the area or takes away.
            (_press, _adding) = (Press.Shaping, !chosen.Contains(start));
            Reshape(start);
            return;
        }
        if (Painting && _downCell is { } first && e.GetCurrentPoint(this).Properties.IsLeftButtonPressed)
        {
            _press = Press.Brushing;
            _before = Field;
            Field = Field.Brush(first, BrushColor);
            return;
        }
        _press = e.GetCurrentPoint(this).Properties.IsMiddleButtonPressed && !Home && !Gallery ? Press.Panning : Press.Waiting;
        _hold.Start();
    }

    protected override void OnPointerMoved(PointerEventArgs e)
    {
        var point = e.GetPosition(this);
        var step = point - _at;
        if (_press == Press.Waiting && Point.Distance(point, _down) > 7)
        {
            _hold.Stop();
            _press = Gallery || Choosing ? Press.Waiting : _downCell is { } cell && Field.Taken(cell) ? Press.Carrying : Home ? Press.Done : Press.Panning;
        }
        if (_press is Press.Brushing or Press.Shaping)
        {
            // Fill in between, so a fast stroke leaves no gaps.
            var steps = (int)(Point.Distance(point, _at) / (Unit * .4)) + 1;
            for (var i = 1; i <= steps; i++) if (CellAt(_at + step * i / steps) is { } cell) { if (_press == Press.Shaping) Reshape(cell); else Field = Field.Brush(cell, BrushColor); }
        }
        if (_press == Press.Panning) MoveTo(new(Pan.X + step.X, Pan.Y + step.Y));
        _at = point;
        Aim(point);
        if (_press == Press.Carrying) InvalidateVisual();
    }

    void Reshape(Cell cell)
    {
        if (Shape is not { } shape || shape.Contains(cell) == _adding || _adding && !CanHold(cell)) return;
        Shape = _adding ? shape.Add(cell) : shape.Remove(cell);
    }

    protected override void OnPointerReleased(PointerReleasedEventArgs e)
    {
        _hold.Stop();
        var (press, cell) = (_press, _downCell);
        _press = Press.None;
        var over = CellAt(e.GetPosition(this));
        switch (press)
        {
            case Press.Waiting when cell is { } c && over == c:
                Use(c);
                break;
            case Press.Carrying when cell is { } from && over is { } to:
                Change(Field, Field.Move(from, to));
                break;
            case Press.Brushing when _before is { } before:
                Change(before, Field);
                break;
        }
        InvalidateVisual();
    }

    protected override void OnPointerCaptureLost(PointerCaptureLostEventArgs e)
    {
        _hold.Stop();
        if (_press == Press.Brushing && _before != null) Field = _before;
        _press = Press.None;
        InvalidateVisual();
    }

    protected override void OnPointerWheelChanged(PointerWheelEventArgs e)
    {
        if (Home || Gallery) return;
        var point = e.GetPosition(this);
        var from = new Point(point.X - Bounds.Width / 2, point.Y - Bounds.Height / 2);
        var old = Zoom;
        Zoom = Math.Clamp(Zoom * Math.Pow(1.12, e.Delta.Y), .4, 2.5);
        MoveTo(new(from.X + (Pan.X - from.X) * Zoom / old, from.Y + (Pan.Y - from.Y) * Zoom / old));
        e.Handled = true;
    }

    /// <summary>Moves the view, but never so far that you could lose the middle completely.</summary>
    void MoveTo(Point pan)
    {
        var far = Unit * 30;
        Pan = new(Math.Clamp(pan.X, -far, far), Math.Clamp(pan.Y, -far, far));
        InvalidateVisual();
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        var at = Hover ?? (Home ? default : Field.Items.Keys.OrderBy(c => c.R).ThenBy(c => c.Q).FirstOrDefault());
        var first = Hover == null;
        Cell? to = e.Key switch
        {
            Key.Left => new(at.Q - 1, at.R), Key.Right => new(at.Q + 1, at.R),
            // Rows are offset, so going up and down alternates sides to stay in the same column.
            Key.Up => new(at.Q + (at.R & 1), at.R - 1), Key.Down => new(at.Q - 1 + (at.R & 1), at.R + 1),
            _ => null,
        };
        if (to is { } next)
        {
            if (first) next = at;
            if (_spots.Any(s => s.Cell == next) && (!Home || Clear(new((float)Bounds.Width, (float)Bounds.Height, Unit, default, (float)Rise), next))) SetHover(next);
            e.Handled = true;
        }
        else if (Hover is { } cell && e.Key is Key.Enter) { Use(cell); e.Handled = true; }
        else if (Hover is { } asked && (e.Key == Key.Apps || e.Key == Key.F10 && e.KeyModifiers == KeyModifiers.Shift)) { Ask(asked); e.Handled = true; }
        if (!e.Handled) base.OnKeyDown(e);
    }

    void Use(Cell cell)
    {
        if (Shape is { } shape) { _adding = !shape.Contains(cell); Reshape(cell); return; }
        if (Choosing) { Picked?.Invoke(cell); return; }
        if (Painting) { Change(Field, Field.Brush(cell, BrushColor)); return; }
        if (_spots.Find(s => s.Cell == cell) is { Cell: var c } at && c == cell) Ripple(at.X, at.Y, 1.15f, ClickReach);
        if (Field.WidgetAt(cell) is { } place)
        {
            var outline = Field.Widgets[place].Shape.Select(c => PointOf(place.Plus(c)).X).ToList();
            double left = outline.Min() - Unit * .8, right = outline.Max() + Unit * .8;
            WidgetUsed?.Invoke(place, Math.Clamp((_at.X - left) / (right - left), 0, 1));
        }
        else if (Field.Tile(cell) is { } tile) Opened?.Invoke(tile); else EmptyClicked?.Invoke();
    }

    void Ask(Cell cell)
    {
        if (Gallery || Field.Taken(cell) || Field.Paint(cell) != null) OptionsAsked?.Invoke(cell); else AddAsked?.Invoke(cell);
    }

    void Change(Field before, Field after)
    {
        Field = after;
        if (!ReferenceEquals(before, after)) Changed?.Invoke(after);
    }

    // --- Drawing ---

    public override void Render(DrawingContext context) => context.Custom(new Paint(new(Bounds.Size), Capture()));

    /// <summary>Draws the current moment onto any canvas. For tests and pictures.</summary>
    public void DrawTo(SKCanvas canvas) => Painter.Draw(canvas, Capture());

    sealed class Paint(Rect bounds, Scene scene) : ICustomDrawOperation
    {
        public Rect Bounds => bounds;
        public bool HitTest(Point p) => bounds.Contains(p);
        public bool Equals(ICustomDrawOperation? other) => false;
        public void Dispose() { }

        public void Render(ImmediateDrawingContext context)
        {
            using var lease = context.TryGetFeature<ISkiaSharpApiLeaseFeature>()?.Lease();
            if (lease == null) return;
            lease.SkCanvas.Save();
            lease.SkCanvas.ClipRect(SKRect.Create((float)bounds.Width, (float)bounds.Height));
            Painter.Draw(lease.SkCanvas, scene);
            lease.SkCanvas.Restore();
        }
    }
}
