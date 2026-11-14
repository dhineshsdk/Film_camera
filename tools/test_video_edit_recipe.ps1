param(
    [string]$JavaBin = 'C:\Program Files\Java\jdk-21.0.10\bin',
    [string]$JsonJar = "$env:USERPROFILE\.m2\repository\com\vaadin\external\google\android-json\0.0.20131108.vaadin1\android-json-0.0.20131108.vaadin1.jar",
    [string]$AndroidJar = "$env:USERPROFILE\AppData\Local\Android\Sdk\platforms\android-34\android.jar"
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root '.build_cache\video-edit-tests'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$source = Join-Path $root 'phase1-skeleton\src\main\java\com\s24film\camera'
# Real Android-compatible JSON; AtomicFile alone uses an explicit host-only adapter.
& "$JavaBin\javac.exe" -encoding UTF-8 -cp "$JsonJar;$AndroidJar" -d $out `
    "$PSScriptRoot\photo-edit-tests\AtomicFile.java" "$source\DarkroomProcessor.java" "$source\PhotoEditRecipe.java" `
    "$source\VideoEditRecipe.java" "$source\VideoTrimPlan.java" "$source\MediaStoreOutput.java" "$source\VideoTrimExporter.java" `
    "$PSScriptRoot\video-trim-tests\VideoEditRecipeTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Video settings test compilation failed' }
& "$JavaBin\java.exe" -cp "$out;$JsonJar;$AndroidJar" com.s24film.camera.VideoEditRecipeTest $out
if ($LASTEXITCODE -ne 0) { throw 'Video settings tests failed' }
& "$JavaBin\javac.exe" -encoding UTF-8 -cp "$AndroidJar;$root\phase1-skeleton\build\classes" -d "$out\android-compile" `
    "$source\VideoEditRecipe.java" "$source\VideoTrimPlan.java" "$source\VideoTrimExporter.java" "$source\VideoEditorActivity.java"
if ($LASTEXITCODE -ne 0) { throw 'Video settings Android compilation failed' }
Write-Host 'Video settings scoped Android compilation passed.'
