param([string]$JavaBin = 'C:\Program Files\Java\jdk-21.0.10\bin')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root '.build_cache\recovery-tests'
New-Item -ItemType Directory -Force -Path $out | Out-Null
& "$JavaBin\javac.exe" -d $out `
    "$root\phase1-skeleton\src\main\java\com\s24film\camera\CameraRecoveryPolicy.java" `
    "$PSScriptRoot\camera-recovery-tests\CameraRecoveryPolicyTest.java"
if ($LASTEXITCODE -ne 0) { throw 'Recovery test compilation failed' }
& "$JavaBin\java.exe" -cp $out com.s24film.camera.CameraRecoveryPolicyTest
if ($LASTEXITCODE -ne 0) { throw 'Recovery policy tests failed' }
