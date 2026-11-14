param(
    [string]$PackageName = "com.s24film.camera",
    # Set this parameter or CAMERA_PYTHON to select a real Python 3 interpreter.
    [string]$PythonExecutable = $env:CAMERA_PYTHON,
    [switch]$PreflightOnly
)

$ErrorActionPreference = "Stop"

function Invoke-Native {
    # No named parameters: native flags such as zipalign's -f must pass through.
    $FilePath = $args[0]
    $nativeArguments = @()
    if ($args.Count -gt 1) { $nativeArguments = $args[1..($args.Count - 1)] }
    & $FilePath @nativeArguments
    $nativeExitCode = $LASTEXITCODE
    if ($nativeExitCode -ne 0) {
        throw "Native tool '$FilePath' failed with exit code $nativeExitCode."
    }
}

function Resolve-Python {
    param([string]$ConfiguredPath)
    $candidates = @()
    if ($ConfiguredPath) {
        $candidates = @($ConfiguredPath)
    } else {
        $candidates += @(Get-Command python.exe, python3.exe -All -ErrorAction SilentlyContinue | ForEach-Object { $_.Source })
        $candidates += 'C:\pinokio\bin\miniforge\python.exe'
        $candidates += @(Get-ChildItem "$env:LOCALAPPDATA\Programs\Python\Python*\python.exe" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
    }
    foreach ($candidate in ($candidates | Select-Object -Unique)) {
        # WindowsApps aliases can open the Microsoft Store instead of executing Python.
        if (-not $ConfiguredPath -and $candidate -like '*\Microsoft\WindowsApps\*') { continue }
        try {
            $command = Get-Command $candidate -CommandType Application -ErrorAction Stop
            $probe = & $command.Source -c "import sys; assert sys.version_info.major == 3; print('CAMERA_PYTHON_OK')" 2>&1
            $probeExitCode = $LASTEXITCODE
            if ($probeExitCode -eq 0 -and @($probe) -contains 'CAMERA_PYTHON_OK') { return $command.Source }
        } catch {
            if ($ConfiguredPath) { throw "Configured Python '$ConfiguredPath' could not run: $_" }
        }
        if ($ConfiguredPath) { throw "Configured Python '$ConfiguredPath' is not a working Python 3 interpreter." }
    }
    throw 'No working Python 3 interpreter found. Pass -PythonExecutable <python.exe> or set CAMERA_PYTHON.'
}

function Get-BuildSourceFingerprint {
    param([string]$Root = $PSScriptRoot)
    $sourceRoot = [IO.Path]::GetFullPath($Root).TrimEnd('\', '/')
    $sourceFiles = @()
    foreach ($inputPath in @('phase1-skeleton\src\main', 'build_sprint1.ps1', 'CMakeLists.txt', 'phase1-skeleton\CMakeLists.txt')) {
        $inputFullPath = Join-Path $sourceRoot $inputPath
        if (Test-Path -LiteralPath $inputFullPath -PathType Container) {
            $sourceFiles += @(Get-ChildItem -LiteralPath $inputFullPath -Recurse -File -Force)
        } elseif (Test-Path -LiteralPath $inputFullPath -PathType Leaf) {
            $sourceFiles += Get-Item -LiteralPath $inputFullPath
        }
    }
    # Shader binaries and generated headers are rewritten by this build itself.
    $filesByPath = @{}
    foreach ($file in $sourceFiles) {
        if ($file.Name -like '*.spv' -or $file.Name -like '*_spv.h') { continue }
        $relativePath = $file.FullName.Substring($sourceRoot.Length + 1).Replace('\', '/')
        $filesByPath[$relativePath] = $file.FullName
    }
    [string[]]$relativePaths = @($filesByPath.Keys)
    [Array]::Sort($relativePaths, [StringComparer]::Ordinal)
    $manifest = New-Object Text.StringBuilder
    foreach ($relativePath in $relativePaths) {
        $contentHash = (Get-FileHash -LiteralPath $filesByPath[$relativePath] -Algorithm SHA256).Hash.ToLowerInvariant()
        [void]$manifest.Append($relativePath.Length).Append(':').Append($relativePath).Append(':').Append($contentHash).Append("`n")
    }
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        $digest = $sha256.ComputeHash([Text.Encoding]::UTF8.GetBytes($manifest.ToString()))
        return ([BitConverter]::ToString($digest)).Replace('-', '').ToLowerInvariant()
    } finally {
        $sha256.Dispose()
    }
}

function Assert-BuildSourceUnchanged {
    param([string]$ExpectedFingerprint, [string]$Root = $PSScriptRoot)
    try {
        $currentFingerprint = Get-BuildSourceFingerprint $Root
    } catch {
        throw "Build source changed or could not be read; rebuild before using this APK. $_"
    }
    if ($currentFingerprint -ne $ExpectedFingerprint) {
        throw 'Build source changed; rebuild before using this APK. No current-source build success can be claimed.'
    }
}

function Remove-BuildDirectory {
    param([string]$Path)
    $root = [IO.Path]::GetFullPath($PSScriptRoot).TrimEnd('\') + '\'
    $target = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot $Path))
    if (-not $target.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing recursive removal outside repository: $target"
    }
    $ancestor = $target
    while ($ancestor.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) {
        if ((Test-Path -LiteralPath $ancestor) -and
            ((Get-Item -LiteralPath $ancestor -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "Refusing recursive removal through a linked directory: $ancestor"
        }
        $ancestor = Split-Path $ancestor -Parent
    }
    if (Test-Path -LiteralPath $target) {
        Remove-Item -LiteralPath $target -Recurse -Force
    }
}

$previousJavaHome = $env:JAVA_HOME
$previousPath = $env:PATH
Push-Location -LiteralPath $PSScriptRoot
try {
$sdk = "C:\Users\SDK\AppData\Local\Android\Sdk"
$buildTools = "$sdk\build-tools\34.0.0"
$platform = "$sdk\platforms\android-34"
$adb = "$sdk\platform-tools\adb.exe"
$ndk = "$sdk\ndk\26.3.11579264"
$cmake = "$sdk\cmake\3.22.1\bin\cmake.exe"
$ninja = "$sdk\cmake\3.22.1\bin\ninja.exe"
$glslc = "$ndk\shader-tools\windows-x86_64\glslc.exe"
$javaBin = "C:\Program Files\Java\jdk-21.0.10\bin"

# Validate every required tool and fixed input before touching build outputs.
foreach ($required in @(
    $cmake, $ninja, $glslc, $env:ComSpec,
    "$javaBin\java.exe", "$javaBin\javac.exe", "$javaBin\jar.exe",
    "$buildTools\d8.bat", "$buildTools\aapt2.exe",
    "$buildTools\zipalign.exe", "$buildTools\apksigner.bat",
    "$platform\android.jar", "$ndk\build\cmake\android.toolchain.cmake",
    "$PSScriptRoot\phase0-probe\debug.keystore"
)) {
    if (-not (Test-Path -LiteralPath $required -PathType Leaf)) { throw "Missing required build tool or input: $required" }
}
$python = Resolve-Python $PythonExecutable
$env:JAVA_HOME = Split-Path $javaBin -Parent
$env:PATH = "$javaBin;$env:PATH"
Write-Host "Python: $python"
if ($PreflightOnly) {
    Write-Host 'Build tool preflight passed.' -ForegroundColor Green
    return
}
$sourceFingerprint = Get-BuildSourceFingerprint
Write-Host "Source SHA-256: $sourceFingerprint"

Write-Host "=== Phase 1: Building Vulkan 1.3 RAW Camera & DNG App ($PackageName) ===" -ForegroundColor Cyan

# 1. Compile GLSL Compute Shader
Write-Host "Compiling demosaic.comp to SPIR-V..." -ForegroundColor Yellow
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\demosaic.comp" -o "phase1-skeleton\src\main\cpp\shaders\demosaic.spv"

# Generate demosaic_spv.h
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\demosaic.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\demosaic_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t demosaic_spv[] = {\n')
    for i in range(0, len(data), 4):
        chunk = data[i:i+4]
        val = int.from_bytes(chunk, 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t demosaic_spv_size = {len(data)};\n')
"

# Compile encode_hlg.comp (video HLG pass) and generate encode_hlg_spv.h
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\encode_hlg.comp" -o "phase1-skeleton\src\main\cpp\shaders\encode_hlg.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\encode_hlg.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\encode_hlg_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t encode_hlg_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t encode_hlg_spv_size = {len(data)};\n')
"

# Compile merge.comp (GPU burst merge) and generate merge_spv.h
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\merge.comp" -o "phase1-skeleton\src\main\cpp\shaders\merge.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\merge.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\merge_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t merge_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t merge_spv_size = {len(data)};\n')
"

# Compile wave32_volumetric_relight.comp and generate wave32_volumetric_relight_spv.h
Write-Host "Compiling wave32_volumetric_relight.comp to SPIR-V..." -ForegroundColor Yellow
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\wave32_volumetric_relight.comp" -o "phase1-skeleton\src\main\cpp\shaders\wave32_volumetric_relight.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_volumetric_relight.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_volumetric_relight_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t wave32_volumetric_relight_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t wave32_volumetric_relight_spv_size = {len(data)};\n')
"

# Compile wave32_halide_particles.comp and generate wave32_halide_particles_spv.h
Write-Host "Compiling wave32_halide_particles.comp to SPIR-V..." -ForegroundColor Yellow
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\wave32_halide_particles.comp" -o "phase1-skeleton\src\main\cpp\shaders\wave32_halide_particles.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_halide_particles.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_halide_particles_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t wave32_halide_particles_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t wave32_halide_particles_spv_size = {len(data)};\n')
"

# Compile wave32_collodion_fluid.comp and generate wave32_collodion_fluid_spv.h
Write-Host "Compiling wave32_collodion_fluid.comp to SPIR-V..." -ForegroundColor Yellow
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\wave32_collodion_fluid.comp" -o "phase1-skeleton\src\main\cpp\shaders\wave32_collodion_fluid.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_collodion_fluid.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_collodion_fluid_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t wave32_collodion_fluid_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t wave32_collodion_fluid_spv_size = {len(data)};\n')
"

# Compile wave32_wave_optics.comp and generate wave32_wave_optics_spv.h
Write-Host "Compiling wave32_wave_optics.comp to SPIR-V..." -ForegroundColor Yellow
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\wave32_wave_optics.comp" -o "phase1-skeleton\src\main\cpp\shaders\wave32_wave_optics.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_wave_optics.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_wave_optics_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t wave32_wave_optics_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t wave32_wave_optics_spv_size = {len(data)};\n')
"

# Compile wave32_cymatic_grain.comp and generate wave32_cymatic_grain_spv.h
Write-Host "Compiling wave32_cymatic_grain.comp to SPIR-V..." -ForegroundColor Yellow
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\wave32_cymatic_grain.comp" -o "phase1-skeleton\src\main\cpp\shaders\wave32_cymatic_grain.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_cymatic_grain.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_cymatic_grain_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t wave32_cymatic_grain_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t wave32_cymatic_grain_spv_size = {len(data)};\n')
"

# Compile wave32_muon_cloud.comp and generate wave32_muon_cloud_spv.h
Write-Host "Compiling wave32_muon_cloud.comp to SPIR-V..." -ForegroundColor Yellow
Invoke-Native "$glslc" -fshader-stage=compute "phase1-skeleton\src\main\cpp\shaders\wave32_muon_cloud.comp" -o "phase1-skeleton\src\main\cpp\shaders\wave32_muon_cloud.spv"
Invoke-Native "$python" -c "
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_muon_cloud.spv', 'rb') as f:
    data = f.read()
with open(r'phase1-skeleton\src\main\cpp\shaders\wave32_muon_cloud_spv.h', 'w') as f:
    f.write('// Auto-generated SPIR-V header\n#pragma once\n#include <cstdint>\n#include <cstddef>\n\n')
    f.write('alignas(4) const uint32_t wave32_muon_cloud_spv[] = {\n')
    for i in range(0, len(data), 4):
        val = int.from_bytes(data[i:i+4], 'little')
        f.write(f'0x{val:08x}, ')
        if (i // 4 + 1) % 8 == 0:
            f.write('\n')
    f.write('\n};\n')
    f.write(f'const size_t wave32_muon_cloud_spv_size = {len(data)};\n')
"

# 2. Build Native C++ Library with CMake and Ninja (arm64-v8a)
Write-Host "Configuring and compiling native C++ Vulkan ISP library (arm64-v8a)..." -ForegroundColor Yellow
$nativeBuildDir = "phase1-skeleton\build_native"
Invoke-Native "$cmake" -B "$nativeBuildDir" -S "phase1-skeleton\src\main\cpp" -G Ninja `
    -DCMAKE_MAKE_PROGRAM="$ninja" `
    -DCMAKE_TOOLCHAIN_FILE="$ndk\build\cmake\android.toolchain.cmake" `
    -DANDROID_ABI="arm64-v8a" `
    -DANDROID_PLATFORM=android-34 `
    -DCMAKE_BUILD_TYPE=Release
Invoke-Native "$ninja" -C "$nativeBuildDir"

# 2b. ONNX Runtime (Android AAR) + Depth Anything V2 Small int8 (Apache-2.0), downloaded once into a gitignored cache
$cache = ".build_cache"
New-Item -ItemType Directory -Force -Path $cache | Out-Null
$ortVer = "1.24.3"
$ortAar = "$cache\onnxruntime-android-$ortVer.aar"
$ortSha = "67397e4a970e75617f765d2015ceaf911917e1d822276cfb5792744e8085cbce"
$modelName = "depth_anything_v2_small_int8.onnx"
$modelFile = "$cache\$modelName"
$modelSha = "fcf51f1b230362b28690bb9d1809bf0431f29cad20534e3f589bd7285547f20d"
$matteName = "modnet_int8.onnx"
$matteFile = "$cache\$matteName"
$matteSha = "92e49898c3e05a6d7a944fc67a8cb87c4aad754ffb6ebd949528c7d1105fee3a"
function Get-Verified($url, $sha, $file) {
    if ((Test-Path $file) -and ((Get-FileHash $file -Algorithm SHA256).Hash.ToLower() -eq $sha)) { return }
    Write-Host "Downloading $url ..." -ForegroundColor Yellow
    Invoke-WebRequest -Uri $url -OutFile $file
    if ((Get-FileHash $file -Algorithm SHA256).Hash.ToLower() -ne $sha) { Remove-Item $file; throw "SHA-256 mismatch for $file" }
}
Get-Verified "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ortVer/onnxruntime-android-$ortVer.aar" $ortSha $ortAar
Get-Verified "https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/main/onnx/model_quantized.onnx" $modelSha $modelFile
Get-Verified "https://huggingface.co/Xenova/modnet/resolve/main/onnx/model_quantized.onnx" $matteSha $matteFile
$ortDir = "$cache\ort-$ortVer"
if (-not (Test-Path "$ortDir\classes.jar")) {
    Remove-BuildDirectory $ortDir
    Copy-Item $ortAar "$ortAar.zip" -Force
    Expand-Archive -Path "$ortAar.zip" -DestinationPath $ortDir -Force
    Remove-Item "$ortAar.zip"
}

# 3. Setup build directories
$buildDir = "phase1-skeleton\build"
Remove-BuildDirectory $buildDir
New-Item -ItemType Directory -Force -Path "$buildDir\classes" | Out-Null
New-Item -ItemType Directory -Force -Path "$buildDir\gen" | Out-Null
New-Item -ItemType Directory -Force -Path "$buildDir\lib\arm64-v8a" | Out-Null
New-Item -ItemType Directory -Force -Path "$buildDir\assets_extra" | Out-Null
@{ sourceSha256 = $sourceFingerprint; fingerprintVersion = 1 } | ConvertTo-Json |
    Set-Content -LiteralPath "$buildDir\assets_extra\build-provenance.json" -Encoding UTF8

Copy-Item "$nativeBuildDir\libs24film_vulkan.so" -Destination "$buildDir\lib\arm64-v8a\"
Copy-Item "$ortDir\jni\arm64-v8a\*.so" -Destination "$buildDir\lib\arm64-v8a\"
Copy-Item $modelFile -Destination "$buildDir\assets_extra\"
Copy-Item $matteFile -Destination "$buildDir\assets_extra\"

# 4. Compile resources with aapt2
Write-Host "Compiling resources with aapt2..." -ForegroundColor Yellow
Invoke-Native "$buildTools\aapt2.exe" compile --dir "phase1-skeleton\src\main\res" -o "$buildDir\res.zip"

# 5. Link APK and generate R.java
Write-Host "Linking APK with aapt2..." -ForegroundColor Yellow
Invoke-Native "$buildTools\aapt2.exe" link -I "$platform\android.jar" "$buildDir\res.zip" `
    --manifest "phase1-skeleton\src\main\AndroidManifest.xml" `
    -A "phase1-skeleton/src/main/assets" -A "$buildDir\assets_extra" -0 onnx --min-sdk-version 34 --target-sdk-version 34 `
    --java "$buildDir\gen" `
    -o "$buildDir\unaligned.apk" --auto-add-overlay

# 6. Compile Java sources
Write-Host "Compiling Java with javac..." -ForegroundColor Yellow
$javaSources = Get-ChildItem -Path "phase1-skeleton\src\main\java" -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
$rJava = Get-ChildItem -Path "$buildDir\gen" -Filter "R.java" -Recurse | ForEach-Object { $_.FullName }
Invoke-Native "$javaBin\javac.exe" -XDstringConcat=inline -parameters -source 17 -target 17 -cp "$platform\android.jar;$ortDir\classes.jar" -d "$buildDir\classes" ($javaSources + $rJava)

# 7. DEX with d8
Write-Host "Creating classes.dex with d8..." -ForegroundColor Yellow
# Classes go to d8 as one jar: listing every .class file overran cmd.exe's 8191-character
# command line once the app grew, and d8 then silently wrote no classes.dex.
Remove-Item "$buildDir\classes.dex", "$buildDir\classes.jar" -ErrorAction SilentlyContinue
Invoke-Native "$javaBin\jar.exe" cf "$buildDir\classes.jar" -C "$buildDir\classes" .
Invoke-Native $env:ComSpec /c """$buildTools\d8.bat"" --min-api 34 --lib ""$platform\android.jar"" --output ""$buildDir"" ""$buildDir\classes.jar"" ""$ortDir\classes.jar"""
if (-not (Test-Path "$buildDir\classes.dex")) { throw "d8 produced no classes.dex" }

# 8. Package classes.dex and lib into unaligned APK
Write-Host "Adding classes.dex and arm64-v8a native libraries to APK..." -ForegroundColor Yellow
Invoke-Native "$javaBin\jar.exe" uf "$buildDir\unaligned.apk" -C "$buildDir" "classes.dex"
Invoke-Native "$javaBin\jar.exe" uf "$buildDir\unaligned.apk" -C "$buildDir" "lib"

# 9. Zipalign
Write-Host "Aligning APK with zipalign..." -ForegroundColor Yellow
Invoke-Native "$buildTools\zipalign.exe" -f -p 4 "$buildDir\unaligned.apk" "$buildDir\aligned.apk"

# 10. Sign APK
Assert-BuildSourceUnchanged $sourceFingerprint
Write-Host "Signing APK with apksigner..." -ForegroundColor Yellow
Invoke-Native $env:ComSpec /c """$buildTools\apksigner.bat"" sign --ks ""phase0-probe\debug.keystore"" --ks-pass pass:android ""$buildDir\aligned.apk"""
Invoke-Native $env:ComSpec /c """$buildTools\apksigner.bat"" verify ""$buildDir\aligned.apk"""
Assert-BuildSourceUnchanged $sourceFingerprint

Write-Host "=== Phase 1 Build Complete: $buildDir\aligned.apk ===" -ForegroundColor Green
} finally {
    Pop-Location
    $env:JAVA_HOME = $previousJavaHome
    $env:PATH = $previousPath
}

