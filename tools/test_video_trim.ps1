param([string]$JavaBin = 'C:\Program Files\Java\jdk-21.0.10\bin')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root '.build_cache\video-trim-tests'
New-Item -ItemType Directory -Force -Path $out | Out-Null
& "$JavaBin\javac.exe" -encoding UTF-8 -d $out `
    "$root\phase1-skeleton\src\main\java\com\s24film\camera\VideoTrimPlan.java" `
    "$PSScriptRoot\video-trim-tests\VideoTrimPlanTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Video trim test compilation failed' }
& "$JavaBin\java.exe" -cp $out com.s24film.camera.VideoTrimPlanTest
if ($LASTEXITCODE -ne 0) { throw 'Video trim tests failed' }
