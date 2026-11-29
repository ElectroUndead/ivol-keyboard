param(
    [Parameter(Mandatory = $true)][string]$Word,
    [ValidateSet('en', 'ru')][string]$Layout = 'en',
    [ValidateSet('perfect', 'curved')][string]$Style = 'curved',
    [string]$Screenshot = '',
    [int]$HoldMs = 0,
    [string]$Device = '127.0.0.1:16384',
    [ValidateSet('emulator', 'redmi')][string]$Profile = 'emulator',
    [int]$Step = 22,
    [switch]$PrintCommand
)

$adb = 'C:\Users\ElectroUndead\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$device = $Device

# Key centers read from the 1080x2400 emulator screenshot of the rebuilt IME.
$en = @{
    'q' = @(54,1975); 'w' = @(162,1975); 'e' = @(270,1975); 'r' = @(378,1975);
    't' = @(486,1975); 'y' = @(594,1975); 'u' = @(702,1975); 'i' = @(810,1975);
    'o' = @(918,1975); 'p' = @(1026,1975);
    'a' = @(107,2100); 's' = @(215,2100); 'd' = @(324,2100); 'f' = @(432,2100);
    'g' = @(540,2100); 'h' = @(648,2100); 'j' = @(756,2100); 'k' = @(864,2100);
    'l' = @(972,2100);
    'z' = @(215,2225); 'x' = @(324,2225); 'c' = @(432,2225); 'v' = @(540,2225);
    'b' = @(648,2225); 'n' = @(756,2225); 'm' = @(864,2225);
    ' ' = @(514,2340); '.' = @(842,2340); ',' = @(291,2340)
}
$ru = @{
    'й' = @(49,1975); 'ц' = @(147,1975); 'у' = @(245,1975); 'к' = @(343,1975);
    'е' = @(441,1975); 'н' = @(539,1975); 'г' = @(638,1975); 'ш' = @(736,1975);
    'щ' = @(834,1975); 'з' = @(932,1975); 'х' = @(1030,1975);
    'ф' = @(49,2100); 'ы' = @(147,2100); 'в' = @(245,2100); 'а' = @(343,2100);
    'п' = @(441,2100); 'р' = @(539,2100); 'о' = @(638,2100); 'л' = @(736,2100);
    'д' = @(834,2100); 'ж' = @(932,2100); 'э' = @(1030,2100);
    'я' = @(163,2225); 'ч' = @(257,2225); 'с' = @(351,2225); 'м' = @(445,2225);
    'и' = @(539,2225); 'т' = @(634,2225); 'ь' = @(728,2225); 'б' = @(822,2225);
    'ю' = @(916,2225);
    'ё' = @(49,2100); 'ъ' = @(1021,2225);
    ' ' = @(514,2340); '.' = @(842,2340); ',' = @(291,2340)
}
$sourceKeys = if ($Layout -eq 'ru') { $ru } else { $en }
$rowY = if ($Profile -eq 'redmi') {
    @{ r1 = 1732; r2 = 1857; r3 = 1981; bottom = 2107 }
} else {
    @{ r1 = 1975; r2 = 2100; r3 = 2225; bottom = 2340 }
}
$keys = @{}
foreach ($name in $sourceKeys.Keys) {
    $x = [int]$sourceKeys[$name][0]
    $y = [int]$sourceKeys[$name][1]
    $mappedY = if ($y -eq 1975) { $rowY.r1 }
              elseif ($y -eq 2100) { $rowY.r2 }
              elseif ($y -eq 2225) { $rowY.r3 }
              elseif ($y -eq 2340) { $rowY.bottom }
              else { $y }
    $keys[$name] = @($x, $mappedY)
}

$stops = @()
$lastChar = ''
for ($i = 0; $i -lt $Word.Length; $i++) {
    $ch = [string]$Word[$i]
    $c = $keys[$ch]
    if ($null -eq $c) { throw "No key for '$ch' in $Layout layout" }
    $x = [int]$c[0]; $y = [int]$c[1]
    if ($ch -eq $lastChar) { $x += 8; $y += 6 } # keep repeated letters as distinct stops
    $stops += ,@($x, $y)
    $lastChar = $ch
}

# Resample the polyline into small steps so the native gesture sampler sees a continuous trace.
$points = @()
for ($i = 0; $i -lt $stops.Count - 1; $i++) {
    $a = $stops[$i]; $b = $stops[$i + 1]
    $dx = [double]($b[0] - $a[0]); $dy = [double]($b[1] - $a[1])
    $dist = [math]::Sqrt($dx * $dx + $dy * $dy)
    $steps = [math]::Max(2, [int][math]::Ceiling($dist / $Step))
    $bow = 0.0
    if ($Style -eq 'curved' -and $i -gt 0 -and $i -lt $stops.Count - 2) { $bow = 12.0 }
    for ($s = 0; $s -lt $steps; $s++) {
        $t = [double]$s / $steps
        $px = $a[0] + $dx * $t + $bow * (-$dy / [math]::Max(1.0, $dist))
        $py = $a[1] + $dy * $t + $bow * ($dx / [math]::Max(1.0, $dist))
        $points += ,@([int][math]::Round($px), [int][math]::Round($py))
    }
}
$points += ,@($stops[$stops.Count - 1][0], $stops[$stops.Count - 1][1])

$motion = 'motionevent'
# A single `adb shell` call with no delay coalesces touch events on MIUI; add a small
# sleep between moves so the gesture sampler sees a real stroke.
$delay = if ($Profile -eq 'redmi') { 'sleep 0.02; ' } else { '' }
$cmd = "input $motion DOWN $($points[0][0]) $($points[0][1])"
foreach ($p in $points[1..($points.Count - 1)]) { $cmd += "; $delay input $motion MOVE $($p[0]) $($p[1])" }
$upCmd = "input $motion UP $($points[-1][0]) $($points[-1][1])"
if ($PrintCommand) { Write-Output "$cmd; $upCmd" }
if ($HoldMs -gt 0) {
    & $adb -s $device shell $cmd
    Start-Sleep -Milliseconds $HoldMs
    & $adb -s $device shell screencap -p /sdcard/live_swipe.png
    & $adb -s $device pull /sdcard/live_swipe.png $Screenshot | Out-Null
    & $adb -s $device shell $upCmd
    return
}
& $adb -s $device shell "$cmd; $upCmd"

if ($Screenshot) {
    Start-Sleep -Milliseconds 700
    & $adb -s $device shell screencap -p /sdcard/live_swipe.png
    & $adb -s $device pull /sdcard/live_swipe.png $Screenshot | Out-Null
}
