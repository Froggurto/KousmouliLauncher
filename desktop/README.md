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

## Using it

- Right-click or hold any hexagon to add an app, website, file or folder. Right-click a filled one to change it:
  logo size, a picture of your own, and for websites, "Find the site's icon".
- The brush in the bar paints hexagons, also under apps, where the color shows as a rim.
- Consoles, developer tools and Windows utilities are left out of the app list. "Show hidden" lists them, and
  right-clicking an app there hides it or brings it back.
- Waves follow the mouse and spread from what you click. The pause button stops all movement.
- The ground is flat. Settings has a slider that raises it toward the top.

"Find the site's icon" is the only thing that goes online, and only to the website you typed.

## Build it

    dotnet test tests
    dotnet publish src -c Release -r win-x64 --self-contained -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -o dist

The tests draw every screen. Set `PICTURES` to a folder to keep the pictures.

## Where things are

- `Hex.cs`: the grid, the ground (`Terrain`) and the springs behind the wobble
- `HexView.cs`: mouse, keyboard and movement. It draws only while something moves
- `Painter.cs`: drawing
- `Logo.cs`: fitting icons to a hexagon, and the folder and file artwork
- `SiteIcon.cs`: finding a website's icon
- `MainWindow.cs`: the bar, menus, settings and app picker
- `Windows.cs`: finding, drawing and opening installed apps
- `DesktopLayer.cs`: keeping the window where the desktop is
