param([string]$Base="Studio.apk",[string]$out="build/rawlab")
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
Push-Location "$PSScriptRoot/../.."
try {
    $cache=(Resolve-Path ../.build_cache).Path
    $env:JAVA_HOME=(Resolve-Path "$cache/jdk21*").Path
    $env:Path="$env:JAVA_HOME/bin;$env:Path"
    $tools="$cache/android-14"
    $jar="$cache/android-34/android.jar"
    New-Item -Type Directory -Force "$out/classes"|Out-Null
    python checks/native_audit.py --apk $Base
    $manifest=(Get-Content AndroidManifest.xml -Raw).Replace('package="com.s24film.studio"','package="com.s24film.rawlab"').Replace('android:label="Magix Studio"','android:label="Magix RAW Lab"').Replace('</manifest>','<instrumentation android:name="studio.lab.RawLab" android:targetPackage="com.s24film.rawlab"/></manifest>')
    if(!$manifest.Contains('package="com.s24film.rawlab"')){throw "Lab identity missing"}
    Set-Content "$out/AndroidManifest.xml" $manifest -Encoding utf8
    & "$tools/aapt2.exe" link -I $jar -I local/Hyperion-7.0.apk --manifest "$out/AndroidManifest.xml" -o "$out/manifest.apk"
    & ./checks/rawlab/transport.ps1 "$out/native"
    $dexlib=(Resolve-Path '../../Film_camera/.build_cache/lib/jadx-1.5.7-all.jar').Path
    javac.exe --release 17 -cp $dexlib -d $out checks/rawlab/LabDex.java
    java.exe -cp "$dexlib;$out" LabDex $Base "$out/engine.dex" "$out/app.dex"
    python checks/rawlab/prepare.py "$out/src"
    javac.exe --release 17 -cp $jar -d "$out/deps" "$out/src/DngSaver.java" engine/PhotoPolicy.java engine/TemporalColor.java
    javac.exe --release 17 -encoding UTF-8 -cp "$jar;$out/deps" -d "$out/classes" "$out/src/ShadowFinish.java" "$out/src/PreviewBudget.java" "$out/src/DepthPacer.java" checks/rawlab/IdleRaw.java checks/rawlab/JpegBlocks.java checks/rawlab/JpegSave.java checks/rawlab/FinishLab.java checks/rawlab/RawLab.java checks/rawlab/Bracket.java checks/rawlab/FrameGate.java
    jar.exe cf "$out/lab.jar" -C "$out/classes" studio -C "$out/classes" com
    & "$tools/d8.bat" --min-api 34 --lib $jar --classpath "$out/deps" --output $out "$out/lab.jar"
    python -c "import sys,zipfile as z,pathlib as p; d=p.Path(sys.argv[2]); a=z.ZipFile(sys.argv[1]); assert 'classes3.dex' not in a.namelist(); b=z.ZipFile(d/'unsigned.apk','w'); m=z.ZipFile(d/'manifest.apk'); [b.writestr(k,(d/'app.dex').read_bytes() if k.filename=='classes.dex' else (d/'engine.dex').read_bytes() if k.filename=='classes2.dex' else (m if k.filename=='AndroidManifest.xml' else a).read(k.filename)) for k in a.infolist() if not k.filename.startswith('META-INF/')]; b.write(d/'classes.dex','classes3.dex'); b.write(d/'native/libtransport.so','lib/arm64-v8a/libtransport.so'); b.write(d/'native/libfinishlab.so','lib/arm64-v8a/libfinishlab.so'); b.close()" $Base $out
    java.exe -cp "$dexlib;$out" LabDex $Base "$out/unsigned.apk"
    & "$tools/zipalign.exe" -f -p 4 "$out/unsigned.apk" "$out/aligned.apk"
    & "$tools/apksigner.bat" sign --ks local/studio.keystore --ks-pass pass:android --out "$out/RawLab.apk" "$out/aligned.apk"
    & "$tools/apksigner.bat" verify "$out/RawLab.apk"
    $id=(& "$tools/aapt2.exe" dump badging "$out/RawLab.apk")[0]
    if(!$id.StartsWith("package: name='com.s24film.rawlab' ")){throw "Unexpected package"}
    $id
} finally {Pop-Location}
