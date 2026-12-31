using System.Runtime.InteropServices;
using Avalonia.Controls;

namespace WorkspaceHub;

/// <summary>
/// Keeps a window where the desktop is: above the wallpaper and icons, below every other window.
/// It belongs to Windows' own desktop window, so "Show desktop" brings it up rather than hiding it.
/// Explorer, the taskbar and the Start menu are left alone.
/// </summary>
public static class DesktopLayer
{
    static readonly IntPtr Bottom = 1;
    static uint _taskbarCreated;

    public static void Attach(Window window)
    {
        if (window.TryGetPlatformHandle()?.Handle is not { } handle) return;
        _taskbarCreated = RegisterWindowMessage("TaskbarCreated");
        Win32Properties.AddWndProcHookCallback(window, Hook);
        Settle(handle);
    }

    static void Settle(IntPtr handle)
    {
        const int extended = -20, owner = -8;
        const long tool = 0x80, app = 0x40000;
        // A tool window has no taskbar button and stays out of Alt+Tab.
        SetWindowLongPtr(handle, extended, (IntPtr)((GetWindowLongPtr(handle, extended).ToInt64() | tool) & ~app));
        if (FindWindow("Progman", null) is var desktop && desktop != IntPtr.Zero) SetWindowLongPtr(handle, owner, desktop);
        SetWindowPos(handle, Bottom, 0, 0, 0, 0, 0x1 | 0x2 | 0x10); // Keep place and size, don't take focus.
    }

    static IntPtr Hook(IntPtr handle, uint message, IntPtr w, IntPtr l, ref bool handled)
    {
        const uint positionChanging = 0x46, command = 0x112;
        if (message == positionChanging)
        {
            // Clicking a window normally raises it. This one always goes back to the bottom.
            var change = Marshal.PtrToStructure<WINDOWPOS>(l);
            change.After = Bottom;
            change.Flags &= ~0x4u;
            Marshal.StructureToPtr(change, l, false);
        }
        else if (message == command && (w.ToInt64() & 0xFFF0) == 0xF020) handled = true; // A desktop can't be minimized.
        else if (message == _taskbarCreated && message != 0) Settle(handle); // Explorer restarted, so its desktop is a new window.
        return IntPtr.Zero;
    }

    struct WINDOWPOS { public IntPtr Window, After; public int X, Y, Width, Height; public uint Flags; }

    [DllImport("user32.dll", EntryPoint = "FindWindowW", CharSet = CharSet.Unicode)] static extern IntPtr FindWindow(string kind, string? title);
    [DllImport("user32.dll", EntryPoint = "GetWindowLongPtrW")] static extern IntPtr GetWindowLongPtr(IntPtr window, int index);
    [DllImport("user32.dll", EntryPoint = "SetWindowLongPtrW")] static extern IntPtr SetWindowLongPtr(IntPtr window, int index, IntPtr value);
    [DllImport("user32.dll")] static extern bool SetWindowPos(IntPtr window, IntPtr after, int x, int y, int width, int height, uint flags);
    [DllImport("user32.dll", EntryPoint = "RegisterWindowMessageW", CharSet = CharSet.Unicode)] static extern uint RegisterWindowMessage(string name);
}
