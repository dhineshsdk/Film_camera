param([string]$dir="build/rawlab/native")
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
$zig=(Resolve-Path ../../Film_camera/.build_cache/host/ziglang/zig.exe).Path
$jdk=(Resolve-Path ../.build_cache/jdk21*).Path
New-Item -Type Directory -Force $dir|Out-Null
$headers="local/rawlab/vkheaders"
if(!(Test-Path "$headers/include/vulkan/vulkan_core.h")){
    git clone --quiet --depth=1 --branch v1.3.290 https://github.com/KhronosGroup/Vulkan-Headers.git $headers
}
if((git -C $headers rev-parse HEAD) -ne "b379292b2ab6df5771ba9870d53cf8b2c9295daf"){throw "Unexpected header revision"}
Set-Content "$dir/stdio.h" "/* jni.h uses no stdio declarations */"
Set-Content "$dir/jni_md.h" @"
#define JNIEXPORT __attribute__((visibility("default")))
#define JNIIMPORT
#define JNICALL
typedef int jint;
typedef long long jlong;
typedef signed char jbyte;
"@
# Link-only symbol lists. Android supplies both libraries at runtime.
$src=Get-Content checks/rawlab/transport.c -Raw
[regex]::Matches($src,'\bvk[A-Z][a-zA-Z0-9]+(?=\()')|ForEach-Object Value|Sort-Object -Unique|ForEach-Object {"void $_(void){}"}|Set-Content "$dir/vk.c"
Set-Content "$dir/c.c" "void memset(void){} void memcpy(void){}"
$flags=@('-target','aarch64-linux-android','-shared','-O2','-nostdlib','-ffreestanding','-fno-stack-protector','-Wl,-z,max-page-size=16384')
& $zig cc @flags "$dir/vk.c" '-Wl,-soname,libvulkan.so' -o "$dir/libvulkan.so"
& $zig cc @flags "$dir/c.c" '-Wl,-soname,libc.so' -o "$dir/libc.so"
& $zig cc @flags "-I$dir" "-I$jdk/include" "-I$headers/include" checks/rawlab/transport.c "-L$dir" -lvulkan "$dir/libc.so" '-Wl,-soname,libtransport.so' -o "$dir/libtransport.so"
& $zig cc @flags "-I$dir" "-I$jdk/include" checks/rawlab/finish.c "$dir/libc.so" '-Wl,-soname,libfinishlab.so' -o "$dir/libfinishlab.so"
