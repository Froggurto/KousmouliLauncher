# WorkspaceHub for Windows

A desktop made of hexagons. Native C# (.NET 10) with Avalonia and Skia, for 64-bit Windows 10 and 11.
It works on its own and shares nothing with the Android app except the look.

## Run it

Open `WorkspaceHub.exe`. Nothing else needs installing. Windows may warn that it doesn't know the publisher,
because the file isn't signed: choose More info, then Run anyway.

It covers your desktop icons while it runs and leaves the taskbar and Start menu alone. To get your normal
desktop back, use the menu (top left) > Close WorkspaceHub. No files on your desktop are touched.

`WorkspaceHub.exe --window` opens it as an ordinary window instead.

What you set up is saved in `%AppData%\WorkspaceHub\hub.json`. Problems are noted in `log.txt` beside it.

## Build it

    dotnet test tests
    dotnet publish src -c Release -r win-x64 --self-contained -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -o dist

The tests draw every screen. Set `PICTURES` to a folder to keep the pictures.

## Where things are

- `Hex.cs`: the grid, the rising ground (`Terrain`) and the springs behind the wobble
- `HexView.cs`: mouse, keyboard and movement. It draws only while something moves
- `Painter.cs`: drawing
- `MainWindow.cs`: the bar, menus, settings and app picker
- `Windows.cs`: finding, drawing and opening installed apps
- `DesktopLayer.cs`: keeping the window where the desktop is
