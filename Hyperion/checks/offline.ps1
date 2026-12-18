param([string]$Apk = 'Studio.apk')
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $jdk = (Resolve-Path '../.build_cache/jdk21*/bin').Path
    $android = (Resolve-Path '../.build_cache/android-34/android.jar').Path
    python -X utf8 verify.py $Apk
    python -X utf8 checks/baseline.py
    python -X utf8 checks/test_baseline.py
    & "$jdk/javac.exe" --release 17 -cp $android -d build/offline local/reference/WavefrontOpticsConfig.java checks/OpticsOffline.java engine/OpticsGate.java engine/PreviewBudget.java engine/FilmTone.java editor/FilmResponse.java checks/EngineTest.java checks/OpticsGateTest.java
    & "$jdk/java.exe" -cp build/offline OpticsOffline
    & "$jdk/javac.exe" --release 17 -cp $android -d build/offline engine/DepthPacer.java engine/TemporalColor.java engine/PhotoPolicy.java engine/FilmExposure.java engine/FilmTone.java checks/FilmExposureTest.java engine/ShadowFinish.java checks/FinishTest.java engine/JpegPayload.java checks/JpegPayloadTest.java engine/StillFusion.java engine/HighlightFusion.java engine/NeutralTone.java checks/NeutralToneTest.java
    & "$jdk/java.exe" -cp build/offline studio.checks.JpegPayloadTest
    & "$jdk/java.exe" -cp build/offline studio.checks.NeutralToneTest
    & "$jdk/java.exe" -cp build/offline studio.FilmExposureTest
    & "$jdk/java.exe" -cp "build/offline;$android" com.s24film.camera.FinishTest
    & "$jdk/java.exe" -cp "build/offline;$android" com.s24film.camera.EngineTest $Apk
    & "$jdk/java.exe" -cp "build/offline;$android" studio.OpticsGateTest
    $finderClasspath = "build/offline;build;$android"
    & "$jdk/javac.exe" --release 17 -encoding UTF-8 -cp $finderClasspath -d build/offline studio/CameraUiState.java studio/GlassAspectCropper.java checks/OfflineVerify.java
    & "$jdk/java.exe" -cp $finderClasspath OfflineVerify
    & ./checks/build.ps1 -BuildOnly
} finally {
    Pop-Location
}
