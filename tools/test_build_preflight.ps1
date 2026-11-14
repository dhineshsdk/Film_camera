# Run with: powershell -NoProfile -ExecutionPolicy Bypass -File tools/test_build_preflight.ps1
# This checks failure handling without compiling or changing build artifacts.
$ErrorActionPreference = 'Stop'
$buildScript = Join-Path (Split-Path $PSScriptRoot -Parent) 'build_sprint1.ps1'
$originalLocation = (Get-Location).Path
$originalJavaHome = $env:JAVA_HOME
$originalPath = $env:PATH

# Dot-source preflight so the exact native-command wrapper is available for testing.
. $buildScript -PreflightOnly
if ((Get-Location).Path -ne $originalLocation -or $env:JAVA_HOME -ne $originalJavaHome -or $env:PATH -ne $originalPath) {
    throw 'Successful preflight did not restore the caller location/environment.'
}
Invoke-Native $python -c "import sys; assert sys.argv[1:] == ['-f', '-C']" -f -C

$rejectedPython = $false
try {
    . $buildScript -PreflightOnly -PythonExecutable $env:ComSpec
} catch {
    if ($_.Exception.Message -notlike 'Configured Python*') { throw }
    $rejectedPython = $true
}
if (-not $rejectedPython) { throw 'A configured executable that is not Python was accepted.' }
if ((Get-Location).Path -ne $originalLocation -or $env:JAVA_HOME -ne $originalJavaHome -or $env:PATH -ne $originalPath) {
    throw 'Failed preflight did not restore the caller location/environment.'
}

$rejectedNative = $false
try {
    Invoke-Native $env:ComSpec /c 'exit 37'
} catch {
    if ($_.Exception.Message -notlike '*failed with exit code 37.*') { throw }
    $rejectedNative = $true
}
if (-not $rejectedNative) { throw 'A failing native tool silently continued.' }

$fixtureRoot = Join-Path ([IO.Path]::GetTempPath()) ('camera-build-fingerprint-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $fixtureRoot | Out-Null
try {
    $inputs = @(
        'build_sprint1.ps1', 'phase1-skeleton\CMakeLists.txt',
        'phase1-skeleton\src\main\java\Main.java',
        'phase1-skeleton\src\main\cpp\pipeline.cpp',
        'phase1-skeleton\src\main\cpp\CMakeLists.txt',
        'phase1-skeleton\src\main\cpp\shaders\demo.comp',
        'phase1-skeleton\src\main\AndroidManifest.xml',
        'phase1-skeleton\src\main\res\values\strings.xml',
        'phase1-skeleton\src\main\assets\look.cube'
    )
    foreach ($inputFile in $inputs) {
        $filePath = Join-Path $fixtureRoot $inputFile
        New-Item -ItemType Directory -Force -Path (Split-Path $filePath -Parent) | Out-Null
        [IO.File]::WriteAllText($filePath, 'original')
    }
    $baseline = Get-BuildSourceFingerprint $fixtureRoot
    Assert-BuildSourceUnchanged $baseline $fixtureRoot
    foreach ($inputFile in $inputs) {
        $filePath = Join-Path $fixtureRoot $inputFile
        [IO.File]::WriteAllText($filePath, 'modified')
        if ((Get-BuildSourceFingerprint $fixtureRoot) -eq $baseline) { throw "Source edit was missed: $inputFile" }
        $rejectedChange = $false
        try { Assert-BuildSourceUnchanged $baseline $fixtureRoot } catch {
            if ($_.Exception.Message -notlike '*source changed; rebuild*') { throw }
            $rejectedChange = $true
        }
        if (-not $rejectedChange) { throw 'Changed source did not stop build success.' }
        [IO.File]::WriteAllText($filePath, 'original')
    }
    $addedFile = Join-Path $fixtureRoot 'phase1-skeleton\src\main\java\Added.java'
    [IO.File]::WriteAllText($addedFile, 'added')
    if ((Get-BuildSourceFingerprint $fixtureRoot) -eq $baseline) { throw 'Added source file was missed.' }
    $withAddedFile = Get-BuildSourceFingerprint $fixtureRoot
    Remove-Item -LiteralPath $addedFile
    if ((Get-BuildSourceFingerprint $fixtureRoot) -eq $withAddedFile) { throw 'Deleted source file was missed.' }
    if ((Get-BuildSourceFingerprint $fixtureRoot) -ne $baseline) { throw 'Fingerprint is not deterministic after restoring inputs.' }
    foreach ($outputFile in @(
        'phase1-skeleton\src\main\cpp\shaders\demo.spv',
        'phase1-skeleton\src\main\cpp\shaders\demo_spv.h',
        '.build_cache\cached.bin', 'phase1-skeleton\build\aligned.apk', 'phase1-skeleton\build_native\library.so'
    )) {
        $outputPath = Join-Path $fixtureRoot $outputFile
        New-Item -ItemType Directory -Force -Path (Split-Path $outputPath -Parent) | Out-Null
        [IO.File]::WriteAllText($outputPath, 'generated')
    }
    Assert-BuildSourceUnchanged $baseline $fixtureRoot
} finally {
    $tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\') + '\'
    $cleanupPath = [IO.Path]::GetFullPath($fixtureRoot)
    if (-not $cleanupPath.StartsWith($tempRoot, [StringComparison]::OrdinalIgnoreCase) -or
        (Split-Path $cleanupPath -Leaf) -notlike 'camera-build-fingerprint-*') {
        throw "Refusing fixture cleanup outside expected temp directory: $cleanupPath"
    }
    Remove-Item -LiteralPath $cleanupPath -Recurse -Force
}

Write-Host 'Build preflight, native failure, and source fingerprint regression checks passed.' -ForegroundColor Green
