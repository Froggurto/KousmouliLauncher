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
- Space around a round or small logo takes the logo's own color, or a darker shade of it. Right-click > Fill color
  picks another: click a spot on the logo, a palette, or type a code. "Automatic" goes back.
- Widgets: right-click an empty hexagon > Widget, set it up, then drag over the hexagons it should cover. Search bar,
  clock, clock with hands, date, month, weather, note, to-do list, countdown, photo, music buttons, battery, storage.
- The top bar hides by itself. Move the mouse to the top of the screen to bring it back. It stays while you use it.
  Settings has a switch to keep it there.
- Small waves follow the mouse (about 2 hexagons) and what you click (about 3). Settings has a slider for the mouse's.
- Settings > Shine turns the light edges and the glow of the hexagons off.
- The pause button
  stops all movement, menus too. The launcher also pauses by itself on battery or behind a full-screen app, and says so.
- The ground is flat. Settings has a slider that raises it toward the top.

Two things go online: "Find the site's icon", only to the website you typed, and the weather widget, which sends the
city you typed to Open-Meteo. The search bar opens your browser with the search engine you chose.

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
- `MainWindow.cs`: menus, settings and app picker, with `.Motion` (animations, hiding bar), `.Color` and `.Widgets`
- `Widgets.cs`, `WidgetArt.cs`: what widgets show, and how they are drawn
- `Windows.cs`: finding, drawing and opening installed apps
- `DesktopLayer.cs`: keeping the window where the desktop is
