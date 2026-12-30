param(
    [string]$Adb="$env:TEMP/film-tools/platform-tools/adb.exe",
    [ValidatePattern('^[a-zA-Z0-9_-]{1,40}$')][string]$Run=(Get-Date -Format 'yyyyMMdd-HHmmss'),
    [ValidateSet('single','auto','hdr')][string[]]$Modes=@('single','hdr'),
    [switch]$Control,[switch]$OriginalFinish,[switch]$OriginalJpeg,[switch]$Probe,[switch]$Export
)
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
Push-Location "$PSScriptRoot/../.."
try {
    $pkg='com.s24film.rawlab'
    if($Modes.Count -lt 1 -or $Modes.Count -gt 10){throw 'Choose 1 to 10 shots'}
    $out="local/rawlab/$Run"
    if(Test-Path $out){throw 'Run folder exists'}
    New-Item -Type Directory $out -Force|Out-Null
    $apk=(& $Adb shell pm path $pkg).Trim()
    if(!$apk.StartsWith("package:/data/app/")){throw 'Install the lab APK first'}
    $hash=(& $Adb shell sha256sum $apk.Substring(8)).Split()[0]
    if($hash -ne (Get-FileHash build/rawlab/RawLab.apk).Hash){throw 'Lab APK mismatch'}
    $inspect=if($Probe){'yes'}else{'no'}
    $jpegFlag=if($OriginalJpeg){'yes'}else{'no'}
    $originalFlag=if($OriginalFinish){'yes'}else{'no'}
    $controlFlag=if($Control){'yes'}else{'no'}
    $flag=if($Export){'yes'}else{'no'}
    try {
        & $Adb shell am instrument -w -e run $Run -e control $controlFlag -e originalJpeg $jpegFlag -e originalFinish $originalFlag -e probe $inspect -e modes ($Modes -join ',') -e export $flag "$pkg/studio.lab.RawLab" |
            Tee-Object "$out/events.log"
    } finally {
        & $Adb shell input keyevent KEYCODE_HOME
    }
    $events=Get-Content "$out/events.log"
    if('LAB_COMPLETE' -notin $events){throw 'Incomplete lab run. Check events.log'}
    $shots=@($events|Where-Object {$_ -match '^SHOT '}|ForEach-Object {$_.Substring(5)|ConvertFrom-Json})
    if($shots.Count -ne $Modes.Count){throw 'Missing shot'}
    $logs=& $Adb shell "logcat -d -s StudioStill:I S24FilmCamera:I S24FilmVulkan:I S24FilmDNG:I LabBurst:I LabJpeg:I"
    $first=$logs|Where-Object {$_.Contains($shots[0].jpeg)}|Select-Object -Last 1
    if($first){
        $process=($first.Trim() -split '\s+')[2]
        $logs|Where-Object {($_.Trim() -split '\s+')[2] -eq $process}|Set-Content "$out/engine.log"
    }
    & $Adb pull "/sdcard/Android/data/$pkg/cache/$Run" "local/rawlab/"
    foreach($s in $shots){
        if($s.jpeg -notmatch '^IMG_[a-zA-Z0-9_-]+\.jpg$' -or $s.id -notmatch '^shot\d+$'){throw 'Unexpected image name'}
        & $Adb pull "/sdcard/DCIM/Magix/$($s.jpeg)" "$out/$($s.id).jpg"
    }
    if(Test-Path "$out/engine.log"){python checks/rawlab/profile.py $out --log "$out/engine.log"}
    else {python checks/rawlab/profile.py $out}
} finally {Pop-Location}
