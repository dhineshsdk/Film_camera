param([Parameter(Mandatory)][string]$Out,[string[]]$Frames=@())
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
$inputFiles=@($Frames | ForEach-Object {(Resolve-Path -LiteralPath $_).Path})
$Out=(Resolve-Path -LiteralPath $Out).Path
Push-Location "$PSScriptRoot/../.."
try {
    $jdk=(Resolve-Path ../.build_cache/jdk21*).Path
    $zig=(Resolve-Path ../../Film_camera/.build_cache/host/ziglang/zig.exe).Path
    & $zig cc -O3 -shared "-I$jdk/include" "-I$jdk/include/win32" checks/rawlab/finish.c -o "$Out/finishlab.dll"
    & "$jdk/bin/javac.exe" --release 17 -cp "$Out/classes;$Out/deps" -d "$Out/tests" checks/rawlab/FinishReplay.java checks/rawlab/PreviewReplay.java checks/rawlab/FrameGateTest.java
    $classpath="$Out/classes;$Out/deps;$Out/tests"
    & "$jdk/bin/java.exe" -cp $classpath com.s24film.camera.PreviewReplay
    & "$jdk/bin/java.exe" -cp $classpath studio.lab.FrameGateTest
    & "$jdk/bin/java.exe" "-Djava.library.path=$Out" -cp $classpath studio.FinishReplay "$Out/replay" @inputFiles
    if($inputFiles.Count -gt 0){python -B checks/rawlab/finish_metrics.py "$Out/replay"}
} finally { Pop-Location }
