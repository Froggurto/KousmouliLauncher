using Avalonia;
using Avalonia.Animation;
using Avalonia.Animation.Easings;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Media;
using Avalonia.Media.Transformation;
using Avalonia.Threading;

namespace WorkspaceHub;

/// <summary>How panels move, and the bar that hides itself.</summary>
public partial class MainWindow
{
    readonly Panel _leaving = new() { IsHitTestVisible = false };
    string _from = "";
    string? _reason;

    /// <summary>Tests turn this off to see finished screens at once.</summary>
    public static bool AllowAnimation { get; set; } = true;
    bool Animated => AllowAnimation && !_view.Paused;

    static ITransform Move(string how) => TransformOperations.Parse(how);

    static Transitions Smooth(double seconds, double wait = 0, Easing? way = null) =>
    [
        new DoubleTransition { Property = OpacityProperty, Duration = TimeSpan.FromSeconds(seconds), Delay = TimeSpan.FromSeconds(wait), Easing = new CubicEaseOut() },
        new TransformOperationsTransition { Property = RenderTransformProperty, Duration = TimeSpan.FromSeconds(seconds), Delay = TimeSpan.FromSeconds(wait), Easing = way ?? new CubicEaseOut() },
    ];

    /// <summary>Moves things in one after another.</summary>
    void Arrive(IReadOnlyList<Control> parts, string from)
    {
        if (!Animated) return;
        var all = parts.ToList();
        foreach (var part in all) (part.Transitions, part.Opacity, part.RenderTransform) = (null, 0, Move(from));
        Dispatcher.UIThread.Post(() =>
        {
            for (var i = 0; i < all.Count; i++)
            {
                all[i].Transitions = Smooth(.3, .04 + Math.Min(i * .03, .3), new BackEaseOut());
                (all[i].Opacity, all[i].RenderTransform) = (1, Move("none"));
            }
        }, DispatcherPriority.Loaded);
    }

    /// <summary>Makes a button, or a part of it, answer the mouse with a small movement.</summary>
    void Lively(Button button, string over, string pressed, Control? part = null)
    {
        var moving = part ?? button;
        button.PropertyChanged += (_, e) =>
        {
            if (e.Property != IsPointerOverProperty && e.Property != Button.IsPressedProperty) return;
            moving.Transitions = Animated ? Smooth(.18, 0, new BackEaseOut()) : null;
            moving.RenderTransform = Move(!Animated ? "none" : button.IsPressed ? pressed : button.IsPointerOver ? over : "none");
        };
    }

    // --- The bar comes and goes ---

    IReadOnlyList<Control> _barParts = [];
    (string _screen, bool, bool, bool) _barHeld = (Hub.Home, false, false, false);
    bool _inSettings;

    readonly DispatcherTimer _barTimer = new();
    Thickness _screenInset;
    bool _overBar;
    public bool BarShown { get; private set; } = true;

    void SetUpBar()
    {
        _bar.Transitions = Smooth(.2);
        _barTimer.Tick += (_, _) => { _barTimer.Stop(); if (!BarNeeded) SetBar(false); };
        AddHandler(PointerMovedEvent, (_, e) => Near(e.GetPosition(this).Y - _screenInset.Top), RoutingStrategies.Tunnel | RoutingStrategies.Bubble, handledEventsToo: true);
        PointerExited += (_, _) => Near(double.MaxValue);
        // Reached with the Tab key.
        _bar.AddHandler(GotFocusEvent, (_, _) => ShowBar());
        _bar.AddHandler(LostFocusEvent, (_, _) => HideBarSoon());
        // Long enough at the start to see that it is there.
        Opened += (_, _) => HideBarSoon(3.5);
        Inset();
    }

    /// <summary>Whether something is going on that the bar belongs to.</summary>
    bool BarNeeded => !_hub.Settings.HideBar || _overBar || _view.Painting || _view.Choosing || _placing != null || _layer.IsVisible || _bar.IsKeyboardFocusWithin;

    void Near(double fromTop)
    {
        var over = fromTop < (BarShown ? BarHeight + 6 : 5);
        if (over == _overBar) return;
        _overBar = over;
        if (over) ShowBar(); else HideBarSoon();
    }

    void ShowBar()
    {
        _barTimer.Stop();
        SetBar(true);
        if (!BarNeeded) HideBarSoon();
    }

    void HideBarSoon(double seconds = .7)
    {
        if (BarNeeded) return;
        _barTimer.Stop();
        _barTimer.Interval = TimeSpan.FromSeconds(seconds);
        _barTimer.Start();
    }

    void SetBar(bool shown)
    {
        if (shown && !BarShown) Arrive(_barParts, "translateY(-22px)");
        BarShown = shown;
        _bar.IsHitTestVisible = shown;
        if (!Animated) { _bar.Transitions = null; }
        else _bar.Transitions ??= Smooth(.2);
        _bar.RenderTransform = Move(shown ? "none" : $"translateY(-{BarHeight + 2}px)");
    }

    /// <summary>A hidden bar leaves its space to the hexagons.</summary>
    void Inset() => _view.Inset = new(_screenInset.Left, _screenInset.Top + (_hub.Settings.HideBar ? 0 : BarHeight), _screenInset.Right, _screenInset.Bottom);
}
