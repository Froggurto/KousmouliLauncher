using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Media;
using Avalonia.Styling;
using Avalonia.Themes.Fluent;
using Avalonia.Threading;

namespace WorkspaceHub;

static class Program
{
    [STAThread]
    public static int Main(string[] args)
    {
        using var only = new Mutex(true, @"Local\WorkspaceHub.Desktop", out var first);
        if (!first) return 0; // Already running.
        Directory.CreateDirectory(App.Folder);
        Log.File = Path.Combine(App.Folder, "log.txt");
        AppDomain.CurrentDomain.UnhandledException += (_, e) => Log.Write("Stopped by a problem", e.ExceptionObject as Exception);
        return AppBuilder.Configure<App>().UsePlatformDetect()
            // Menus are drawn inside the window, since a window at the very bottom can't put them on top of itself.
            .With(new Win32PlatformOptions { OverlayPopups = true })
            .StartWithClassicDesktopLifetime(args, ShutdownMode.OnExplicitShutdown);
    }
}

public sealed class App : Application
{
    public static readonly string Folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "WorkspaceHub");

    public override void Initialize()
    {
        Styles.Add(new FluentTheme());
        RequestedThemeVariant = ThemeVariant.Dark;
        // Plain light edges and readable hints instead of the theme's blue and near-black.
        var (light, hint) = (new SolidColorBrush(Color.Parse("#E9ECEF")), new SolidColorBrush(Color.Parse("#98A1AB")));
        Resources["SystemAccentColor"] = Color.Parse("#6FA8F5");
        Resources["TextControlBorderBrushFocused"] = light;
        foreach (var state in new[] { "", "PointerOver", "Focused" }) Resources["TextControlPlaceholderForeground" + state] = hint;
    }

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime life)
        {
            var args = life.Args ?? [];
            IPlatform platform = OperatingSystem.IsWindows() && !args.Contains("--sample") ? new WindowsPlatform() : new SamplePlatform();
            var leaving = false;
            void Open()
            {
                var window = new MainWindow(platform, Path.Combine(Folder, "hub.json"), args.Contains("--window"));
                window.ExitAsked += () => { leaving = true; life.Shutdown(); };
                // Explorer takes this window down with it if it restarts. Come back once the desktop is there again.
                window.Closed += (_, _) =>
                {
                    if (leaving) return;
                    if (window.Reopen || window.IsDesktop) DispatcherTimer.RunOnce(Open, TimeSpan.FromSeconds(window.Reopen ? .1 : 3)); else life.Shutdown();
                };
                life.MainWindow = window;
                window.Show();
            }
            Open();
        }
        base.OnFrameworkInitializationCompleted();
    }
}
