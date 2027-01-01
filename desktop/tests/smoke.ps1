# Starts the real program on real Windows and checks that it behaves like the desktop.
param([string]$Exe, [string]$Out)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force $Out | Out-Null
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type @'
using System; using System.Runtime.InteropServices; using System.Text;
public static class W {
  public delegate bool Each(IntPtr w, IntPtr l);
  [DllImport("user32.dll")] public static extern bool EnumWindows(Each e, IntPtr l);
  [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr w, out uint id);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr w);
  [DllImport("user32.dll")] public static extern IntPtr GetWindow(IntPtr w, uint c);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetClassName(IntPtr w, StringBuilder s, int n);
  [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetWindowText(IntPtr w, StringBuilder s, int n);
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr w, uint m, IntPtr a, IntPtr b);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, int x, int y, uint d, IntPtr e);
  [StructLayout(LayoutKind.Sequential)] public struct R { public int L, T, Rt, B; }
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr w, out R r);
  public static string Name(IntPtr w) { var s = new StringBuilder(200); GetClassName(w, s, 200); return s.ToString(); }
  public static string Title(IntPtr w) { var s = new StringBuilder(200); GetWindowText(w, s, 200); return s.ToString(); }
}
'@
function Shot($name) {
  $b = [Windows.Forms.Screen]::PrimaryScreen.Bounds
  $p = New-Object Drawing.Bitmap $b.Width, $b.Height
  $g = [Drawing.Graphics]::FromImage($p); $g.CopyFromScreen($b.Location, [Drawing.Point]::Empty, $b.Size)
  $p.Save((Join-Path (Resolve-Path $Out) "$name.png"))
  if ($env:SHOTS_IN_LOG) {
    # Small copies in the log, for looking at a run without downloading anything.
    $m = New-Object IO.MemoryStream; $p.Save($m, [Drawing.Imaging.ImageFormat]::Jpeg)
    $t = [Convert]::ToBase64String($m.ToArray()); for ($i = 0; $i -lt $t.Length; $i += 4000) { "SHOT $name $($t.Substring($i, [Math]::Min(4000, $t.Length - $i)))" }
  }
  $g.Dispose(); $p.Dispose()
}
# Visible windows from the front to the back.
function Stack { $script:all = @(); [W]::EnumWindows({ param($w, $l) if ([W]::IsWindowVisible($w)) { $script:all += $w }; $true }, [IntPtr]::Zero) | Out-Null; $script:all }
function Mine($id) { Stack | Where-Object { $o = 0; [W]::GetWindowThreadProcessId($_, [ref]$o) | Out-Null; $o -eq $id -and [W]::Title($_) -eq 'WorkspaceHub' } | Select-Object -First 1 }
function Show-Stack { Stack | ForEach-Object { "  $([W]::Name($_)) | $([W]::Title($_))" } }

"Windows: $((Get-CimInstance Win32_OperatingSystem).Caption) $([Environment]::OSVersion.Version), Explorer running: $([bool](Get-Process explorer -ErrorAction SilentlyContinue))"
# The test machine shows a warning of its own that would cover the screen.
function Clear-Warnings { 1..3 | ForEach-Object { Stack | Where-Object { [W]::Title($_) -in 'System Properties', 'Performance Options' } | ForEach-Object { [W]::PostMessage($_, 0x10, [IntPtr]::Zero, [IntPtr]::Zero) | Out-Null }; Start-Sleep 1 } }
Clear-Warnings
$log = "$env:APPDATA\WorkspaceHub\log.txt"
$app = Start-Process $Exe -PassThru
for ($i = 0; $i -lt 40 -and -not ((Test-Path $log) -and (Select-String -Quiet 'Found' $log)); $i++) { Start-Sleep 1 }
Shot 'windows-1-desktop'
"Log:"; Get-Content $log -ErrorAction SilentlyContinue
if ($app.HasExited) { throw "It stopped by itself with code $($app.ExitCode)" }
$me = Mine $app.Id
if (-not $me) { throw 'No visible window' }
$r = New-Object W+R; [W]::GetWindowRect($me, [ref]$r) | Out-Null
"Window: $($r.L),$($r.T) to $($r.Rt),$($r.B). Owner: $([W]::Name([W]::GetWindow($me, 4)))"
"Memory: $([int]($app.WorkingSet64/1MB)) MB"
$a = $app.TotalProcessorTime; Start-Sleep 5; $app.Refresh()
"Processor time over 5 idle seconds: $(($app.TotalProcessorTime - $a).TotalMilliseconds) ms"

$note = Start-Process notepad -PassThru; Start-Sleep 4
[W]::SetCursorPos($r.Rt - 200, $r.B - 200); [W]::mouse_event(2,0,0,0,[IntPtr]::Zero); [W]::mouse_event(4,0,0,0,[IntPtr]::Zero); Start-Sleep 2
Shot 'windows-2-under-notepad'
"After clicking the launcher beside Notepad, front to back:"; Show-Stack
$order = @(Stack); $pad = $order | Where-Object { [W]::Name($_) -match 'Notepad' } | Select-Object -First 1
if ($pad -and $order.IndexOf($pad) -gt $order.IndexOf($me)) { throw 'The launcher came in front of Notepad' }

(New-Object -ComObject Shell.Application).MinimizeAll(); Start-Sleep 2
(New-Object -ComObject Shell.Application).ToggleDesktop(); Start-Sleep 3
Shot 'windows-3-show-desktop'
"After Show desktop, front to back:"; Show-Stack
if ($app.HasExited -or -not (Mine $app.Id)) { throw 'The launcher vanished after Show desktop' }

# The Desktop files hexagon, just below and right of the middle.
$before = @(Stack | Where-Object { [W]::Name($_) -eq 'CabinetWClass' }).Count
$x = [int](($r.L + $r.Rt) / 2 + 54); $y = [int](($r.T + $r.B) / 2 + 100)
[W]::SetCursorPos($x, $y); Start-Sleep 1; [W]::mouse_event(2,0,0,0,[IntPtr]::Zero); [W]::mouse_event(4,0,0,0,[IntPtr]::Zero); Start-Sleep 6
Shot 'windows-4-opened-desktop-files'
"Folder windows before and after clicking Desktop files: $before, $(@(Stack | Where-Object { [W]::Name($_) -eq 'CabinetWClass' }).Count)"

# Typing on the desktop searches. An empty search shows every real app and icon.
Stack | Where-Object { [W]::Name($_) -eq 'CabinetWClass' } | ForEach-Object { [W]::PostMessage($_, 0x10, [IntPtr]::Zero, [IntPtr]::Zero) | Out-Null }; Start-Sleep 2
[W]::SetCursorPos(150, 600); [W]::mouse_event(2,0,0,0,[IntPtr]::Zero); [W]::mouse_event(4,0,0,0,[IntPtr]::Zero); Start-Sleep 1
[Windows.Forms.SendKeys]::SendWait('p'); Start-Sleep 2; Shot 'windows-5-search'
[Windows.Forms.SendKeys]::SendWait('{BACKSPACE}'); Start-Sleep 2; Shot 'windows-6-all-apps'
[Windows.Forms.SendKeys]::SendWait('{ESC}'); Start-Sleep 1

Stop-Process -Name explorer -Force; Start-Sleep 12
if (-not (Get-Process explorer -ErrorAction SilentlyContinue)) { Start-Process explorer; Start-Sleep 8 }
Shot 'windows-7-explorer-restarted'
"After Explorer restarted: running $(-not $app.HasExited), window $([bool](Mine $app.Id)), owner $([W]::Name([W]::GetWindow((Mine $app.Id), 4)))"
"Log:"; Get-Content $log
if ($app.HasExited) { throw 'It did not survive Explorer restarting' }
Stop-Process $app

# Again with a wallpaper and real apps around the middle.
$start = Get-StartApps; $at = @(@(0,0), @(0,-1), @(1,-1), @(-1,0), @(1,0), @(-1,1), @(0,1), @(-3,1)); $items = @(); $i = 0
foreach ($name in 'Calculator', 'Google Chrome', 'Firefox', 'Git Bash', 'Visual Studio*', 'File Explorer', '7-Zip File Manager', 'Paint') {
  $found = $start | Where-Object { $_.Name -like $name } | Select-Object -First 1
  if ($found) { $items += @{ q = $at[$i][0]; r = $at[$i][1]; tile = @{ kind = 'App'; name = $found.Name; target = $found.AppID } }; $i++ }
}
# One painted underneath, one with a larger logo, and a folder, files and a website.
$items[1].paint = 4293216333; $items[2].paint = 4293216333; $items += @{ q = 2; r = -1; paint = 4293216333 }
$items[4].tile.size = 1.4; $items[0].tile.fill = 4287516358
New-Item -ItemType Directory -Force C:\Games | Out-Null; 'a' | Set-Content C:\Games\budget.xlsx; 'a' | Set-Content C:\Games\notes.pdf
$items += @{ q = 3; r = -2; tile = @{ kind = 'Path'; name = 'Games'; target = 'C:\Games' } }, @{ q = 4; r = -2; tile = @{ kind = 'Path'; name = 'budget'; target = 'C:\Games\budget.xlsx' } }, @{ q = 3; r = -1; tile = @{ kind = 'Path'; name = 'notes'; target = 'C:\Games\notes.pdf' } }, @{ q = -3; r = 2; tile = @{ kind = 'Website'; name = 'GitHub'; target = 'https://github.com/' } }
$widgets = @(
  @{ q = 2; r = -3; kind = 'Search'; shape = @(-2,0,-1,0,0,0,1,0,2,0); data = @{ engine = 'DuckDuckGo' } },
  @{ q = -3; r = -1; kind = 'Weather'; shape = @(0,0,1,0,1,-1,0,-1,-1,0,-1,1,0,1); data = @{ city = 'Paris' } },
  @{ q = 1; r = 2; kind = 'Clock'; shape = @(0,0,1,0); data = @{} }, @{ q = -2; r = 2; kind = 'Battery'; shape = @(0,0,1,0); data = @{} },
  @{ q = -2; r = 3; kind = 'Music'; shape = @(-1,0,0,0,1,0); data = @{} }, @{ q = 1; r = 3; kind = 'Storage'; shape = @(0,0,1,0); data = @{} })
@{ version = 1; settings = @{ background = 'Windows'; dim = .1; hexSize = 58 }; workspaces = @(@{ id = 'games'; name = 'Games' }); fields = @{ home = $items; games = @(@{ q = 0; r = 0; tile = $items[1].tile }, @{ q = 1; r = 0; tile = $items[2].tile }, @{ q = -1; r = 1; tile = $items[3].tile }) }; widgets = @{ home = $widgets } } | ConvertTo-Json -Depth 8 | Set-Content "$env:APPDATA\WorkspaceHub\hub.json"
Remove-Item $log
(New-Object -ComObject Shell.Application).MinimizeAll()
$app = Start-Process $Exe -PassThru
for ($i = 0; $i -lt 40 -and -not ((Test-Path $log) -and (Select-String -Quiet 'Found' $log)); $i++) { Start-Sleep 1 }
Clear-Warnings
[W]::SetCursorPos(512, 386); Start-Sleep 3; Shot 'windows-8-wallpaper'
$was = (Get-Process).Count; [W]::mouse_event(2,0,0,0,[IntPtr]::Zero); [W]::mouse_event(4,0,0,0,[IntPtr]::Zero); Start-Sleep -Milliseconds 350; Shot 'windows-8b-wave'; Start-Sleep 7
Shot 'windows-9-opened-app'
"After clicking an app, front to back:"; Show-Stack
# Moving the mouse sends out waves, the top of the screen brings the bar, and widgets answer.
Get-Process | Where-Object { $_.MainWindowTitle -like '*Calculator*' } | Stop-Process -ErrorAction SilentlyContinue
(New-Object -ComObject Shell.Application).MinimizeAll(); Start-Sleep 3
for ($i = 0; $i -lt 24; $i++) { [W]::SetCursorPos(150 + $i * 30, 480); Start-Sleep -Milliseconds 16 }
Shot 'windows-10-mouse-waves'
[W]::SetCursorPos(500, 0); [W]::mouse_event(1,1,0,0,[IntPtr]::Zero); Start-Sleep 1; Shot 'windows-11-bar-at-the-top'
[W]::SetCursorPos(462, 647); Start-Sleep 1; [W]::mouse_event(2,0,0,0,[IntPtr]::Zero); [W]::mouse_event(4,0,0,0,[IntPtr]::Zero); Start-Sleep 2
[W]::SetCursorPos(562, 125); Start-Sleep 1; [W]::mouse_event(2,0,0,0,[IntPtr]::Zero); [W]::mouse_event(4,0,0,0,[IntPtr]::Zero); Start-Sleep 1
[Windows.Forms.SendKeys]::SendWait('hexagons'); Start-Sleep 1; Shot 'windows-12-search-bar'
[Windows.Forms.SendKeys]::SendWait('{ESC}'); Start-Sleep 1
# Menu, then the second workspace: caught halfway and at the end.
function Click-At($x, $y) { [W]::SetCursorPos($x, $y); Start-Sleep -Milliseconds 300; [W]::mouse_event(2,0,0,0,[IntPtr]::Zero); [W]::mouse_event(4,0,0,0,[IntPtr]::Zero) }
[W]::SetCursorPos(500, 0); [W]::mouse_event(1,1,0,0,[IntPtr]::Zero); Start-Sleep 1
Click-At 32 25; Start-Sleep -Milliseconds 120; Shot 'windows-13-menu-opening'; Start-Sleep 1; Shot 'windows-14-menu'
Click-At 120 158; Start-Sleep -Milliseconds 150; Shot 'windows-15-turning'; Start-Sleep 2; Shot 'windows-16-workspace'
Get-Content $log
if ($app.HasExited) { throw 'It stopped' }
Stop-Process $app
