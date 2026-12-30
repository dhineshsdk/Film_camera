param([Parameter(Mandatory)][string]$Out,[Parameter(Mandatory)][string[]]$Frames)
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
$files=@($Frames|ForEach-Object {(Resolve-Path -LiteralPath $_).Path})
$dir=Join-Path (Resolve-Path $Out).Path 'desktop-vulkan'
New-Item -ItemType Directory -Force $dir|Out-Null
Push-Location "$PSScriptRoot/../.."
try {
    $zig=(Resolve-Path ../../Film_camera/.build_cache/host/ziglang/zig.exe).Path
    $jdk=(Resolve-Path ../.build_cache/jdk21*).Path
    $src=Get-Content checks/rawlab/transport.c -Raw
    $symbols=[regex]::Matches($src,'\bvk[A-Z][a-zA-Z0-9]+(?=\()')|ForEach-Object Value|Sort-Object -Unique
    @('LIBRARY vulkan-1.dll','EXPORTS')+$symbols | Set-Content "$dir/vulkan.def" -Encoding ascii
    & $zig dlltool -m i386:x86-64 -d "$dir/vulkan.def" -l "$dir/vulkan.lib"
    & $zig cc -O2 -shared "-I$jdk/include" "-I$jdk/include/win32" "-Ilocal/rawlab/vkheaders/include" checks/rawlab/transport.c "$dir/vulkan.lib" -o "$dir/transport.dll"
    & "$jdk/bin/javac.exe" --release 17 -d $dir checks/rawlab/VulkanReplay.java
    & "$jdk/bin/java.exe" "-Djava.library.path=$dir" -cp $dir studio.lab.VulkanReplay @files
} finally {Pop-Location}
