param(
    [Parameter(Mandatory = $true)][string]$Word,
    [ValidateSet('en', 'ru')][string]$Layout = 'en',
    [string]$Screenshot = '',
    [int]$ClearCount = 0,
    [int]$Duration = 180
)

$adb = 'C:\Users\ElectroUndead\AppData\Local\Android\Sdk\platform-tools\adb.exe'
$device = '2c02cc49'

$en = @{
    'q' = @(54,1732); 'w' = @(162,1732); 'e' = @(270,1732); 'r' = @(378,1732);
    't' = @(486,1732); 'y' = @(594,1732); 'u' = @(702,1732); 'i' = @(810,1732);
    'o' = @(918,1732); 'p' = @(1026,1732);
    'a' = @(107,1857); 's' = @(215,1857); 'd' = @(324,1857); 'f' = @(432,1857);
    'g' = @(540,1857); 'h' = @(648,1857); 'j' = @(756,1857); 'k' = @(864,1857);
    'l' = @(972,1857);
    'z' = @(215,1981); 'x' = @(324,1981); 'c' = @(432,1981); 'v' = @(540,1981);
    'b' = @(648,1981); 'n' = @(756,1981); 'm' = @(864,1981);
    "'" = @(1050,1857); ' ' = @(514,2107); '.' = @(842,2107); ',' = @(291,2107)
}
$ru = @{
    'й' = @(49,1732); 'ц' = @(147,1732); 'у' = @(245,1732); 'к' = @(343,1732);
    'е' = @(441,1732); 'н' = @(539,1732); 'г' = @(638,1732); 'ш' = @(736,1732);
    'щ' = @(834,1732); 'з' = @(932,1732); 'х' = @(1030,1732);
    'ф' = @(49,1857); 'ы' = @(147,1857); 'в' = @(245,1857); 'а' = @(343,1857);
    'п' = @(441,1857); 'р' = @(539,1857); 'о' = @(638,1857); 'л' = @(736,1857);
    'д' = @(834,1857); 'ж' = @(932,1857); 'э' = @(1030,1857);
    'я' = @(163,1981); 'ч' = @(257,1981); 'с' = @(351,1981); 'м' = @(445,1981);
    'и' = @(539,1981); 'т' = @(634,1981); 'ь' = @(728,1981); 'б' = @(822,1981);
    'ю' = @(916,1981);
    'ё' = @(49,1857); 'ъ' = @(1021,1981);
    '-' = @(1010,1857); ' ' = @(514,2107); '.' = @(842,2107); ',' = @(291,2107)
}
$keys = if ($Layout -eq 'ru') { $ru } else { $en }

if ($ClearCount -gt 0) {
    for ($i = 0; $i -lt $ClearCount; $i++) {
        & $adb -s $device shell input keyevent 67 | Out-Null
    }
}

$stops = @()
$last = ''
for ($i = 0; $i -lt $Word.Length; $i++) {
    $ch = [string]$Word[$i]
    if (-not $keys.ContainsKey($ch)) { throw "No key for '$ch' in $Layout" }
    $x = [int]$keys[$ch][0]; $y = [int]$keys[$ch][1]
    if ($ch -eq $last) { $x += 8; $y += 6 }
    $stops += ,@($x, $y)
    $last = $ch
}

# Each `input touchscreen swipe` is a straight CHAINED segment; no UP until the last one,
# so the IME sees one continuous gesture. Curvature is a bowed intermediate stop.
$cmd = ''
for ($i = 0; $i -lt $stops.Count - 1; $i++) {
    $a = $stops[$i]; $b = $stops[$i + 1]
    $points = @(,@($a[0], $a[1]))
    if ($i -gt 0 -and $i -lt $stops.Count - 2) {
        $dx = [double]($b[0] - $a[0]); $dy = [double]($b[1] - $a[1])
        $d = [math]::Max(1.0, [math]::Sqrt($dx * $dx + $dy * $dy))
        $points += ,@([int]($a[0] + $dx / 2 - 10 * $dy / $d), [int]($a[1] + $dy / 2 + 10 * $dx / $d))
    }
    $points += ,@($b[0], $b[1])
    for ($j = 0; $j -lt $points.Count - 1; $j++) {
        $p = $points[$j]; $q = $points[$j + 1]
        $cmd += "input touchscreen swipe $($p[0]) $($p[1]) $($q[0]) $($q[1]) $Duration"
        if ($i -lt $stops.Count - 2 -or $j -lt $points.Count - 2) { $cmd += '; sleep 0.03; ' }
    }
}
& $adb -s $device shell $cmd | Out-Null
Start-Sleep -Milliseconds 500
if ($Screenshot) {
    & $adb -s $device shell screencap -p /sdcard/redmi_swipe.png | Out-Null
    & $adb -s $device pull /sdcard/redmi_swipe.png $Screenshot | Out-Null
}
