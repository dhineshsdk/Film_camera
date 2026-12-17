param([switch]$BuildOnly)
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
Set-Location $PSScriptRoot
$cache=(Resolve-Path ../../.build_cache).Path
$env:JAVA_HOME=(Resolve-Path "$cache/jdk21*").Path
$env:Path="$env:JAVA_HOME/bin;$env:Path"
$tools="$cache/android-14"
$jar="$cache/android-34/android.jar"
New-Item -ItemType Directory -Force ../build/checks | Out-Null
& "$tools/aapt2.exe" link -I $jar --manifest AndroidManifest.xml -o ../build/checks/base.apk
javac.exe -g -parameters -encoding UTF-8 --release 17 -cp $jar -d ../build/checks Sweep.java Chart.java OpticsRun.java NeutralRun.java ../engine/JpegPayload.java ../engine/PhotoPolicy.java ../engine/NeutralTone.java
Set-Location ../build/checks
jar.exe cf tests.jar -C . studio
& "$tools/d8.bat" --min-api 34 --lib $jar --output . tests.jar
python -c "import zipfile as z; a=z.ZipFile('base.apk'); b=z.ZipFile('test-raw.apk','w'); [b.writestr(k,a.read(k)) for k in a.namelist()]; b.write('classes.dex'); b.close()"
& "$tools/zipalign.exe" -f 4 test-raw.apk test-aligned.apk
& "$tools/apksigner.bat" sign --ks ../../local/studio.keystore --ks-pass pass:android --out checks.apk test-aligned.apk
& "$tools/apksigner.bat" verify checks.apk
if (!$BuildOnly) {
    & "$env:TEMP/film-tools/platform-tools/adb.exe" install --no-incremental -r checks.apk
}
