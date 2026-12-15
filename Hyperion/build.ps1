param([string]$Sdk=$env:ANDROID_HOME,[string]$Jdk=$env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$cache = Join-Path $PSScriptRoot '../.build_cache'
if (!$Jdk) { $Jdk = (Resolve-Path "$cache/jdk21*").Path }
$env:JAVA_HOME = $Jdk
$env:Path = "$Jdk/bin;$env:Path"
if ($Sdk) {
    $tools = Join-Path $Sdk 'build-tools/34.0.0'
    $jar = Join-Path $Sdk 'platforms/android-34/android.jar'
} else {
    $tools = Join-Path $cache 'android-14'
    $jar = Join-Path $cache 'android-34/android.jar'
}
foreach ($inputPath in @("$tools/aapt2.exe",$jar,"$Jdk/bin/javac.exe","local/Hyperion-7.0.apk")) {
    if (!(Test-Path -LiteralPath $inputPath)) {throw "Missing Studio build dependency $inputPath"}
}
function Assert-Ok($step) {
    if ($LASTEXITCODE -ne 0) { throw "$step failed with exit code $LASTEXITCODE" }
}
New-Item -ItemType Directory -Force build | Out-Null
& "$tools/aapt2.exe" link -I $jar -I local/Hyperion-7.0.apk --manifest AndroidManifest.xml -o build/manifest.apk; Assert-Ok "aapt2"
javac.exe --release 17 -cp $jar -d build/api editor/api/Bindings.java; Assert-Ok "javac api"
$studioSources = @("Studio.java","LiveDesk.java","com/s24film/camera/FocusReticleView.java","editor/FilmResponse.java","editor/DarkroomProcessor.java") + (Get-ChildItem studio/*.java | ForEach-Object { $_.FullName })
$studioSources += Get-ChildItem engine/*.java | ForEach-Object { $_.FullName }
javac.exe -encoding UTF-8 --release 17 -g -parameters -cp "$jar;build/api" -d build $studioSources; Assert-Ok "javac studio"
jar.exe cf build/studio.jar -C build studio -C build com; Assert-Ok "jar"
& "$tools/d8.bat" --min-api 34 --lib $jar --output build build/studio.jar; Assert-Ok "d8"
python package.py; Assert-Ok "package.py"
& "$tools/zipalign.exe" -f -p 4 build/base.apk build/aligned.apk; Assert-Ok "zipalign"
if (!(Test-Path local/studio.keystore)) {
    keytool.exe -genkeypair -keystore local/studio.keystore -alias studio -storepass android -keypass android -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=Studio local test"
    Assert-Ok "keytool"
}
& "$tools/apksigner.bat" sign --ks local/studio.keystore --ks-pass pass:android --out Studio.apk build/aligned.apk; Assert-Ok "apksigner sign"
& "$tools/apksigner.bat" verify Studio.apk; Assert-Ok "apksigner verify"
& "$tools/aapt2.exe" dump badging Studio.apk | Select-String '^package:|^launchable-activity:'
