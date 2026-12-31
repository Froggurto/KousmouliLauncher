using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using SkiaSharp;

namespace WorkspaceHub;

/// <summary>Choosing the color around a logo.</summary>
public partial class MainWindow
{
    static Bitmap Shown(SKImage image)
    {
        using var data = image.Encode(SKEncodedImageFormat.Png, 100);
        return new(data.AsStream());
    }

    Control Swatch(SKColor color, string name, Action click)
    {
        var swatch = new Button
        {
            Padding = default, Background = Brushes.Transparent, Width = 36, Height = 38, HorizontalContentAlignment = HorizontalAlignment.Center,
            Content = new Viewbox { Width = 28, Height = 28, Child = new Avalonia.Controls.Shapes.Path { Data = HexShape, Fill = B(color), Stroke = B(_look.Ink, 90), StrokeThickness = 1.5 } },
        };
        Avalonia.Automation.AutomationProperties.SetName(swatch, name);
        ToolTip.SetTip(swatch, name);
        swatch.Click += (_, _) => click();
        return swatch;
    }

    /// <summary>A panel for the color around one logo: from the logo itself, from a palette, or as a code.</summary>
    public void PickFill(Cell cell)
    {
        if (_hub.Fields[_screen].Tile(cell) is not { } start) return;
        _undo.Push((_screen, _hub.Fields[_screen]));
        var screen = _screen;
        var logo = _logos.GetValueOrDefault(start.LogoKey) ?? Letters.Get(start);
        float hue = 0, saturation = 0, value = 0;
        var busy = false;

        var picture = new Image { Width = 180, Height = 180, Source = Shown(logo.At(1).Image), Cursor = new(StandardCursorType.Cross) };
        var preview = new Avalonia.Controls.Shapes.Path { Data = HexShape, Width = 74, Height = 74, Stretch = Stretch.Uniform };
        var code = new TextBox { MaxLength = 7, Width = 110, MinHeight = 38, VerticalContentAlignment = VerticalAlignment.Center };
        Avalonia.Automation.AutomationProperties.SetName(code, "Color code");
        var pure = new Border();
        var mark = new Border { Width = 16, Height = 16, CornerRadius = new(8), BorderBrush = Brushes.White, BorderThickness = new(2.5), HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Top, IsHitTestVisible = false };
        var square = new Panel { Width = 272, Height = 150, ClipToBounds = true, Cursor = new(StandardCursorType.Cross), Children =
        {
            pure,
            new Border { Background = new LinearGradientBrush { StartPoint = new(0, 0, RelativeUnit.Relative), EndPoint = new(1, 0, RelativeUnit.Relative), GradientStops = { new(Colors.White, 0), new(Color.FromArgb(0, 255, 255, 255), 1) } } },
            new Border { Background = new LinearGradientBrush { StartPoint = new(0, 0, RelativeUnit.Relative), EndPoint = new(0, 1, RelativeUnit.Relative), GradientStops = { new(Color.FromArgb(0, 0, 0, 0), 0), new(Colors.Black, 1) } } },
            mark,
        } };
        var rainbow = new LinearGradientBrush { StartPoint = new(0, 0, RelativeUnit.Relative), EndPoint = new(1, 0, RelativeUnit.Relative) };
        for (var i = 0; i <= 6; i++) rainbow.GradientStops.Add(new(C(SKColor.FromHsv(i * 60 % 360, 100, 100)), i / 6.0));
        var hues = new Slider { Minimum = 0, Maximum = 359, SmallChange = 5, LargeChange = 30, Width = 272 };
        Avalonia.Automation.AutomationProperties.SetName(hues, "Hue");

        void Keep(uint? fill)
        {
            if (_hub.Fields[screen].Tile(cell) is not { } now || screen != _screen) return;
            Store(_hub.Fields[screen].Put(cell, now with { Fill = fill }), remember: false);
            if (now.Kind == TileKind.Path && now.Picture == null) _ = LoadIcon(now with { Fill = fill });
        }

        void Show(SKColor color, bool keep, bool typed = false)
        {
            busy = true;
            color.ToHsv(out var h, out var s, out var v);
            // Gray and black have no hue of their own, so the slider stays where it was.
            if (s > 1 && v > 1) hue = h;
            (saturation, value) = (s, v);
            hues.Value = hue;
            pure.Background = B(SKColor.FromHsv(hue, 100, 100));
            mark.Margin = new(saturation / 100 * 272 - 8, (1 - value / 100) * 150 - 8, 0, 0);
            if (!typed) code.Text = $"#{color.Red:X2}{color.Green:X2}{color.Blue:X2}";
            preview.Fill = new ImageBrush(Shown(logo.At(_hub.Fields[screen].Tile(cell)?.Size ?? 1, (uint)color).Image)) { Stretch = Stretch.UniformToFill };
            busy = false;
            if (keep) Keep((uint)color);
        }

        void Drag(Control on, Action<Point> at)
        {
            on.PointerPressed += (_, e) => { e.Pointer.Capture(on); at(e.GetPosition(on)); e.Handled = true; };
            on.PointerMoved += (_, e) => { if (e.GetCurrentPoint(on).Properties.IsLeftButtonPressed) at(e.GetPosition(on)); };
        }
        Drag(square, p => Show(SKColor.FromHsv(hue, (float)Math.Clamp(p.X / 272 * 100, 0, 100), (float)Math.Clamp(100 - p.Y / 150 * 100, 0, 100)), true));
        hues.ValueChanged += (_, _) => { if (busy) return; hue = (float)hues.Value; Show(SKColor.FromHsv(hue, Math.Max(saturation, saturation < 8 ? 60 : 0), Math.Max(value, value < 8 ? 60 : 0)), true); };
        code.TextChanged += (_, _) =>
        {
            var text = (code.Text ?? "").Trim().TrimStart('#');
            if (!busy && text.Length == 6 && uint.TryParse(text, System.Globalization.NumberStyles.HexNumber, null, out var rgb)) Show(new(0xFF000000 | rgb), true, typed: true);
        };
        using (var face = SKBitmap.FromImage(logo.At(1).Image))
        {
            var pixels = face.Copy();
            Drag(picture, p => Show(pixels.GetPixel(Math.Clamp((int)(p.X / 180 * pixels.Width), 0, pixels.Width - 1), Math.Clamp((int)(p.Y / 180 * pixels.Height), 0, pixels.Height - 1)).WithAlpha(255), true));
        }
        picture.Clip = Geometry.Parse("M" + string.Join(" L", Hex.Outline.Select(p => FormattableString.Invariant($"{90 + p.X * 90:0.##},{90 + p.Y * 90:0.##}"))) + " Z");

        WrapPanel Row(IEnumerable<(string Name, SKColor Color)> colors)
        {
            var row = new WrapPanel();
            foreach (var (name, color) in colors) row.Children.Add(Swatch(color, name, () => Show(color, true)));
            return row;
        }
        var list = new StackPanel { Spacing = 8, Margin = new(8, 0) };
        list.Children.Add(Words($"Fill color of {start.Name}", 19, weight: FontWeight.SemiBold));
        list.Children.Add(Words("Click a spot on the logo to use its color", 13, quiet: true));
        list.Children.Add(new StackPanel { Orientation = Orientation.Horizontal, Spacing = 14, Children = { picture, preview } });
        list.Children.Add(Row(logo.Colors().Select(c => ("From the logo", c))));
        list.Children.Add(Words("Or any color", 13, quiet: true));
        list.Children.Add(square);
        // The slider's own track is see-through, so the rainbow is the track.
        foreach (var part in new[] { "SliderTrackFill", "SliderTrackFillPointerOver", "SliderTrackFillPressed", "SliderTrackValueFill", "SliderTrackValueFillPointerOver", "SliderTrackValueFillPressed" }) hues.Resources[part] = Brushes.Transparent;
        foreach (var part in new[] { "SliderThumbBackground", "SliderThumbBackgroundPointerOver", "SliderThumbBackgroundPressed" }) hues.Resources[part] = Brushes.White;
        list.Children.Add(new Panel
        {
            Width = 272, HorizontalAlignment = HorizontalAlignment.Left,
            Children = { new Border { Height = 10, CornerRadius = new(5), Background = rainbow, VerticalAlignment = VerticalAlignment.Center }, hues },
        });
        list.Children.Add(Row(Look.Paints.Select(p => (p.Name, new SKColor(p.Color)))));
        list.Children.Add(code);
        list.Children.Add(new StackPanel
        {
            Orientation = Orientation.Horizontal, Spacing = 8, Margin = new(0, 6, 0, 0),
            Children = { Push("Automatic", () => { Show(logo.Plate, false); Keep(null); }), Push("Done", CloseLayer, strong: true) },
        });
        Show(start.Fill is { } set ? new(set) : logo.Plate, false);
        var panel = Side(list);
        // On the far side from the hexagon it changes, so that stays in sight.
        if (_view.PointOf(cell).X < _view.Bounds.Width / 2) panel.HorizontalAlignment = HorizontalAlignment.Right;
        ShowLayer(panel, dim: false, from: panel.HorizontalAlignment == HorizontalAlignment.Right ? "translateX(320px)" : "translateX(-320px)");
    }
}
