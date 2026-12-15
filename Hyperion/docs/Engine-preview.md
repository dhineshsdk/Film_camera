# Studio Glass engine preview · 13 December 2026

The isolated test package is local/Studio-engine-preview.apk, version 810, com.s24film.studio. It replaces the test installation when installed and leaves com.s24film.camera separate. Its SHA-256 is F103B020206520A01574A56D31B937A81225F35B16A01564AF69D92A8E91348B. During this pass only the primary DEX payload differed from the Studio.apk baseline. Keep a copy of the prior signed APK before replacing the development installation. Switching finder themes does not revert these engine changes.

## What changed

- **Optics.** The adapter now sends a separate neutral configuration to the existing engine while the user edits a suspended recipe. Lens, depth bokeh, tilt, visualization, mist, relighting, diffraction and longitudinal color fringing are neutralized. Restore reapplies the suspended values. An external configuration replacement invalidates the suspended copy. This is local to the current adapter and not permanent preset storage. Portrait mode and other camera features may independently request depth. Native shader code is unchanged.
- **Image processing.** Opaque native RGBA grades now receive the existing 8-bit JPEG film response before the first Bitmap copy. This removes the separate getPixels and setPixels pass and the strip allocation for this path. At 4080 × 3060 this avoids 192 Bitmap strip calls and about 95 MiB of logical pixel transfers per full-size grade. This is a traffic estimate, not a memory or speed benchmark. Non-opaque images retain Android alpha handling. The CPU fallback preserves alpha, handles one-pixel vignettes and rounds fractional channels instead of truncating them.
- **Heat.** The existing governor API calls a separate preview policy. Android thermal status, headroom and battery readings can raise pressure immediately. The app uses the highest pressure among available signals. Finite forecasts expire after 15 seconds. Recovery requires 15 seconds of continuously lower observations per stage, with the recovery timer reset on pause. A thermal reading is not a measurement of CPU core temperature. The system retains control of throttling. No clock, fan, charging, encoder or exposure settings are changed.
- **Compatibility.** The Android build includes engine/*.java and a compile-only Vulkan binding. Keep this inclusion and HyperionAdapter's OpticsGate calls when merging the remaining UI. Glass optics controls must use the adapter for both reads and writes. The build uses the same primary DEX override strategy as the editor. Confirm the replacement class is active on-device.

| Auto stage | Live burst cap | Scope interval | Depth interval | Eligible idle delay |
|---|---:|---:|---:|---:|
| ICE | 3 | 240 ms | 66 ms | 12 s |
| COOL | 2 | 320 ms | 140 ms | 7 s |
| WARM | 1 | 500 ms | 260 ms | 4.5 s |
| CRYO | 1 | 750 ms | 450 ms | 3 s |

Apex permits four live frames only in ICE. Eco caps live bursts at one and uses slower scopes and depth sampling. Idle stride is two only when the app reports eligibility. Touch or a busy report restores stride one. Check temporal depth quality and burst detail at every transition. Budget choices are provisional.

The camera thread now also requests a longer sensor frame duration in idle still preview, at least 62.5 ms in ICE/COOL and 83.3 ms in WARM/CRYO. After 20 seconds without interaction, eligible COOL previews request 100 ms and WARM/CRYO request 125 ms. Their depth update intervals are at least two and three seconds respectively. The camera keeps the original hardware floor and does not override a longer shutter. User interaction restores the floor. A separate inference cost limit can extend the depth interval in the table. Video cadence stays under the recorder's control.

## Low light

The Low-light JPEG switch controls the still finish and its finder approximation. Auto Photo requires zero EV and push and automatic shutter and ISO. The SurfaceView overlay uses a neutral gray blend in four steps. The JPEG curve lifts the toe and lowers bright tones by up to ten code values while pinning paper white. Fully clipped pixels cannot be recovered. Deep black and local contrast can differ from the preview. A previous 240 × 320 frame cropped from the center of the native preview buffer is sampled from the preview surface without controls in active 3:4 framing at ISO 320 and up. Sampling stops during idle, Eco mode and WARM/CRYO. A history match requires the same session, lens, selected catalog look (or legacy stock) and zoom, age 40–480 ms, and an unambiguous orientation match. Chroma weight fades out with differences in luma or color. This is a small temporal chroma filter with no optical flow. It leaves luminance to the spatial pass. Longer saves, moving subjects or a first tap after idle can use spatial filtering alone.

## Evidence and next run

Run `./checks/offline.ps1 -Apk local/Studio-engine-preview.apk` from Hyperion with the local SDK and private evidence. This exercises host code and stored evidence. It does not launch the APK. APK signing verification and inspection of primary DEX classes passed separately. The older chart logs are baseline evidence only.

- 1,512 simulated thermal combinations and targeted tests for recovery, stale forecasts, blocked idle and resume.
- 250 bypass, edit, restore and external replacement cycles with the recovered configuration class, plus 1,250 configuration combinations.
- 995,328 opaque pixel comparisons against the packaged film matrices and curves. Each film also rejected a non-opaque test buffer without partially modifying it. Android bitmap layout, actual GPU timings and CPU fallback pixels still need hardware checks.

**Phone validation order.** Verify launch, resume and the existing glass shutter first. Repeat Chart on the candidate and compare results to the stored chart, including color channel order. Confirm that in Photo a full-stack bypass looks like neutral and that depth requests stop. Test restoration in the live UI. The older OpticsRun bypass probe calls the legacy activity directly and deliberately measures lens-only behavior, so it cannot certify the new adapter. Follow checks/Optics-evidence.md for fixed-stock timing and the ten-lens sequence. Compare matched start temperatures and charging conditions. Test continuous preview, 1080p30 and supported 4K30 sessions separately. Inspect saved clips for depth lag, frame gaps and audio sync. Stop at device warnings. Do not infer lower temperatures from simulated policy tests.
