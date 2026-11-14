param(
    [string]$JavaBin = 'C:\Program Files\Java\jdk-21.0.10\bin',
    [string]$Sdk = "$env:USERPROFILE\AppData\Local\Android\Sdk"
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root '.build_cache\media-share-tests'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$source = Join-Path $root 'phase1-skeleton\src\main\java\com\s24film\camera'
$androidJar = Join-Path $Sdk 'platforms\android-34\android.jar'
& "$JavaBin\javac.exe" -encoding UTF-8 -d $out "$source\MediaSharePaths.java" "$PSScriptRoot\share-tests\MediaSharePathsTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Media share path test compilation failed' }
& "$JavaBin\java.exe" -cp $out com.s24film.camera.MediaSharePathsTest $out
if ($LASTEXITCODE -ne 0) { throw 'Media share path tests failed' }

$manifest = Join-Path $root 'phase1-skeleton\src\main\AndroidManifest.xml'
[xml]$xml = Get-Content -LiteralPath $manifest
$ns = 'http://schemas.android.com/apk/res/android'
$providers = @($xml.manifest.application.provider | Where-Object { $_.GetAttribute('name', $ns) -eq 'com.s24film.camera.MediaShareProvider' })
if ($providers.Count -ne 1 -or $providers[0].GetAttribute('exported', $ns) -ne 'false' -or
    $providers[0].GetAttribute('grantUriPermissions', $ns) -ne 'true' -or
    $providers[0].GetAttribute('authorities', $ns) -ne 'com.s24film.camera.share') { throw 'Unsafe share provider manifest configuration' }
& "$Sdk\build-tools\34.0.0\aapt2.exe" link -I $androidJar "$root\phase1-skeleton\build\res.zip" `
    --manifest $manifest --min-sdk-version 34 --target-sdk-version 34 --auto-add-overlay -o "$out\manifest-check.apk"
if ($LASTEXITCODE -ne 0) { throw 'Share manifest resource linking failed' }
& "$JavaBin\javac.exe" -encoding UTF-8 -cp "$androidJar;$root\phase1-skeleton\build\classes" -d "$out\android-compile" `
    "$source\MediaSharePaths.java" "$source\MediaShareProvider.java" "$source\LibraryActivity.java"
if ($LASTEXITCODE -ne 0) { throw 'Share Android compilation failed' }
Write-Host 'Share provider manifest/resource linking and scoped Android compilation passed.'
