# Opens the launcher in a 2000x1200 Android 11 window (the newest that can split the screen) on this PC. Close the window to stop.
$dev = if ($env:CARLAUNCHER_DEV) { $env:CARLAUNCHER_DEV } else { "$HOME\AndroidDev" }
$env:JAVA_HOME = "$dev\jdk"
$env:ANDROID_HOME = $env:ANDROID_SDK_ROOT = "$dev\sdk"
$env:ANDROID_USER_HOME = "$dev\home"
$env:ANDROID_AVD_HOME = "$dev\home\avd"
# -e below: only ever talk to the emulator, never to a phone on USB
$adb = "$dev\sdk\platform-tools\adb.exe"
$avd = "$env:ANDROID_AVD_HOME\car11.avd"
if (-not (Test-Path $avd)) {
    New-Item -ItemType Directory -Force $avd | Out-Null
    Copy-Item "$PSScriptRoot\tools\car-avd.ini" "$avd\config.ini"
    Set-Content "$avd\..\car11.ini" "path=$avd", 'target=android-30' -Encoding ascii
}
$emu = Start-Process "$dev\sdk\emulator\emulator.exe" -PassThru -WindowStyle Hidden -ArgumentList '-avd car11 -feature GLESDynamicVersion -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu host'
Write-Host 'Starting, about a minute...'
$limit = (Get-Date).AddMinutes(3)
do {
    Start-Sleep 2
    if ($emu.HasExited -or (Get-Date) -gt $limit) { Write-Host 'The emulator did not start.'; exit 1 }
} until ("$(& $adb -e shell getprop sys.boot_completed)".Trim() -eq '1')
& $adb -e install -r "$PSScriptRoot\dist\CarLauncher.apk"
& $adb -e shell pm grant app.carlauncher android.permission.ACCESS_COARSE_LOCATION
& $adb -e shell pm grant app.carlauncher android.permission.ACCESS_FINE_LOCATION
& $adb -e shell am start -n app.carlauncher/.MainActivity
# Pretend to drive around Chiang Mai at about 72 km/h until the window is closed.
$t = 0
while (-not $emu.HasExited) {
    $lon = (98.9930 + 0.0060 * [math]::Cos($t)).ToString('F5', [cultureinfo]::InvariantCulture)
    $lat = (18.7880 + 0.0060 * [math]::Sin($t)).ToString('F5', [cultureinfo]::InvariantCulture)
    & $adb -e emu geo fix $lon $lat 300 10 38.9 | Out-Null
    $t += 0.031
    Start-Sleep 1
}
