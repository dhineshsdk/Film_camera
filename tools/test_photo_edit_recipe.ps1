param(
    [string]$JsonJar = "$env:USERPROFILE\.m2\repository\com\vaadin\external\google\android-json\0.0.20131108.vaadin1\android-json-0.0.20131108.vaadin1.jar",
    [string]$AndroidJar = "$env:USERPROFILE\AppData\Local\Android\Sdk\platforms\android-34\android.jar",
    [string]$JavaBin = 'C:\Program Files\Java\jdk-21.0.10\bin'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root '.build_cache\photo-edit-tests'
foreach ($file in @($JsonJar, $AndroidJar, "$JavaBin\javac.exe", "$JavaBin\java.exe")) {
    if (-not (Test-Path -LiteralPath $file)) { throw "Required test dependency missing: $file" }
}
New-Item -ItemType Directory -Force -Path $out | Out-Null
$source = Join-Path $root 'phase1-skeleton\src\main\java\com\s24film\camera'
# Only the Android AtomicFile primitive is replaced for host tests. JSON is the Android implementation.
& "$JavaBin\javac.exe" -encoding UTF-8 -cp "$JsonJar;$AndroidJar" -d $out `
    "$PSScriptRoot\photo-edit-tests\AtomicFile.java" `
    "$source\DarkroomProcessor.java" "$source\PhotoEditRecipe.java" "$source\PhotoStyle.java" "$source\PhotoEditHistory.java" `
    "$source\MediaStoreOutput.java" "$source\EditorActivity.java" "$source\AudioCymatics.java" "$source\CosmicMuonDetector.java" `
    "$PSScriptRoot\photo-edit-tests\PhotoEditRecipeTest.java" "$PSScriptRoot\photo-edit-tests\PhotoStyleTest.java" `
    "$PSScriptRoot\photo-edit-tests\PhotoEditHistoryTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Recipe test compilation failed' }
& "$JavaBin\java.exe" "-Djava.io.tmpdir=$out" -cp "$out;$JsonJar;$AndroidJar" com.s24film.camera.PhotoEditRecipeTest
if ($LASTEXITCODE -ne 0) { throw 'Recipe tests failed' }
& "$JavaBin\java.exe" "-Djava.io.tmpdir=$out" -cp "$out;$JsonJar;$AndroidJar" com.s24film.camera.PhotoStyleTest
if ($LASTEXITCODE -ne 0) { throw 'Photo style tests failed' }
& "$JavaBin\java.exe" "-Djava.io.tmpdir=$out" -cp "$out;$JsonJar;$AndroidJar" com.s24film.camera.PhotoEditHistoryTest
if ($LASTEXITCODE -ne 0) { throw 'Photo history tests failed' }
