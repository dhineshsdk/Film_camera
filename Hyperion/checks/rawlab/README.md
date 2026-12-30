# RAW lab and capture latency profiler

This test-only Android package, com.s24film.rawlab, runs its own instrumentation. It does not instrument com.s24film.studio. The experimental build starts from the checked APK, keeps the original renderer, rewrites five camera and four JPEG save instructions in the lab copy and places the test finish, JPEG sink and preview policy in a third DEX. See [JPEG and RAW transport](Save-transport.md) for the latest controls. See [Processing](Processing.md) for offline tests and controls. See [Queued HDR](Queued-HDR.md) for build dependencies, the control switch and the transport probe. The lab has independent settings but shares DCIM/Magix. Real photos are created. Export runs enable DNG saving in the lab process and also write uncompressed data into the lab's external cache. Treat those files as private. Use a steady scene, a stationary device, and adequate free space.

## Reproduce

From Hyperion on the Windows build machine with an unlocked, authorized test phone, the verified 8.3.0 APK and local signing key, use PowerShell. Inspect the printed package ID before installation. Only install the lab artifact.

```powershell
$adb="$env:TEMP/film-tools/platform-tools/adb.exe"
./checks/rawlab/build.ps1
& $adb install --no-incremental -r build/rawlab/RawLab.apk
& $adb shell pm grant com.s24film.rawlab android.permission.CAMERA
& $adb shell pm grant com.s24film.rawlab android.permission.READ_MEDIA_IMAGES
./checks/rawlab/run.ps1 -Run timingA -Modes single,hdr,hdr,single
./checks/rawlab/run.ps1 -Run exportA -Modes single,hdr -Export
python checks/rawlab/quality.py local/rawlab/exportA
```

Use a fresh run ID every time. The runner verifies installed package bytes, limits requests to ten framesets, reads the process log, pulls named files and invokes profile.py. An incomplete log should be investigated. To calculate callback-only results without logcat, use `python checks/rawlab/profile.py local/rawlab/timingA`. The quality script needs NumPy and Pillow. Its paired contact sheet and crop coordinates are specific to the test scene, orientation and Bayer pattern. Adjust the regions before analyzing another scene. An export pair consumes about 250 MB just for the diagnostic pixel buffers on each device. No automatic photo deletion occurs.

- **auto** follows the lab's automatic shutter. **single** disables automatic bracketing. The native renderer can still use a multi-frame burst. **hdr** requests native stack mode 2 explicitly to compare the same scene. Use the default rear Photo settings with flash off. Bracket testing can run in light where automatic HDR would be skipped.
- The lab forwards each ImageReader callback to a fresh instance of the pinned camera listener, with the same engine and session generation. It observes state after the callback. The queued controller can retain pending images until metadata arrives and close intermediate frames before rendering. The optional Vulkan probe consumes a separate preview frame. It rechecks recent frame timestamps against later capture results on the camera queue. It wraps the two save executors and maintains the original order. These probes add overhead. The lab waits for eight fresh observations before attaching and fails closed if it loses the session, focus, RAW freshness or thermal headroom.
- `press`, callback times, `submit`, worker `start` and `done`, and the observed `roll` use System.nanoTime. The roll counter is polled at roughly 12 ms plus UI scheduling. Sensor timestamps are compared only to sensor timestamps. The master log is nested inside the final callback, and finish plus encoding are nested inside worker time. Do not add overlapping timings.
- In the callback CSV, `frame=-1` means no exact metadata was present when the listener returned. Eventual fields report later results. Phase response is the time from the callback that requested the exposure returning to the first subsequently observed frame matching that exposure. Hold time is the remaining interval until the accepted callback starts. The measurement does not separate HAL delay from the app's request scheduling.
- Export saves the last sensor plane with row stride and metadata, the native RGBA master, the same array after Studio processing, and the JPEG. The raw plane is a single sensor frame. Other HDR inputs and intermediate GPU stages are unavailable at this boundary. For this lab build the JPEG comparison decodes the SDR base. The export path copies large buffers synchronously, so do not use these runs for speed comparisons.
- Never use the captured DNG metadata as unquestioned ground truth. Check rawStamp against sensor and the eventual callback record. No location information, sensor frames or private logs should be committed.

## S24+ findings on the 8.3.0 base

Fixed indoor 1× scene, Portra 400, base ISO 400 at 21.137 ms. The room did not automatically trigger daylight HDR. The diagnostic comparison explicitly enabled or disabled bracketing. Six regular and seven HDR shots from two timing sequences are summarized below. Auto smoke tests and four full exports are excluded. Values are independent medians in milliseconds.

| Interval | Regular | HDR |
|---|---:|---:|
| Press until final RAW callback begins | 32.8 | 2161.1 |
| Final callback start to saver submission | 236.0 | 251.3 |
| Queue wait | 0.5 | 0.6 |
| Save worker including the finish | 844.4 | 749.7 |
| Studio finish within worker | 282.5 | 223.0 |
| Press to roll update | 1133.4 | 3186.1 |

The native logs reported burst 4 on regular renders and burst 1 after a four-frame HDR merge. The second timing run reported 495–586 ms for JPEG encode plus write on the five explicitly selected shots. The first regular render of a process is slower in these samples. Measure warm and cold starts separately before predicting release latency.

In the follow-up timing run all 150 HDR callback timestamps matched later results. Nine transitional callbacks had outdated exposure fields. All 12 accepted frames agreed on ISO and integration time. Median response for short, long and return-to-base was 457, 441 and 457 ms, followed by 209, 218 and 222 ms of additional settling respectively. Timing for the GPU merge is already inside the callbacks. Both the shutter and DNG paths need exact timestamp reconciliation before shortening waits. The log also reported an eight-slot 208 MB ring and rejection of direct AHB import, falling back to CPU copy and staging of 24,969,600 bytes per frame. This is a performance lead, not a power measurement.

Two independent export pairs reproduced these effects.

1. In the plaque lettering crop the sensor green values retained a substantial spread. The native regular master had just 12–13 green code values between p5 and p95. Studio expanded that to 16–17 and the JPEG retained it. HDR gave 9–10 at the native master and 11–12 after both later steps. The first visible loss is already present at the renderer boundary. The linear sensor and rendered levels have different scales and tone functions. Attribution to demosaic, fusion or the stock shoulder requires an intermediate tap.
2. The fabric luma p95 minus p5 compressed by about 9% in the Studio finish in both modes. The JPEG changed the resulting span by less than one code value. This shows contrast compression, not a measured loss of optical resolution. The cabinet rose from about 28 to 41 on an 8-bit luma scale. The HDR master had less local high-frequency variation, which can include grain, noise and real texture.
3. The sampled mean absolute RGB difference from finished master to decoded JPEG was 0.97–1.07 levels per channel. Fine chroma variation was more affected than luma. These tests do not cover Ultra HDR display reconstruction, moving subjects, sustained heat, or other stocks.

Prioritize exact metadata and a tagged exposure-burst experiment, independent timing of gain-map packing and JPEG encoding, then a replay of the stock shoulder and shadow curve against the same input. Keep the original renderer and stable package as controls.
