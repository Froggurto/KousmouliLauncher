# Kousmouli Launcher

Android home screen made of hexagons. Kotlin and Jetpack Compose only, one module, one package (`com.workspacehub.launcher`).

## Rules from the owner

- Change or build nothing until the owner writes exactly `/Pushchanges`. Until then answer with new suggestions and questions only, and don't repeat what was asked.
- Read code for a feasibility check only after exactly `/Checkpheasability`.
- Everything new should be customizable, hexagonal and themed. No stock Android dialogs, menus, switches or toasts.
- Work on a branch, never straight on `main`. Merging to `main` publishes a release.

## Save tokens

- Find the file in the map below and read only the part you need. `LauncherViewModel`, `LauncherScreen`, `HexField`, `HexHome` and `SettingsPanel` are long: grep first.
- Results of the last build of a branch: `git fetch origin ci-reports && git show FETCH_HEAD:<branch with - for />/report.md`. Pictures of changed screens (main left, branch right) are beside it as `changed-N.jpg`. Don't read whole build logs.
- Run one test class: `gradle :app:testDebugUnitTest --tests '*StyleTest'`. Locally, `python3 tools/ci/report.py build.log out.md` shortens a log.

## Build

`gradle :app:assembleRelease`, tests `gradle :app:testDebugUnitTest -Proborazzi.test.record=true` (Gradle 8.14, JDK 21, compileSdk 36). There is no wrapper.

Two editions: `release`, and `navigation` (`:app:assembleNavigation`) with the notification and accessibility services from `src/navigation`. Those must never get into `release`: Play Protect blocks it when it comes from a browser. Raise `versionCode` and `versionName` in `app/build.gradle.kts` for a new version.

## Map (app/src/main/java/com/workspacehub/launcher)

State
- `LauncherViewModel` all state and saving; `Panel` (every page), `Workspace`, `Spot`. New page: add a `Panel`, its case in `LauncherScreen`, and where Back goes in `leave()`
- `Look` every appearance setting. New setting: field, `toMap`, `read`; if it isn't about looks also `habits` in `Presets`
- `Feel` shape, movement, shading, and `Steps` (named slider values); `Presets` files, try and undo; `Kept` what pages remember

Controls and style
- `Hexes` all controls: `HexButton`, `HexIconButton`, `WordButton`, `HexDialog`, `HexMenu`, `HexTextField`, `SearchField`, `HexSlider`, `Bubble`, `Say` (messages), `Fit`/`FitText` (one-line words), `LongHex`
- `HexStyle` how a control looks by screen (`Where`) and kind (`Kind`), with inheritance; `StylePage` its editor, `Shading`, `Ask` (yes/no), `HexBlock`
- `Controls` `MainButton`, `SideButton`, `Chip`, `Pick` (list), `Measure` (slider with names), `Skin`, theme; `PopMenu` menu of a held hexagon
- `ColorChoice` `BlendChoice`, the one color editor, and `IconPage`; `Blend` colors, gradients, areas, `Swatches`; `Palettes`, `PalettePage`; `ThemePage`; `Tone` schemes from wallpaper; `Glass` see-through colors; `Fonts`

Home and hexagons
- `HexHome` home tab and its gestures; `HexField` workspaces; `HexGeometry`, `HexPainter` 3D drawing; `Field` grid cells; `Tiles` what a hexagon holds; `Gestures`, `Drag`, `Centering`, `Motion`, `Show` (opening animations)
- `LauncherScreen` puts all pages together, top controls, workspace form; `SideMenu`; `Rest` hide everything, clock, lock; `Places` buttons to pages; `FolderView`

Apps, icons, widgets
- `AppGrid` All apps, `DiskView`, `Disks`, `AppGroups`, `AppList` (adding, `TitleRow`, `ListRow`), `Apps` reading installed apps
- `Logo` icon processing and `IconStyle`; `Duo` the Kousmouli style; `IconPlate`, `Stroke`; `Symbols` own drawings (`assets/icons.tsv`); `IconSource` choosing any icon, icon packs; `IconPicker` (`FormPage`, `HexBadge`), `GlyphPicker`, `SiteIcon`, `Crop`, `SharedPicture`
- `Widgets`, `WidgetForm`, `WidgetContent`, `WidgetArt`, `WidgetLayer`, `PhoneWidgets` (other apps'), `PhoneInfo`, `Contacts`, `ContactPhoto`, `LinkForm`

Rest
- `SettingsPanel` all settings, one `add(...)` each; `PresetPage` also first steps
- `NavLook`, `NavPage`, `Override` own navigation and the permission tests; `Projects`, `ProjectsPanel`, `GitHub`, `IconFinder`, `Net`
- `MainActivity`, `CrashLog`, `Watchdog` (app start, freezes), `RescueActivity`

Tests are in `app/src/test`. `PhoneTest` is the base with helpers (`press`, `flip`, `choose`, `hexagon`, `shot`); the other classes go by topic.
