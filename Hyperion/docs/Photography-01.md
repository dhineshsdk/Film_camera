# Photography audit 01 · Rear camera at 1×

The first reference is a standard Camera2 JPEG captured by a separate, non-exported test activity. It bypasses the Studio pipeline entirely. The phone still applies vendor processing. This is neither an unprocessed sensor measurement nor a user-facing camera mode.

## How the two paths differ

* Studio launches the recovered MainActivity. The camera engine meters RAW frames, applies manual sensor requests for its film exposure program and supplies the renderer with film and lens selections. The native renderer generates the still master. The primary DEX attaches StillWorker to the existing save queue. In automatic Photo mode the worker can change tone and color before JPEG compression. FinderMatch uses a separate approximation for preview.
* The earlier source tree in phase1-skeleton also turns platform AE off in CameraEngine.applyManualExposure. Changes there do not affect the current Studio APK. The build retains the original DEX and native libraries. A rebuild verified that the Studio payload matched the signed local baseline, excluding signatures.
* NeutralRun requests the first rear camera, standard automatic exposure and white balance, default template autofocus, no flash and no camera effect. It waits for AE and AWB convergence, matches each result to its image by sensor timestamp, and exports only the primary JPEG. It does not call any Studio film, lens or finishing code.

## S24+ indoor reference · 15 December 2026

Each row represents three consecutive exposures of a stationary scene, taken in separate sessions. The comparison uses SDR data with a common center crop. Brightness is mean luma on an 8-bit scale. Color fluctuation estimates temporal variation of red minus blue in the darker region. Studio Portra intentionally has a distinct rendering.

| Path | ISO | Exposure | Dark region | Bright region | Color fluctuation |
| --- | ---: | ---: | ---: | ---: | ---: |
| Samsung Photo | 2000 | 10 ms | 45.97 | 162.43 | 1.11 |
| Camera2 JPEG | 632 | 30.0 ms | 40.36 | 163.82 | 1.32 |
| Studio Portra 400 | 400 | 42.3 ms | 53.17 | 209.09 | 1.63 |

In this run the neutral first preview result arrived in 897 ms from the test activity launch. Median request-to-JPEG availability was 333 ms. ISO and exposure matched between preview and still in all three neutral shots. Studio's median tap-to-roll update was 1167 ms. That includes additional work and has a different endpoint. It cannot establish a shutter lag difference.

The bright region is close between Camera2 and Samsung despite different exposure settings. Studio is substantially brighter. The observation does not isolate a specific stage. Next compare paired, exposure-matched captures at the sensor, native master and finished JPEG stages. Hold zoom, field of view and processing settings constant. Check skin, backlight and motion before changing global exposure targets. A single indoor comparison cannot establish parity.

## Reproduce on a development phone

Build checks/build.ps1 with the local Studio development key. Use an unlocked phone, select it with ANDROID_SERIAL and keep the rear camera on a stationary test target. NeutralRun captures three images. Grant camera access to studio.checks for this run only if it does not already have access. Restore the original permission state afterwards. The test app does not need the microphone.

```powershell
adb shell am instrument -w studio.checks/.NeutralRun
adb pull /sdcard/Android/data/studio.checks/cache/neutral local/
python checks/compare_cabinet.py
```

Confirm COMPLETE before pulling. The comparison also expects three matching samsung1.jpg through samsung3.jpg and studio1.jpg through studio3.jpg in local/neutral. Its fixed image regions only apply to the reference framing. Change those regions for any other scene. Output photos, comparison HTML, device identifiers, signing keys, application binaries and raw logs stay local.
