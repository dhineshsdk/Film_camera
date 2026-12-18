param([string]$Base="Studio.apk")
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
Push-Location "$PSScriptRoot/../.."
try {
    $cache=(Resolve-Path ../.build_cache).Path
    $env:JAVA_HOME=(Resolve-Path "$cache/jdk21*").Path
    $env:Path="$env:JAVA_HOME/bin;$env:Path"
    $tools="$cache/android-14"
    $jar="$cache/android-34/android.jar"
    $out="build/rawlab"
    New-Item -Type Directory -Force "$out/classes"|Out-Null
    python checks/native_audit.py --apk $Base
    $manifest=(Get-Content AndroidManifest.xml -Raw).Replace('package="com.s24film.studio"','package="com.s24film.rawlab"').Replace('android:label="Magix Studio"','android:label="Magix RAW Lab"').Replace('</manifest>','<instrumentation android:name="studio.lab.RawLab" android:targetPackage="com.s24film.rawlab"/></manifest>')
    if(!$manifest.Contains('package="com.s24film.rawlab"')){throw "Lab identity missing"}
    Set-Content "$out/AndroidManifest.xml" $manifest -Encoding utf8
    & "$tools/aapt2.exe" link -I $jar -I local/Hyperion-7.0.apk --manifest "$out/AndroidManifest.xml" -o "$out/manifest.apk"
    javac.exe --release 17 -encoding UTF-8 -cp $jar -d "$out/classes" checks/rawlab/RawLab.java
    jar.exe cf "$out/lab.jar" -C "$out/classes" studio
    & "$tools/d8.bat" --min-api 34 --lib $jar --output $out "$out/lab.jar"
    python -c "import sys,zipfile as z,pathlib as p; d=p.Path('build/rawlab'); a=z.ZipFile(sys.argv[1]); assert 'classes3.dex' not in a.namelist(); b=z.ZipFile(d/'unsigned.apk','w'); m=z.ZipFile(d/'manifest.apk'); [b.writestr(k,(m if k.filename=='AndroidManifest.xml' else a).read(k.filename)) for k in a.infolist() if not k.filename.startswith('META-INF/')]; b.write(d/'classes.dex','classes3.dex'); b.close()" $Base
    & "$tools/zipalign.exe" -f -p 4 "$out/unsigned.apk" "$out/aligned.apk"
    & "$tools/apksigner.bat" sign --ks local/studio.keystore --ks-pass pass:android --out "$out/RawLab.apk" "$out/aligned.apk"
    & "$tools/apksigner.bat" verify "$out/RawLab.apk"
    $id=(& "$tools/aapt2.exe" dump badging "$out/RawLab.apk")[0]
    if(!$id.StartsWith("package: name='com.s24film.rawlab' ")){throw "Unexpected package"}
    $id
} finally {Pop-Location}
